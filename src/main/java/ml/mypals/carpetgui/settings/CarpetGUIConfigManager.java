package ml.mypals.carpetgui.settings;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;
import ml.mypals.carpetgui.CarpetGUI;
import ml.mypals.carpetgui.ui.core.OwoUIAdapter;
import net.fabricmc.loader.api.FabricLoader;

public class CarpetGUIConfigManager {
   private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir();
   public static final Path CarpetGUI_DIR;
   private static final Path FAVORITE_RULES_FILE;
   private static final Path RECENT_RULES_FILE;
   private static final Path SEARCH_HISTORY_FILE;
   private static final Path UI_CONFIG_FILE;
   public static final int MAX_RECENT_RULES = 30;
   public static final int MAX_SEARCH_HISTORY = 10;
   public static final int DEFAULT_MENU_SIZE = 100;
   public static final int MIN_MENU_SIZE = 50;
   public static final int MAX_MENU_SIZE = 100;
   public static final int DEFAULT_CATEGORY_PANEL_WIDTH = 34;
   public static final int MIN_CATEGORY_PANEL_WIDTH = 20;
   public static final int MAX_CATEGORY_PANEL_WIDTH = 50;
   public static int menuWidth = DEFAULT_MENU_SIZE;
   public static int menuHeight = DEFAULT_MENU_SIZE;
   public static int categoryPanelWidth = DEFAULT_CATEGORY_PANEL_WIDTH;
   public static final int DEFAULT_UI_SCALE = 100;
   public static final int MIN_UI_SCALE = 50;
   public static final int MAX_UI_SCALE = 150;
   public static int uiScale = DEFAULT_UI_SCALE;
   public static final int DEFAULT_INPUT_WIDTH = 65;
   public static final int MIN_INPUT_WIDTH = 30;
   public static final int MAX_INPUT_WIDTH = 80;
   public static int inputWidth = DEFAULT_INPUT_WIDTH;
   /** Max characters kept per search-history entry (read and write both enforce it). */
   public static final int MAX_SEARCH_TERM_LENGTH = 100;
   /** Serializes config-file read/modify/write cycles (search history, UI config, seed merge). */
   private static final Object FILE_LOCK = new Object();
   /**
    * Machine translation of untranslated rules. On by default; set
    * {@code autoTranslate=false} in ui.properties to turn it off.
    */
   public static volatile boolean autoTranslate = true;
   /**
    * Language rule names/descriptions are requested in. Defaults to Simplified
    * Chinese; set {@code ruleLanguage=en_us} in ui.properties to keep English.
    * (The gui.* interface text itself follows the game language as usual.)
    */
   public static volatile String ruleLanguage = "zh_cn";

