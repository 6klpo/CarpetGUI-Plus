package ml.mypals.carpetgui.ruleStack;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ml.mypals.carpetgui.CarpetGUI;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public class PrefabManager {
   private static final String SAVE_FILENAME = "rulestackaddon_prefabs.json";
   private static final String DEFAULT_PREFAB = "default";
   private final MinecraftServer server;
   private final Path saveFile;
   private String activeName;
   private final Map<String, Prefab> prefabs = new LinkedHashMap();
   private Map<String, RuleValueSnapshot> committedSnapshot = new LinkedHashMap();
   // Set when the save file was corrupt AND could not be backed up: saving is
   // then blocked so the (possibly recoverable) file is never overwritten.
   private boolean saveBlocked = false;

   public PrefabManager(MinecraftServer server) {
      this.server = server;
      this.saveFile = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("rulestackaddon_prefabs.json");
   }

   public void init() {
      if (!this.load()) {
         // load() has already backed up any corrupt file (or blocked saving
         // if the backup failed), so resetting to default here cannot
         // destroy the old data.
         this.committedSnapshot = SettingsWatcher.makeDefaultSnapshot();
         this.prefabs.clear();
         this.prefabs.put("default", new Prefab("default", this.committedSnapshot));
         this.activeName = "default";
         this.save();
      }

   }

   public PushResult push(String message) {
      Map<String, RuleValueSnapshot> live = SettingsWatcher.takeSnapshot();
      List<RuleChange> changes = this.diff(this.committedSnapshot, live);
      Prefab active = this.getActivePrefab();
      if (!changes.isEmpty()) {
         active.clearFuture();
         RuleLayer layer = new RuleLayer(active.nextId(), message, System.currentTimeMillis(), changes);
         active.pushLayer(layer);
         this.committedSnapshot = new LinkedHashMap(live);
         this.save();
         return new PushResult(layer, false);
      } else if (!active.hasFuture()) {
         return null;
      } else {
         RuleLayer future = active.popFuture();
         CommandSourceStack src = this.server.createCommandSourceStack();

         for(RuleChange c : future.getChanges()) {
            SettingsWatcher.applyRule(c.ruleKey(), c.newSnapshot(), src);
         }

         active.pushLayer(future);
         this.committedSnapshot = SettingsWatcher.takeSnapshot();
         this.save();
         return new PushResult(future, true);
      }
   }

   public RuleLayer pop() {
      Prefab active = this.getActivePrefab();
      if (active.isEmpty()) {
         return null;
      } else {
         RuleLayer layer = active.popLayer();
         active.pushFuture(layer);
         CommandSourceStack src = this.server.createCommandSourceStack();

         for(RuleChange c : layer.getChanges()) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         this.committedSnapshot = SettingsWatcher.takeSnapshot();
         this.save();
         return layer;
      }
   }

   /**
    * Discard-all: revert EVERYTHING back to the active prefab's baseline and
    * clear its history (layers + future).
    *
    * Order matters. Live state = baseline + committed layers (bottom..top)
    * + pending changes (live vs committedSnapshot). Reverting must therefore
    * run in exact reverse: FIRST the pending changes (live -> committed),
    * THEN the committed layers from top to bottom (each layer's
    * previousSnapshot). The old order (layers first, pending last) let a
    * pending change's previousSnapshot -- the committed value -- overwrite
    * the baseline value for any rule touched by both, so discard never
    * actually reached the baseline.
    */
   public RuleLayer discardAll() {
      Prefab active = this.getActivePrefab();
      CommandSourceStack src = this.server.createCommandSourceStack();
      List<RuleChange> all = new ArrayList<>();
      // 1) pending first: live -> committed
      all.addAll(this.getPendingChanges());
      // 2) then committed layers top-down: committed -> baseline
      List<RuleLayer> layers = active.getLayers();
      for (int i = layers.size() - 1; i >= 0; --i) {
         all.addAll(layers.get(i).getChanges());
      }
      if (all.isEmpty() && active.isEmpty() && !active.hasFuture()) {
         return null;
      }
      for (RuleChange c : all) {
         SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
      }
      active.clearLayers();
      active.clearFuture();
      // Committed state is now whatever actually went live (the baseline,
      // for every rule that applied cleanly) -- not an assumed default
      // snapshot, which would be wrong for a forked prefab whose baseline
      // is not the defaults.
      this.committedSnapshot = SettingsWatcher.takeSnapshot();
      this.save();
      return new RuleLayer(-1, "", -1L, all);
   }

   public RuleLayer popAllWithoutSave() {
      Prefab active = this.getActivePrefab();
      CommandSourceStack src = this.server.createCommandSourceStack();
      List<RuleChange> pending = this.getPendingChanges();
      if (!pending.isEmpty()) {
         for(RuleChange c : pending) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         this.committedSnapshot = SettingsWatcher.takeSnapshot();
         this.save();
         return new RuleLayer(-1, "", -1L, pending);
      } else if (active.isEmpty()) {
         return null;
      } else {
         RuleLayer layer = active.popLayer();

         for(RuleChange c : layer.getChanges()) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         this.committedSnapshot = SettingsWatcher.takeSnapshot();
         this.save();
         return layer;
      }
   }

   public Prefab createPrefab(String name, boolean newOne) {
      Prefab p = new Prefab(name, newOne ? SettingsWatcher.makeDefaultSnapshot() : SettingsWatcher.takeSnapshot());
      this.prefabs.put(name, p);
      this.save();
      return p;
   }

   public boolean deletePrefab(String name) {
      if (!name.equals(this.activeName) && this.prefabs.containsKey(name)) {
         this.prefabs.remove(name);
         this.save();
         return true;
      } else {
         return false;
      }
   }

   public SwitchResult switchPrefab(String targetName) {
      if (!this.prefabs.containsKey(targetName)) {
         return PrefabManager.SwitchResult.NOT_FOUND;
      } else if (targetName.equals(this.activeName)) {
         return PrefabManager.SwitchResult.ALREADY_ACTIVE;
      } else {
         Map<String, RuleValueSnapshot> live = SettingsWatcher.takeSnapshot();
         boolean dirty = !this.diff(this.committedSnapshot, live).isEmpty();
         Map<String, RuleValueSnapshot> target = ((Prefab)this.prefabs.get(targetName)).resolvedState();
         CommandSourceStack src = this.server.createCommandSourceStack();
         target.forEach((key, snap) -> {
            RuleValueSnapshot current = (RuleValueSnapshot)live.get(key);
            if (!snap.equals(current)) {
               SettingsWatcher.applyRule(key, snap, src);
            }

         });
         this.activeName = targetName;
         this.committedSnapshot = SettingsWatcher.takeSnapshot();
         this.save();
         return dirty ? PrefabManager.SwitchResult.SUCCESS_DIRTY : PrefabManager.SwitchResult.SUCCESS;
      }
   }

   /**
    * Selective undo of pending changes: revert exactly {@code targets} to
    * their previous (committed) values and drop only those from the pending
    * set. committedSnapshot is updated per undone key only -- taking a fresh
    * live snapshot here (the old commitSnapshot()) would silently absorb
    * every other still-pending change into the committed state, so they
    * could no longer be pushed or undone.
    */
   public void undoPendingChanges(List<RuleChange> targets, CommandSourceStack src) {
      for (RuleChange c : targets) {
         SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         this.committedSnapshot.put(c.ruleKey(), c.previousSnapshot());
      }
      this.save();
   }

   public List<RuleChange> getPendingChanges() {
      return this.diff(this.committedSnapshot, SettingsWatcher.takeSnapshot());
   }

   public Prefab getActivePrefab() {
      return (Prefab)this.prefabs.get(this.activeName);
   }

   public String getActiveName() {
      return this.activeName;
   }

   public Collection<Prefab> getAllPrefabs() {
      return Collections.unmodifiableCollection(this.prefabs.values());
   }

   public Prefab getPrefab(String n) {
      return (Prefab)this.prefabs.get(n);
   }

   public boolean hasPrefab(String n) {
      return this.prefabs.containsKey(n);
   }

   private List<RuleChange> diff(Map<String, RuleValueSnapshot> base, Map<String, RuleValueSnapshot> current) {
      List<RuleChange> changes = new ArrayList();
      Set<String> keys = new LinkedHashSet();
      keys.addAll(base.keySet());
      keys.addAll(current.keySet());

      for(String key : keys) {
         RuleValueSnapshot before = (RuleValueSnapshot)base.getOrDefault(key, new RuleValueSnapshot("", false));
         RuleValueSnapshot after = (RuleValueSnapshot)current.getOrDefault(key, new RuleValueSnapshot("", false));
         if (!before.equals(after)) {
            changes.add(new RuleChange(key, before, after));
         }
      }

      return changes;
   }

   private void save() {
      if (this.saveBlocked) {
         CarpetGUI.LOGGER.error("[RuleStack] Save blocked: previous save file was corrupt and could not be backed up; refusing to overwrite {}", this.saveFile);
         return;
      }
      Path tmp = null;
      try {
         Files.createDirectories(this.saveFile.getParent());
         JsonObject root = new JsonObject();
         root.addProperty("active", this.activeName);
         JsonObject snap = new JsonObject();
         this.committedSnapshot.forEach((k, v) -> snap.add(k, v.toJson()));
         root.add("committedSnapshot", snap);
         JsonArray arr = new JsonArray();
         this.prefabs.values().forEach((p) -> arr.add(p.toJson()));
         root.add("prefabs", arr);
         // Atomic write: tmp file in the same directory + move, so a crash
         // mid-write cannot truncate the only copy of the prefabs.
         tmp = Files.createTempFile(this.saveFile.getParent(), this.saveFile.getFileName().toString(), ".tmp");
         Files.writeString(tmp, (new GsonBuilder()).setPrettyPrinting().create().toJson(root));
         try {
            Files.move(tmp, this.saveFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, this.saveFile, StandardCopyOption.REPLACE_EXISTING);
         }
         tmp = null;
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("[RuleStack] Save failed: {}", e.getMessage());
      } finally {
         if (tmp != null) {
            try {
               Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
         }
      }

   }

   /**
    * Move a corrupt save file aside as {@code <name>.corrupt-<timestamp>}
    * before it is reset to default. Returns false (and blocks future saves)
    * if the backup itself fails, so the original bytes are never destroyed.
    */
   private boolean backupCorruptFile() {
      if (!Files.exists(this.saveFile, new LinkOption[0])) {
         return true;
      }
      Path backup = this.saveFile.resolveSibling(
            this.saveFile.getFileName().toString() + ".corrupt-" + System.currentTimeMillis());
      try {
         Files.move(this.saveFile, backup);
         CarpetGUI.LOGGER.error("[RuleStack] Save file was corrupt; backed up to {} and resetting to default", backup);
         return true;
      } catch (IOException e) {
         CarpetGUI.LOGGER.error("[RuleStack] Save file was corrupt and backup to {} failed ({}); saving is blocked to avoid destroying it", backup, e.getMessage());
         this.saveBlocked = true;
         return false;
      }
   }

   private boolean load() {
      if (!Files.exists(this.saveFile, new LinkOption[0])) {
         return false;
      } else {
         try {
            //? if <=1.17.1 {
            /*JsonParser jsonParser = new JsonParser();
            JsonObject root = jsonParser.parse(Files.readString(this.saveFile)).getAsJsonObject();
            *///?} else {
            JsonObject root = JsonParser.parseString(Files.readString(this.saveFile)).getAsJsonObject();
             //?}

            // Parse into locals first: a half-parsed file must not leave
            // half-loaded state behind for init() to build on.
            String loadedActive = root.get("active").getAsString();
            Map<String, RuleValueSnapshot> loadedSnapshot = new LinkedHashMap();
            root.getAsJsonObject("committedSnapshot").entrySet().forEach((ex) -> loadedSnapshot.put((String)ex.getKey(), RuleValueSnapshot.fromJson(((JsonElement)ex.getValue()).getAsJsonObject())));
            Map<String, Prefab> loadedPrefabs = new LinkedHashMap();
            root.getAsJsonArray("prefabs").forEach((el) -> {
               Prefab p = Prefab.fromJson(el.getAsJsonObject());
               loadedPrefabs.put(p.getName(), p);
            });
            if (loadedPrefabs.isEmpty() || !loadedPrefabs.containsKey(loadedActive)) {
               throw new IllegalStateException("active prefab '" + loadedActive + "' not present in save file");
            }
            this.activeName = loadedActive;
            this.committedSnapshot = loadedSnapshot;
            this.prefabs.clear();
            this.prefabs.putAll(loadedPrefabs);
            return true;
         } catch (Exception e) {
            CarpetGUI.LOGGER.error("[RuleStack] Load failed: {}", e.getMessage());
            // Never let init()'s default reset overwrite the corrupt file:
            // back it up first (or block saving if that fails).
            this.backupCorruptFile();
            return false;
         }
      }
   }

   public static record PushResult(RuleLayer layer, boolean wasRedo) {
   }

   public static enum SwitchResult {
      SUCCESS,
      SUCCESS_DIRTY,
      NOT_FOUND,
      ALREADY_ACTIVE;

      private static SwitchResult[] $values() {
         return new SwitchResult[]{SUCCESS, SUCCESS_DIRTY, NOT_FOUND, ALREADY_ACTIVE};
      }
   }
}
