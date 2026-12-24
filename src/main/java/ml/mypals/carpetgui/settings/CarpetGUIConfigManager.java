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
         // empty/stale seed never received new built-in translations. Merge instead:
         // add every key from the jar seed that is missing in the config file, keeping
         // user-edited and machine-translated entries untouched.
         try (java.io.InputStream seedStream = CarpetGUIConfigManager.class
                 .getResourceAsStream("/assets/carpetguiplus/translations_seed_zh_cn.json")) {
            if (seedStream != null) {
               String seedJson = new String(seedStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
               com.google.gson.JsonObject seed = CarpetGUI.GSON.fromJson(seedJson, com.google.gson.JsonObject.class);
               if (seed != null) {
                  com.google.gson.JsonObject target = new com.google.gson.JsonObject();
                  if (Files.exists(seedTarget)) {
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
                     }
                  }
                  int added = 0;
                  for (Map.Entry<String, com.google.gson.JsonElement> e : seed.entrySet()) {
                     if (!target.has(e.getKey())) {
                        target.add(e.getKey(), e.getValue());
                        added++;
                     }
                  }
                  if (added > 0 || !Files.exists(seedTarget)) {
                     Files.writeString(seedTarget, CarpetGUI.GSON.toJson(target),
                             java.nio.charset.StandardCharsets.UTF_8);
                     if (added > 0) {
                        CarpetGUI.LOGGER.info("Merged {} built-in translation(s) into config seed", added);
                     }
                  }
               }
            }
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

      loadUiConfig();
   }

   public static void loadUiConfig() {
      Properties props = new Properties();
      if (Files.exists(UI_CONFIG_FILE, new LinkOption[0])) {
         try (Reader reader = Files.newBufferedReader(UI_CONFIG_FILE)) {
            props.load(reader);
         } catch (IOException e) {
            CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
         }
      }

      menuWidth = clamp(readInt(props, "menuWidth", DEFAULT_MENU_SIZE), MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
      menuHeight = clamp(readInt(props, "menuHeight", DEFAULT_MENU_SIZE), MIN_MENU_SIZE, DEFAULT_MENU_SIZE);
      categoryPanelWidth = clamp(readInt(props, "categoryPanelWidth", DEFAULT_CATEGORY_PANEL_WIDTH), MIN_CATEGORY_PANEL_WIDTH, MAX_CATEGORY_PANEL_WIDTH);
      setUiScale(readInt(props, "uiScale", DEFAULT_UI_SCALE));
      inputWidth = clamp(readInt(props, "inputWidth", DEFAULT_INPUT_WIDTH), MIN_INPUT_WIDTH, MAX_INPUT_WIDTH);
   }

   public static void saveUiConfig() {
      Properties props = new Properties();
      props.setProperty("menuWidth", String.valueOf(menuWidth));
      props.setProperty("menuHeight", String.valueOf(menuHeight));
      props.setProperty("categoryPanelWidth", String.valueOf(categoryPanelWidth));
      props.setProperty("uiScale", String.valueOf(uiScale));
      props.setProperty("inputWidth", String.valueOf(inputWidth));

      try {
         if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
            Files.createDirectories(CarpetGUI_DIR);
         }

         try (Writer writer = Files.newBufferedWriter(UI_CONFIG_FILE)) {
            props.store(writer, "CarpetGUI UI Configuration (sizes are percentages)");
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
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

   public static List<String> readSearchHistory() {
      try {
         if (Files.exists(SEARCH_HISTORY_FILE, new LinkOption[0])) {
            return (List)Files.readAllLines(SEARCH_HISTORY_FILE).stream()
                    .map(String::trim)
                    .filter((line) -> !line.isEmpty() && !line.equals("# CarpetGUI Plus Search History (most recent first)"))
                    .collect(Collectors.toList());
         }
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }

      return new ArrayList();
   }

   public static void writeSearchHistory(List<String> history) {
      try {
         if (!Files.exists(CarpetGUI_DIR, new LinkOption[0])) {
            Files.createDirectories(CarpetGUI_DIR);
         }

         List<String> content = new ArrayList();
         content.add("# CarpetGUI Plus Search History (most recent first)\n");
         if (history != null) {
            content.addAll(history);
         }

         Files.write(SEARCH_HISTORY_FILE, content);
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("CarpetGUI Plus config error", e);
      }
   }

   /**
    * Records a search term at the front of the history and returns the updated list.
    * Typing is coalesced: a longer term replaces its own prefixes ("t" -> "tn" -> "tnt"
    * leaves only "tnt"), and shortening back to a prefix of an existing term is ignored,
    * so backspacing does not pollute the history with partial words.
    */
   public static List<String> recordSearchHistory(String query) {
      List<String> history = readSearchHistory();
      if (query == null || query.trim().isEmpty()) {
         return history;
      }

      String term = query.trim();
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