   public static void initializeConfig() {
      try {
         if (!Files.exists(CONFIG_DIR, new LinkOption[0])) {
            Files.createDirectories(CONFIG_DIR);
         }

         if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
            Files.createDirectories(CarpetGUI_DIR);
         }

         if (!Files.exists(FAVORITE_RULES_FILE, new LinkOption[0])) {
            Files.createFile(FAVORITE_RULES_FILE);
            Files.writeString(FAVORITE_RULES_FILE, "# CarpetGUI Favorite Rules Configuration\n");
         }

         if (!Files.exists(RECENT_RULES_FILE, new LinkOption[0])) {
            Files.writeString(RECENT_RULES_FILE, "# CarpetGUI Plus Recent Rules (most recent first)\n");
         }

         if (!Files.exists(SEARCH_HISTORY_FILE, new LinkOption[0])) {
            Files.writeString(SEARCH_HISTORY_FILE, "# CarpetGUI Plus Search History (most recent first)\n");
         }

         // Translation override template: copied once so users have a ready-to-edit example.
         Path translationsDir = CarpetGUI_DIR.resolve("translations");
         if (!Files.exists(translationsDir)) {
            Files.createDirectories(translationsDir);
         }
         Path seedTarget = translationsDir.resolve("zh_cn.json");
         // T14: old logic skipped copying when the file existed, so users with an older
         // empty/stale seed never received new built-in translations. Merge instead,
         // but remember which seed keys were already offered in a marker file
         // (.seeded-keys): a built-in entry the user deliberately deleted from
         // zh_cn.json must not be re-added on every launch, while genuinely new
         // seed keys from an update still merge in. Deleting zh_cn.json entirely
         // resets it from the seed. The marker also records the value last
         // offered for each key ("key<TAB>value"), so a corrected built-in
         // translation in an update replaces the old built-in copy — but only
         // while the entry still holds that exact offered value. Anything the
         // user edited (or machine translation wrote) is never touched.
         Path seededMarker = translationsDir.resolve(".seeded-keys");
         synchronized (FILE_LOCK) {
         try (java.io.InputStream seedStream = CarpetGUIConfigManager.class
                 .getResourceAsStream("/assets/carpetguiplus/translations_seed_zh_cn.json")) {
            if (seedStream != null) {
               String seedJson = new String(seedStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
               com.google.gson.JsonObject seed = CarpetGUI.GSON.fromJson(seedJson, com.google.gson.JsonObject.class);
               if (seed != null) {
                  boolean targetExisted = Files.exists(seedTarget);
                  // key -> value last offered (null for legacy key-only lines,
                  // where the offered value is unknown and must not be guessed).
                  java.util.Map<String, String> alreadySeeded = new java.util.HashMap<>();
                  if (targetExisted && Files.exists(seededMarker)) {
                     for (String line : Files.readAllLines(seededMarker,
                             java.nio.charset.StandardCharsets.UTF_8)) {
                        int tab = line.indexOf('\t');
                        if (tab >= 0) {
                           alreadySeeded.put(line.substring(0, tab),
                                   unescapeSeedValue(line.substring(tab + 1)));
                        } else if (!line.isBlank()) {
                           alreadySeeded.put(line, null);
                        }
                     }
                  }
                  com.google.gson.JsonObject target = new com.google.gson.JsonObject();
                  if (targetExisted) {
                     try {
                        com.google.gson.JsonObject existing = CarpetGUI.GSON.fromJson(
                                Files.readString(seedTarget, java.nio.charset.StandardCharsets.UTF_8),
                                com.google.gson.JsonObject.class);
                        if (existing != null) {
                           target = existing;
                        }
                     } catch (Exception parseFail) {
                        // Corrupt config: back it up, then rebuild from seed.
                        Files.copy(seedTarget, seedTarget.resolveSibling("zh_cn.json.corrupt-"
                                + System.currentTimeMillis()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        alreadySeeded.clear();
                     }
                  }
                  int added = 0;
                  for (Map.Entry<String, com.google.gson.JsonElement> e : seed.entrySet()) {
                     if (!target.has(e.getKey())) {
                        if (!alreadySeeded.containsKey(e.getKey())) {
                           target.add(e.getKey(), e.getValue());
                           added++;
                        }
                     } else {
                        // Built-in entry corrected in an update: replace it only
                        // if it still holds exactly the value we last offered.
                        String offeredValue = alreadySeeded.get(e.getKey());
                        com.google.gson.JsonElement current = target.get(e.getKey());
                        if (offeredValue != null && e.getValue().isJsonPrimitive()
                                && current.isJsonPrimitive()
                                && current.getAsJsonPrimitive().isString()
                                && offeredValue.equals(current.getAsString())
                                && !offeredValue.equals(e.getValue().getAsString())) {
                           target.add(e.getKey(), e.getValue());
                           added++;
                        }
                     }
                  }
                  if (added > 0 || !targetExisted) {
                     Path tmp = Files.createTempFile(translationsDir, "zh_cn.json.", ".tmp");
                     try {
                        Files.writeString(tmp, CarpetGUI.GSON.toJson(target),
                                java.nio.charset.StandardCharsets.UTF_8);
                        try {
                           Files.move(tmp, seedTarget, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                   java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        } catch (IOException atomicUnsupported) {
                           Files.move(tmp, seedTarget, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                     } finally {
                        Files.deleteIfExists(tmp);
                     }
                     if (added > 0) {
                        CarpetGUI.LOGGER.info("Merged {} built-in translation(s) into config seed", added);
                     }
                  }
                  // Record every seed key/value offered so far (including ones
                  // the user has since deleted) so deletions stick across
                  // launches and future corrections can be told apart from edits.
                  java.util.Map<String, String> offered = new java.util.TreeMap<>(alreadySeeded);
                  for (Map.Entry<String, com.google.gson.JsonElement> e : seed.entrySet()) {
                     offered.put(e.getKey(), e.getValue().isJsonPrimitive()
                             && e.getValue().getAsJsonPrimitive().isString()
                             ? e.getValue().getAsString() : null);
                  }
                  java.util.List<String> markerLines = new java.util.ArrayList<>();
                  for (Map.Entry<String, String> e : offered.entrySet()) {
                     markerLines.add(e.getValue() == null ? e.getKey()
                             : e.getKey() + "\t" + escapeSeedValue(e.getValue()));
                  }
                  Files.write(seededMarker, markerLines, java.nio.charset.StandardCharsets.UTF_8);
               }
            }
         }
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

      loadUiConfig();
   }

   private static Properties readUiProperties() {
      Properties props = new Properties();
      if (Files.exists(UI_CONFIG_FILE, new LinkOption[0])) {
         try (Reader reader = Files.newBufferedReader(UI_CONFIG_FILE)) {
            props.load(reader);
         } catch (IOException e) {
            CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
         }
      }
      return props;
   }

   public static void loadUiConfig() {
      synchronized (FILE_LOCK) {
         Properties props = readUiProperties();
         menuWidth = clamp(readInt(props, "menuWidth", DEFAULT_MENU_SIZE), MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
         menuHeight = clamp(readInt(props, "menuHeight", DEFAULT_MENU_SIZE), MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
         categoryPanelWidth = clamp(readInt(props, "categoryPanelWidth", DEFAULT_CATEGORY_PANEL_WIDTH), MIN_CATEGORY_PANEL_WIDTH, MAX_CATEGORY_PANEL_WIDTH);
         setUiScale(readInt(props, "uiScale", DEFAULT_UI_SCALE));
         inputWidth = clamp(readInt(props, "inputWidth", DEFAULT_INPUT_WIDTH), MIN_INPUT_WIDTH, MAX_INPUT_WIDTH);
         autoTranslate = readBoolean(props, "autoTranslate", true);
         ruleLanguage = normalizeRuleLanguage(props.getProperty("ruleLanguage"));
      }
   }

   /** Escapes a seed value for one ".seeded-keys" marker line. */
   private static String escapeSeedValue(String value) {
      return value.replace("\\", "\\\\").replace("\t", "\\t")
              .replace("\n", "\\n").replace("\r", "\\r");
   }

   private static String unescapeSeedValue(String value) {
      StringBuilder out = new StringBuilder(value.length());
      for (int i = 0; i < value.length(); i++) {
         char c = value.charAt(i);
         if (c == '\\' && i + 1 < value.length()) {
            char next = value.charAt(++i);
            out.append(switch (next) {
               case 't' -> '\t';
               case 'n' -> '\n';
               case 'r' -> '\r';
               default -> next;
            });
         } else {
            out.append(c);
         }
      }
      return out.toString();
   }

   private static boolean readBoolean(Properties props, String key, boolean fallback) {
      String value = props.getProperty(key);
      if (value == null) {
         return fallback;
      }
      value = value.trim();
      if (value.equalsIgnoreCase("true")) {
         return true;
      }
      if (value.equalsIgnoreCase("false")) {
         return false;
      }
      return fallback;
   }

   /** Only plain locale ids are accepted; anything else defaults to zh_cn. */
   private static String normalizeRuleLanguage(String value) {
      if (value == null) {
         return "zh_cn";
      }
      String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
      return normalized.matches("[a-z]{2,3}(_[a-z]{2})?") ? normalized : "zh_cn";
   }

   /**
    * Re-reads ui.properties so toggling {@code autoTranslate=false} takes
    * effect without a restart. Cheap: called once per rules packet.
    */
   public static boolean isAutoTranslateEnabled() {
      synchronized (FILE_LOCK) {
         autoTranslate = readBoolean(readUiProperties(), "autoTranslate", true);
         return autoTranslate;
      }
   }

   /** Rule display language (default zh_cn; a manually set en_us is kept as-is). */
   public static String getRuleLanguage() {
      synchronized (FILE_LOCK) {
         ruleLanguage = normalizeRuleLanguage(readUiProperties().getProperty("ruleLanguage"));
         return ruleLanguage;
      }
   }

   public static void saveUiConfig() {
      synchronized (FILE_LOCK) {
         // Start from the existing file so hand-added keys (autoTranslate,
         // ruleLanguage, ...) survive a UI-settings save.
         Properties props = readUiProperties();
         props.setProperty("menuWidth", String.valueOf(menuWidth));
         props.setProperty("menuHeight", String.valueOf(menuHeight));
         props.setProperty("categoryPanelWidth", String.valueOf(categoryPanelWidth));
         props.setProperty("uiScale", String.valueOf(uiScale));
         props.setProperty("inputWidth", String.valueOf(inputWidth));
         props.setProperty("autoTranslate", String.valueOf(autoTranslate));
         props.setProperty("ruleLanguage", ruleLanguage);

         try {
            if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
               Files.createDirectories(CarpetGUI_DIR);
            }

            try (Writer writer = Files.newBufferedWriter(UI_CONFIG_FILE)) {
               props.store(writer, "CarpetGUI UI Configuration (sizes are percentages; "
                       + "autoTranslate=false disables machine translation, "
                       + "ruleLanguage sets the rule display language, default zh_cn)");
            }
         } catch (IOException e) {
            CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
         }
      }
   }

   // Setters only update memory; callers save once the user is done (e.g. slider released).
   /** T9: preset switch — fullscreen (100/100) or centered window (86/84), persisted. */
   public static void setMenuSize(int widthPercent, int heightPercent) {
      menuWidth = clamp(widthPercent, MIN_MENU_SIZE, MAX_MENU_SIZE);
      menuHeight = clamp(heightPercent, MIN_MENU_SIZE, MAX_MENU_SIZE);
      saveUiConfig();
   }

   public static void setMenuWidth(int value) {
      menuWidth = clamp(value, MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
   }

   public static void setMenuHeight(int value) {
      menuHeight = clamp(value, MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
   }

   public static void setCategoryPanelWidth(int value) {
      categoryPanelWidth = clamp(value, MIN_CATEGORY_PANEL_WIDTH, MAX_CATEGORY_PANEL_WIDTH);
   }

   public static void setUiScale(int value) {
      uiScale = clamp(value, MIN_UI_SCALE, MAX_UI_SCALE);
      OwoUIAdapter.setGlobalScale((float)uiScale / 100.0F);
   }

   public static void setInputWidth(int value) {
      inputWidth = clamp(value, MIN_INPUT_WIDTH, MAX_INPUT_WIDTH);
   }

   public static void resetUiConfig() {
      menuWidth = DEFAULT_MENU_SIZE;
      menuHeight = DEFAULT_MENU_SIZE;
      categoryPanelWidth = DEFAULT_CATEGORY_PANEL_WIDTH;
      setUiScale(DEFAULT_UI_SCALE);
      inputWidth = DEFAULT_INPUT_WIDTH;
      saveUiConfig();
   }

   private static int readInt(Properties props, String key, int fallback) {
      try {
         return Integer.parseInt(props.getProperty(key, String.valueOf(fallback)).trim());
      } catch (NumberFormatException e) {
         return fallback;
      }
   }

   private static int clamp(int value, int min, int max) {
      return Math.max(min, Math.min(max, value));
   }

   public static Path getFavoriteRulesConfigPath() {
      return FAVORITE_RULES_FILE;
   }

   public static List<String> readFavoriteRules() {
      try {
         if (Files.exists(FAVORITE_RULES_FILE, new LinkOption[0])) {
            return (List)Files.readAllLines(FAVORITE_RULES_FILE).stream().filter((line) -> !line.trim().isEmpty() && !line.trim().startsWith("#")).collect(Collectors.toList());
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

      return new ArrayList();
   }

   public static void writeFavoriteRules(List<String> rules) {
      try {
         if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
            Files.createDirectories(CarpetGUI_DIR);
         }

         List<String> content = new ArrayList();
         content.add("# CarpetGUI Favorite Rules Configuration\n");
         if (rules != null) {
            content.addAll(rules);
         }

         Files.write(FAVORITE_RULES_FILE, content);
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

   }

   public static List<String> readRecentRules() {
      try {
         if (Files.exists(RECENT_RULES_FILE, new LinkOption[0])) {
            return (List)Files.readAllLines(RECENT_RULES_FILE).stream().filter((line) -> !line.trim().isEmpty() && !line.trim().startsWith("#")).collect(Collectors.toList());
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

      return new ArrayList();
   }

   public static void writeRecentRules(List<String> rules) {
      try {
         if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
            Files.createDirectories(CarpetGUI_DIR);
         }

         List<String> content = new ArrayList();
         content.add("# CarpetGUI Plus Recent Rules (most recent first)\n");
         if (rules != null) {
            content.addAll(rules);
         }

         Files.write(RECENT_RULES_FILE, content);
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }
   }

   /** Moves the rule to the front of the recent list and persists it. Callers also update memory when needed. */
   public static void recordRecentRule(String rule) {
      if (rule != null && !rule.trim().isEmpty()) {
         List<String> rules = readRecentRules();
         rules.removeIf((r) -> r.equalsIgnoreCase(rule));
         rules.add(0, rule);
         if (rules.size() > MAX_RECENT_RULES) {
            rules = new ArrayList(rules.subList(0, MAX_RECENT_RULES));
         }
         writeRecentRules(rules);
      }
   }

   private static final String SEARCH_HISTORY_HEADER = "# CarpetGUI Plus Search History (most recent first)";

   /**
    * Normalizes one search term: line breaks/control characters become spaces,
    * surrounding whitespace is trimmed and the term is capped at
    * {@link #MAX_SEARCH_TERM_LENGTH} characters. Returns null for empty terms
    * and for the file header line.
    */
   private static String sanitizeSearchTerm(String term) {
      if (term == null) {
         return null;
      }
      String cleaned = term.replaceAll("[\\r\\n\\t\\p{Cntrl}]+", " ").trim();
      if (cleaned.isEmpty() || cleaned.equals(SEARCH_HISTORY_HEADER)) {
         return null;
      }
      return cleaned.length() > MAX_SEARCH_TERM_LENGTH
              ? cleaned.substring(0, MAX_SEARCH_TERM_LENGTH).trim() : cleaned;
   }

   /** Sanitizes, de-duplicates (case-insensitive, first wins) and caps a history list. */
   private static List<String> sanitizeSearchHistory(List<String> history) {
      List<String> result = new ArrayList<>();
      java.util.Set<String> seen = new java.util.HashSet<>();
      if (history != null) {
         for (String term : history) {
            String cleaned = sanitizeSearchTerm(term);
            if (cleaned != null && seen.add(cleaned.toLowerCase(java.util.Locale.ROOT))) {
               result.add(cleaned);
               if (result.size() >= MAX_SEARCH_HISTORY) {
                  break;
               }
            }
         }
      }
      return result;
   }

   public static List<String> readSearchHistory() {
      synchronized (FILE_LOCK) {
         try {
            if (Files.exists(SEARCH_HISTORY_FILE, new LinkOption[0])) {
               return sanitizeSearchHistory(Files.readAllLines(SEARCH_HISTORY_FILE));
            }
         } catch (IOException e) {
            CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
         }
         return new ArrayList<>();
      }
   }

   public static void writeSearchHistory(List<String> history) {
      synchronized (FILE_LOCK) {
         try {
            if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
               Files.createDirectories(CarpetGUI_DIR);
            }

            List<String> content = new ArrayList<>();
            content.add(SEARCH_HISTORY_HEADER);
            content.addAll(sanitizeSearchHistory(history));

            Files.write(SEARCH_HISTORY_FILE, content);
         } catch (IOException e) {
            CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
         }
      }
   }

   /**
    * Records a search term at the front of the history and returns the updated list.
    * Typing is coalesced: a longer term replaces its own prefixes ("t" -> "tn" -> "tnt"
    * leaves only "tnt"), and shortening back to a prefix of an existing term is ignored,
    * so backspacing does not pollute the history with partial words.
    */
   public static List<String> recordSearchHistory(String query) {
      // Whole read/modify/write cycle under one lock (read/write re-enter it).
      synchronized (FILE_LOCK) {
      List<String> history = readSearchHistory();
      String term = sanitizeSearchTerm(query);
      if (term == null) {
         return history;
      }

      String lowerTerm = term.toLowerCase(java.util.Locale.ROOT);
      for (String existing : history) {
         String lowerExisting = existing.toLowerCase(java.util.Locale.ROOT);
         if (lowerExisting.length() > lowerTerm.length() && lowerExisting.startsWith(lowerTerm)) {
            return history;
         }
      }

      history.removeIf((existing) -> {
         String lowerExisting = existing.toLowerCase(java.util.Locale.ROOT);
         return lowerExisting.equals(lowerTerm) || lowerTerm.startsWith(lowerExisting);
      });
      history.add(0, term);
      if (history.size() > MAX_SEARCH_HISTORY) {
         history = new ArrayList(history.subList(0, MAX_SEARCH_HISTORY));
      }
      writeSearchHistory(history);
      return history;
      }
   }

   public static void clearSearchHistory() {
      writeSearchHistory(new ArrayList());
   }

   public static void addFavoriteRule(String rule) {
      if (rule != null && !rule.trim().isEmpty()) {
         List<String> rules = readFavoriteRules();
         if (!rules.contains(rule)) {
            rules.add(rule);
            writeFavoriteRules(rules);
         }

      }
   }

   public static void removeFavoriteRule(String rule) {
      if (rule != null && !rule.trim().isEmpty()) {
         List<String> rules = readFavoriteRules();
         rules.removeIf((r) -> r.equalsIgnoreCase(rule));
         writeFavoriteRules(rules);
      }
   }

   static {
      CarpetGUI_DIR = CONFIG_DIR.resolve("carpetguiplus");
      FAVORITE_RULES_FILE = CarpetGUI_DIR.resolve("favoriteRules.conf");
      RECENT_RULES_FILE = CarpetGUI_DIR.resolve("recentRules.conf");
      SEARCH_HISTORY_FILE = CarpetGUI_DIR.resolve("searchHistory.conf");
      UI_CONFIG_FILE = CarpetGUI_DIR.resolve("ui.properties");
   }
}
