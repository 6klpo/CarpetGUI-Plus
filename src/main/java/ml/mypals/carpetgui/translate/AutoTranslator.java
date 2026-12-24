package ml.mypals.carpetgui.translate;

import com.google.gson.JsonObject;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ml.mypals.carpetgui.CarpetGUI;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Auto-translation fallback for rules that lack a Chinese translation.
 *
 * Flow (client side only):
 * 1. After a rules packet arrives, rules whose localName still equals the raw id are
 *    collected; their English descriptions (en_us) are machine-translated via Bing
 *    Translator (cn.bing.com, reachable from mainland China without a key).
 * 2. Translated text is applied to the in-memory RuleData immediately, so the GUI
 *    shows Chinese right away.
 * 3. Results are also persisted (background, silent) to
 *    {@code config/carpetguiplus/translations/zh_cn.json} using the same key format
 *    as the manual override layer, so the next session never hits the network.
 *
 * Priority is unchanged: carpet builtin &lt; extensions &lt; user override file.
 * Machine translations are only written for keys that do not exist yet in the
 * override file, so hand-edited entries are never clobbered.
 */
@Environment(EnvType.CLIENT)
public final class AutoTranslator {
    private static final String TRANSLATOR_PAGE = "https://cn.bing.com/translator";
    private static final String TRANSLATE_URL = "https://cn.bing.com/ttranslatev3";
    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("params_AbusePreventionHelper\\s*=\\s*(\\[[^\\]]+\\])");
    private static final long TOKEN_LIFETIME_MS = 50 * 60 * 1000L; // server says 1h; refresh early

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static volatile String cachedToken;
    private static volatile long tokenFetchedAt;

    /** rule key ("manager:rule") -> pending marker, avoids duplicate in-flight work. */
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    /** rule key -> already persisted this session, avoids re-writing the file forever. */
    private static final Set<String> PERSISTED = ConcurrentHashMap.newKeySet();

    private AutoTranslator() {
    }

    /** Returns true when this rule name still lacks a translation (heuristic used by the GUI hint). */
    public static boolean isMissingTranslation(String localName, String name) {
        return localName == null || localName.isEmpty() || localName.equals(name);
    }

