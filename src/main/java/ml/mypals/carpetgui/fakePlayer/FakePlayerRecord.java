package ml.mypals.carpetgui.fakePlayer;

import com.google.gson.JsonObject;
import ml.mypals.carpetgui.network.server.FakePlayersSyncPayload;

/**
 * One recorded Carpet fake player in one world: where it was last seen and
 * when it last joined / left. Persisted as JSON inside the world folder, so
 * every save keeps its own list.
 */
public class FakePlayerRecord {
    public String name;
    public double x;
    public double y;
    public double z;
    public String dimension = "minecraft:overworld";
    public float yaw;
    public float pitch;
    public String gameMode = "survival";
    public long lastJoin;
    public long lastLeave;
    /**
     * True when this bot was created by a batch summon; such bots live in
     * the separate batch group in the GUI. Records written before grouping
     * existed have no such field and load as single (false). The flag is
     * set once at creation and never moved between groups afterwards.
     */
    public boolean batch;
    /** Batch group id ("" = single/manual). Old records load as "". */
    public String groupId = "";
    /** User remark, max 32 chars, "" = none. */
    public String remark = "";
    /** Care toggles (beta.11), all default off, persisted per bot. */
    public boolean careRestock;
    public boolean careToolProtect;
    public boolean careToolReplace;
    /** Spawn automatically when the world/server loads (beta.11), default off. */
    public boolean autoJoin;

    /** Bitmask for the sync payload: 1=restock, 2=tool protect, 4=tool replace. */
    public int careFlags() {
        return (careRestock ? 1 : 0) | (careToolProtect ? 2 : 0) | (careToolReplace ? 4 : 0);
    }

    public FakePlayerRecord(String name) {
        this.name = name;
    }

    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        obj.addProperty("name", name);
        obj.addProperty("x", x);
        obj.addProperty("y", y);
        obj.addProperty("z", z);
        obj.addProperty("dimension", dimension);
        obj.addProperty("yaw", yaw);
        obj.addProperty("pitch", pitch);
        obj.addProperty("gameMode", gameMode);
        obj.addProperty("lastJoin", lastJoin);
        obj.addProperty("lastLeave", lastLeave);
        obj.addProperty("batch", batch);
        obj.addProperty("groupId", groupId == null ? "" : groupId);
        obj.addProperty("remark", remark == null ? "" : remark);
        obj.addProperty("careRestock", careRestock);
        obj.addProperty("careToolProtect", careToolProtect);
        obj.addProperty("careToolReplace", careToolReplace);
        obj.addProperty("autoJoin", autoJoin);
        return obj;
    }

    public static FakePlayerRecord fromJson(JsonObject obj) {
        // A missing / non-string name makes the whole entry corrupt; the
        // caller skips such entries. Other fields fall back to defaults
        // instead of discarding an otherwise usable record.
        String name = getString(obj, "name", null);
        if (name == null) {
            throw new IllegalArgumentException("fake player record without a name");
        }
        FakePlayerRecord record = new FakePlayerRecord(name);
        record.x = getDouble(obj, "x");
        record.y = getDouble(obj, "y");
        record.z = getDouble(obj, "z");
        record.dimension = getString(obj, "dimension", record.dimension);
        record.yaw = (float) getDouble(obj, "yaw");
        record.pitch = (float) getDouble(obj, "pitch");
        record.gameMode = getString(obj, "gameMode", record.gameMode);
        record.lastJoin = getLong(obj, "lastJoin");
        record.lastLeave = getLong(obj, "lastLeave");
        record.batch = getBoolean(obj, "batch");
        record.groupId = getString(obj, "groupId", "");
        record.remark = getString(obj, "remark", "");
        record.careRestock = getBoolean(obj, "careRestock");
        record.careToolProtect = getBoolean(obj, "careToolProtect");
        record.careToolReplace = getBoolean(obj, "careToolReplace");
        record.autoJoin = getBoolean(obj, "autoJoin");
        return record;
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive()
                    ? obj.get(key).getAsString() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static double getDouble(JsonObject obj, String key) {
        try {
            return obj.has(key) ? obj.get(key).getAsDouble() : 0.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    private static boolean getBoolean(JsonObject obj, String key) {
        try {
            return obj.has(key) && obj.get(key).isJsonPrimitive()
                    && obj.get(key).getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private static long getLong(JsonObject obj, String key) {
        try {
            return obj.has(key) ? obj.get(key).getAsLong() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    public FakePlayersSyncPayload.BotInfo toBotInfo(boolean online) {
        return new FakePlayersSyncPayload.BotInfo(name, online, x, y, z, dimension,
                yaw, pitch, gameMode, lastJoin, lastLeave, batch,
                groupId == null ? "" : groupId, remark == null ? "" : remark,
                careFlags(), autoJoin);
    }
}
