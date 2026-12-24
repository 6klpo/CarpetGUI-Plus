package ml.mypals.carpetgui.localCache;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import ml.mypals.carpetgui.network.RuleData;
import ml.mypals.carpetgui.settings.CarpetGUIConfigManager;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Local cache of rule metadata, merged across servers.
 *
 * Rules are keyed by (server, manager, name) -- never by name alone, which
 * let same-named rules from different managers/servers overwrite each other.
 * Every merged collection has a capacity cap with eldest-first eviction, so
 * entries from servers that are never visited again cannot accumulate
 * forever. Corrupt cache files are backed up to {@code .corrupt-<timestamp>}
 * before being reset, and all writes are atomic (tmp file + move).
 */
public class RulesCacheManager {
   private static final Logger LOGGER = LoggerFactory.getLogger("carpetguiplus-cache");
   private static final Gson GSON = (new GsonBuilder()).setPrettyPrinting().create();
   private static final Path CACHE_DIR;
   private static final Path KNOWN_MANAGERS_FILE;
   private static final Path RULES_FILE;

   static final int MAX_CACHED_RULES = 4096;
   static final int MAX_CACHED_CATEGORIES = 1024;
   static final int MAX_KNOWN_MANAGERS = 256;
   static final int MAX_CACHED_SERVERS = 64;

   // Set when a corrupt file could not be backed up: writes to it are then
   // blocked so the original bytes are never destroyed by a reset.
   private static volatile boolean rawCacheCorruptUnbacked = false;
   private static volatile boolean knownManagersCorruptUnbacked = false;

   // ------------------------------------------------------------------ keys

   private static String norm(String s) {
      return s == null ? "" : s;
   }

   private static String compositeKey(String server, String manager, String name) {
      return norm(server) + '\0' + norm(manager) + '\0' + norm(name);
   }

   /**
    * Best-effort identifier of the server the client is currently on (""
    * when unknown / not on a client). Reflective on purpose: this class is
    * in the common source set, so it must not hard-depend on client classes
    * (a dedicated server must never need them), and the callers that save
    * the cache do not pass a server id in.
    */
   private static String currentServerId() {
      try {
         Class<?> mc = Class.forName("net.minecraft.client.Minecraft");
         Object instance = mc.getMethod("getInstance").invoke(null);
         if (instance == null) {
            return "";
         }
         Object data = mc.getMethod("getCurrentServer").invoke(instance);
         if (data != null) {
            Object ip = data.getClass().getField("ip").get(data);
            return ip == null ? "" : ip.toString();
         }
         Object singleplayer = mc.getMethod("hasSingleplayerServer").invoke(instance);
         return Boolean.TRUE.equals(singleplayer) ? "singleplayer" : "";
      } catch (Throwable t) {
         return "";
      }
   }

   private static <K, V> void evictEldest(Map<K, V> map, int max) {
      Iterator<K> it = map.keySet().iterator();
      while (map.size() > max && it.hasNext()) {
         it.next();
         it.remove();
      }
   }

   // ------------------------------------------------------------- type names

   /**
    * Canonical type name to store. RuleData.getRuleType() only understands
    * "Boolean"/"Integer"/"Float"/"Enum"/"String", so storing
    * Class.getName() ("java.lang.Boolean", an enum's FQN, ...) made every
    * rule read back as String.
    */
   private static String normalizeTypeName(Class<?> type) {
      if (type == null) {
         return "String";
      } else if (type == Boolean.class || type == Boolean.TYPE) {
         return "Boolean";
      } else if (type == Integer.class || type == Integer.TYPE) {
         return "Integer";
      } else if (type == Float.class || type == Float.TYPE) {
         return "Float";
      } else if (type.isEnum() || Enum.class.isAssignableFrom(type)) {
         return "Enum";
      } else if (type == String.class) {
         return "String";
      } else {
         return type.getSimpleName();
      }
   }

