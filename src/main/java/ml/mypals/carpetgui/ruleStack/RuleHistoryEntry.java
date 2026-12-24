package ml.mypals.carpetgui.ruleStack;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * One append-only record of a single rule value transition.
 *
 * <p>History is deliberately separate from the prefab layer stack: layers
 * describe the current committed state (and are popped / cleared by
 * rollback, discard and redo-invalidation), while history entries are never
 * removed. Undoing a change only flips {@link #undone} on the entries it
 * reverted and appends a new {@link Source#ROLLBACK} entry, so the record
 * page can always show what happened, in order.
 *
 * <p>Transport note: the sync payload (outside this package) only carries
 * prefab layers, so {@link PrefabManager} appends history entries to the
 * layer list it hands out as synthetic layers (negative id, message prefixed
 * with {@link #SYNC_PREFIX}). The client screen separates them back out by
 * id + prefix; real layer ids are always positive, so a user commit message
 * cannot forge a history entry. A dedicated history field in the payload
 * would be cleaner and would allow paging instead of the sync cap.
 */
public final class RuleHistoryEntry {

   public enum Source {
      /** Observed live change not caused by RuleStack itself. */
      MANUAL,
      /** Applied by switching prefab (scheme). */
      PREFAB,
      /** Applied by pop / selective undo / discard. */
      ROLLBACK,
      /** Re-applied by push redoing a popped layer. */
      REDO
   }

   /** Prefix of the synthetic-layer message encoding one history entry. */
   public static final String SYNC_PREFIX = "\u0001hist1|";

   private final long seq;
   private final long timestamp;
   private final String prefabName;
   private final String ruleKey;
   private final RuleValueSnapshot previousSnapshot;
   private final RuleValueSnapshot newSnapshot;
   private final Source source;
   private final String detail;
   private boolean undone;
   private long undoneAt;

   public RuleHistoryEntry(long seq, long timestamp, String prefabName, String ruleKey,
                           RuleValueSnapshot previousSnapshot, RuleValueSnapshot newSnapshot,
                           Source source, String detail, boolean undone, long undoneAt) {
      this.seq = seq;
      this.timestamp = timestamp;
      this.prefabName = prefabName == null ? "" : prefabName;
      this.ruleKey = ruleKey;
      this.previousSnapshot = previousSnapshot;
      this.newSnapshot = newSnapshot;
      this.source = source == null ? Source.MANUAL : source;
      this.detail = detail == null ? "" : detail;
      this.undone = undone;
      this.undoneAt = undoneAt;
   }

   public long getSeq() {
      return this.seq;
   }

   public long getTimestamp() {
      return this.timestamp;
   }

   public String getPrefabName() {
      return this.prefabName;
   }

   public String getRuleKey() {
      return this.ruleKey;
   }

   public RuleValueSnapshot getPreviousSnapshot() {
      return this.previousSnapshot;
   }

   public RuleValueSnapshot getNewSnapshot() {
      return this.newSnapshot;
   }

   public Source getSource() {
      return this.source;
   }

   public String getDetail() {
      return this.detail;
   }

   public boolean isUndone() {
      return this.undone;
   }

   public long getUndoneAt() {
      return this.undoneAt;
   }

   void markUndone(long when) {
      this.undone = true;
      this.undoneAt = when;
   }

   void clearUndone() {
      this.undone = false;
      this.undoneAt = 0L;
   }

   public JsonObject toJson() {
      JsonObject o = new JsonObject();
      o.addProperty("seq", this.seq);
      o.addProperty("ts", this.timestamp);
      o.addProperty("prefab", this.prefabName);
      o.addProperty("ruleKey", this.ruleKey);
      o.add("prev", this.previousSnapshot.toJson());
      o.add("next", this.newSnapshot.toJson());
      o.addProperty("source", this.source.name());
      o.addProperty("detail", this.detail);
      o.addProperty("undone", this.undone);
      o.addProperty("undoneAt", this.undoneAt);
      return o;
   }

   /** Tolerant reader: missing fields (older / partial entries) get defaults. */
   public static RuleHistoryEntry fromJson(JsonObject o) {
      Source source = Source.MANUAL;
      if (o.has("source") && !o.get("source").isJsonNull()) {
         try {
            source = Source.valueOf(o.get("source").getAsString());
         } catch (IllegalArgumentException ignored) {
            // Unknown source from a newer version: keep the entry as MANUAL
            // rather than dropping the record.
         }
      }
      return new RuleHistoryEntry(
            o.has("seq") ? o.get("seq").getAsLong() : 0L,
            o.has("ts") ? o.get("ts").getAsLong() : 0L,
            o.has("prefab") && !o.get("prefab").isJsonNull() ? o.get("prefab").getAsString() : "",
            o.get("ruleKey").getAsString(),
            RuleValueSnapshot.fromJson(o.getAsJsonObject("prev")),
            RuleValueSnapshot.fromJson(o.getAsJsonObject("next")),
            source,
            o.has("detail") && !o.get("detail").isJsonNull() ? o.get("detail").getAsString() : "",
            o.has("undone") && o.get("undone").getAsBoolean(),
            o.has("undoneAt") ? o.get("undoneAt").getAsLong() : 0L);
   }

   /**
    * Encode as a synthetic layer for the existing sync payload.
    * Message: {@code SYNC_PREFIX seq|source|undone|total|b64(prefab)|b64(detail)}
    * where {@code total} is the full persisted history size (the synced list
    * may be capped to the most recent entries). Id is {@code -(seq + 1)} so
    * it can never collide with a real (positive) layer id or the pending
    * sentinel {@code -1} used by the screen.
    */
   RuleLayer toSyncLayer(int total) {
      int id = this.seq >= Integer.MAX_VALUE - 1L ? Integer.MIN_VALUE : (int) -(this.seq + 1L);
      String message = SYNC_PREFIX + this.seq + "|" + this.source.name() + "|"
            + (this.undone ? "1" : "0") + "|" + total + "|"
            + encode(this.prefabName) + "|" + encode(this.detail);
      return new RuleLayer(id, message, this.timestamp,
            List.of(new RuleChange(this.ruleKey, this.previousSnapshot, this.newSnapshot)));
   }

   private static String encode(String s) {
      if (s == null || s.isEmpty()) {
         return "";
      }
      return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(s.getBytes(StandardCharsets.UTF_8));
   }
}
