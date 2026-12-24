package ml.mypals.carpetgui.ruleStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public class Prefab {
   private final String name;
   private final long createdAt;
   private final Map<String, RuleValueSnapshot> baseline;
   private final List<RuleLayer> layers;
   private final List<RuleLayer> futureLayers;
   private int layerCounter;
   // Transient, set by PrefabManager: append-only history encoded as
   // synthetic layers for the sync payload (see RuleHistoryEntry). Never
   // persisted as layers and never part of the committed state.
   private transient Supplier<List<RuleLayer>> historySupplier;

   public Prefab(String name, Map<String, RuleValueSnapshot> baseline) {
      this.name = name;
      this.createdAt = System.currentTimeMillis();
      this.baseline = new HashMap(baseline);
      this.layers = new ArrayList();
      this.futureLayers = new ArrayList();
      this.layerCounter = 0;
   }

   Prefab(String name, long createdAt, Map<String, RuleValueSnapshot> baseline, List<RuleLayer> layers, List<RuleLayer> futureLayers, int counter) {
      this.name = name;
      this.createdAt = createdAt;
      this.baseline = baseline;
      this.layers = layers;
      this.futureLayers = futureLayers;
      this.layerCounter = counter;
   }

   public static Prefab fromJson(JsonObject o) {
      Map<String, RuleValueSnapshot> baseline = new HashMap();
      o.getAsJsonObject("baseline").entrySet().forEach((e) -> baseline.put((String)e.getKey(), RuleValueSnapshot.fromJson(((JsonElement)e.getValue()).getAsJsonObject())));
      List<RuleLayer> layers = new ArrayList();
      o.getAsJsonArray("layers").forEach((e) -> layers.add(RuleLayer.fromJson(e.getAsJsonObject())));
      List<RuleLayer> futureLayers = new ArrayList();
      if (o.has("futureLayers")) {
         o.getAsJsonArray("futureLayers").forEach((e) -> futureLayers.add(RuleLayer.fromJson(e.getAsJsonObject())));
      }

      return new Prefab(o.get("name").getAsString(), o.get("createdAt").getAsLong(), baseline, layers, futureLayers, o.get("counter").getAsInt());
   }

   public String getName() {
      return this.name;
   }

   public long getCreatedAt() {
      return this.createdAt;
   }

   public int getSize() {
      return this.layers.size();
   }

   public boolean isEmpty() {
      return this.layers.isEmpty();
   }

   void setHistorySupplier(Supplier<List<RuleLayer>> supplier) {
      this.historySupplier = supplier;
   }

   /**
    * Real committed layers only. Internal state logic (resolved state,
    * discard, commands) must use this, never {@link #getLayers()}.
    */
   public List<RuleLayer> getRealLayers() {
      return Collections.unmodifiableList(this.layers);
   }

   /**
    * Layers for display/sync: real committed layers followed by the
    * append-only history as synthetic layers (negative ids, see
    * {@link RuleHistoryEntry#SYNC_PREFIX}). The sync handler outside this
    * package sends exactly this list, which is how history reaches the
    * record page without a payload change. Consumers that need committed
    * state must use {@link #getRealLayers()} instead.
    */
   public List<RuleLayer> getLayers() {
      if (this.historySupplier == null) {
         return Collections.unmodifiableList(this.layers);
      }
      List<RuleLayer> history = this.historySupplier.get();
      if (history == null || history.isEmpty()) {
         return Collections.unmodifiableList(this.layers);
      }
      List<RuleLayer> merged = new ArrayList(this.layers.size() + history.size());
      merged.addAll(this.layers);
      merged.addAll(history);
      return Collections.unmodifiableList(merged);
   }

   public Map<String, RuleValueSnapshot> getBaseline() {
      return Collections.unmodifiableMap(this.baseline);
   }

   public RuleLayer peek() {
      return this.layers.isEmpty() ? null : (RuleLayer)this.layers.get(this.layers.size() - 1);
   }

   public int nextId() {
      return ++this.layerCounter;
   }

   public void pushLayer(RuleLayer layer) {
      this.layers.add(layer);
   }

   public RuleLayer popLayer() {
      return this.layers.isEmpty() ? null : (RuleLayer)this.layers.remove(this.layers.size() - 1);
   }

   public boolean hasFuture() {
      return !this.futureLayers.isEmpty();
   }

   public List<RuleLayer> getFutureLayers() {
      return Collections.unmodifiableList(this.futureLayers);
   }

   public void pushFuture(RuleLayer layer) {
      this.futureLayers.add(layer);
   }

   public RuleLayer popFuture() {
      return this.futureLayers.isEmpty() ? null : (RuleLayer)this.futureLayers.remove(this.futureLayers.size() - 1);
   }

   public void clearLayers() {
      this.layers.clear();
   }

   public void clearFuture() {
      this.futureLayers.clear();
   }

   public Map<String, RuleValueSnapshot> resolvedState() {
      Map<String, RuleValueSnapshot> state = new HashMap(this.baseline);

      for(RuleLayer layer : this.layers) {
         for(RuleChange c : layer.getChanges()) {
            state.put(c.ruleKey(), c.newSnapshot());
         }
      }

      return state;
   }

   public JsonObject toJson() {
      JsonObject o = new JsonObject();
      o.addProperty("name", this.name);
      o.addProperty("createdAt", this.createdAt);
      o.addProperty("counter", this.layerCounter);
      JsonObject bl = new JsonObject();
      this.baseline.forEach((k, v) -> bl.add(k, v.toJson()));
      o.add("baseline", bl);
      JsonArray arr = new JsonArray();
      this.layers.forEach((l) -> arr.add(l.toJson()));
      o.add("layers", arr);
      JsonArray future = new JsonArray();
      this.futureLayers.forEach((l) -> future.add(l.toJson()));
      o.add("futureLayers", future);
      return o;
   }
}