   /**
    * Canonicalise a stored type string, including legacy forms written by
    * older versions: fully-qualified names ("java.lang.Boolean", an enum
    * class FQN) and enum subclass simple names. Unknown names are treated
    * as Enum: the only writers were getName()/getSimpleName(), and every
    * non-enum carpet rule type is one of the known names above.
    */
   static String normalizeStoredType(String stored) {
      if (stored == null || stored.isBlank()) {
         return "String";
      }
      String name = stored.trim();
      if (name.startsWith("class ")) {
         name = name.substring("class ".length()).trim();
      }
      boolean qualified = name.contains(".");
      String simple = name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
      switch (simple.toLowerCase(java.util.Locale.ROOT)) {
         case "boolean":
            return "Boolean";
         case "int":
         case "integer":
            return "Integer";
         case "float":
            return "Float";
         case "enum":
            return "Enum";
         case "string":
            return "String";
         case "long":
            return "Long";
         case "double":
            return "Double";
         default:
            // Qualified java.* names that are not handled above are not rule
            // enum types; anything else unknown is an enum (see javadoc).
            if (qualified && (name.startsWith("java.") || name.startsWith("javax."))) {
               return "String";
            }
            return "Enum";
      }
   }

   // ------------------------------------------------------------ file helpers

   private static JsonObject readJsonObject(Path file) throws IOException {
      try (Reader r = new InputStreamReader(Files.newInputStream(file), StandardCharsets.UTF_8)) {
         JsonObject root = GSON.fromJson(r, JsonObject.class);
         if (root == null) {
            throw new IllegalStateException("empty cache file: " + file);
         }
         return root;
      }
   }

   /** Parse/structure errors mean corruption; IOException may be transient. */
   private static boolean isCorruption(Exception e) {
      return !(e instanceof IOException);
   }

   /**
    * Move a corrupt file aside as {@code <name>.corrupt-<timestamp>} before
    * it is reset. Returns false if the backup failed; callers must then not
    * overwrite the file.
    */
   private static boolean backupCorrupt(Path file) {
      if (!Files.exists(file, new LinkOption[0])) {
         return true;
      }
      Path backup = file.resolveSibling(file.getFileName().toString() + ".corrupt-" + System.currentTimeMillis());
      try {
         Files.move(file, backup);
         LOGGER.error("Cache file {} was corrupt; backed up to {} and resetting it", file, backup);
         return true;
      } catch (IOException e) {
         LOGGER.error("Cache file {} was corrupt and backup to {} failed ({}); refusing to overwrite it", file, backup, e.getMessage());
         return false;
      }
   }

   /** Atomic write: tmp file in the same directory, then move over target. */
   private static void writeJsonAtomically(Path file, JsonObject root) throws IOException {
      Files.createDirectories(file.getParent());
      Path tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
      try {
         Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
         try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
         }
         tmp = null;
      } finally {
         if (tmp != null) {
            try {
               Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
         }
      }
   }

   private static String getString(JsonObject obj, String field, String fallback) {
      JsonElement el = obj == null ? null : obj.get(field);
      return el != null && el.isJsonPrimitive() ? el.getAsString() : fallback;
   }

   private static boolean getBool(JsonObject obj, String field, boolean fallback) {
      JsonElement el = obj == null ? null : obj.get(field);
      return el != null && el.isJsonPrimitive() ? el.getAsBoolean() : fallback;
   }

