package ml.mypals.carpetgui.translate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ml.mypals.carpetgui.CarpetGUI;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Auto-translation fallback for rules that lack a Chinese translation.
 *
 * Flow (client side only):
 * 1. After a rules packet arrives, rules whose localName still equals the raw id
 *    (or contains no Chinese at all), or whose description is still the English
 *    original, are collected and put on a persistent in-memory queue. Carpet's
 *    own zh_cn file mostly provides descriptions but no rule names, so on a
 *    first run nearly every rule needs its name filled in — far more than one
 *    batch. The queue therefore drains by itself, batch after batch, until
 *    nothing is left; it does NOT wait for the next rules packet. (The old
 *    code translated at most 60 rules per packet and left the rest for a
 *    "next packet" that might never come, which is why 50+ rules stayed
 *    English until the GUI was reopened several times.)
 * 2. Missing parts are machine-translated via the Microsoft Edge Translator
 *    free endpoint (the same one the Edge browser uses: a JWT from
 *    edge.microsoft.com/translate/auth, then the api-edge translate host),
 *    with Bing Translator (cn.bing.com, reachable from mainland China
 *    without a key) / MyMemory / TransMart as fallbacks. The Bing web page
 *    token scrape is kept only as a fallback: it is not an official API and
 *    gets rate-limited / risk-controlled far more easily than the Edge
 *    endpoint. A rule that fails a pass is re-queued behind the remaining
 *    rules and retried in later passes (up to {@link #MAX_PASSES} passes),
 *    each pass starting from a different engine (Edge -> Bing -> MyMemory
 *    rotation; TransMart is last in every pass). An engine that keeps
 *    failing is skipped for a cooldown instead of burning a timeout on
 *    every single rule.
 * 3. Translated text is applied to the in-memory RuleData immediately and
 *    persisted after every batch to
 *    {@code config/carpetguiplus/translations/zh_cn.json} using the same key
 *    format as the manual override layer, so the next session never hits the
 *    network for those rules again.
 * 4. The player sees start / per-batch progress (done, total, remaining) /
 *    completion (or how many are still missing) on the actionbar.
 *
 * Keys carry the manager prefix ({@code <manager>.rule.<rule>.name/.desc}) so
 * same-named rules from different managers do not collide. The {@code carpet}
 * manager keeps the legacy {@code carpet.rule.*} format (seed / override files
 * already use it); lookups for other managers fall back to the legacy
 * {@code carpet.rule.*} key so entries written by older versions still apply.
 *
 * Priority is unchanged: carpet builtin &lt; extensions &lt; user override file.
 * Machine translations never overwrite an existing Chinese entry; an existing
 * entry with no Chinese in it at all (an English placeholder) may be replaced,
 * otherwise it would block machine translation forever while never being
 * persisted over.
 *
 * Anti-abuse throttling (there is deliberately no per-session rule cap any
 * more — it permanently stranded rules once failures had burned through it):
 * one worker thread, one batch at a time, {@link #MAX_RULES_PER_BATCH} rules
 * per batch, a pause between batches and between engine requests, engine
 * cooldowns, bounded retry passes, and a per-text length limit (longer texts
 * are split into chunks instead of being skipped). Users can disable the
 * whole feature with {@code autoTranslate=false} in
 * {@code config/carpetguiplus/ui.properties}; turning it off mid-run stops
 * the queue at the next batch boundary.
 */
@Environment(EnvType.CLIENT)
public final class AutoTranslator {
    /** Common browser UA: several free endpoints reject the default Java UA. */
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";
    private static final String EDGE_AUTH_URL = "https://edge.microsoft.com/translate/auth";
    private static final String EDGE_TRANSLATE_URL =
            "https://api-edge.cognitive.microsofttranslator.com/translate"
                    + "?api-version=3.0&from=en&to=zh-Hans";
    /** Edge JWTs live ~10 minutes; refresh after ~8 so a request never races expiry. */
    private static final long EDGE_TOKEN_LIFETIME_MS = 8 * 60 * 1000L;
    private static final String TRANSLATOR_PAGE = "https://cn.bing.com/translator";
    private static final String TRANSLATE_URL = "https://cn.bing.com/ttranslatev3";
    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("params_AbusePreventionHelper\\s*=\\s*(\\[[^\\]]+\\])");
    private static final long TOKEN_LIFETIME_MS = 50 * 60 * 1000L; // server says 1h; refresh early

    /** Rules per batch: small enough for frequent progress + incremental saving. */
    private static final int MAX_RULES_PER_BATCH = 20;
    /** Total attempts per rule (first try + retries), each starting at a different engine. */
    private static final int MAX_PASSES = 3;
    private static final long BATCH_INTERVAL_MS = 600L;
    private static final long REQUEST_INTERVAL_MS = 120L;
    /** Pause before a retry pass when only failed rules are left. Index = pass - 1. */
    private static final long[] RETRY_DELAY_MS = {4_000L, 12_000L};
    /** Single engine request length cap; longer texts are chunked, never skipped. */
    private static final int MAX_TEXT_CHARS = 2000;
    private static final int CHUNK_CHARS = 450; // also under MyMemory's query limit
    private static final int MYMEMORY_MAX_CHARS = 500; // MyMemory free API query limit
    /** Consecutive failures before an engine is skipped for a while. */
    private static final int ENGINE_FAILURE_LIMIT = 3;
    private static final long ENGINE_COOLDOWN_MS = 45_000L;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    /** Bing auth triple, held atomically so token/key/expiry can never be mixed across refreshes. */
    private record BingAuth(String token, long key, long expiresAtMs) {
    }

    private static volatile BingAuth bingAuth;
    private static final Object TOKEN_LOCK = new Object();

    /** Edge JWT plus its local expiry, held atomically like {@link BingAuth}. */
    private record EdgeAuth(String token, long expiresAtMs) {
    }

    private static volatile EdgeAuth edgeAuth;
    private static final Object EDGE_TOKEN_LOCK = new Object();

    /** Serializes override-file writes so concurrent batches cannot interleave. */
    private static final Object PERSIST_LOCK = new Object();

    /** One batch at a time; the queue below is what bounds the work, not thread count. */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CarpetGUIPlus-AutoTranslate");
        thread.setDaemon(true);
        return thread;
    });

    /** One rule plus which parts still need machine translation. Mutable: parts
     *  are cleared as they succeed, and a newer rules packet may swap in a
     *  fresher RuleData object (or add a newly-missing part) while queued. */
    private static final class PendingRule {
        RuleData rule;
        boolean needName;
        boolean needDesc;
        int attempts;

        PendingRule(RuleData rule, boolean needName, boolean needDesc) {
            this.rule = rule;
            this.needName = needName;
            this.needDesc = needDesc;
        }

        String key() {
            return rule.manager + ":" + rule.name;
        }
    }

    /** Guards QUEUE / QUEUED / workerRunning / job counters. */
    private static final Object QUEUE_LOCK = new Object();
    private static final ArrayDeque<PendingRule> QUEUE = new ArrayDeque<>();
    /** Every rule queued or being processed, by "manager:rule" — dedupes packets. */
    private static final Map<String, PendingRule> QUEUED = new HashMap<>();
    private static boolean workerRunning;
    private static int jobTotal;
    private static int jobDone;
    private static int jobFailed;
    private static volatile BiConsumer<String, Runnable> latestUiExecutor;

    private AutoTranslator() {
    }

    static boolean containsCjk(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= '\u4e00' && c <= '\u9fff') || (c >= '\u3400' && c <= '\u4dbf')) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when this rule name still lacks a Chinese translation. */
    public static boolean isMissingTranslation(String localName, String name) {
        return localName == null || localName.isEmpty() || localName.equals(name)
                || !containsCjk(localName);
    }

    private static boolean isMissingDescription(RuleData rule) {
        return rule.localDescription == null || rule.localDescription.isEmpty()
                || rule.localDescription.equals(rule.description)
                || !containsCjk(rule.localDescription);
    }

    /** Storage key base for a rule: carpet keeps the legacy format, others are manager-prefixed. */
    static String keyBase(String manager, String ruleName) {
        String prefix = (manager == null || manager.isBlank()) ? "carpet" : manager.trim();
        return prefix + ".rule." + ruleName;
    }

    /**
     * Looks up {@code suffix} (".name" / ".desc" / ".extra.0") for a rule, trying the
     * manager-prefixed key first and the legacy {@code carpet.rule.*} key second.
     * An entry with no Chinese in it counts as missing: carpet/extension zh files
     * sometimes carry the English text as a placeholder, and treating that as
     * "already translated" would suppress machine translation forever.
     */
    private static String lookupExisting(Map<String, String> existing, RuleData rule, String suffix) {
        String value = existing.get(keyBase(rule.manager, rule.name) + suffix);
        if (!containsCjk(value) && !"carpet".equals(rule.manager)) {
            String legacy = existing.get("carpet.rule." + rule.name + suffix);
            if (containsCjk(legacy)) {
                value = legacy;
            }
        }
        return containsCjk(value) ? value : null;
    }

    /**
     * Queues machine translation for the given rules. Called after a complete rules
     * packet was merged into the client cache. Cheap: returns immediately if nothing
     * is missing; all network work happens on a background thread, which keeps
     * draining batches until the queue is empty (no further packet needed).
     */
    public static void applyAutoTranslations(List<RuleData> rules,
                                             BiConsumer<String, Runnable> uiExecutor) {
        if (!CarpetGUIConfigManager.isAutoTranslateEnabled()) {
            return; // autoTranslate=false in ui.properties
        }
        List<PendingRule> missing = new ArrayList<>();
        for (RuleData rule : rules) {
            // T22: gamerules resolve via vanilla lang files client-side — machine
            // translating their camelCase keys only produced garbage (mixed digits).
            if (rule.isGamerule || rule.name == null || rule.name.length() < 2) {
                continue;
            }
            boolean needName = isMissingTranslation(rule.localName, rule.name);
            // A translated name does not imply a translated description: check separately.
            boolean needDesc = isMissingDescription(rule)
                    && rule.description != null && !rule.description.isBlank();
            if (needName || needDesc) {
                missing.add(new PendingRule(rule, needName, needDesc));
            }
        }
        if (missing.isEmpty()) {
            return;
        }

        String lang = ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler
                .getSelectedLanguage(net.minecraft.client.Minecraft.getInstance());
        if (lang == null || !lang.toLowerCase(Locale.ROOT).startsWith("zh")) {
            return; // only auto-fill Chinese for now
        }

        // Everything already cached in the override file: apply directly, no network.
        // Name and description are resolved independently so a cached name does not
        // suppress translating a still-missing description (and vice versa).
        List<PendingRule> needNet = new ArrayList<>();
        Map<String, String> existing = TranslationHelper.snapshotTranslations("zh_cn");
        for (PendingRule pending : missing) {
            RuleData rule = pending.rule;
            boolean needName = pending.needName;
            boolean needDesc = pending.needDesc;
            if (needName) {
                String cnName = lookupExisting(existing, rule, ".name");
                if (cnName != null) {
                    rule.localName = cnName;
                    needName = false;
                }
            }
            if (needDesc) {
                String cnDesc = lookupExisting(existing, rule, ".desc");
                if (cnDesc != null) {
                    rule.localDescription = cnDesc;
                    needDesc = false;
                }
            }
            if (needName || needDesc) {
                needNet.add(new PendingRule(rule, needName, needDesc));
            }
        }
        TranslationHelper.clearCache();

        if (needNet.isEmpty()) {
            return;
        }

        latestUiExecutor = uiExecutor;
        int added = 0;
        boolean startWorker;
        int totalSnapshot;
        int doneSnapshot;
        int remainingSnapshot;
        synchronized (QUEUE_LOCK) {
            for (PendingRule pending : needNet) {
                PendingRule queued = QUEUED.get(pending.key());
                if (queued != null) {
                    // Already queued/processing: refresh the RuleData reference so
                    // results land on the object the GUI now shows, and merge in
                    // any part that is newly missing.
                    queued.rule = pending.rule;
                    queued.needName |= pending.needName;
                    queued.needDesc |= pending.needDesc;
                } else {
                    QUEUED.put(pending.key(), pending);
                    QUEUE.addLast(pending);
                    added++;
                }
            }
            jobTotal += added;
            startWorker = !workerRunning && !QUEUE.isEmpty();
            if (startWorker) {
                workerRunning = true;
            }
            totalSnapshot = jobTotal;
            doneSnapshot = jobDone;
            remainingSnapshot = QUEUED.size();
        }
        if (added == 0) {
            return; // everything already queued; the running worker will get to it
        }

        if (startWorker) {
            try {
                WORKER.execute(AutoTranslator::drainQueue);
            } catch (RuntimeException rejected) {
                // Never leak queued markers: a failed start must allow a later retry.
                synchronized (QUEUE_LOCK) {
                    QUEUE.clear();
                    QUEUED.clear();
                    workerRunning = false;
                    jobTotal = 0;
                    jobDone = 0;
                    jobFailed = 0;
                }
                CarpetGUI.LOGGER.info("Auto-translate enqueue failed: {}", rejected.toString());
                return;
            }
            uiExecutor.accept("autotranslate-start", () -> showActionbar(
                    net.minecraft.network.chat.Component.translatable("gui.translation.auto.start",
                            totalSnapshot).withStyle(net.minecraft.ChatFormatting.GOLD)));
        } else {
            // Worker already draining: the total just grew, say where things stand.
            uiExecutor.accept("autotranslate-progress", () -> showActionbar(
                    net.minecraft.network.chat.Component.translatable("gui.translation.auto.progress",
                            doneSnapshot, totalSnapshot, remainingSnapshot)
                            .withStyle(net.minecraft.ChatFormatting.GOLD)));
        }
    }

    private static void showActionbar(net.minecraft.network.chat.Component message) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null) {
            //? if <26.1 {
            /*mc.player.displayClientMessage(message, true);
            *///?} else {
            mc.player.sendOverlayMessage(message);
            //?}
        }
    }

    private static void showOnUi(String label, Runnable task) {
        BiConsumer<String, Runnable> ui = latestUiExecutor;
        if (ui != null) {
            ui.accept(label, task);
        }
    }

    private static void refreshOpenScreen() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.screen instanceof ml.mypals.carpetgui.screen.rulesEditScreen.RulesEditScreen res) {
            res.refreshScreen();
        }
    }

    /** Worker entry point: never let an unexpected failure wedge the queue. */
    private static void drainQueue() {
        try {
            drainQueueLoop();
        } catch (RuntimeException e) {
            CarpetGUI.LOGGER.warn("Auto-translate worker stopped unexpectedly", e);
            synchronized (QUEUE_LOCK) {
                QUEUE.clear();
                QUEUED.clear();
                jobTotal = 0;
                jobDone = 0;
                jobFailed = 0;
                workerRunning = false;
            }
        }
    }

    /** Worker loop: batch after batch until the queue is empty, then one summary. */
    private static void drainQueueLoop() {
        while (true) {
            List<PendingRule> batch = new ArrayList<>();
            synchronized (QUEUE_LOCK) {
                while (batch.size() < MAX_RULES_PER_BATCH && !QUEUE.isEmpty()) {
                    batch.add(QUEUE.pollFirst());
                }
            }
            if (batch.isEmpty()) {
                int total;
                int done;
                int failed;
                synchronized (QUEUE_LOCK) {
                    total = jobTotal;
                    done = jobDone;
                    failed = jobFailed;
                    jobTotal = 0;
                    jobDone = 0;
                    jobFailed = 0;
                    workerRunning = false;
                }
                reportFinished(total, done, failed);
                return;
            }

            if (!CarpetGUIConfigManager.isAutoTranslateEnabled()) {
                // Turned off mid-run: drop the queue (markers included) so turning
                // it back on + reopening the GUI re-queues from scratch.
                int total;
                int done;
                int remaining;
                synchronized (QUEUE_LOCK) {
                    remaining = QUEUED.size();
                    total = jobTotal;
                    done = jobDone;
                    QUEUE.clear();
                    QUEUED.clear();
                    jobTotal = 0;
                    jobDone = 0;
                    jobFailed = 0;
                    workerRunning = false;
                }
                CarpetGUI.LOGGER.info("Auto-translate stopped by config, {} rule(s) left", remaining);
                showOnUi("autotranslate-partial", () -> {
                    showActionbar(net.minecraft.network.chat.Component.translatable(
                            "gui.translation.auto.partial", done, total, remaining)
                            .withStyle(net.minecraft.ChatFormatting.RED));
                    refreshOpenScreen();
                });
                return;
            }

            Map<String, String> accumulated = new HashMap<>();
            List<PendingRule> finished = new ArrayList<>();
            List<PendingRule> retry = new ArrayList<>();
            List<PendingRule> gaveUp = new ArrayList<>();
            for (PendingRule pending : batch) {
                boolean complete;
                try {
                    complete = processRule(pending, accumulated);
                } catch (Exception e) {
                    CarpetGUI.LOGGER.info("Auto-translate failed for {}: {}",
                            pending.rule.name, e.toString());
                    complete = false;
                }
                if (complete) {
                    finished.add(pending);
                } else if (pending.attempts < MAX_PASSES) {
                    retry.add(pending);
                } else {
                    gaveUp.add(pending);
                }
            }

            if (!accumulated.isEmpty()) {
                persistTranslations(accumulated);
            }
            TranslationHelper.clearCache();

            int total;
            int done;
            int remaining;
            long retryDelay = 0L;
            synchronized (QUEUE_LOCK) {
                jobDone += finished.size();
                jobFailed += gaveUp.size();
                for (PendingRule pending : finished) {
                    QUEUED.remove(pending.key());
                }
                for (PendingRule pending : gaveUp) {
                    QUEUED.remove(pending.key());
                    CarpetGUI.LOGGER.info("Auto-translate gave up on {} after {} passes",
                            pending.rule.name, pending.attempts);
                }
                // Failed rules go behind everything still waiting, so one bad
                // rule (or a briefly-down engine) cannot block the rest.
                for (PendingRule pending : retry) {
                    QUEUE.addLast(pending);
                }
                total = jobTotal;
                done = jobDone;
                remaining = QUEUED.size();
                if (!retry.isEmpty() && QUEUE.stream().allMatch(p -> p.attempts > 0)) {
                    // Only retries left: wait a bit before the next pass so a
                    // down engine / rate limit has time to recover.
                    int minAttempts = QUEUE.stream().mapToInt(p -> p.attempts).min().orElse(1);
                    retryDelay = RETRY_DELAY_MS[Math.min(minAttempts - 1, RETRY_DELAY_MS.length - 1)];
                }
            }

            if (remaining > 0) {
                int doneNow = done;
                int totalNow = total;
                int remainingNow = remaining;
                showOnUi("autotranslate-progress", () -> {
                    showActionbar(net.minecraft.network.chat.Component.translatable(
                            "gui.translation.auto.progress", doneNow, totalNow, remainingNow)
                            .withStyle(net.minecraft.ChatFormatting.GOLD));
                    if (!accumulated.isEmpty()) {
                        refreshOpenScreen();
                    }
                });
                sleepQuietly(BATCH_INTERVAL_MS + retryDelay);
            }
        }
    }

    private static void reportFinished(int total, int done, int failed) {
        if (total == 0) {
            return;
        }
        if (failed == 0) {
            showOnUi("autotranslate-done", () -> {
                showActionbar(net.minecraft.network.chat.Component.translatable(
                        "gui.translation.auto.done", done, total)
                        .withStyle(net.minecraft.ChatFormatting.GREEN));
                refreshOpenScreen();
            });
        } else if (done > 0) {
            showOnUi("autotranslate-partial", () -> {
                showActionbar(net.minecraft.network.chat.Component.translatable(
                        "gui.translation.auto.partial", done, total, failed)
                        .withStyle(net.minecraft.ChatFormatting.RED));
                refreshOpenScreen();
            });
        } else {
            showOnUi("autotranslate-fail", () -> showActionbar(
                    net.minecraft.network.chat.Component.translatable(
                            "gui.translation.auto.fail", failed)
                            .withStyle(net.minecraft.ChatFormatting.RED)));
        }
    }

    /**
     * Translates the still-missing parts of one rule. Returns true when nothing
     * is missing any more; partial success keeps only the failed part queued.
     */
    private static boolean processRule(PendingRule pending, Map<String, String> accumulated) {
        RuleData rule;
        boolean needName;
        boolean needDesc;
        int rotation;
        synchronized (QUEUE_LOCK) {
            rule = pending.rule;
            needName = pending.needName;
            needDesc = pending.needDesc;
            rotation = pending.attempts; // pass 1 starts at Edge, pass 2 at Bing, pass 3 at MyMemory
            pending.attempts++;
        }

        String cnName = null;
        if (needName) {
            // Raw camelCase ids ("allowSpawningOfflinePlayers") translate badly as
            // one word; split them into words first.
            cnName = translate(splitCamelCase(rule.name), rotation);
        }

        String cnDesc = null;
        String cnExtra = null;
        if (needDesc) {
            String description = rule.description;
            if (description == null || description.isBlank()) {
                cnDesc = ""; // nothing to translate; counts as done below
            } else if (description.length() <= 180) {
                cnDesc = translate(description, rotation);
            } else {
                // Short-first strategy: first sentence as the visible desc, the
                // full paragraph goes to extras (shown on shift in the GUI).
                String shortEn = ScreenUtilsBridge.firstSentence(description);
                cnDesc = (shortEn == null || shortEn.isBlank()) ? null : translate(shortEn, rotation);
                cnExtra = translate(description, rotation);
                if (cnDesc == null) {
                    cnDesc = cnExtra; // full text still beats no description at all
                    cnExtra = null;
                }
            }
        }

        String keyBase = keyBase(rule.manager, rule.name);
        if (cnName != null) {
            accumulated.put(keyBase + ".name", cnName);
        }
        if (cnDesc != null && !cnDesc.isEmpty()) {
            accumulated.put(keyBase + ".desc", cnDesc);
        }
        if (cnExtra != null && !cnExtra.equals(cnDesc)) {
            accumulated.put(keyBase + ".extra.0", cnExtra);
        }

        if (cnName != null || (cnDesc != null && !cnDesc.isEmpty())) {
            String finalName = cnName;
            String finalDesc = cnDesc;
            showOnUi("autotranslate-" + rule.name, () -> {
                RuleData current;
                synchronized (QUEUE_LOCK) {
                    current = pending.rule;
                }
                if (finalName != null && isMissingTranslation(current.localName, current.name)) {
                    current.localName = finalName;
                }
                if (finalDesc != null && !finalDesc.isEmpty() && isMissingDescription(current)) {
                    current.localDescription = finalDesc;
                }
            });
        }

        synchronized (QUEUE_LOCK) {
            if (cnName != null) {
                pending.needName = false;
            }
            if (cnDesc != null) {
                pending.needDesc = false;
            }
            return !pending.needName && !pending.needDesc;
        }
    }

    /** "allowSpawningOfflinePlayers" -> "allow Spawning Offline Players", "optimizedTNT" -> "optimized TNT". */
    static String splitCamelCase(String name) {
        return name.replace('_', ' ')
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .replaceAll("([A-Za-z])([0-9])", "$1 $2")
                .replaceAll("([0-9])([A-Za-z])", "$1 $2")
                .trim();
    }

    private static void sleepQuietly(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Engines tried in order; first success wins. Edge (official free endpoint) first. */
    private static final String[] ENGINES = {"edge", "bing", "mymemory", "transmart"};
    /** Per-engine consecutive failures and cooldown expiry (worker thread only). */
    private static final Map<String, Integer> ENGINE_FAILURES = new HashMap<>();
    private static final Map<String, Long> ENGINE_COOLDOWN_UNTIL = new HashMap<>();
    private static long lastRequestAtMs;

    /**
     * Cascading translate: try every engine once, starting at {@code rotation}
     * (so retry passes start from a different engine), skipping engines in
     * cooldown. A result with no Chinese in it counts as failure — engines
     * sometimes echo the English input back, which must not be saved as a
     * "translation". Texts over the per-request cap are split into chunks.
     */
    private static String translate(String text, int rotation) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.length() > MAX_TEXT_CHARS) {
            StringBuilder joined = new StringBuilder();
            for (String chunk : splitChunks(trimmed)) {
                String part = translate(chunk, rotation);
                if (part == null) {
                    return null; // whole text retried next pass, never half-saved
                }
                joined.append(part);
            }
            return joined.toString();
        }

        for (int waited = 0; ; waited++) {
            long now = System.currentTimeMillis();
            long earliestCooldownEnd = Long.MAX_VALUE;
            boolean anyAvailable = false;
            for (String engine : ENGINES) {
                long until = ENGINE_COOLDOWN_UNTIL.getOrDefault(engine, 0L);
                if (until <= now) {
                    anyAvailable = true;
                } else {
                    earliestCooldownEnd = Math.min(earliestCooldownEnd, until);
                }
            }
            if (anyAvailable || waited > 0) {
                break;
            }
            // Every engine is cooling down: wait for the first one instead of
            // failing this rule (and every rule behind it) instantly.
            sleepQuietly(Math.min(earliestCooldownEnd - now, 20_000L));
        }

        for (int i = 0; i < ENGINES.length; i++) {
            String engine = ENGINES[Math.floorMod(rotation + i, ENGINES.length)];
            if (ENGINE_COOLDOWN_UNTIL.getOrDefault(engine, 0L) > System.currentTimeMillis()) {
                continue;
            }
            paceRequest();
            String result = switch (engine) {
                case "edge" -> translateEdge(trimmed);
                case "mymemory" -> translateMyMemory(trimmed);
                case "transmart" -> translateTransMart(trimmed);
                default -> translateBing(trimmed);
            };
            if (result != null && containsCjk(result) && !result.trim().equalsIgnoreCase(trimmed)) {
                ENGINE_FAILURES.remove(engine);
                return result.trim();
            }
            int failures = ENGINE_FAILURES.merge(engine, 1, Integer::sum);
            if (failures >= ENGINE_FAILURE_LIMIT) {
                ENGINE_COOLDOWN_UNTIL.put(engine, System.currentTimeMillis() + ENGINE_COOLDOWN_MS);
                ENGINE_FAILURES.remove(engine);
                CarpetGUI.LOGGER.info("Auto-translate engine {} cooling down after {} failures",
                        engine, failures);
            }
        }
        return null;
    }

    /** Keeps a minimum gap between engine requests so free endpoints are not hammered. */
    private static void paceRequest() {
        long now = System.currentTimeMillis();
        long wait = lastRequestAtMs + REQUEST_INTERVAL_MS - now;
        if (wait > 0) {
            sleepQuietly(wait);
        }
        lastRequestAtMs = System.currentTimeMillis();
    }

    /** Splits a long text into chunks of at most {@link #CHUNK_CHARS} at word/sentence boundaries. */
    private static List<String> splitChunks(String text) {
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + CHUNK_CHARS, text.length());
            if (end < text.length()) {
                int cut = Math.max(text.lastIndexOf(". ", end), text.lastIndexOf(' ', end));
                if (cut > start + CHUNK_CHARS / 2) {
                    end = cut + 1;
                }
            }
            String chunk = text.substring(start, end).trim();
            if (!chunk.isEmpty()) {
                chunks.add(chunk);
            }
            start = end;
        }
        return chunks;
    }

    /** MyMemory free API: no key, no token, plain GET; works on most CN mobile networks. */
    private static String translateMyMemory(String text) {
        if (text.length() > MYMEMORY_MAX_CHARS) {
            return null; // over the free-API query limit: skip this engine entirely
        }
        try {
            String q = URLEncoder.encode(text, StandardCharsets.UTF_8)
                    .replace("+", "%20");
            HttpRequest req = HttpRequest.newBuilder(URI.create(
                    "https://api.mymemory.translated.net/get?q=" + q + "&langpair=en%7Czh-CN"))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0")
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return null;
            }
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            // responseStatus is 200 on success; quota/validation errors come back
            // as e.g. 403 with the warning text inside translatedText.
            JsonElement status = root.get("responseStatus");
            if (status != null && status.isJsonPrimitive()
                    && !"200".equals(status.getAsString().trim())) {
                return null;
            }
            JsonElement data = root.get("responseData");
            if (data == null || !data.isJsonObject()) {
                return null;
            }
            JsonElement translated = data.getAsJsonObject().get("translatedText");
            if (translated == null || !translated.isJsonPrimitive()) {
                return null;
            }
            String value = translated.getAsString();
            if (value.isBlank() || isQuotaWarning(value)) {
                return null;
            }
            return value;
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("MyMemory translate error: {}", e.toString());
            return null;
        }
    }

    /** MyMemory embeds quota/limit warnings in translatedText; never treat them as translations. */
    private static boolean isQuotaWarning(String value) {
        String upper = value.toUpperCase(Locale.ROOT);
        return upper.contains("MYMEMORY WARNING")
                || upper.contains("YOU USED ALL AVAILABLE FREE TRANSLATIONS")
                || upper.contains("QUERY LENGTH LIMIT EXCEEDED")
                || upper.contains("INVALID SOURCE LANGUAGE")
                || upper.contains("INVALID TARGET LANGUAGE")
                || upper.contains("NO QUERY SPECIFIED");
    }

    /**
     * Tencent TransMart free neural MT: needs a cookie from the landing page, then a
     * plain JSON POST. Works on many CN networks where Bing is blocked; harmless to try.
     */
    private static String translateTransMart(String text) {
        try {
            HttpClient client = HTTP.newBuilder()
                    .cookieHandler(new java.net.CookieManager())
                    .build();
            HttpRequest home = HttpRequest.newBuilder(URI.create("https://transmart.qq.com/"))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Mozilla/5.0")
                    .GET().build();
            client.send(home, HttpResponse.BodyHandlers.ofString());
            String payload = "{\"header\":{\"fn\":\"auto_translation\",\"session\":\"\",\"client\":0},"
                    + "\"source\":{\"text\":\"" + escapeJson(text) + "\",\"lang\":\"en\"},"
                    + "\"target\":{\"lang\":\"zh\"},\"model\":\"translate_generic\"}";
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://transmart.qq.com/api/imt"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("Referer", "https://transmart.qq.com/")
                    .header("Origin", "https://transmart.qq.com")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                return null;
            }
            JsonElement root = JsonParser.parseString(resp.body());
            String value = findAutoTranslation(root);
            return (value == null || value.isBlank()) ? null : value;
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("TransMart translate error: {}", e.toString());
            return null;
        }
    }

    /** Finds the first string-valued "auto_translation" field anywhere in the response tree. */
    private static String findAutoTranslation(JsonElement element) {
        if (element == null) {
            return null;
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            JsonElement direct = obj.get("auto_translation");
            if (direct != null && direct.isJsonPrimitive() && direct.getAsJsonPrimitive().isString()) {
                return direct.getAsString();
            }
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String found = findAutoTranslation(entry.getValue());
                if (found != null) {
                    return found;
                }
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                String found = findAutoTranslation(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Full JSON string escaping: quotes, backslash, named escapes and control characters. */
    private static String escapeJson(String text) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    /**
     * Microsoft Edge Translator free endpoint (what the Edge browser itself
     * uses): GET a short-lived JWT, then POST the text as JSON. Far more
     * stable than scraping a token off the Bing translator web page, which is
     * why this is the first-choice engine. A 401 means the cached JWT expired
     * early: drop it, fetch a fresh one and retry exactly once.
     */
    private static String translateEdge(String text) {
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                EdgeAuth auth = ensureEdgeToken();
                String payload = "[{\"Text\":\"" + escapeJson(text) + "\"}]";
                HttpRequest req = HttpRequest.newBuilder(URI.create(EDGE_TRANSLATE_URL))
                        .timeout(Duration.ofSeconds(10))
                        .header("Authorization", "Bearer " + auth.token())
                        .header("Content-Type", "application/json")
                        .header("User-Agent", USER_AGENT)
                        .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 401 && attempt == 0) {
                    invalidateEdgeToken(auth);
                    continue;
                }
                if (resp.statusCode() != 200) {
                    return null;
                }
                return parseMicrosoftTranslation(resp.body());
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("Edge translate error: {}", e.toString());
        }
        return null;
    }

    /** Drops the cached Edge JWT only if it is still the instance that just failed. */
    private static void invalidateEdgeToken(EdgeAuth failed) {
        synchronized (EDGE_TOKEN_LOCK) {
            if (edgeAuth == failed) {
                edgeAuth = null;
            }
        }
    }

    private static EdgeAuth ensureEdgeToken() throws IOException, InterruptedException {
        EdgeAuth current = edgeAuth;
        if (current != null && System.currentTimeMillis() < current.expiresAtMs()) {
            return current;
        }
        synchronized (EDGE_TOKEN_LOCK) {
            current = edgeAuth;
            long now = System.currentTimeMillis();
            if (current != null && now < current.expiresAtMs()) {
                return current;
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(EDGE_AUTH_URL))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new IOException("edge auth HTTP " + resp.statusCode());
            }
            // Body is the raw JWT as plain text. Sanity-check the shape so an
            // HTML error/challenge page served with 200 is never sent as a token.
            String token = resp.body() == null ? "" : resp.body().trim();
            if (token.isEmpty() || token.indexOf('.') < 0
                    || token.chars().anyMatch(Character::isWhitespace)
                    || token.indexOf('<') >= 0) {
                throw new IOException("edge auth token malformed");
            }
            EdgeAuth fresh = new EdgeAuth(token, now + EDGE_TOKEN_LIFETIME_MS);
            edgeAuth = fresh;
            return fresh;
        }
    }

    /**
     * Parses a Microsoft Translator response, shared by the Edge and Bing
     * engines: {@code [{"translations":[{"text":"...","to":"zh-Hans"}]}]}.
     * Returns null on any shape mismatch or blank text.
     */
    private static String parseMicrosoftTranslation(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonArray() || root.getAsJsonArray().isEmpty()) {
            return null;
        }
        JsonElement first = root.getAsJsonArray().get(0);
        if (!first.isJsonObject()) {
            return null;
        }
        JsonElement translations = first.getAsJsonObject().get("translations");
        if (translations == null || !translations.isJsonArray()
                || translations.getAsJsonArray().isEmpty()) {
            return null;
        }
        JsonElement entry = translations.getAsJsonArray().get(0);
        if (!entry.isJsonObject()) {
            return null;
        }
        JsonElement translated = entry.getAsJsonObject().get("text");
        if (translated == null || !translated.isJsonPrimitive()) {
            return null;
        }
        String value = translated.getAsString();
        return value.isBlank() ? null : value;
    }

    /** Bing translate with automatic token refresh; returns null on failure. */
    private static String translateBing(String text) {
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                BingAuth auth = ensureToken();
                String form = "fromLang=en&to=zh-Hans&text="
                        + URLEncoder.encode(text, StandardCharsets.UTF_8);
                HttpRequest req = HttpRequest.newBuilder(URI.create(TRANSLATE_URL
                                + "?isAuthv2=true&token=" + URLEncoder.encode(auth.token(), StandardCharsets.UTF_8)
                                + "&key=" + auth.key()))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", TRANSLATOR_PAGE)
                        .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200) {
                    invalidateToken(auth);
                    continue;
                }
                return parseMicrosoftTranslation(resp.body());
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("Bing translate error: {}", e.toString());
        }
        return null;
    }

    /** Drops the cached auth only if it is still the instance that just failed. */
    private static void invalidateToken(BingAuth failed) {
        synchronized (TOKEN_LOCK) {
            if (bingAuth == failed) {
                bingAuth = null;
            }
        }
    }

    private static BingAuth ensureToken() throws IOException, InterruptedException {
        BingAuth current = bingAuth;
        if (current != null && System.currentTimeMillis() < current.expiresAtMs()) {
            return current;
        }
        synchronized (TOKEN_LOCK) {
            current = bingAuth;
            long now = System.currentTimeMillis();
            if (current != null && now < current.expiresAtMs()) {
                return current;
            }
            HttpRequest req = HttpRequest.newBuilder(URI.create(TRANSLATOR_PAGE))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            Matcher m = TOKEN_PATTERN.matcher(resp.body());
            if (!m.find()) {
                throw new IOException("bing token not found on page");
            }
            // params_AbusePreventionHelper = [<key>, "<token>", <lifetimeMs>]
            // The first number is the request key, NOT a fetch/expiry timestamp;
            // expiry is derived from the local fetch time plus the stated lifetime.
            JsonArray arr = JsonParser.parseString(m.group(1)).getAsJsonArray();
            if (arr.size() < 2) {
                throw new IOException("bing token array malformed");
            }
            long key = arr.get(0).getAsLong();
            String token = arr.get(1).getAsString();
            long lifetimeMs = TOKEN_LIFETIME_MS;
            if (arr.size() >= 3 && arr.get(2).isJsonPrimitive()) {
                long stated = arr.get(2).getAsLong();
                if (stated > 0) {
                    // Refresh a minute early, but never trust an absurd lifetime.
                    lifetimeMs = Math.min(stated, 2 * 60 * 60 * 1000L);
                    lifetimeMs = lifetimeMs > 120_000L ? lifetimeMs - 60_000L : lifetimeMs / 2;
                }
            }
            BingAuth fresh = new BingAuth(token, key, now + lifetimeMs);
            bingAuth = fresh;
            return fresh;
        }
    }

    /**
     * Merges new machine translations into the user override file. Existing Chinese
     * entries (hand-written or machine-translated) and "//" comment keys are
     * preserved untouched; English placeholders may be replaced (see below).
     * Serialized on {@link #PERSIST_LOCK} with a unique temp file so concurrent
     * batches (or a seed merge) can never corrupt each other's writes.
     */
    private static void persistTranslations(Map<String, String> newEntries) {
        synchronized (PERSIST_LOCK) {
            Path tmp = null;
            try {
                Path dir = FabricLoader.getInstance().getConfigDir()
                        .resolve("carpetguiplus").resolve("translations");
                Files.createDirectories(dir);
                Path file = dir.resolve("zh_cn.json");

                JsonObject root = new JsonObject();
                if (Files.exists(file)) {
                    try {
                        String content = Files.readString(file, StandardCharsets.UTF_8);
                        JsonObject parsed = CarpetGUI.GSON.fromJson(content, JsonObject.class);
                        if (parsed != null) {
                            root = parsed;
                        }
                    } catch (Exception parseFail) {
                        // Corrupt file: keep a backup, start fresh rather than losing user data.
                        Files.copy(file, file.resolveSibling("zh_cn.json.corrupt-"
                                + System.currentTimeMillis()), StandardCopyOption.REPLACE_EXISTING);
                    }
                }

                int added = 0;
                for (Map.Entry<String, String> e : newEntries.entrySet()) {
                    JsonElement existingValue = root.get(e.getKey());
                    // Never clobber an existing Chinese entry (hand-edited or
                    // previously machine-translated). An entry with no Chinese
                    // at all is an English placeholder: replacing it is the only
                    // way the translation can ever stick instead of being
                    // re-fetched (and discarded) every session.
                    boolean replaceable = existingValue == null
                            || !existingValue.isJsonPrimitive()
                            || !existingValue.getAsJsonPrimitive().isString()
                            || !containsCjk(existingValue.getAsString());
                    if (replaceable) {
                        root.addProperty(e.getKey(), e.getValue());
                        added++;
                    }
                }
                if (added == 0) {
                    return;
                }

                tmp = Files.createTempFile(dir, "zh_cn.json.", ".tmp");
                Files.writeString(tmp, CarpetGUI.GSON.toJson(root), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException atomicUnsupported) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                tmp = null;
                CarpetGUI.LOGGER.info("Auto-translated and persisted {} rule translation(s)", added);
            } catch (Exception e) {
                CarpetGUI.LOGGER.warn("Failed to persist auto translations", e);
            } finally {
                if (tmp != null) {
                    try {
                        Files.deleteIfExists(tmp);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }
}
