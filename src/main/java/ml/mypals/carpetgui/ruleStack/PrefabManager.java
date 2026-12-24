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
import java.util.Comparator;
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
   /**
    * Most history entries sent in one sync. History itself is append-only
    * and persisted in full; only the wire copy is capped (most recent
    * first-class) so a huge history cannot blow up / break the sync packet.
    * The full count travels with each entry so the screen can say when it
    * is showing a truncated tail. Proper paging needs a payload change.
    */
   static final int MAX_SYNC_HISTORY = 2000;
   private final MinecraftServer server;
   private final Path saveFile;
   private String activeName;
   private final Map<String, Prefab> prefabs = new LinkedHashMap();
   private Map<String, RuleValueSnapshot> committedSnapshot = new LinkedHashMap();
   /**
    * Append-only record of every observed rule transition, across prefabs.
    * Separate from the layer stacks on purpose: popping, discarding,
    * switching prefab or invalidating redo frames must never erase the
    * record of what happened (that was the "only the latest change is
    * shown, earlier ones vanished" bug -- the page only ever displayed the
    * pending net diff plus whatever layers had not been popped/cleared).
    */
   private final List<RuleHistoryEntry> history = new ArrayList();
   private long historySeq = 0L;
   /**
    * Last live state history was reconciled against. Diffing live state
    * against this (instead of only against the committed snapshot) is what
    * turns "net pending diff" into one entry per observed change: changing
    * a rule twice, or back to its committed value, appends entries instead
    * of overwriting / erasing the pending record. Persisted so changes
    * made before a restart are neither lost nor re-recorded after it.
    * Note there is no live rule-change event hook in this package, so a
    * change is recorded when RuleStack next observes live state (opening
    * the record page, push/pop/undo/discard/switch, status/diff) -- several
    * changes to the same rule between two observations still collapse into
    * the single net transition between those observations.
    */
   private Map<String, RuleValueSnapshot> lastObservedSnapshot = new LinkedHashMap();
   private List<RuleLayer> cachedSyncHistory = null;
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
         this.lastObservedSnapshot = new LinkedHashMap(this.committedSnapshot);
         this.history.clear();
         this.historySeq = 0L;
         this.cachedSyncHistory = null;
         this.prefabs.clear();
         this.prefabs.put("default", new Prefab("default", this.committedSnapshot));
         this.activeName = "default";
         this.attachHistorySuppliers();
         this.save();
      }

   }

   private void attachHistorySuppliers() {
      this.prefabs.values().forEach((p) -> p.setHistorySupplier(this::historyLayersForSync));
   }

   /** Full append-only history, oldest first. Never shrinks. */
   public List<RuleHistoryEntry> getHistory() {
      return Collections.unmodifiableList(this.history);
   }

   private List<RuleLayer> historyLayersForSync() {
      if (this.cachedSyncHistory == null) {
         int total = this.history.size();
         int from = Math.max(0, total - MAX_SYNC_HISTORY);
         List<RuleLayer> layers = new ArrayList(total - from);
         for (int i = from; i < total; ++i) {
            layers.add(this.history.get(i).toSyncLayer(total));
         }
         this.cachedSyncHistory = Collections.unmodifiableList(layers);
      }
      return this.cachedSyncHistory;
   }

   private void appendHistory(List<RuleChange> changes, RuleHistoryEntry.Source source,
                              String prefabName, String detail) {
      if (changes.isEmpty()) {
         return;
      }
      long now = System.currentTimeMillis();
      for (RuleChange c : changes) {
         this.history.add(new RuleHistoryEntry(++this.historySeq, now, prefabName,
               c.ruleKey(), c.previousSnapshot(), c.newSnapshot(), source, detail, false, 0L));
      }
      this.cachedSyncHistory = null;
   }

   /**
    * Record every transition between the last observed live state and now
    * as MANUAL entries, then reconcile. Called at the start of every
    * operation that reads or changes live rules, so a manual change is in
    * history (and saved) before any rollback/switch can overwrite it.
    * Returns the live snapshot.
    */
   private Map<String, RuleValueSnapshot> observeLiveChanges() {
      Map<String, RuleValueSnapshot> live = SettingsWatcher.takeSnapshot();
      if (this.activeName == null || this.lastObservedSnapshot.isEmpty()) {
         // Not initialised yet / first observation after a fresh start:
         // adopt live state as the baseline instead of recording every
         // rule as a change from "".
         this.lastObservedSnapshot = new LinkedHashMap(live);
         return live;
      }
      List<RuleChange> changes = this.diff(this.lastObservedSnapshot, live);
      this.lastObservedSnapshot = new LinkedHashMap(live);
      if (!changes.isEmpty()) {
         this.appendHistory(changes, RuleHistoryEntry.Source.MANUAL, this.activeName, "");
         this.save();
      }
      return live;
   }

   /**
    * After an internal operation applied rule values: record the actual
    * live transition (before -> after, so rules that failed to apply are
    * not recorded as changed), reconcile lastObserved, and for rollbacks /
    * redos update the undone flags. Caller saves.
    */
   private void recordInternalTransition(Map<String, RuleValueSnapshot> before,
                                         Map<String, RuleValueSnapshot> after,
                                         RuleHistoryEntry.Source source,
                                         String prefabName, String detail) {
      List<RuleChange> changes = this.diff(before, after);
      int appendedFrom = this.history.size();
      this.appendHistory(changes, source, prefabName, detail);
      this.lastObservedSnapshot = new LinkedHashMap(after);
      if (source == RuleHistoryEntry.Source.ROLLBACK) {
         this.markUndoneForRollback(changes, appendedFrom);
      } else if (source == RuleHistoryEntry.Source.REDO) {
         this.clearUndoneForRedo(changes, appendedFrom);
      }
      if (!changes.isEmpty()) {
         this.cachedSyncHistory = null;
      }
   }

   /**
    * Mark the entries a rollback reverted as undone (they stay in history).
    * Walk backwards per rule, marking entries until reaching one whose
    * resulting value already equals the rollback target -- everything
    * after that point contributed to the state being reverted, including
    * a chain like 0->1, 1->2 undone back to 0. Already-undone entries are
    * skipped over (a redo may have re-activated an older entry past them).
    */
   private void markUndoneForRollback(List<RuleChange> rollbacks, int appendedFrom) {
      long now = System.currentTimeMillis();
      for (RuleChange c : rollbacks) {
         for (int i = appendedFrom - 1; i >= 0; --i) {
            RuleHistoryEntry e = this.history.get(i);
            if (!e.getRuleKey().equals(c.ruleKey()) || e.isUndone()) {
               continue;
            }
            if (e.getNewSnapshot().equals(c.newSnapshot())) {
               break;
            }
            if (e.getSource() != RuleHistoryEntry.Source.ROLLBACK) {
               e.markUndone(now);
            }
         }
      }
   }

   /**
    * Redo re-applies a popped layer: clear the undone flag on the entries
    * it brings back, and mark the rollback entry itself undone (it is the
    * thing being undone now). Both records stay in history.
    */
   private void clearUndoneForRedo(List<RuleChange> redos, int appendedFrom) {
      long now = System.currentTimeMillis();
      for (RuleChange c : redos) {
         for (int i = appendedFrom - 1; i >= 0; --i) {
            RuleHistoryEntry e = this.history.get(i);
            if (!e.getRuleKey().equals(c.ruleKey())) {
               continue;
            }
            if (e.getSource() == RuleHistoryEntry.Source.ROLLBACK) {
               if (!e.isUndone()
                     && e.getPreviousSnapshot().equals(c.newSnapshot())
                     && e.getNewSnapshot().equals(c.previousSnapshot())) {
                  e.markUndone(now);
               }
               continue;
            }
            if (e.isUndone()) {
               e.clearUndone();
               if (e.getPreviousSnapshot().equals(c.previousSnapshot())) {
                  break;
               }
            } else if (e.getNewSnapshot().equals(c.previousSnapshot())) {
               break;
            }
         }
      }
   }

   public PushResult push(String message) {
      Map<String, RuleValueSnapshot> live = this.observeLiveChanges();
      List<RuleChange> changes = this.diff(this.committedSnapshot, live);
      Prefab active = this.rawActivePrefab();
      if (!changes.isEmpty()) {
         // Invalidating redo frames only drops redoability; their history
         // entries (and undone marks) are retained.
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
         Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
         this.recordInternalTransition(live, after, RuleHistoryEntry.Source.REDO,
               this.activeName, "#" + future.getId());
         this.committedSnapshot = after;
         this.save();
         return new PushResult(future, true);
      }
   }

   public RuleLayer pop() {
      Map<String, RuleValueSnapshot> before = this.observeLiveChanges();
      Prefab active = this.rawActivePrefab();
      if (active.isEmpty()) {
         return null;
      } else {
         RuleLayer layer = active.popLayer();
         active.pushFuture(layer);
         CommandSourceStack src = this.server.createCommandSourceStack();

         for(RuleChange c : layer.getChanges()) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
         this.recordInternalTransition(before, after, RuleHistoryEntry.Source.ROLLBACK,
               this.activeName, "#" + layer.getId());
         this.committedSnapshot = after;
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
    *
    * Clearing layers/future here only resets the committed stack; the
    * append-only history keeps every entry, with the reverted ones marked
    * undone and one ROLLBACK entry per rule actually changed.
    */
   public RuleLayer discardAll() {
      Map<String, RuleValueSnapshot> before = this.observeLiveChanges();
      Prefab active = this.rawActivePrefab();
      CommandSourceStack src = this.server.createCommandSourceStack();
      List<RuleChange> all = new ArrayList<>();
      // 1) pending first: live -> committed
      all.addAll(this.diff(this.committedSnapshot, before));
      // 2) then committed layers top-down: committed -> baseline
      List<RuleLayer> layers = active.getRealLayers();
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
      Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
      this.recordInternalTransition(before, after, RuleHistoryEntry.Source.ROLLBACK,
            this.activeName, "");
      this.committedSnapshot = after;
      this.save();
      return new RuleLayer(-1, "", -1L, all);
   }

   public RuleLayer popAllWithoutSave() {
      Map<String, RuleValueSnapshot> before = this.observeLiveChanges();
      Prefab active = this.rawActivePrefab();
      CommandSourceStack src = this.server.createCommandSourceStack();
      List<RuleChange> pending = this.diff(this.committedSnapshot, before);
      if (!pending.isEmpty()) {
         for(RuleChange c : pending) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
         this.recordInternalTransition(before, after, RuleHistoryEntry.Source.ROLLBACK,
               this.activeName, "");
         this.committedSnapshot = after;
         this.save();
         return new RuleLayer(-1, "", -1L, pending);
      } else if (active.isEmpty()) {
         return null;
      } else {
         RuleLayer layer = active.popLayer();

         for(RuleChange c : layer.getChanges()) {
            SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         }

         Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
         this.recordInternalTransition(before, after, RuleHistoryEntry.Source.ROLLBACK,
               this.activeName, "#" + layer.getId());
         this.committedSnapshot = after;
         this.save();
         return layer;
      }
   }

   public Prefab createPrefab(String name, boolean newOne) {
      // Record any not-yet-observed manual changes under the prefab that
      // was active while they were made, before the new prefab exists.
      this.observeLiveChanges();
      Prefab p = new Prefab(name, newOne ? SettingsWatcher.makeDefaultSnapshot() : SettingsWatcher.takeSnapshot());
      p.setHistorySupplier(this::historyLayersForSync);
      this.prefabs.put(name, p);
      this.save();
      return p;
   }

   public boolean deletePrefab(String name) {
      this.observeLiveChanges();
      if (!name.equals(this.activeName) && this.prefabs.containsKey(name)) {
         // Deleting a prefab does not delete its history entries; they keep
         // the prefab name they were recorded under.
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
         // Pending manual changes are recorded first, so overwriting them
         // with the target prefab no longer erases them from the record.
         Map<String, RuleValueSnapshot> live = this.observeLiveChanges();
         boolean dirty = !this.diff(this.committedSnapshot, live).isEmpty();
         Map<String, RuleValueSnapshot> target = ((Prefab)this.prefabs.get(targetName)).resolvedState();
         CommandSourceStack src = this.server.createCommandSourceStack();
         target.forEach((key, snap) -> {
            RuleValueSnapshot current = (RuleValueSnapshot)live.get(key);
            if (!snap.equals(current)) {
               SettingsWatcher.applyRule(key, snap, src);
            }

         });
         String previousName = this.activeName;
         this.activeName = targetName;
         Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
         this.recordInternalTransition(live, after, RuleHistoryEntry.Source.PREFAB,
               targetName, previousName + " -> " + targetName);
         this.committedSnapshot = after;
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
    *
    * History-wise the undone rules get a ROLLBACK entry and their original
    * entries are marked undone; other pending rules' entries are untouched.
    */
   public void undoPendingChanges(List<RuleChange> targets, CommandSourceStack src) {
      Map<String, RuleValueSnapshot> before = this.observeLiveChanges();
      for (RuleChange c : targets) {
         SettingsWatcher.applyRule(c.ruleKey(), c.previousSnapshot(), src);
         this.committedSnapshot.put(c.ruleKey(), c.previousSnapshot());
      }
      Map<String, RuleValueSnapshot> after = SettingsWatcher.takeSnapshot();
      this.recordInternalTransition(before, after, RuleHistoryEntry.Source.ROLLBACK,
            this.activeName, "");
      this.save();
   }

   public List<RuleChange> getPendingChanges() {
      // Observing here is what records manual changes into history when
      // the record page (or diff/status) is opened.
      Map<String, RuleValueSnapshot> live = this.observeLiveChanges();
      return this.diff(this.committedSnapshot, live);
   }

   private Prefab rawActivePrefab() {
      return (Prefab)this.prefabs.get(this.activeName);
   }

   public Prefab getActivePrefab() {
      // The sync handler reads the active prefab's layers (which include
      // the history tail) before it asks for pending changes, so live
      // changes must be observed/recorded here first or the newest manual
      // change would be missing from that sync's history.
      if (this.activeName != null && this.prefabs.containsKey(this.activeName)) {
         this.observeLiveChanges();
      }
      return this.rawActivePrefab();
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
         JsonObject observed = new JsonObject();
         this.lastObservedSnapshot.forEach((k, v) -> observed.add(k, v.toJson()));
         root.add("lastObservedSnapshot", observed);
         root.addProperty("historySeq", this.historySeq);
         JsonArray hist = new JsonArray();
         this.history.forEach((e) -> hist.add(e.toJson()));
         root.add("history", hist);
         JsonArray arr = new JsonArray();
         this.prefabs.values().forEach((p) -> arr.add(p.toJson()));
         root.add("prefabs", arr);
         // Atomic write: tmp file in the same directory + move, so a crash
         // mid-write cannot truncate the only copy of the prefabs/history.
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

   /**
    * Migration for saves written before append-only history existed:
    * rebuild history from the layers/future layers still present (future
    * layers are the popped/undone ones, so their entries start marked
    * undone). Pending changes are not in the file; they are recorded as
    * MANUAL on first observation because lastObserved starts at the
    * committed snapshot. Changes that were already popped-and-cleared or
    * discarded before this version are unrecoverable -- that loss is the
    * bug being fixed, it cannot be undone retroactively.
    */
   private static List<RuleHistoryEntry> backfillHistory(Map<String, Prefab> loadedPrefabs, long[] seqOut) {
      record BackfillItem(long timestamp, String prefabName, RuleLayer layer, boolean future) {
      }
      List<BackfillItem> items = new ArrayList();
      loadedPrefabs.values().forEach((p) -> {
         p.getRealLayers().forEach((l) -> items.add(new BackfillItem(l.getTimestamp(), p.getName(), l, false)));
         p.getFutureLayers().forEach((l) -> items.add(new BackfillItem(l.getTimestamp(), p.getName(), l, true)));
      });
      items.sort(Comparator.comparingLong(BackfillItem::timestamp)
            .thenComparingInt((i) -> i.layer().getId()));
      List<RuleHistoryEntry> result = new ArrayList();
      long seq = 0L;
      for (BackfillItem item : items) {
         String detail = "#" + item.layer().getId()
               + (item.layer().getMessage().isEmpty() ? "" : " " + item.layer().getMessage());
         for (RuleChange c : item.layer().getChanges()) {
            result.add(new RuleHistoryEntry(++seq, item.timestamp(), item.prefabName(),
                  c.ruleKey(), c.previousSnapshot(), c.newSnapshot(),
                  RuleHistoryEntry.Source.MANUAL, detail, item.future(), 0L));
         }
      }
      seqOut[0] = seq;
      return result;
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
            // History / lastObserved are additive: old saves lack them and
            // get migrated instead of being treated as corrupt. Individual
            // bad history entries are skipped so one damaged record cannot
            // take the prefabs down with it.
            List<RuleHistoryEntry> loadedHistory = new ArrayList();
            long loadedSeq = 0L;
            if (root.has("history") && root.get("history").isJsonArray()) {
               for (JsonElement el : root.getAsJsonArray("history")) {
                  try {
                     RuleHistoryEntry e = RuleHistoryEntry.fromJson(el.getAsJsonObject());
                     loadedHistory.add(e);
                     loadedSeq = Math.max(loadedSeq, e.getSeq());
                  } catch (Exception entryError) {
                     CarpetGUI.LOGGER.warn("[RuleStack] Skipping unreadable history entry: {}", entryError.getMessage());
                  }
               }
               if (root.has("historySeq")) {
                  loadedSeq = Math.max(loadedSeq, root.get("historySeq").getAsLong());
               }
            } else {
               long[] seqOut = new long[1];
               loadedHistory = backfillHistory(loadedPrefabs, seqOut);
               loadedSeq = seqOut[0];
            }
            Map<String, RuleValueSnapshot> loadedObserved = new LinkedHashMap(loadedSnapshot);
            if (root.has("lastObservedSnapshot") && root.get("lastObservedSnapshot").isJsonObject()) {
               loadedObserved.clear();
               root.getAsJsonObject("lastObservedSnapshot").entrySet().forEach((ex) -> loadedObserved.put((String)ex.getKey(), RuleValueSnapshot.fromJson(((JsonElement)ex.getValue()).getAsJsonObject())));
            }
            this.activeName = loadedActive;
            this.committedSnapshot = loadedSnapshot;
            this.lastObservedSnapshot = loadedObserved;
            this.history.clear();
            this.history.addAll(loadedHistory);
            this.historySeq = loadedSeq;
            this.cachedSyncHistory = null;
            this.prefabs.clear();
            this.prefabs.putAll(loadedPrefabs);
            this.attachHistorySuppliers();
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
