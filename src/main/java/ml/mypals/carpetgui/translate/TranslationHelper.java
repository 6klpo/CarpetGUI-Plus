package ml.mypals.carpetgui.translate;

import carpet.CarpetExtension;
import carpet.CarpetServer;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import ml.mypals.carpetgui.CarpetGUI;
import net.fabricmc.loader.api.FabricLoader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class TranslationHelper {
   public static final String BASE_RULE_NAMESPACE = "%s.rule.";
   public static final String BASE_RULE_PATTERN = "%s.rule.%s.";
   public static final String RULE_NAME_PATTERN = "%s.rule.%s.name";
   public static final String RULE_DESC_PATTERN = "%s.rule.%s.desc";
   public static final String RULE_EXTRA_PREFIX_PATTERN = "%s.rule.%s.extra.";
   public static final String CATEGORY_PATTERN = "%s.category.%s";

   /** Only plain locale ids ("zh_cn", "en_us", "none", ...) may reach file paths. */
   private static final Pattern LANG_PATTERN = Pattern.compile("[a-z]{2,3}(_[a-z]{2})?|none");

   private static final Map<String, Map<String, String>> TRANSLATION_CACHE = new ConcurrentHashMap<>();
   /** Override-file mtime (millis, -1 when absent) captured when each lang was cached. */
   private static final Map<String, Long> OVERRIDE_MTIME = new ConcurrentHashMap<>();
   /** Serializes cache loads so two threads never build/overwrite the same lang twice. */
   private static final Object CACHE_LOCK = new Object();

   public static String getCategoryTranslation(String lang, String manager, @NotNull String originalName) {
      if (originalName == null) {
         return "";
      }
      String mgr = normalizeManager(manager);
      String baseName = resolveBaseName(CATEGORY_PATTERN.formatted(mgr, originalName), originalName);
      String translation = lookup(lang, CATEGORY_PATTERN.formatted(mgr, originalName),
              "carpet".equals(mgr) ? null : CATEGORY_PATTERN.formatted("carpet", originalName));
      return translation != null && !translation.equals(baseName) ? translation : baseName;
   }

   public static String getNameTranslation(String lang, String manager, @NotNull String originalName) {
      if (originalName == null) {
         return "";
      }
      String mgr = normalizeManager(manager);
      String baseName = resolveBaseName(RULE_NAME_PATTERN.formatted(mgr, originalName), originalName);
      // Manager-prefixed key first; legacy carpet.rule.* entries (seed / older
      // override files) still apply to same-named rules of other managers.
      String translation = lookup(lang, RULE_NAME_PATTERN.formatted(mgr, originalName),
              "carpet".equals(mgr) ? null : RULE_NAME_PATTERN.formatted("carpet", originalName));
      return translation != null && !translation.equals(baseName) ? translation : baseName;
   }

   public static String getDescTranslation(String lang, String manager, @NotNull String originalName) {
      if (originalName == null) {
         return "";
      }
      String mgr = normalizeManager(manager);
      try {
         Map<String, String> translations = getTranslations(lang);
         String translation = firstPresent(translations,
                 RULE_DESC_PATTERN.formatted(mgr, originalName),
                 "carpet".equals(mgr) ? null : RULE_DESC_PATTERN.formatted("carpet", originalName));
         String extras = collectExtras(translations, RULE_EXTRA_PREFIX_PATTERN.formatted(mgr, originalName));
         if (extras.isEmpty() && !"carpet".equals(mgr)) {
            extras = collectExtras(translations, RULE_EXTRA_PREFIX_PATTERN.formatted("carpet", originalName));
         }
         String full = translation == null ? "" : translation;
         if (!extras.isEmpty()) {
            full = full.isEmpty() ? extras : full + "\n" + extras;
         }
         // No translation at all: fall back to the rule id itself rather than an
         // empty description (callers only pass the id, not the English text).
         return full.isEmpty() ? originalName : full;
      } catch (Exception e) {
         return originalName;
      }
   }

   private static String collectExtras(Map<String, String> translations, String prefix) {
      StringBuilder sb = new StringBuilder();
      for (int i = 0; ; i++) {
         String val = translations.get(prefix + i);
         if (val == null) {
            return sb.toString();
         }
         sb.append(" > ").append(val).append("\n");
      }
   }

   public static void clearCache() {
      synchronized (CACHE_LOCK) {
         TRANSLATION_CACHE.clear();
         OVERRIDE_MTIME.clear();
      }
   }

   private static String normalizeManager(String manager) {
      return manager == null || manager.isBlank() ? "carpet" : manager.trim();
   }

   /** Returns the first non-blank value among the given keys, or null. */
   private static String firstPresent(Map<String, String> translations, String primary, String fallback) {
      String value = translations.get(primary);
      if ((value == null || value.isBlank()) && fallback != null) {
         value = translations.get(fallback);
      }
      return value == null || value.isBlank() ? null : value;
   }

   private static String lookup(String lang, String primaryKey, String fallbackKey) {
      try {
         return firstPresent(getTranslations(lang), primaryKey, fallbackKey);
      } catch (Exception e) {
         return null;
      }
   }

   private static String resolveBaseName(String key, @Nullable String originalName) {
      if (originalName != null) {
         return originalName;
      }
      try {
         String enTranslation = getTranslations("en_us").get(key);
         if (enTranslation != null) {
            return enTranslation;
         }
      } catch (Exception ignored) {
      }
      return key.replace("rule.", "").replace(".name", "").replace(".desc", "");
   }

   /** Read-only snapshot of the merged translation table for a lang (used by the auto-translator). */
   public static Map<String, String> snapshotTranslations(String lang) {
      return new HashMap<>(getTranslations(lang));
   }

   /** Validates/normalizes a lang id; anything unexpected falls back to en_us. */
   static String normalizeLang(String lang) {
      if (lang == null) {
         return "en_us";
      }
      String normalized = lang.trim().toLowerCase(Locale.ROOT);
      return LANG_PATTERN.matcher(normalized).matches() ? normalized : "en_us";
   }

   private static Path overrideFile(String lang) {
      return FabricLoader.getInstance().getConfigDir()
              .resolve("carpetguiplus").resolve("translations").resolve(lang + ".json");
   }

   private static long overrideMtime(String lang) {
      try {
         Path file = overrideFile(lang);
         return Files.exists(file) ? Files.getLastModifiedTime(file).toMillis() : -1L;
      } catch (Exception e) {
         return -1L;
      }
   }

   private static Map<String, String> getTranslations(String rawLang) {
      String lang = normalizeLang(rawLang);
      synchronized (CACHE_LOCK) {
         Map<String, String> cached = TRANSLATION_CACHE.get(lang);
         // A hand-edited override file (mtime changed, created or deleted)
         // invalidates the cached table without needing a restart.
         if (cached != null && OVERRIDE_MTIME.getOrDefault(lang, -2L) == overrideMtime(lang)) {
            return cached;
         }

         Map<String, String> translations = new HashMap<>();
         String carpetPath = String.format("assets/carpet/lang/%s.json", lang);
         loadTranslationsFromPath("carpet", carpetPath, translations);

         if (CarpetServer.extensions != null) {
            for (CarpetExtension ext : CarpetServer.extensions) {
               Map<String, String> extMappings;
               try {
                  extMappings = ext.canHasTranslations(lang);
               } catch (Exception e) {
                  continue; // one broken extension must not break all translations
               }
               if (extMappings == null) {
                  continue;
               }
               for (Map.Entry<String, String> entry : extMappings.entrySet()) {
                  if (entry.getKey() == null || entry.getValue() == null) {
                     continue;
                  }
                  String key = entry.getKey();
                  if (!key.startsWith("carpet.")) {
                     if (key.startsWith("rule.")) {
                        key = "carpet.rule." + key.substring(5);
                     } else if (key.startsWith("category.")) {
                        key = "carpet.category." + key.substring(9);
                     }
                  }
                  translations.putIfAbsent(key, entry.getValue());
               }
            }
         }

         translations.keySet().removeIf(key -> key.startsWith("//"));
         // CarpetGUI Plus override layer: user-editable translations in config, loaded last (highest priority).
         applyOverrideTranslations(lang, translations);

         Map<String, String> immutable = Collections.unmodifiableMap(translations);
         TRANSLATION_CACHE.put(lang, immutable);
         OVERRIDE_MTIME.put(lang, overrideMtime(lang));
         return immutable;
      }
   }

   /**
    * Loads {@code config/carpetguiplus/translations/<lang>.json} over the merged carpet+extension
    * translations. Users can add or rewrite rule names/descriptions/categories there without
    * waiting for extension authors. Keys are manager-prefixed
    * ({@code <manager>.rule.<rule>.name}); the legacy {@code carpet.rule.*} format
    * (and bare {@code rule.*} / {@code category.*}) is still accepted.
    */
   private static void applyOverrideTranslations(String lang, Map<String, String> translations) {
      try {
         Path overrideFile = overrideFile(lang);
         if (!Files.exists(overrideFile)) {
            return;
         }

         String jsonContent = Files.readString(overrideFile, StandardCharsets.UTF_8);
         JsonObject jsonObject = CarpetGUI.GSON.fromJson(jsonContent, JsonObject.class);
         if (jsonObject == null) {
            return;
         }

         int applied = 0;
         for (Map.Entry<String, JsonElement> entry : jsonObject.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("//") || !entry.getValue().isJsonPrimitive()
                    || !entry.getValue().getAsJsonPrimitive().isString()) {
               continue;
            }
            // Accept keys with or without the "carpet." namespace prefix.
            if (key.startsWith("rule.")) {
               key = "carpet.rule." + key.substring(5);
            } else if (key.startsWith("category.")) {
               key = "carpet.category." + key.substring(9);
            }
            translations.put(key, entry.getValue().getAsString());
            ++applied;
         }

         if (applied > 0) {
            CarpetGUI.LOGGER.info("Applied {} translation override(s) from carpetguiplus/translations/{}.json", applied, lang);
         }
      } catch (Exception e) {
         CarpetGUI.LOGGER.error("Failed to load translation overrides for {}", lang, e);
      }
   }

   private static void loadTranslationsFromPath(String namespace, String path, Map<String, String> translations) {
      try {
         Path resourcePath = FabricLoader.getInstance().getModContainer(namespace)
                 .flatMap(container -> container.findPath(path))
                 .orElse(null);
         String jsonContent = null;
         if (resourcePath != null && Files.exists(resourcePath)) {
            jsonContent = Files.readString(resourcePath, StandardCharsets.UTF_8);
         } else {
            try (InputStream inputStream = CarpetGUI.class.getClassLoader().getResourceAsStream(path)) {
               if (inputStream != null) {
                  jsonContent = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
               }
            }
         }
         if (jsonContent == null || jsonContent.isBlank()) {
            return;
         }
         JsonObject jsonObject = CarpetGUI.GSON.fromJson(jsonContent, JsonObject.class);
         if (jsonObject == null) {
            return;
         }
         for (Map.Entry<String, JsonElement> entry : jsonObject.entrySet()) {
            if (entry.getKey().startsWith("//") || !entry.getValue().isJsonPrimitive()
                    || !entry.getValue().getAsJsonPrimitive().isString()) {
               continue;
            }
            translations.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
         }
      } catch (Exception e) {
         // Missing mod container, unreadable file or malformed JSON: log and
         // continue with whatever layers did load instead of failing outright.
         CarpetGUI.LOGGER.warn("Failed to load language file: {} for namespace: {}, error: {}",
                 path, namespace, e.toString());
      }
   }
}