   private static Map<String, String> readDefaultsByServer(JsonObject root) {
      Map<String, String> byServer = new LinkedHashMap<>();
      JsonElement el = root == null ? null : root.get("defaultsByServer");
      if (el != null && el.isJsonObject()) {
         for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
            if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
               byServer.put(e.getKey(), e.getValue().getAsString());
            }
         }
      }
      evictEldest(byServer, MAX_CACHED_SERVERS);
      return byServer;
   }

   private static void writeDefaults(JsonObject root, Map<String, String> byServer, String server, String defaults) {
      if (server != null && !server.isBlank() && defaults != null) {
         byServer.remove(server);
         byServer.put(server, defaults);
         evictEldest(byServer, MAX_CACHED_SERVERS);
      }
      root.addProperty("defaults", defaults == null ? "" : defaults);
      JsonObject obj = new JsonObject();
      byServer.forEach(obj::addProperty);
      root.add("defaultsByServer", obj);
   }

   // ------------------------------------------------------------------ save

   public static void saveCache(List<RuleData> newRules, String defaults, String currentLanguage) {
      try {
         Files.createDirectories(CACHE_DIR);
         String server = currentServerId();
         Map<String, JsonObject> oldLocalNames = new HashMap<>();
         Map<String, JsonObject> oldLocalDescs = new HashMap<>();
         Map<String, JsonObject> oldCategoryValues = new LinkedHashMap<>();
         List<RuleData> oldRules = List.of();
         Map<RuleData, String> serverByRule = new IdentityHashMap<>();
         Map<String, String> defaultsByServer = new LinkedHashMap<>();
         String mergedDefaults = defaults;
         Path file = RULES_FILE;
         if (Files.exists(file, new LinkOption[0])) {
            try {
               JsonObject oldRoot = readJsonObject(file);
               defaultsByServer = readDefaultsByServer(oldRoot);
               if (defaults == null || defaults.isBlank()) {
                  mergedDefaults = defaultsByServer.getOrDefault(server,
                        getString(oldRoot, "defaults", ""));
               }

               JsonArray oldCatsArr = oldRoot.getAsJsonArray("categories");
               if (oldCatsArr != null) {
                  for (JsonElement el : oldCatsArr) {
                     JsonObject obj = el.getAsJsonObject();
                     String key = getString(obj, "key", null);
                     JsonElement val = obj.get("value");
                     if (key != null && val != null && val.isJsonObject()) {
                        //? if <=1.17.1 {
                        /*oldCategoryValues.put(key, deepCopy(val.getAsJsonObject()));
                        *///?} else {
                        oldCategoryValues.put(key, val.getAsJsonObject().deepCopy());
                         //?}
                     }
                  }
               }
               evictEldest(oldCategoryValues, MAX_CACHED_CATEGORIES);

               JsonArray oldRulesArr = oldRoot.getAsJsonArray("rules");
               if (oldRulesArr != null) {
                  for (JsonElement el : oldRulesArr) {
                     JsonObject obj = el.getAsJsonObject();
                     String key = compositeKey(getString(obj, "server", ""),
                           getString(obj, "manager", ""), getString(obj, "name", ""));
                     extractLocaleMap(obj, "localName", key, oldLocalNames);
                     extractLocaleMap(obj, "localDescription", key, oldLocalDescs);
                  }

                  oldRules = deserializeRules(oldRulesArr, oldCategoryValues, currentLanguage, serverByRule);
               }
            } catch (Exception ex) {
               // Do not merge over (and thereby destroy) a cache we could not
               // read: back it up if corrupt, then abort this save either way.
               LOGGER.warn("Could not read old cache for incremental merge: {}", ex.getMessage());
               if (isCorruption(ex)) {
                  backupCorrupt(file);
               }
               return;
            }
         }

         // Keyed by (server, manager, name): same-named rules from different
         // managers/servers coexist instead of overwriting each other.
         Map<String, RuleData> ruleMap = new LinkedHashMap<>();
         for (RuleData old : oldRules) {
            if (old.name != null && !old.name.isBlank()) {
               ruleMap.put(compositeKey(serverByRule.getOrDefault(old, ""), old.manager, old.name), old);
            }
         }
         for (RuleData neu : newRules) {
            if (neu.name != null && !neu.name.isBlank()) {
               String key = compositeKey(server, neu.manager, neu.name);
               ruleMap.remove(key);
               ruleMap.put(key, neu);
               serverByRule.put(neu, server);
            }
         }
         evictEldest(ruleMap, MAX_CACHED_RULES);
         List<RuleData> mergedRules = new ArrayList<>(ruleMap.values());

         for (RuleData rule : newRules) {
            if (rule.categories == null) {
               continue;
            }
            for (Map.Entry<String, String> entry : rule.categories) {
               String catKey = entry.getKey();
               JsonObject langMap = oldCategoryValues.remove(catKey);
               if (langMap == null) {
                  langMap = new JsonObject();
               }
               langMap.addProperty(currentLanguage, entry.getValue());
               oldCategoryValues.put(catKey, langMap);
            }
         }
         evictEldest(oldCategoryValues, MAX_CACHED_CATEGORIES);

         JsonObject root = new JsonObject();
         writeDefaults(root, defaultsByServer, server, mergedDefaults);
         root.add("rules", serializeRules(mergedRules, oldLocalNames, oldLocalDescs, currentLanguage, serverByRule));
         root.add("categories", serializeTopLevelCategories(oldCategoryValues));
         writeJsonAtomically(RULES_FILE, root);
         Set<String> managers = mergedRules.stream().map((rx) -> rx.manager)
               .filter((m) -> m != null && !m.isBlank())
               .collect(Collectors.toCollection(LinkedHashSet::new));
         saveKnownManagers(managers);
      } catch (Exception ex) {
         LOGGER.error("Failed to save cache !", ex);
      }

   }

   public static Optional<CacheResult> loadCache(String currentLanguage) {
      Path file = RULES_FILE;
      if (!Files.exists(file, new LinkOption[0])) {
         return Optional.empty();
      } else {
         try {
            JsonObject root = readJsonObject(file);
            String server = currentServerId();
            String defaults = readDefaultsByServer(root).getOrDefault(server,
                  getString(root, "defaults", ""));
            Map<String, JsonObject> categoryValues = new LinkedHashMap<>();
            JsonArray catsArr = root.getAsJsonArray("categories");
            if (catsArr != null) {
               for (JsonElement el : catsArr) {
                  JsonObject obj = el.getAsJsonObject();
                  String key = getString(obj, "key", null);
                  JsonElement val = obj.get("value");
                  if (key != null && val != null && val.isJsonObject()) {
                     categoryValues.put(key, val.getAsJsonObject());
                  }
               }
            }
            evictEldest(categoryValues, MAX_CACHED_CATEGORIES);

            List<RuleData> rules = deserializeRules(root.getAsJsonArray("rules"), categoryValues, currentLanguage, null);
            return Optional.of(new CacheResult(rules, defaults));
         } catch (Exception ex) {
            LOGGER.error("Failed to load cache !", ex);
            if (isCorruption(ex)) {
               backupCorrupt(file);
            }
            return Optional.empty();
         }
      }
   }

   public static void saveRawCache(RawCacheData rawCache, Collection<CachedRuleEntry> mergedRules, String defaults) {
      if (rawCacheCorruptUnbacked) {
         LOGGER.error("Refusing to save raw cache: existing file is corrupt and could not be backed up");
         return;
      }
      try {
         Files.createDirectories(CACHE_DIR);
         String server = currentServerId();

         // Dedupe by (server, manager, name) and cap: the caller merges by
         // name only, but what lands on disk must at least not collapse
         // same-named rules of different managers/servers, nor grow forever.
         Map<String, CachedRuleEntry> deduped = new LinkedHashMap<>();
         for (CachedRuleEntry entry : mergedRules) {
            if (entry == null || entry.name == null || entry.name.isBlank()) {
               continue;
            }
            if (entry.server == null || entry.server.isBlank()) {
               entry.server = server;
            }
            String key = compositeKey(entry.server, entry.manager, entry.name);
            deduped.remove(key);
            deduped.put(key, entry);
         }
         evictEldest(deduped, MAX_CACHED_RULES);

         JsonObject root = new JsonObject();
         Map<String, String> defaultsByServer = rawCache != null && rawCache.defaultsByServer != null
               ? new LinkedHashMap<>(rawCache.defaultsByServer) : new LinkedHashMap<>();
         writeDefaults(root, defaultsByServer, server, defaults);
         JsonArray rulesArr = new JsonArray();

         for (CachedRuleEntry entry : deduped.values()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("name", entry.name);
            obj.addProperty("type", normalizeStoredType(entry.type));
            obj.addProperty("description", norm(entry.description));
            obj.addProperty("defaultValue", norm(entry.defaultValue));
            obj.addProperty("isGamerule", entry.isGamerule);
            obj.addProperty("manager", norm(entry.manager));
            obj.addProperty("server", norm(entry.server));
            JsonObject localNameObj = new JsonObject();
            if (entry.localName != null) {
               entry.localName.forEach(localNameObj::addProperty);
            }
            obj.add("localName", localNameObj);
            JsonObject localDescObj = new JsonObject();
            if (entry.localDescription != null) {
               entry.localDescription.forEach(localDescObj::addProperty);
            }
            obj.add("localDescription", localDescObj);
            JsonArray suggs = new JsonArray();
            if (entry.suggestions != null) {
               entry.suggestions.forEach(suggs::add);
            }
            obj.add("suggestions", suggs);
            JsonArray cats = new JsonArray();
            if (entry.categories != null) {
               entry.categories.forEach(cats::add);
            }
            obj.add("categories", cats);
            rulesArr.add(obj);
         }

         root.add("rules", rulesArr);
         Map<String, CachedCategoryEntry> dedupedCats = new LinkedHashMap<>();
         if (rawCache != null && rawCache.categories != null) {
            for (CachedCategoryEntry catEntry : rawCache.categories) {
               if (catEntry == null || catEntry.key == null) {
                  continue;
               }
               dedupedCats.remove(catEntry.key);
               dedupedCats.put(catEntry.key, catEntry);
            }
         }
         evictEldest(dedupedCats, MAX_CACHED_CATEGORIES);
         JsonArray catsArr = new JsonArray();

         for (CachedCategoryEntry catEntry : dedupedCats.values()) {
            JsonObject obj = new JsonObject();
            obj.addProperty("key", catEntry.key);
            JsonObject valObj = new JsonObject();
            if (catEntry.value != null) {
               catEntry.value.forEach(valObj::addProperty);
            }
            obj.add("value", valObj);
            catsArr.add(obj);
         }

         root.add("categories", catsArr);
         writeJsonAtomically(RULES_FILE, root);
         Set<String> managers = deduped.values().stream().map((e) -> e.manager)
               .filter((m) -> m != null && !m.isBlank())
               .collect(Collectors.toCollection(LinkedHashSet::new));
         saveKnownManagers(managers);
      } catch (Exception ex) {
         LOGGER.error("Failed to save raw cache!", ex);
      }

   }

   public static RawCacheData loadRawCache() {
      if (!Files.exists(RULES_FILE, new LinkOption[0])) {
         // No cache yet: return an empty one instead of creating an empty
         // (invalid JSON) file that every later load would choke on.
         return new RawCacheData();
      }
      try {
         JsonObject root = readJsonObject(RULES_FILE);
         RawCacheData data = new RawCacheData();
         data.defaultsByServer = readDefaultsByServer(root);
         data.defaults = data.defaultsByServer.getOrDefault(currentServerId(),
               getString(root, "defaults", ""));

         Map<String, CachedCategoryEntry> cats = new LinkedHashMap<>();
         JsonArray catsArr = root.getAsJsonArray("categories");
         if (catsArr != null) {
            for (JsonElement el : catsArr) {
               JsonObject obj = el.getAsJsonObject();
               CachedCategoryEntry entry = new CachedCategoryEntry();
               entry.key = getString(obj, "key", null);
               if (entry.key == null) {
                  continue;
               }
               entry.value = new HashMap<>();
               JsonObject valObj = obj.getAsJsonObject("value");
               if (valObj != null) {
                  for (Map.Entry<String, JsonElement> e : valObj.entrySet()) {
                     if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
                        entry.value.put(e.getKey(), e.getValue().getAsString());
                     }
                  }
               }
               cats.remove(entry.key);
               cats.put(entry.key, entry);
            }
         }
         evictEldest(cats, MAX_CACHED_CATEGORIES);
         data.categories = new ArrayList<>(cats.values());

         Map<String, CachedRuleEntry> rules = new LinkedHashMap<>();
         JsonArray rulesArr = root.getAsJsonArray("rules");
         if (rulesArr != null) {
            for (JsonElement el : rulesArr) {
               JsonObject obj = el.getAsJsonObject();
               CachedRuleEntry entry = new CachedRuleEntry();
               entry.name = getString(obj, "name", null);
               if (entry.name == null || entry.name.isBlank()) {
                  continue;
               }
               entry.type = normalizeStoredType(getString(obj, "type", "String"));
               entry.description = getString(obj, "description", "");
               entry.defaultValue = getString(obj, "defaultValue", "");
               entry.isGamerule = getBool(obj, "isGamerule", false);
               entry.manager = getString(obj, "manager", "");
               entry.server = getString(obj, "server", "");
               entry.suggestions = new ArrayList<>();
               JsonArray suggs = obj.getAsJsonArray("suggestions");
               if (suggs != null) {
                  suggs.forEach((s) -> entry.suggestions.add(s.getAsString()));
               }
               entry.categories = new ArrayList<>();
               JsonArray entryCats = obj.getAsJsonArray("categories");
               if (entryCats != null) {
                  entryCats.forEach((c) -> entry.categories.add(c.getAsString()));
               }
               entry.localName = readLocaleMap(obj.get("localName"));
               entry.localDescription = readLocaleMap(obj.get("localDescription"));
               String key = compositeKey(entry.server, entry.manager, entry.name);
               rules.remove(key);
               rules.put(key, entry);
            }
         }
         evictEldest(rules, MAX_CACHED_RULES);
         data.rules = new ArrayList<>(rules.values());

         return data;
      } catch (Exception ex) {
         LOGGER.error("Failed to load raw cache!", ex);
         if (isCorruption(ex)) {
            if (backupCorrupt(RULES_FILE)) {
               // Corrupt file preserved aside; start from an empty cache.
               return new RawCacheData();
            }
            rawCacheCorruptUnbacked = true;
         }
         return null;
      }
   }

   private static Map<String, String> readLocaleMap(JsonElement el) {
      Map<String, String> map = new HashMap<>();
      if (el != null && el.isJsonObject()) {
         for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
            if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
               map.put(e.getKey(), e.getValue().getAsString());
            }
         }
      }
      return map;
   }

   public static void saveKnownManagers(Set<String> newManagers) {
      if (knownManagersCorruptUnbacked) {
         LOGGER.error("Refusing to save known managers: existing file is corrupt and could not be backed up");
         return;
      }
      try {
         Files.createDirectories(CACHE_DIR);
         Set<String> merged = new LinkedHashSet<>(loadKnownManagers());
         if (knownManagersCorruptUnbacked) {
            // loadKnownManagers() just found corruption it could not back up.
            LOGGER.error("Refusing to save known managers: existing file is corrupt and could not be backed up");
            return;
         }
         for (String m : newManagers) {
            if (m != null && !m.isBlank()) {
               merged.remove(m);
               merged.add(m);
            }
         }
         Iterator<String> it = merged.iterator();
         while (merged.size() > MAX_KNOWN_MANAGERS && it.hasNext()) {
            it.next();
            it.remove();
         }
         JsonArray arr = new JsonArray();
         for (String m : merged) {
            arr.add(m);
         }
         JsonObject root = new JsonObject();
         root.add("managers", arr);
         writeJsonAtomically(KNOWN_MANAGERS_FILE, root);
      } catch (Exception ex) {
         LOGGER.error("Failed to save known_managers.json", ex);
      }

   }

   public static List<String> loadKnownManagers() {
      if (!Files.exists(KNOWN_MANAGERS_FILE, new LinkOption[0])) {
         return List.of("carpet");
      }
      try {
         JsonObject root = readJsonObject(KNOWN_MANAGERS_FILE);
         if (root.has("managers") && root.get("managers").isJsonArray()) {
            Set<String> result = new LinkedHashSet<>();
            for (JsonElement el : root.getAsJsonArray("managers")) {
               if (el != null && el.isJsonPrimitive()) {
                  String val = el.getAsString();
                  if (val != null && !val.isBlank()) {
                     result.remove(val);
                     result.add(val);
                  }
               }
            }
            Iterator<String> it = result.iterator();
            while (result.size() > MAX_KNOWN_MANAGERS && it.hasNext()) {
               it.next();
               it.remove();
            }
            return result.isEmpty() ? List.of("carpet") : new ArrayList<>(result);
         } else {
            return List.of("carpet");
         }
      } catch (Exception ex) {
         LOGGER.warn("Failed to load known_managers.json: {}", ex.getMessage());
         if (isCorruption(ex) && !backupCorrupt(KNOWN_MANAGERS_FILE)) {
            knownManagersCorruptUnbacked = true;
         }
         return List.of("carpet");
      }
   }

   private static JsonArray serializeRules(List<RuleData> rules, Map<String, JsonObject> oldLocalNames,
         Map<String, JsonObject> oldLocalDescs, String currentLanguage, Map<RuleData, String> serverByRule) {
      JsonArray arr = new JsonArray();

      for (RuleData r : rules) {
         String server = serverByRule == null ? "" : serverByRule.getOrDefault(r, "");
         JsonObject obj = new JsonObject();
         obj.addProperty("name", r.name);
         obj.addProperty("type", normalizeTypeName(r.type));
         obj.addProperty("description", norm(r.description));
         obj.addProperty("defaultValue", norm(r.defaultValue));
         obj.addProperty("isGamerule", r.isGamerule);
         obj.addProperty("manager", norm(r.manager));
         obj.addProperty("server", server);
         obj.add("localName", mergeLocaleMap(findLocale(oldLocalNames, server, r.manager, r.name), currentLanguage, r.localName));
         obj.add("localDescription", mergeLocaleMap(findLocale(oldLocalDescs, server, r.manager, r.name), currentLanguage, r.localDescription));
         JsonArray suggs = new JsonArray();
         if (r.suggestions != null) {
            r.suggestions.forEach(suggs::add);
         }
         obj.add("suggestions", suggs);
         JsonArray cats = new JsonArray();

         if (r.categories != null) {
            for (Map.Entry<String, String> e : r.categories) {
               cats.add(e.getKey());
            }
         }

         obj.add("categories", cats);
         arr.add(obj);
      }

      return arr;
   }

   /** Exact (server, manager, name) locale map, else same rule on any server. */
   private static JsonObject findLocale(Map<String, JsonObject> locales, String server, String manager, String name) {
      JsonObject exact = locales.get(compositeKey(server, manager, name));
      if (exact != null) {
         return exact;
      }
      String suffix = '\0' + norm(manager) + '\0' + norm(name);
      for (Map.Entry<String, JsonObject> e : locales.entrySet()) {
         if (e.getKey().endsWith(suffix)) {
            return e.getValue();
         }
      }
      return null;
   }

   private static JsonArray serializeTopLevelCategories(Map<String, JsonObject> categoryValues) {
      JsonArray arr = new JsonArray();

      for (Map.Entry<String, JsonObject> entry : categoryValues.entrySet()) {
         JsonObject obj = new JsonObject();
         obj.addProperty("key", entry.getKey());
         obj.add("value", entry.getValue());
         arr.add(obj);
      }

      return arr;
   }

   private static List<RuleData> deserializeRules(JsonArray arr, Map<String, JsonObject> categoryValues,
         String currentLanguage, Map<RuleData, String> serverOut) {
      if (arr == null) {
         return List.of();
      } else {
         Map<String, RuleData> deduped = new LinkedHashMap<>();

         for (JsonElement el : arr) {
            JsonObject obj = el.getAsJsonObject();
            String name = getString(obj, "name", null);
            if (name == null || name.isBlank()) {
               continue;
            }
            String manager = getString(obj, "manager", "");
            String server = getString(obj, "server", "");
            String description = getString(obj, "description", "");
            String defaultValue = getString(obj, "defaultValue", "");
            String localName = resolveLocale(obj.get("localName"), currentLanguage, name);
            String localDescription = resolveLocale(obj.get("localDescription"), currentLanguage, description);
            RuleData rd = new RuleData(manager, name, localName,
                  RuleData.getRuleType(normalizeStoredType(getString(obj, "type", "String"))),
                  defaultValue, defaultValue, description, localDescription, List.of(), List.of());
            rd.isGamerule = getBool(obj, "isGamerule", false);
            List<String> suggs = new ArrayList<>();
            JsonArray suggsArr = obj.getAsJsonArray("suggestions");
            if (suggsArr != null) {
               suggsArr.forEach((s) -> suggs.add(s.getAsString()));
            }
            rd.suggestions = suggs;
            List<Map.Entry<String, String>> cats = new ArrayList<>();
            JsonArray catKeys = obj.getAsJsonArray("categories");
            if (catKeys != null) {
               catKeys.forEach((c) -> {
                  String key = c.getAsString();
                  JsonObject lm = categoryValues.get(key);
                  String localVal = lm != null ? resolveLocale(lm, currentLanguage, key) : key;
                  cats.add(Map.entry(key, localVal));
               });
            }

            rd.categories = cats;
            String key = compositeKey(server, manager, name);
            RuleData replaced = deduped.remove(key);
            if (replaced != null && serverOut != null) {
               serverOut.remove(replaced);
            }
            deduped.put(key, rd);
            if (serverOut != null) {
               serverOut.put(rd, server);
            }
         }
         evictEldest(deduped, MAX_CACHED_RULES);
         return new ArrayList<>(deduped.values());
      }
   }

   private static JsonObject mergeLocaleMap(JsonObject oldMap, String lang, String newValue) {
      JsonObject merged = new JsonObject();
      if (oldMap != null) {
         for (Map.Entry<String, JsonElement> e : oldMap.entrySet()) {
            merged.add(e.getKey(), e.getValue());
         }
      }

      if (newValue != null) {
         merged.addProperty(lang, newValue);
      }

      return merged;
   }

   private static String resolveLocale(JsonElement localeEl, String language, String fallback) {
      if (localeEl == null) {
         return fallback;
      } else if (localeEl.isJsonPrimitive()) {
         return localeEl.getAsString();
      } else if (!localeEl.isJsonObject()) {
         return fallback;
      } else {
         JsonObject map = localeEl.getAsJsonObject();
         if (map.has(language)) {
            return map.get(language).getAsString();
         } else {
            return !map.entrySet().isEmpty()
                  ? map.entrySet().iterator().next().getValue().getAsString() : fallback;
         }
      }
   }

   private static void extractLocaleMap(JsonObject ruleObj, String field, String compositeKey, Map<String, JsonObject> target) {
      JsonElement el = ruleObj.get(field);
      if (el != null) {
         if (el.isJsonObject()) {
            //? if <=1.17.1 {
            /*target.put(compositeKey, deepCopy(el.getAsJsonObject()));
            *///?} else {
            target.put(compositeKey, el.getAsJsonObject().deepCopy());
            //?}
         }

      }
   }

   //? if <=1.17.1 {
   /*private static JsonObject deepCopy(JsonObject jsonObject) {
      return GSON.fromJson(GSON.toJson(jsonObject), JsonObject.class);
   }
   *///?}

   private static String sanitize(String address) {
      return address.replaceAll("[^a-zA-Z0-9._\\-]", "_");
   }

   private static Path cacheFile(String serverAddress) {
      return CACHE_DIR.resolve(sanitize(serverAddress) + ".json");
   }

   static {
      CACHE_DIR = FabricLoader.getInstance().getConfigDir().resolve(CarpetGUIConfigManager.CarpetGUI_DIR).resolve("cache");
      KNOWN_MANAGERS_FILE = CACHE_DIR.resolve("known_managers.json");
      RULES_FILE = CACHE_DIR.resolve("base_cache.json");
   }

   public static record CacheResult(List<RuleData> rules, String defaults) {
   }

   public static class RawCacheData {
      public List<CachedRuleEntry> rules = new ArrayList<>();
      public List<CachedCategoryEntry> categories = new ArrayList<>();
      public String defaults = "";
      public Map<String, String> defaultsByServer = new LinkedHashMap<>();
   }

   public static class CachedRuleEntry {
      public String name;
      public String type;
      public String description;
      public String defaultValue;
      public boolean isGamerule;
      public String manager;
      public String server;
      public List<String> suggestions;
      public List<String> categories;
      public Map<String, String> localName;
      public Map<String, String> localDescription;

      public RuleData toRuleData(String lang, List<CachedCategoryEntry> knowCategories) {
         RuleData rule = new RuleData();
         rule.name = this.name;
         rule.manager = this.manager;
         rule.defaultValue = this.defaultValue;
         rule.isGamerule = this.isGamerule;
         rule.suggestions = this.suggestions == null ? List.of() : this.suggestions;
         rule.type = RuleData.getRuleType(normalizeStoredType(this.type));
         rule.description = this.description;
         rule.localName = this.localName == null ? this.name
               : this.localName.getOrDefault(lang, this.name);
         rule.localDescription = this.localDescription == null ? this.description
               : this.localDescription.getOrDefault(lang, this.description);
         Map<String, String> catValueMap = knowCategories == null ? Map.of()
               : knowCategories.stream()
                     .filter((c) -> c.key != null)
                     .collect(Collectors.toMap((c) -> c.key,
                           (c) -> c.value == null ? c.key : c.value.getOrDefault(lang, c.key),
                           (a, b) -> b));
         rule.categories = this.categories == null ? List.of()
               : this.categories.stream()
                     .map((key) -> Map.entry(key, catValueMap.getOrDefault(key, key)))
                     .collect(Collectors.toList());
         return rule;
      }
   }

   public static class CachedCategoryEntry {
      public String key;
      public Map<String, String> value = new HashMap<>();
   }
}
