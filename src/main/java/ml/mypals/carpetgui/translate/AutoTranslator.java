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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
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
 *    (or whose description is still the English original) are collected; the
 *    missing parts are machine-translated via Bing Translator
 *    (cn.bing.com, reachable from mainland China without a key), with
 *    MyMemory / TransMart as fallbacks.
 * 2. Translated text is applied to the in-memory RuleData immediately, so the GUI
 *    shows Chinese right away.
 * 3. Results are also persisted (background, silent) to
 *    {@code config/carpetguiplus/translations/zh_cn.json} using the same key format
 *    as the manual override layer, so the next session never hits the network.
 *
 * Keys carry the manager prefix ({@code <manager>.rule.<rule>.name/.desc}) so
 * same-named rules from different managers do not collide. The {@code carpet}
 * manager keeps the legacy {@code carpet.rule.*} format (seed / override files
 * already use it); lookups for other managers fall back to the legacy
 * {@code carpet.rule.*} key so entries written by older versions still apply.
 *
 * Priority is unchanged: carpet builtin &lt; extensions &lt; user override file.
 * Machine translations are only written for keys that do not exist yet in the
 * override file, so hand-edited entries are never clobbered.
 *
 * Safety limits: at most {@link #MAX_RULES_PER_BATCH} rules per batch,
 * {@link #MAX_RULES_PER_SESSION} per session, {@link #MAX_IN_FLIGHT} queued at
 * once, one batch thread at a time, and texts longer than
 * {@link #MAX_TEXT_CHARS} are skipped (MyMemory additionally rejects queries
 * over {@link #MYMEMORY_MAX_CHARS}). Users can disable the whole feature with
 * {@code autoTranslate=false} in {@code config/carpetguiplus/ui.properties}.
 */
@Environment(EnvType.CLIENT)
public final class AutoTranslator {
    private static final String TRANSLATOR_PAGE = "https://cn.bing.com/translator";
    private static final String TRANSLATE_URL = "https://cn.bing.com/ttranslatev3";
    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("params_AbusePreventionHelper\\s*=\\s*(\\[[^\\]]+\\])");
    private static final long TOKEN_LIFETIME_MS = 50 * 60 * 1000L; // server says 1h; refresh early

    /** Upper bounds so a huge rule list can never fan out into unbounded network work. */
    private static final int MAX_RULES_PER_BATCH = 60;
    private static final int MAX_RULES_PER_SESSION = 500;
    private static final int MAX_IN_FLIGHT = 120;
    private static final int MAX_TEXT_CHARS = 2000;
    private static final int MYMEMORY_MAX_CHARS = 500; // MyMemory free API query limit

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    /** Bing auth triple, held atomically so token/key/expiry can never be mixed across refreshes. */
    private record BingAuth(String token, long key, long expiresAtMs) {
    }

    private static volatile BingAuth bingAuth;
    private static final Object TOKEN_LOCK = new Object();

    /** rule key ("manager:rule") -> pending marker, avoids duplicate in-flight work. */
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    /** Serializes override-file writes so concurrent batches cannot interleave. */
    private static final Object PERSIST_LOCK = new Object();

    /** One batch at a time; extra batches queue behind it (bounded by MAX_IN_FLIGHT). */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CarpetGUIPlus-AutoTranslate");
        thread.setDaemon(true);
        return thread;
    });

    private static final AtomicInteger SESSION_RULE_COUNT = new AtomicInteger();

    private AutoTranslator() {
    }

    /** One rule plus which parts still need machine translation. */
    private record PendingRule(RuleData rule, boolean needName, boolean needDesc) {
        String inFlightKey() {
            return rule.manager + ":" + rule.name;
        }
    }

    /** Returns true when this rule name still lacks a translation (heuristic used by the GUI hint). */
    public static boolean isMissingTranslation(String localName, String name) {
        return localName == null || localName.isEmpty() || localName.equals(name);
    }

    private static boolean isMissingDescription(RuleData rule) {
        return rule.localDescription == null || rule.localDescription.isEmpty()
                || rule.localDescription.equals(rule.description);
    }

    /** Storage key base for a rule: carpet keeps the legacy format, others are manager-prefixed. */
    static String keyBase(String manager, String ruleName) {
        String prefix = (manager == null || manager.isBlank()) ? "carpet" : manager.trim();
        return prefix + ".rule." + ruleName;
    }

    /**
     * Looks up {@code suffix} (".name" / ".desc" / ".extra.0") for a rule, trying the
     * manager-prefixed key first and the legacy {@code carpet.rule.*} key second.
     */
    private static String lookupExisting(Map<String, String> existing, RuleData rule, String suffix) {
        String value = existing.get(keyBase(rule.manager, rule.name) + suffix);
        if (value == null && !"carpet".equals(rule.manager)) {
            value = existing.get("carpet.rule." + rule.name + suffix);
        }
        return value;
    }

    /**
     * Applies machine translations for the given rules. Called after a complete rules
     * packet was merged into the client cache. Cheap: returns immediately if nothing
     * is missing; all network work happens on a background thread.
     */
    public static void applyAutoTranslations(List<RuleData> rules,
                                             java.util.function.BiConsumer<String, Runnable> uiExecutor) {
        if (!CarpetGUIConfigManager.isAutoTranslateEnabled()) {
            return; // autoTranslate=false in ui.properties
        }
        List<PendingRule> missing = new ArrayList<>();
        for (RuleData rule : rules) {
            // T22: gamerules resolve via vanilla lang files client-side — machine
            // translating their camelCase keys only produced garbage (mixed digits).
            if (rule.isGamerule || rule.name == null) {
                continue;
            }
            boolean needName = isMissingTranslation(rule.localName, rule.name) && rule.name.length() > 3;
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
            RuleData rule = pending.rule();
            boolean needName = pending.needName();
            boolean needDesc = pending.needDesc();
            if (needName) {
                String cnName = lookupExisting(existing, rule, ".name");
                if (cnName != null && !cnName.isBlank()) {
                    rule.localName = cnName;
                    needName = false;
                }
            }
            if (needDesc) {
                String cnDesc = lookupExisting(existing, rule, ".desc");
                if (cnDesc != null && !cnDesc.isBlank()) {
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

        List<PendingRule> toTranslate = new ArrayList<>();
        for (PendingRule pending : needNet) {
            if (toTranslate.size() >= MAX_RULES_PER_BATCH
                    || IN_FLIGHT.size() >= MAX_IN_FLIGHT
                    || SESSION_RULE_COUNT.get() >= MAX_RULES_PER_SESSION) {
                break; // leftovers stay unmarked and are retried on the next packet
            }
            if (IN_FLIGHT.add(pending.inFlightKey())) {
                toTranslate.add(pending);
            }
        }
        if (toTranslate.isEmpty()) {
            return;
        }
        SESSION_RULE_COUNT.addAndGet(toTranslate.size());

        try {
            WORKER.execute(() -> runBatch(toTranslate, uiExecutor));
        } catch (RuntimeException rejected) {
            // Never leak in-flight markers: a failed enqueue must allow a later retry.
            for (PendingRule pending : toTranslate) {
                IN_FLIGHT.remove(pending.inFlightKey());
            }
            SESSION_RULE_COUNT.addAndGet(-toTranslate.size());
            CarpetGUI.LOGGER.info("Auto-translate enqueue failed: {}", rejected.toString());
            return;
        }

        // Tell the player translation is running (network takes a few seconds for ~30 rules).
        uiExecutor.accept("autotranslate-start", () -> showActionbar(
                net.minecraft.network.chat.Component.translatable("gui.translation.auto.start",
                        toTranslate.size()).withStyle(net.minecraft.ChatFormatting.GOLD)));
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

    private static void runBatch(List<PendingRule> pendingRules,
                                 java.util.function.BiConsumer<String, Runnable> uiExecutor) {
        Map<String, String> accumulated = new HashMap<>();
        try {
            for (PendingRule pending : pendingRules) {
                RuleData rule = pending.rule();
                try {
                    String cnName = pending.needName() ? translate(rule.name) : null;
                    String cnShort = null;
                    String cnFull = null;
                    if (pending.needDesc()) {
                        // Short-first strategy: translate the first sentence as the visible desc,
                        // the full paragraph goes to extras (shown on shift in the GUI).
                        String shortEn = ScreenUtilsBridge.firstSentence(rule.description);
                        cnShort = (shortEn == null || shortEn.isBlank()) ? null : translate(shortEn);
                        cnFull = (rule.description == null || rule.description.isBlank())
                                ? null : translate(rule.description);
                    }
                    if (cnName == null && cnShort == null) {
                        continue;
                    }

                    String keyBase = keyBase(rule.manager, rule.name);
                    if (cnName != null) {
                        accumulated.put(keyBase + ".name", cnName);
                    }
                    if (cnShort != null) {
                        accumulated.put(keyBase + ".desc", cnShort);
                    }
                    if (cnFull != null && !cnFull.equals(cnShort)) {
                        accumulated.put(keyBase + ".extra.0", cnFull);
                    }

                    String finalName = cnName;
                    String finalDesc = cnShort;
                    uiExecutor.accept("autotranslate-" + rule.name, () -> {
                        if (finalName != null && isMissingTranslation(rule.localName, rule.name)) {
                            rule.localName = finalName;
                        }
                        if (finalDesc != null && isMissingDescription(rule)) {
                            rule.localDescription = finalDesc;
                        }
                    });
                } catch (Exception e) {
                    CarpetGUI.LOGGER.info("Auto-translate failed for {}: {}", rule.name, e.toString());
                } finally {
                    // Always release the marker, success or failure, so a later
                    // packet can retry rules whose translation failed this time.
                    IN_FLIGHT.remove(pending.inFlightKey());
                }
            }
        } finally {
            for (PendingRule pending : pendingRules) {
                IN_FLIGHT.remove(pending.inFlightKey());
            }
            TranslationHelper.clearCache();
        }

        if (!accumulated.isEmpty()) {
            persistTranslations(accumulated);
            uiExecutor.accept("autotranslate-done", () -> {
                showActionbar(net.minecraft.network.chat.Component.translatable("gui.translation.auto.done",
                        accumulated.size()).withStyle(net.minecraft.ChatFormatting.GREEN));
                // T21: the in-memory rules were mutated — refresh the open screen now,
                // otherwise the user sees stale English until they re-open it.
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc.screen instanceof ml.mypals.carpetgui.screen.rulesEditScreen.RulesEditScreen res) {
                    res.refreshScreen();
                }
            });
        } else {
            uiExecutor.accept("autotranslate-fail", () -> showActionbar(
                    net.minecraft.network.chat.Component.translatable("gui.translation.auto.fail")
                            .withStyle(net.minecraft.ChatFormatting.RED)));
        }
    }

    /** Engines tried in order; first success wins. CN engine first, then global. */
    private static final String[] ENGINES = {"bing", "mymemory", "transmart"};
    private static volatile int lastGoodEngine = 0;

    /** Cascading translate: try engines starting from the last known-good one. */
    private static String translate(String text) {
        if (text == null || text.isBlank() || text.length() > MAX_TEXT_CHARS) {
            return null; // over-long texts are skipped, never sent
        }
        String[] order = engineOrder();
        for (String engine : order) {
            String r;
            switch (engine) {
                case "mymemory" -> r = translateMyMemory(text);
                case "transmart" -> r = translateTransMart(text);
                default -> r = translateBing(text);
            }
            if (r != null && !r.isBlank()) {
                markEngineGood(engine);
                return r;
            }
            markEngineBad(engine);
        }
        return null;
    }

    /** Start from the last engine that worked; others follow in declared order. */
    private static String[] engineOrder() {
        int good = lastGoodEngine;
        if (good <= 0 || good >= ENGINES.length) {
            return ENGINES;
        }
        String[] out = new String[ENGINES.length];
        out[0] = ENGINES[good];
        int i = 1;
        for (String e : ENGINES) {
            if (!e.equals(ENGINES[good])) {
                out[i++] = e;
            }
        }
        return out;
    }

    private static void markEngineGood(String engine) {
        for (int i = 0; i < ENGINES.length; i++) {
            if (ENGINES[i].equals(engine)) {
                lastGoodEngine = i;
            }
        }
    }

    private static void markEngineBad(String engine) {
        int good = lastGoodEngine;
        if (good >= 0 && good < ENGINES.length && ENGINES[good].equals(engine)) {
            // fall back to first next time the order is computed
            lastGoodEngine = 0;
        }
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
                        .header("Referer", TRANSLATOR_PAGE)
                        .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200) {
                    invalidateToken(auth);
                    continue;
                }
                // Response: [ {"translations":[{"text":"...","to":"zh-Hans"}]} ]
                JsonElement root = JsonParser.parseString(resp.body());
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
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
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
     * Merges new machine translations into the user override file. Existing keys
     * (hand-written entries, comments starting with "//") are preserved untouched.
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
                    if (!root.has(e.getKey())) {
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