    /**
     * Applies machine translations for the given rules. Called after a complete rules
     * packet was merged into the client cache. Cheap: returns immediately if nothing
     * is missing; all network work happens on a background thread.
     */
    public static void applyAutoTranslations(List<ml.mypals.carpetgui.network.RuleData> rules,
                                             java.util.function.BiConsumer<String, Runnable> uiExecutor) {
        List<ml.mypals.carpetgui.network.RuleData> missing = new ArrayList<>();
        for (ml.mypals.carpetgui.network.RuleData rule : rules) {
            // T22: gamerules resolve via vanilla lang files client-side — machine
            // translating their camelCase keys only produced garbage (mixed digits).
            if (rule.isGamerule) {
                continue;
            }
            if (isMissingTranslation(rule.localName, rule.name) && rule.name.length() > 3) {
                missing.add(rule);
            }
        }
        if (missing.isEmpty()) {
            return;
        }

        String lang = ml.mypals.carpetgui.network.client.CarpetGUIClientPacketHandler
                .getSelectedLanguage(net.minecraft.client.Minecraft.getInstance());
        if (lang == null || !lang.toLowerCase().startsWith("zh")) {
            return; // only auto-fill Chinese for now
        }

        // Everything already cached in the override file: apply directly, no network.
        List<ml.mypals.carpetgui.network.RuleData> needNet = new ArrayList<>();
        Map<String, String> existing = TranslationHelper.snapshotTranslations("zh_cn");
        for (ml.mypals.carpetgui.network.RuleData rule : missing) {
            String keyBase = "carpet.rule." + rule.name;
            String cnName = existing.get(keyBase + ".name");
            String cnDesc = existing.get(keyBase + ".desc");
            if (cnName != null || cnDesc != null) {
                if (cnName != null && isMissingTranslation(rule.localName, rule.name)) {
                    rule.localName = cnName;
                }
                if (cnDesc != null && (rule.localDescription == null || rule.localDescription.isEmpty()
                        || rule.localDescription.equals(rule.description))) {
                    rule.localDescription = cnDesc;
                }
                TranslationHelper.clearCache();
            } else {
                needNet.add(rule);
            }
        }

        if (needNet.isEmpty()) {
            return;
        }

        List<ml.mypals.carpetgui.network.RuleData> toTranslate = new ArrayList<>();
        for (ml.mypals.carpetgui.network.RuleData rule : needNet) {
            String key = rule.manager + ":" + rule.name;
            if (IN_FLIGHT.add(key)) {
                toTranslate.add(rule);
            }
        }
        if (toTranslate.isEmpty()) {
            return;
        }

        Thread worker = new Thread(() -> runBatch(toTranslate, uiExecutor), "CarpetGUIPlus-AutoTranslate");
        worker.setDaemon(true);
        worker.start();

        // Tell the player translation is running (network takes a few seconds for ~30 rules).
        uiExecutor.accept("autotranslate-start", () -> showActionbar(
                net.minecraft.network.chat.Component.translatable("gui.translation.auto.start",
                        needNet.size()).withStyle(net.minecraft.ChatFormatting.GOLD)));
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

    private static void runBatch(List<ml.mypals.carpetgui.network.RuleData> rules,
                                 java.util.function.BiConsumer<String, Runnable> uiExecutor) {
        Map<String, String> accumulated = new HashMap<>();
        for (ml.mypals.carpetgui.network.RuleData rule : rules) {
            try {
                String enName = rule.name;
                String enDesc = rule.description;
                String cnName = translate(enName);
                // Short-first strategy: translate the first sentence as the visible desc,
                // the full paragraph goes to extras (shown on shift in the GUI).
                String shortEn = ScreenUtilsBridge.firstSentence(enDesc);
                String cnShort = (shortEn == null || shortEn.isBlank()) ? null : translate(shortEn);
                String cnFull = (enDesc == null || enDesc.isBlank()) ? null : translate(enDesc);
                if (cnName == null && cnShort == null) {
                    continue;
                }

                String keyBase = "carpet.rule." + rule.name;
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
                    if (finalDesc != null && (rule.localDescription == null || rule.localDescription.isEmpty()
                            || rule.localDescription.equals(rule.description))) {
                        rule.localDescription = finalDesc;
                    }
                });
                TranslationHelper.clearCache();
            } catch (Exception e) {
                CarpetGUI.LOGGER.info("Auto-translate failed for {}: {}", rule.name, e.toString());
            }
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
    private static int lastGoodEngine = 0;

    /** Cascading translate: try engines starting from the last known-good one. */
    private static String translate(String text) {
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
        if (lastGoodEngine <= 0) {
            return ENGINES;
        }
        String[] out = new String[ENGINES.length];
        out[0] = ENGINES[lastGoodEngine];
        int i = 1;
        for (String e : ENGINES) {
            if (!e.equals(ENGINES[lastGoodEngine])) {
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
        if (ENGINES[lastGoodEngine].equals(engine)) {
            // fall back to first next time the order is computed
            lastGoodEngine = 0;
        }
    }

    /** MyMemory free API: no key, no token, plain GET; works on most CN mobile networks. */
    private static String translateMyMemory(String text) {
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
            String body = resp.body();
            int m = body.indexOf("\"translatedText\":\"");
            if (m < 0) {
                return null;
            }
            int start = m + "\"translatedText\":\"".length();
            int end = body.indexOf("\"", start);
            String value = body.substring(start, end)
                    .replace("\\n", "\n").replace("\\t", "\t").replace("\\\"","\"");
            return value.isBlank() ? null : value;
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("MyMemory translate error: {}", e.toString());
            return null;
        }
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
            String key = "\"auto_translation\":\"";
            int idx = resp.body().indexOf(key);
            if (idx < 0) {
                return null;
            }
            int start = idx + key.length();
            int end = resp.body().indexOf("\"", start);
            return resp.body().substring(start, end).isBlank() ? null : resp.body().substring(start, end);
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("TransMart translate error: {}", e.toString());
            return null;
        }
    }

    private static String escapeJson(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    /** Bing translate with automatic token refresh; returns null on failure. */
    private static String translateBing(String text) {
        try {
            ensureToken();
            for (int attempt = 0; attempt < 2; attempt++) {
                String form = "fromLang=en&to=zh-Hans&text="
                        + URLEncoder.encode(text, StandardCharsets.UTF_8);
                HttpRequest req = HttpRequest.newBuilder(URI.create(TRANSLATE_URL
                                + "?isAuthv2=true&token=" + URLEncoder.encode(cachedToken, StandardCharsets.UTF_8)
                                + "&key=" + tokenFetchedAt))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Referer", TRANSLATOR_PAGE)
                        .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200) {
                    cachedToken = null;
                    ensureToken();
                    continue;
                }
                // Response: [ {"translations":[{"text":"...","to":"zh-Hans"}]} ]
                String body = resp.body();
                int tIdx = body.indexOf("\"text\":\"");
                if (tIdx < 0) {
                    return null;
                }
                int start = tIdx + "\"text\":\"".length();
                StringBuilder out = new StringBuilder();
                for (int i = start; i < body.length(); i++) {
                    char c = body.charAt(i);
                    if (c == '"') {
                        break;
                    }
                    if (c == '\\' && i + 1 < body.length()) {
                        char n = body.charAt(++i);
                        out.append(switch (n) {
                            case 'n' -> '\n';
                            case 't' -> '\t';
                            case 'u' -> {
                                String hex = body.substring(i + 1, Math.min(i + 5, body.length()));
                                try {
                                    i += 4;
                                    yield (char) Integer.parseInt(hex, 16);
                                } catch (NumberFormatException nf) {
                                    yield n;
                                }
                            }
                            default -> n;
                        });
                    } else {
                        out.append(c);
                    }
                }
                return out.toString();
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.info("Bing translate error: {}", e.toString());
        }
        return null;
    }

    private static void ensureToken() throws IOException, InterruptedException {
        if (cachedToken != null && System.currentTimeMillis() - tokenFetchedAt < TOKEN_LIFETIME_MS) {
            return;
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
        String arr = m.group(1);
        Matcher num = Pattern.compile("\\d+").matcher(arr);
        long expiry = num.find() ? Long.parseLong(num.group()) : System.currentTimeMillis();
        String key = arr.substring(arr.indexOf('"') + 1, arr.lastIndexOf('"'));
        cachedToken = key;
        tokenFetchedAt = expiry;
    }

    /**
     * Merges new machine translations into the user override file. Existing keys
     * (hand-written entries, comments starting with "//") are preserved untouched.
     */
    private static void persistTranslations(Map<String, String> newEntries) {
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

            Path tmp = file.resolveSibling("zh_cn.json.tmp");
            Files.writeString(tmp, CarpetGUI.GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            CarpetGUI.LOGGER.info("Auto-translated and persisted {} rule translation(s)", added);
        } catch (Exception e) {
            CarpetGUI.LOGGER.warn("Failed to persist auto translations", e);
        }
    }
}
