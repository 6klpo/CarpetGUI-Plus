package ml.mypals.carpetgui.fakePlayer;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ml.mypals.carpetgui.CarpetGUI;
import ml.mypals.carpetgui.network.server.FakePlayerInventoryPayload;
import ml.mypals.carpetgui.network.server.FakePlayersSyncPayload;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
//? if >=1.21.11 {
import net.minecraft.server.permissions.Permissions;
//?}
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Server-side fake-player (Carpet bot) registry for one world.
 *
 * Records live in {@code <world>/data/carpetguiplus_fake_players.json}, so
 * singleplayer saves stay separate automatically. Spawning / killing goes
 * through Carpet's own {@code /player} command executed by the server, and
 * inventory transfers move the real ItemStacks between the two inventories
 * on the server, so item data (NBT / components) is preserved exactly.
 */
public class FakePlayerManager {
    private static final String SAVE_FILENAME = "carpetguiplus_fake_players.json";
    private static final String FAKE_PLAYER_CLASS = "carpet.patches.EntityPlayerMPFake";
    private static final Set<String> GAME_MODES = Set.of("survival", "creative", "adventure", "spectator");

    private final MinecraftServer server;
    private final Path saveFile;
    private final Map<String, FakePlayerRecord> records = new LinkedHashMap<>();
    /** Batch groups （小组） by id, in creation order. Max MAX_GROUPS. */
    private final Map<String, Group> groups = new LinkedHashMap<>();
    public static final int MAX_GROUPS = 20;
    public static final int MAX_REMARK = 32;

    /** One batch-summon group: auto name （小组N), user remark, creation time. */
    public static final class Group {
        public final String id;
        public String name;
        public String remark = "";
        public final long created;

        Group(String id, String name, long created) {
            this.id = id;
            this.name = name;
            this.created = created;
        }
    }
    /**
     * Real stacks currently held on a requesting player's mouse cursor in
     * the bot inventory page, keyed by that player's UUID. The stack was
     * physically removed from its source slot, so it exists exactly once:
     * here, in a slot, in an inventory, or dropped in the world. Every
     * exit path (close screen, switch bot, kill, disconnect, shutdown)
     * returns it; see {@link #returnCursor(ServerPlayer)}.
     */
    private final Map<UUID, CursorState> cursors = new HashMap<>();
    /** Continuous-action toggles we started via /player, per bot name. */
    private final Map<String, BotActionState> actionStates = new HashMap<>();
    /**
     * FIFO spawn queue (beta.11): batch summons enqueue here and one bot
     * joins every ~250ms, so a 20-bot batch never lands in one tick and
     * overlapping batches queue behind each other instead of bursting.
     */
    private final ArrayDeque<SpawnTask> spawnQueue = new ArrayDeque<>();
    private boolean spawnQueueRunning = false;
    /** Last main-hand item id per bot, to spot a broken/vanished tool. */
    private final Map<String, String> lastMainHandItem = new HashMap<>();
    private int careTickCounter = 0;

    private record SpawnTask(ServerPlayer requester, String name) {
    }

    // Sub-command codes for ACTION_BOT_COMMAND (slot field of the payload).
    public static final int CMD_ATTACK_ONCE = 0;
    public static final int CMD_ATTACK_CONTINUOUS = 1;
    public static final int CMD_ATTACK_STOP = 2;
    public static final int CMD_USE_ONCE = 3;
    public static final int CMD_USE_CONTINUOUS = 4;
    public static final int CMD_USE_STOP = 5;
    public static final int CMD_SNEAK = 6;
    public static final int CMD_UNSNEAK = 7;
    public static final int CMD_JUMP = 8;
    public static final int CMD_DROP = 9;
    public static final int CMD_SWAP_HANDS = 10;
    public static final int CMD_STOP_ALL = 11;

    /** Encoded slot ids: bot 0-40 as-is, requesting player 100-135. */
    public static final int PLAYER_SLOT_OFFSET = 100;

    private static final class CursorState {
        final String botName;
        int sourceEncodedSlot;
        ItemStack stack;

        CursorState(String botName, int sourceEncodedSlot, ItemStack stack) {
            this.botName = botName;
            this.sourceEncodedSlot = sourceEncodedSlot;
            this.stack = stack;
        }
    }

    private static final class BotActionState {
        boolean attackContinuous;
        boolean useContinuous;
        boolean sneaking;
    }
    /**
     * Set when the save file existed but could not be loaded AND could not be
     * backed up: saving is then blocked so the original file is never
     * overwritten (and lost) by an empty record list.
     */
    private boolean saveBlockedByCorruptFile = false;

    public FakePlayerManager(MinecraftServer server) {
        this.server = server;
        this.saveFile = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(SAVE_FILENAME);
        load();
    }

    // ------------------------------------------------------------------ util

    /** Class-name check only: no compile-time dependency on Carpet internals. */
    public static boolean isFakePlayer(ServerPlayer player) {
        Class<?> type = player.getClass();
        while (type != null) {
            String name = type.getName();
            if (name.equals(FAKE_PLAYER_CLASS) || name.endsWith(".EntityPlayerMPFake")) {
                return true;
            }
            type = type.getSuperclass();
        }
        return false;
    }

    public static boolean isValidName(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{1,16}");
    }

    /**
     * Only the singleplayer owner may manage bots on an integrated server:
     * LAN guests share that server but are not its owner, so being
     * singleplayer alone must not grant access. On a real server OP level
     * 2+ is required.
     */
    public boolean isAllowed(ServerPlayer requester) {
        if (server.isSingleplayer()) {
            // MinecraftServer.isSingleplayerOwner is declared on
            // MinecraftServer itself (IntegratedServer compares against the
            // host profile, DedicatedServer returns false). Its parameter
            // changed from GameProfile to NameAndId in 1.21.9.
            //? if >=1.21.9 {
            return server.isSingleplayerOwner(new net.minecraft.server.players.NameAndId(
                    requester.getUUID(), requester.getName().getString()));
            //?} else {
            /*return server.isSingleplayerOwner(requester.getGameProfile());
            *///?}
        }
        CommandSourceStack source = requester.createCommandSourceStack();
        //? if >=1.21.11 {
        return source.permissions().hasPermission(Permissions.COMMANDS_ADMIN);
        //?} else {
        /*return source.hasPermission(2);
        *///?}
    }

    private ServerPlayer findOnline(String name) {
        return server.getPlayerList().getPlayerByName(name);
    }

    private ServerPlayer findOnlineBot(String name) {
        ServerPlayer player = findOnline(name);
        return player != null && isFakePlayer(player) ? player : null;
    }

    /** Record lookup ignoring case, so bot1/Bot1 can never split into two records/groups. */
    private FakePlayerRecord findRecordIgnoreCase(String name) {
        FakePlayerRecord exact = records.get(name);
        if (exact != null) {
            return exact;
        }
        for (FakePlayerRecord record : records.values()) {
            if (record.name.equalsIgnoreCase(name)) {
                return record;
            }
        }
        return null;
    }

    // -------------------------------------------------------------- tracking

    public void onJoin(ServerPlayer player) {
        if (!isFakePlayer(player)) {
            return;
        }
        // A (re)spawned bot starts with no continuous actions.
        actionStates.remove(player.getName().getString());
        FakePlayerRecord record = records.computeIfAbsent(player.getName().getString(), FakePlayerRecord::new);
        updateFromPlayer(record, player);
        record.lastJoin = System.currentTimeMillis();
        save();
    }

    public void onLeave(ServerPlayer player) {
        // Disconnect hook fires for every player, not just bots: a real
        // player leaving with a stack on the GUI cursor gets it back into
        // their inventory / the bot slot before their data is saved.
        returnCursor(player);
        if (!isFakePlayer(player)) {
            return;
        }
        actionStates.remove(player.getName().getString());
        lastMainHandItem.remove(player.getName().getString());
        FakePlayerRecord record = records.computeIfAbsent(player.getName().getString(), FakePlayerRecord::new);
        updateFromPlayer(record, player);
        record.lastLeave = System.currentTimeMillis();
        save();
    }

    /** Called when the server closes so still-online bots keep their spot. */
    public void recordAllOnlineAsLeft() {
        // Shutdown: nobody keeps a cursor stack in limbo.
        for (UUID owner : new ArrayList<>(cursors.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            if (player != null) {
                returnCursor(player);
            }
        }
        cursors.clear();
        boolean changed = false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isFakePlayer(player)) {
                FakePlayerRecord record = records.computeIfAbsent(player.getName().getString(), FakePlayerRecord::new);
                updateFromPlayer(record, player);
                record.lastLeave = System.currentTimeMillis();
                changed = true;
            }
        }
        if (changed) {
            save();
        }
    }

    private void updateFromPlayer(FakePlayerRecord record, ServerPlayer player) {
        record.x = player.getX();
        record.y = player.getY();
        record.z = player.getZ();
        //? if >=1.21.11 {
        record.dimension = player.level().dimension().identifier().toString();
        //?} else {
        /*record.dimension = player.level().dimension().location().toString();
        *///?}
        record.yaw = player.getYRot();
        record.pitch = player.getXRot();
        record.gameMode = player.gameMode.getGameModeForPlayer().getName();
    }

    /** Refresh records from currently online bots; returns their names. */
    private Set<String> scanOnlineBots() {
        Set<String> online = new HashSet<>();
        boolean added = false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isFakePlayer(player)) {
                String name = player.getName().getString();
                online.add(name);
                if (!records.containsKey(name)) {
                    added = true;
                }
                FakePlayerRecord record = records.computeIfAbsent(name, FakePlayerRecord::new);
                if (record.lastJoin <= 0) {
                    record.lastJoin = System.currentTimeMillis();
                }
                updateFromPlayer(record, player);
            }
        }
        if (added) {
            save();
        }
        return online;
    }

    public List<FakePlayersSyncPayload.BotInfo> listBots() {
        Set<String> online = scanOnlineBots();
        List<FakePlayersSyncPayload.BotInfo> bots = new ArrayList<>();
        for (FakePlayerRecord record : records.values()) {
            bots.add(record.toBotInfo(online.contains(record.name)));
        }
        // Natural numeric order (bot2 before bot10), never online-first:
        // online state must not reshuffle the list (beta.7 feedback).
        bots.sort(Comparator.comparing(FakePlayersSyncPayload.BotInfo::name,
                FakePlayerManager::naturalCompare));
        return bots;
    }

    /**
     * All dimension ids on this server (level keys), including ones added
     * by dimension mods; vanilla-only servers yield the default three.
     * Sent to the client so remote-summon presets generate dynamically.
     */
    public List<String> listDimensions() {
        List<String> dims = new ArrayList<>();
        for (net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> key : server.levelKeys()) {
            //? if >=1.21.11 {
            dims.add(key.identifier().toString());
            //?} else {
            /*dims.add(key.location().toString());
            *///?}
        }
        dims.sort(String::compareTo);
        return dims;
    }

    /** Groups in creation order (name tie-break), for the sync payload. */
    public List<FakePlayersSyncPayload.GroupInfo> listGroups() {
        List<FakePlayersSyncPayload.GroupInfo> out = new ArrayList<>();
        for (Group group : groups.values()) {
            out.add(new FakePlayersSyncPayload.GroupInfo(group.id, group.name,
                    group.remark == null ? "" : group.remark, group.created));
        }
        out.sort(Comparator.comparingLong(FakePlayersSyncPayload.GroupInfo::created)
                .thenComparing(FakePlayersSyncPayload.GroupInfo::name,
                        FakePlayerManager::naturalCompare));
        return out;
    }

    /** Natural order: digit runs compare numerically, rest case-insensitive. */
    static int naturalCompare(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int startA = i;
                int startB = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String numA = a.substring(startA, i).replaceFirst("^0+(?!$)", "");
                String numB = b.substring(startB, j).replaceFirst("^0+(?!$)", "");
                if (numA.length() != numB.length()) {
                    return numA.length() - numB.length();
                }
                int cmp = numA.compareTo(numB);
                if (cmp != 0) {
                    return cmp;
                }
            } else {
                int cmp = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
                if (cmp != 0) {
                    return cmp;
                }
                i++;
                j++;
            }
        }
        int cmp = (a.length() - i) - (b.length() - j);
        // Exact-name tie-break (bot01 vs bot1, case variants): order must
        // never depend on record insertion/creation order.
        return cmp != 0 ? cmp : a.compareTo(b);
    }

    /** N for a botN name (any case), or 0 for other names. */
    private static long botNumber(String name) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)^bot([0-9]{1,13})$").matcher(name == null ? "" : name);
        return matcher.matches() ? Long.parseLong(matcher.group(1)) : 0;
    }

    /** Remark sanitation: strip controls/formatting, trim, cap 32 chars. */
    public static String sanitizeRemark(String remark) {
        if (remark == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < remark.length() && out.length() < MAX_REMARK; i++) {
            char c = remark.charAt(i);
            if (c < 0x20 || c == 0x7F || c == '\u00A7') {
                continue;
            }
            out.append(c);
        }
        return out.toString().trim();
    }

    public String setBotRemark(String name, String remark) {
        FakePlayerRecord record = findRecordIgnoreCase(name == null ? "" : name);
        if (record == null) {
            return "gui.bots.notice.not_found";
        }
        record.remark = sanitizeRemark(remark);
        save();
        return "gui.bots.notice.remark_saved";
    }

    public String setGroupRemark(String groupId, String remark) {
        Group group = groups.get(groupId == null ? "" : groupId);
        if (group == null) {
            return "gui.bots.notice.group_not_found";
        }
        group.remark = sanitizeRemark(remark);
        save();
        return "gui.bots.notice.remark_saved";
    }

    /** Delete a group and its bot records; online bots are recalled first. */
    public BatchResult deleteGroup(String groupId) {
        Group group = groups.remove(groupId == null ? "" : groupId);
        if (group == null) {
            return new BatchResult("gui.bots.notice.group_not_found", "");
        }
        Set<String> online = scanOnlineBots();
        List<String> names = new ArrayList<>();
        records.values().removeIf(record -> {
            if (group.id.equals(record.groupId)) {
                names.add(record.name);
                return true;
            }
            return false;
        });
        int delay = 0;
        for (String name : names) {
            if (online.contains(name)) {
                scheduleDelayed(delay++ * 100L, () -> execute("player " + name + " kill"));
            }
        }
        save();
        return new BatchResult("gui.bots.notice.group_deleted", group.name);
    }

    /** Create the next 小组N, or null when MAX_GROUPS already exist. */
    private Group createGroup() {
        if (groups.size() >= MAX_GROUPS) {
            return null;
        }
        int next = 1;
        for (Group group : groups.values()) {
            String digits = group.name.replaceAll("\\D+", "");
            if (!digits.isEmpty()) {
                next = Math.max(next, Integer.parseInt(digits) + 1);
            }
        }
        String id = "g" + System.currentTimeMillis() + "-" + next;
        Group group = new Group(id, "小组" + next, System.currentTimeMillis());
        groups.put(id, group);
        return group;
    }

    // --------------------------------------------------------------- actions

    /** Returns a notice translation key describing the outcome. */
    public String spawn(ServerPlayer requester, String name) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer existing = findOnline(name);
        if (existing != null) {
            return isFakePlayer(existing)
                    ? "gui.bots.notice.already_online"
                    : "gui.bots.notice.name_taken";
        }
        FakePlayerRecord record = records.get(name);
        String command;
        if (record != null) {
            command = String.format(Locale.ROOT,
                    "player %s spawn at %.3f %.3f %.3f facing %.2f %.2f in %s in %s",
                    name, record.x, record.y, record.z, record.yaw, record.pitch,
                    safeDimension(record.dimension), safeGameMode(record.gameMode));
        } else if (requester == null) {
            return "gui.bots.notice.not_found";
        } else {
            // Brand-new bot: spawn where the requesting player stands.
            FakePlayerRecord spot = new FakePlayerRecord(name);
            updateFromPlayer(spot, requester);
            command = String.format(Locale.ROOT,
                    "player %s spawn at %.3f %.3f %.3f facing %.2f %.2f in %s in %s",
                    name, spot.x, spot.y, spot.z, spot.yaw, spot.pitch,
                    safeDimension(spot.dimension), safeGameMode(spot.gameMode));
        }
        execute(command);
        actionStates.remove(name);
        // Carpet's spawn is not guaranteed to be visible in the player
        // list in the same tick the command returns (join handling can lag
        // a tick or two), so "not online yet" must not be reported as a
        // hard failure: the delayed re-sync + client polling confirm the
        // real outcome a moment later, and a genuinely failed spawn (e.g.
        // commandPlayer rule off) simply stays offline in the list.
        return findOnlineBot(name) != null
                ? "gui.bots.notice.spawned"
                : "gui.bots.notice.spawn_pending";
    }


    /**
     * Remote summon at explicit coordinates/facing (beta.11). Server
     * validates everything: name (empty = auto botN), finite coordinates
     * within world bounds, pitch clamped, dimension from a fixed set
     * ("current" = requester's dimension). Permission/LAN-owner check is
     * done by the packet handler via isAllowed, same as every action.
     * Returns notice key; the spawned name goes in the notice argument
     * via {@link #lastRemoteSpawnName}.
     */
    public String lastRemoteSpawnName = "";

    public String remoteSpawn(ServerPlayer requester, String name, String spec) {
        lastRemoteSpawnName = "";
        String[] parts = spec == null ? new String[0] : spec.split(",", -1);
        if (parts.length != 6) {
            return "gui.bots.notice.remote_invalid";
        }
        double x, y, z, yaw, pitch;
        try {
            x = Double.parseDouble(parts[0].trim());
            y = Double.parseDouble(parts[1].trim());
            z = Double.parseDouble(parts[2].trim());
            yaw = Double.parseDouble(parts[3].trim());
            pitch = Double.parseDouble(parts[4].trim());
        } catch (NumberFormatException e) {
            return "gui.bots.notice.remote_invalid";
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Double.isFinite(yaw) || !Double.isFinite(pitch)
                || Math.abs(x) > 30000000 || Math.abs(z) > 30000000
                || y < -2048 || y > 2048) {
            return "gui.bots.notice.remote_invalid";
        }
        pitch = Math.max(-90, Math.min(90, pitch));
        yaw = ((yaw + 180) % 360 + 360) % 360 - 180;
        String requested = parts[5].trim();
        String dimension;
        if (requested.equals("current")) {
            FakePlayerRecord spot = new FakePlayerRecord("spot");
            updateFromPlayer(spot, requester);
            dimension = spot.dimension;
        } else if (listDimensions().contains(requested)) {
            // Only dimensions that actually exist on this server
            // (vanilla three plus any dimension-mod additions).
            dimension = requested;
        } else {
            dimension = null;
        }
        if (dimension == null) {
            return "gui.bots.notice.remote_invalid";
        }
        String botName = name == null ? "" : name.trim();
        if (botName.isEmpty()) {
            Set<String> taken = new HashSet<>();
            long next = 1;
            for (String recorded : records.keySet()) {
                taken.add(recorded.toLowerCase(Locale.ROOT));
                next = Math.max(next, botNumber(recorded) + 1);
            }
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                taken.add(online.getName().getString().toLowerCase(Locale.ROOT));
                next = Math.max(next, botNumber(online.getName().getString()) + 1);
            }
            do {
                botName = "bot" + next++;
            } while (taken.contains(botName) || botName.length() > 16);
        }
        if (!isValidName(botName)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer existing = findOnline(botName);
        if (existing != null) {
            return isFakePlayer(existing)
                    ? "gui.bots.notice.already_online"
                    : "gui.bots.notice.name_taken";
        }
        FakePlayerRecord record = findRecordIgnoreCase(botName);
        if (record == null) {
            record = new FakePlayerRecord(botName);
            records.put(botName, record);
        }
        botName = record.name;
        record.x = x;
        record.y = y;
        record.z = z;
        record.yaw = (float) yaw;
        record.pitch = (float) pitch;
        record.dimension = dimension;
        save();
        lastRemoteSpawnName = botName;
        execute(String.format(Locale.ROOT,
                "player %s spawn at %.3f %.3f %.3f facing %.2f %.2f in %s in %s",
                botName, x, y, z, yaw, pitch, dimension, safeGameMode(record.gameMode)));
        actionStates.remove(botName);
        return findOnlineBot(botName) != null
                ? "gui.bots.notice.spawned"
                : "gui.bots.notice.spawn_pending";
    }

    public String kill(String name) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        FakePlayerRecord record = records.computeIfAbsent(name, FakePlayerRecord::new);
        updateFromPlayer(record, bot);
        record.lastLeave = System.currentTimeMillis();
        save();
        execute("player " + name + " kill");
        actionStates.remove(name);
        return "gui.bots.notice.killed";
    }

    public String deleteRecord(String name) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        if (findOnlineBot(name) != null) {
            return "gui.bots.notice.online_cannot_delete";
        }
        if (records.remove(name) != null) {
            save();
            return "gui.bots.notice.deleted";
        }
        return "gui.bots.notice.not_found";
    }

    // ------------------------------------------------------------ batch ops

    /** Hard cap for one batch summon / summon-all, to bound join lag. */
    public static final int MAX_BATCH = 20;

    /** Notice key + argument for a batch operation. */
    public record BatchResult(String noticeKey, String noticeArg) {
    }

    /**
     * Batch summon from a client spec: comma/space separated names, a
     * prefix with count (bot*5 = bot1..bot5) or a numeric range
     * (bot1-5). Every name is validated server-side: duplicates and
     * already-online bots are skipped, invalid names and names belonging
     * to currently online real players are rejected, and at most
     * {@link #MAX_BATCH} bots are queued. New names are recorded at the
     * requesting player's position; known names respawn at their recorded
     * spot (same rule as single spawn). Spawns are staggered ~2 ticks
     * apart so twenty joins do not land in one tick.
     */
    public BatchResult batchSpawn(ServerPlayer requester, String spec) {
        List<String> names = new ArrayList<>();
        int rejected = parseBatchSpec(spec, names);
        if (names.isEmpty()) {
            return new BatchResult("gui.bots.notice.batch_invalid", "");
        }
        Group group = createGroup();
        if (group == null) {
            return new BatchResult("gui.bots.notice.group_full", String.valueOf(MAX_GROUPS));
        }
        return queueSpawns(requester, names, rejected, group.id);
    }

    /**
     * Batch summon by count only (the GUI popup asks nothing else): names
     * continue after the largest existing botN number across every record
     * and online player (single bot1-bot3 -> batch bot4..bot23), never
     * filling gaps below it, so each 小组 is one clean sequential run and
     * its numbers never interleave with the single list. New records are
     * marked batch and land in the new group.
     */
    public BatchResult batchSpawnAuto(ServerPlayer requester, int count) {
        int wanted = Math.max(1, Math.min(MAX_BATCH, count));
        Set<String> taken = new HashSet<>();
        long next = 1;
        for (String recorded : records.keySet()) {
            taken.add(recorded.toLowerCase(Locale.ROOT));
            next = Math.max(next, botNumber(recorded) + 1);
        }
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            String onlineName = online.getName().getString();
            taken.add(onlineName.toLowerCase(Locale.ROOT));
            next = Math.max(next, botNumber(onlineName) + 1);
        }
        List<String> names = new ArrayList<>(wanted);
        for (long n = next; names.size() < wanted; n++) {
            String candidate = "bot" + n;
            if (candidate.length() > 16) {
                break;
            }
            if (taken.add(candidate)) {
                names.add(candidate);
            }
        }
        Group group = createGroup();
        if (group == null) {
            return new BatchResult("gui.bots.notice.group_full", String.valueOf(MAX_GROUPS));
        }
        return queueSpawns(requester, names, 0, group.id);
    }

    /**
     * Summon every recorded offline bot of one group (capped, staggered):
     * batch=false is the single/manual group, batch=true the batch group.
     * The other group is never touched.
     */
    public BatchResult spawnAll(ServerPlayer requester, String groupId) {
        scanOnlineBots();
        String gid = groupId == null ? "" : groupId;
        List<String> names = new ArrayList<>();
        for (FakePlayerRecord record : records.values()) {
            if (gid.equals(record.groupId == null ? "" : record.groupId)) {
                names.add(record.name);
            }
        }
        if (names.isEmpty()) {
            return new BatchResult("gui.bots.notice.batch_none", "");
        }
        return queueSpawns(requester, names, 0, gid);
    }

    /** Recall every online recorded bot of one group (staggered ~1 tick apart). */
    public BatchResult killAll(String groupId) {
        Set<String> online = scanOnlineBots();
        String gid = groupId == null ? "" : groupId;
        List<String> names = new ArrayList<>();
        for (FakePlayerRecord record : records.values()) {
            if (gid.equals(record.groupId == null ? "" : record.groupId)
                    && online.contains(record.name)) {
                names.add(record.name);
            }
        }
        names.sort(FakePlayerManager::naturalCompare);
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            scheduleDelayed(i * 100L, () -> kill(name));
        }
        return names.isEmpty()
                ? new BatchResult("gui.bots.notice.batch_none_online", "")
                : new BatchResult("gui.bots.notice.batch_killed", String.valueOf(names.size()));
    }

    /**
     * Shared queueing for batchSpawn/batchSpawnAuto/spawnAll: classify each
     * name, record brand-new ones at the requester's spot (marked with the
     * given group), stagger the actual spawns. A name that already has a
     * record keeps its original group and spelling — batch summoning a
     * single bot (or vice versa) never moves it. The notice argument is
     * "queued/skipped/rejected".
     */
    private BatchResult queueSpawns(ServerPlayer requester, List<String> givenNames, int rejected,
                                    String groupId) {
        // Stagger joins in natural numeric order, never spec/record
        // insertion order, so members appear bot4, bot5, ... in sequence.
        List<String> names = new ArrayList<>(givenNames);
        names.sort(FakePlayerManager::naturalCompare);
        boolean batch = groupId != null && !groupId.isEmpty();
        int queued = 0;
        int skipped = 0;
        boolean recordsChanged = false;
        for (String name : names) {
            if (queued >= MAX_BATCH) {
                rejected++;
                continue;
            }
            FakePlayerRecord known = findRecordIgnoreCase(name);
            String botName = known != null ? known.name : name;
            ServerPlayer existing = findOnline(botName);
            if (existing != null) {
                // Online bot = nothing to do; online real player = the
                // name must never be taken over by a bot.
                if (isFakePlayer(existing)) {
                    skipped++;
                } else {
                    rejected++;
                }
                continue;
            }
            if (known == null) {
                FakePlayerRecord spot = new FakePlayerRecord(botName);
                spot.batch = batch;
                spot.groupId = batch ? groupId : "";
                updateFromPlayer(spot, requester);
                records.put(botName, spot);
                recordsChanged = true;
            } else if (batch && !groupId.equals(known.groupId)) {
                // Summoned via batch: belongs to that 小组, no leakage
                // into the single list or another group (beta.6/7 feedback).
                known.batch = true;
                known.groupId = groupId;
                recordsChanged = true;
            }
            enqueueSpawn(requester, botName);
            queued++;
        }
        if (recordsChanged || batch) {
            save();
        }
        return new BatchResult("gui.bots.notice.batch_spawned",
                queued + "/" + skipped + "/" + rejected);
    }

    /**
     * Parse a batch spec into deduplicated valid names (case-insensitive,
     * first spelling wins). Returns the number of rejected entries:
     * invalid names, overlong expansions and unparseable tokens. The
     * expansion itself is bounded so a hostile spec cannot allocate
     * unbounded lists; queueSpawns applies the real cap.
     */
    private static int parseBatchSpec(String spec, List<String> out) {
        if (spec == null || spec.isBlank()) {
            return 0;
        }
        int rejected = 0;
        Set<String> seen = new HashSet<>();
        for (String token : spec.trim().split("[,;\\s]+")) {
            if (token.isEmpty()) {
                continue;
            }
            List<String> expanded = expandBatchToken(token);
            if (expanded == null) {
                rejected++;
                continue;
            }
            for (String name : expanded) {
                if (!isValidName(name)) {
                    rejected++;
                } else if (seen.add(name.toLowerCase(Locale.ROOT))) {
                    if (out.size() < MAX_BATCH * 4) {
                        out.add(name);
                    } else {
                        rejected++;
                    }
                }
            }
        }
        return rejected;
    }

    /** One token -> names, or null when the token does not parse. */
    private static List<String> expandBatchToken(String token) {
        java.util.regex.Matcher count = java.util.regex.Pattern
                .compile("^([A-Za-z0-9_]{1,14})[*xX]([0-9]{1,3})$").matcher(token);
        if (count.matches()) {
            int total = Integer.parseInt(count.group(2));
            if (total < 1 || total > MAX_BATCH * 4) {
                return null;
            }
            List<String> names = new ArrayList<>(total);
            for (int i = 1; i <= total; i++) {
                names.add(count.group(1) + i);
            }
            return names;
        }
        java.util.regex.Matcher range = java.util.regex.Pattern
                .compile("^([A-Za-z_][A-Za-z0-9_]*?)([0-9]{1,3})-([0-9]{1,3})$").matcher(token);
        if (range.matches()) {
            int from = Integer.parseInt(range.group(2));
            int to = Integer.parseInt(range.group(3));
            if (to < from || to - from + 1 > MAX_BATCH * 4) {
                return null;
            }
            List<String> names = new ArrayList<>(to - from + 1);
            for (int i = from; i <= to; i++) {
                names.add(range.group(1) + i);
            }
            return names;
        }
        return List.of(token);
    }


    // ------------------------------------------- spawn queue / auto-join

    private void enqueueSpawn(ServerPlayer requester, String name) {
        spawnQueue.addLast(new SpawnTask(requester, name));
        if (!spawnQueueRunning) {
            spawnQueueRunning = true;
            processSpawnQueue();
        }
    }

    private void processSpawnQueue() {
        SpawnTask task = spawnQueue.pollFirst();
        if (task == null) {
            spawnQueueRunning = false;
            return;
        }
        try {
            // Requester may have left while queued; recorded bots can
            // still spawn at their recorded spot without one.
            ServerPlayer requester = task.requester() != null
                    && server.getPlayerList().getPlayer(task.requester().getUUID()) != null
                    ? task.requester() : null;
            spawn(requester, task.name());
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Queued spawn failed for {}", task.name(), e);
        }
        if (spawnQueue.isEmpty()) {
            spawnQueueRunning = false;
        } else {
            scheduleDelayed(250L, this::processSpawnQueue);
        }
    }

    /** World/server just loaded: queue every auto-join marked bot. */
    public void autoJoinOnServerStart() {
        int queued = 0;
        for (FakePlayerRecord record : records.values()) {
            if (record.autoJoin && findOnline(record.name) == null) {
                enqueueSpawn(null, record.name);
                queued++;
            }
        }
        if (queued > 0) {
            CarpetGUI.LOGGER.info("[FakePlayers] Auto-join queued {} bot(s)", queued);
        }
    }

    public String setAutoJoin(String name, boolean on) {
        FakePlayerRecord record = findRecordIgnoreCase(name == null ? "" : name);
        if (record == null) {
            return "gui.bots.notice.not_found";
        }
        record.autoJoin = on;
        save();
        return "gui.bots.notice.auto_join_saved";
    }

    /** Stop every action of every online bot in one group ("" = single). */
    public BatchResult stopAllGroup(String groupId) {
        Set<String> online = scanOnlineBots();
        String gid = groupId == null ? "" : groupId;
        int stopped = 0;
        for (FakePlayerRecord record : records.values()) {
            if (gid.equals(record.groupId == null ? "" : record.groupId)
                    && online.contains(record.name)) {
                botCommand(record.name, CMD_STOP_ALL);
                stopped++;
            }
        }
        return stopped == 0
                ? new BatchResult("gui.bots.notice.batch_none_online", "")
                : new BatchResult("gui.bots.notice.group_stopped", String.valueOf(stopped));
    }

    // ------------------------------------------------------------ care

    /** flag: 0 restock, 1 tool protect, 2 tool replace. */
    public String setCare(String name, int flag, boolean on) {
        FakePlayerRecord record = findRecordIgnoreCase(name == null ? "" : name);
        if (record == null) {
            return "gui.bots.notice.not_found";
        }
        switch (flag) {
            case 0 -> record.careRestock = on;
            case 1 -> record.careToolProtect = on;
            case 2 -> record.careToolReplace = on;
            default -> {
                return "gui.bots.notice.unknown_action";
            }
        }
        save();
        return "gui.bots.notice.care_saved";
    }

    /**
     * Care pass, called every server tick, work done every 10 ticks.
     * Server-authoritative inventory moves only; bots without any care
     * toggle on are skipped entirely.
     */
    public void tickCare() {
        if (++careTickCounter < 10) {
            return;
        }
        careTickCounter = 0;
        for (ServerPlayer bot : server.getPlayerList().getPlayers()) {
            if (!isFakePlayer(bot)) {
                continue;
            }
            FakePlayerRecord record = findRecordIgnoreCase(bot.getName().getString());
            if (record == null || record.careFlags() == 0) {
                continue;
            }
            try {
                careOneBot(bot, record);
            } catch (Exception e) {
                CarpetGUI.LOGGER.warn("[FakePlayers] Care pass failed for {}",
                        bot.getName().getString(), e);
            }
        }
    }

    private void careOneBot(ServerPlayer bot, FakePlayerRecord record) {
        Inventory inventory = bot.getInventory();
        int selected = selectedSlot(inventory);
        ItemStack hand = inventory.getItem(selected);
        String handId = hand.isEmpty() ? "" : String.valueOf(
                BuiltInRegistries.ITEM.getKey(hand.getItem()));
        String previousId = lastMainHandItem.put(record.name, handId);

        // Tool replace: main hand became empty while a damageable tool
        // was there last pass (broke or vanished) -> pull same kind.
        if (record.careToolReplace && hand.isEmpty()
                && previousId != null && !previousId.isEmpty()) {
            for (int i = 0; i < 36; i++) {
                if (i == selected) {
                    continue;
                }
                ItemStack candidate = inventory.getItem(i);
                if (!candidate.isEmpty() && candidate.isDamageableItem()
                        && previousId.equals(String.valueOf(
                                BuiltInRegistries.ITEM.getKey(candidate.getItem())))) {
                    inventory.setItem(selected, candidate);
                    inventory.setItem(i, ItemStack.EMPTY);
                    inventory.setChanged();
                    lastMainHandItem.put(record.name, previousId);
                    return;
                }
            }
        }
        if (hand.isEmpty()) {
            return;
        }
        // Tool protect: nearly broken tool goes back into the inventory
        // (swap with an empty slot; if none, leave it in hand).
        if (record.careToolProtect && hand.isDamageableItem()
                && hand.getMaxDamage() - hand.getDamageValue() < 10) {
            for (int i = 0; i < 36; i++) {
                if (i != selected && inventory.getItem(i).isEmpty()) {
                    inventory.setItem(i, hand);
                    inventory.setItem(selected, ItemStack.EMPTY);
                    inventory.setChanged();
                    lastMainHandItem.put(record.name, "");
                    return;
                }
            }
            return;
        }
        // Restock: held block stack below 8 merges same-item stacks from
        // the rest of the inventory up to a full stack.
        if (record.careRestock && hand.getItem() instanceof BlockItem
                && hand.getCount() < 8) {
            int want = Math.min(hand.getMaxStackSize(), 64) - hand.getCount();
            for (int i = 0; i < 36 && want > 0; i++) {
                if (i == selected) {
                    continue;
                }
                ItemStack other = inventory.getItem(i);
                if (!other.isEmpty() && sameItem(other, hand)) {
                    int take = Math.min(want, other.getCount());
                    other.shrink(take);
                    hand.grow(take);
                    want -= take;
                    if (other.isEmpty()) {
                        inventory.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
            inventory.setChanged();
        }
    }

    private static int selectedSlot(Inventory inventory) {
        //? if >=1.21.2 {
        return inventory.getSelectedSlot();
        //?} else {
        /*return inventory.selected;
        *///?}
    }

    /** Run on the server thread after a delay; used to stagger joins/leaves. */
    private void scheduleDelayed(long delayMillis, Runnable task) {
        if (delayMillis <= 0) {
            task.run();
            return;
        }
        try {
            java.util.concurrent.CompletableFuture.delayedExecutor(delayMillis,
                    java.util.concurrent.TimeUnit.MILLISECONDS)
                    .execute(() -> server.execute(() -> {
                        try {
                            task.run();
                        } catch (Exception e) {
                            CarpetGUI.LOGGER.error("[FakePlayers] Delayed batch step failed", e);
                        }
                    }));
        } catch (Exception ignored) {
            // Server shutting down; the queued step simply never runs.
        }
    }

    private void execute(String command) {
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Command failed: {}", command, e);
        }
    }

    private static String safeDimension(String dimension) {
        return dimension != null && dimension.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")
                ? dimension : "minecraft:overworld";
    }

    private static String safeGameMode(String gameMode) {
        return gameMode != null && GAME_MODES.contains(gameMode) ? gameMode : "survival";
    }

    // ------------------------------------------------------------- inventory

    public FakePlayerInventoryPayload inventoryPayload(ServerPlayer requester, String name, String noticeKey) {
        if (!isValidName(name)) {
            return new FakePlayerInventoryPayload(name == null ? "" : name, false, List.of(),
                    snapshot(requester, false), "gui.bots.notice.invalid_name",
                    emptyCursor(), false, false, false);
        }
        ServerPlayer bot = findOnlineBot(name);
        List<FakePlayerInventoryPayload.SlotInfo> botSlots = bot != null
                ? snapshot(bot, true) : List.of();
        BotActionState state = actionStates.get(name);
        boolean sneaking = (state != null && state.sneaking)
                || (bot != null && bot.isShiftKeyDown());
        return new FakePlayerInventoryPayload(name, bot != null, botSlots,
                snapshot(requester, false), noticeKey == null ? "" : noticeKey,
                cursorInfo(requester, name),
                state != null && state.attackContinuous,
                state != null && state.useContinuous,
                sneaking);
    }

    private static FakePlayerInventoryPayload.SlotInfo emptyCursor() {
        return new FakePlayerInventoryPayload.SlotInfo(-1, "", 0, "");
    }

    private FakePlayerInventoryPayload.SlotInfo cursorInfo(ServerPlayer requester, String name) {
        CursorState cursor = cursors.get(requester.getUUID());
        if (cursor == null || !cursor.botName.equals(name)
                || cursor.stack == null || cursor.stack.isEmpty()) {
            return emptyCursor();
        }
        return slotInfo(-1, cursor.stack);
    }

    private static FakePlayerInventoryPayload.SlotInfo slotInfo(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new FakePlayerInventoryPayload.SlotInfo(slot, "", 0, "");
        }
        Object key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return new FakePlayerInventoryPayload.SlotInfo(slot,
                key == null ? "" : key.toString(),
                stack.getCount(),
                stack.getHoverName().getString());
    }

    private List<FakePlayerInventoryPayload.SlotInfo> snapshot(ServerPlayer player, boolean botSide) {
        int size = botSide ? 41 : 36;
        List<FakePlayerInventoryPayload.SlotInfo> slots = new ArrayList<>(size);
        for (int slot = 0; slot < size; slot++) {
            slots.add(slotInfo(slot, getSlotStack(player, slot)));
        }
        return slots;
    }

    /** Bot slots 36-40 map to equipment; everything else is the main inventory. */
    private static EquipmentSlot equipmentSlotFor(int slot) {
        return switch (slot) {
            case 36 -> EquipmentSlot.FEET;
            case 37 -> EquipmentSlot.LEGS;
            case 38 -> EquipmentSlot.CHEST;
            case 39 -> EquipmentSlot.HEAD;
            case 40 -> EquipmentSlot.OFFHAND;
            default -> null;
        };
    }

    private static ItemStack getSlotStack(ServerPlayer player, int slot) {
        EquipmentSlot equipment = equipmentSlotFor(slot);
        if (equipment != null) {
            return player.getItemBySlot(equipment);
        }
        if (slot < 0 || slot > 35) {
            return ItemStack.EMPTY;
        }
        return player.getInventory().getItem(slot);
    }

    private static void setSlotStack(ServerPlayer player, int slot, ItemStack stack) {
        EquipmentSlot equipment = equipmentSlotFor(slot);
        if (equipment != null) {
            player.setItemSlot(equipment, stack);
        } else if (slot >= 0 && slot <= 35) {
            player.getInventory().setItem(slot, stack);
        }
    }

    /**
     * Move a stack between the bot and the requesting player, server-side.
     * Whole stack on left click, half (rounded up) on right click. The amount
     * that actually fits is computed before anything is deducted, so a full
     * destination can never duplicate or eat items.
     */
    public String transfer(ServerPlayer requester, String name, boolean fromBot, int slot, boolean half) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        int maxSlot = fromBot ? 40 : 35;
        if (slot < 0 || slot > maxSlot) {
            return "gui.bots.notice.invalid_slot";
        }
        return transferOne(requester, bot, fromBot, slot, half);
    }

    /** One whole/half stack move; caller validated name, bot and slot. */
    private String transferOne(ServerPlayer requester, ServerPlayer bot,
                               boolean fromBot, int slot, boolean half) {
        String name = bot.getName().getString();
        try {
            ServerPlayer sourceOwner = fromBot ? bot : requester;
            ItemStack source = getSlotStack(sourceOwner, slot);
            if (source == null || source.isEmpty()) {
                return "";
            }
            int amount = half ? (source.getCount() + 1) / 2 : source.getCount();

            if (!fromBot && !half && amount == source.getCount()) {
                // Giving a whole stack of an equippable item to the bot
                // equips it when the matching equipment slot is free
                // (armor / shield offhand). A right-click "half" of a
                // 1-item stack is also amount == count, but must go to the
                // bot's inventory like any other half transfer, not equip.
                EquipmentSlot equipment = bot.getEquipmentSlotForItem(source);
                if (equipment != EquipmentSlot.MAINHAND
                        && bot.getItemBySlot(equipment).isEmpty()) {
                    bot.setItemSlot(equipment, source.copy());
                    setSlotStack(requester, slot, ItemStack.EMPTY);
                    afterTransfer(requester, bot);
                    return "";
                }
            }

            Inventory destination = (fromBot ? requester : bot).getInventory();
            int movable = Math.min(amount, capacity(destination, source));
            if (movable <= 0) {
                return "gui.bots.notice.destination_full";
            }
            ItemStack moving = source.copy();
            moving.setCount(movable);
            int inserted = insertInto(destination, moving);
            if (inserted > 0) {
                if (inserted >= source.getCount()) {
                    setSlotStack(sourceOwner, slot, ItemStack.EMPTY);
                } else {
                    source.shrink(inserted);
                }
            }
            afterTransfer(requester, bot);
            return inserted < amount ? "gui.bots.notice.partially_moved" : "";
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Transfer failed for bot {}", name, e);
            return "gui.bots.notice.transfer_failed";
        }
    }


    // ------------------------------------------- batch / cursor / actions

    /** Decode an encoded slot id; returns {botSide ? 1 : 0, slot} or null. */
    private static int[] decodeSlot(int encoded) {
        if (encoded >= 0 && encoded <= 40) {
            return new int[]{1, encoded};
        }
        if (encoded >= PLAYER_SLOT_OFFSET && encoded <= PLAYER_SLOT_OFFSET + 35) {
            return new int[]{0, encoded - PLAYER_SLOT_OFFSET};
        }
        return null;
    }

    private static ServerPlayer ownerOf(ServerPlayer requester, ServerPlayer bot, int[] decoded) {
        return decoded[0] == 1 ? bot : requester;
    }

    /**
     * Equipment rules for placing a stack into a slot: armor slots only
     * take their matching piece, the offhand takes anything (vanilla),
     * every main-inventory slot takes anything.
     */
    private static boolean canPlace(ServerPlayer bot, int[] decoded, ItemStack stack) {
        if (decoded[0] == 0 || decoded[1] <= 35 || decoded[1] == 40) {
            return true;
        }
        EquipmentSlot equipment = equipmentSlotFor(decoded[1]);
        return equipment != null && bot.getEquipmentSlotForItem(stack) == equipment;
    }

    /**
     * Shift-click / shift-sweep / take-all / give-all: move the whole stack
     * of every listed slot to the other inventory. Direction is per slot
     * (bot slot -> player, player slot -> bot), duplicates in the list are
     * ignored so one sweep can never trigger a slot twice, and each item
     * goes through the same capacity-checked move as a single transfer.
     */
    public String transferBatch(ServerPlayer requester, String name, List<Integer> encodedSlots) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        // Sweeping while holding a cursor stack would be ambiguous; put the
        // held stack back first so nothing is ever in two places at once.
        returnCursor(requester);
        boolean movedAny = false;
        boolean blocked = false;
        Set<Integer> seen = new LinkedHashSet<>();
        if (encodedSlots != null) {
            for (int encoded : encodedSlots) {
                if (!seen.add(encoded) || seen.size() > 77) {
                    continue;
                }
                int[] decoded = decodeSlot(encoded);
                if (decoded == null) {
                    continue;
                }
                String notice = transferOne(requester, bot, decoded[0] == 1, decoded[1], false);
                if (notice.isEmpty() || "gui.bots.notice.partially_moved".equals(notice)) {
                    movedAny = true;
                }
                if ("gui.bots.notice.destination_full".equals(notice)
                        || "gui.bots.notice.partially_moved".equals(notice)) {
                    blocked = true;
                }
            }
        }
        if (!blocked) {
            return "";
        }
        return movedAny ? "gui.bots.notice.partially_moved" : "gui.bots.notice.destination_full";
    }

    /**
     * Vanilla container click against the server-held cursor stack.
     * Left: pick up whole stack / place all / merge same item / swap
     * different items. Right: pick up half (rounded up) / place one.
     * The cursor stack is the real stack removed from its source slot, so
     * counts are conserved exactly; nothing is copied into existence.
     */
    public String clickSlot(ServerPlayer requester, String name, int encoded, boolean right) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        int[] decoded = decodeSlot(encoded);
        if (decoded == null) {
            return "gui.bots.notice.invalid_slot";
        }
        returnCursorIfOtherBot(requester, name);
        try {
            ServerPlayer owner = ownerOf(requester, bot, decoded);
            ItemStack slotStack = getSlotStack(owner, decoded[1]);
            CursorState cursor = cursors.get(requester.getUUID());
            if (cursor == null || cursor.stack == null || cursor.stack.isEmpty()) {
                cursors.remove(requester.getUUID());
                if (slotStack == null || slotStack.isEmpty()) {
                    return "";
                }
                int amount = right ? (slotStack.getCount() + 1) / 2 : slotStack.getCount();
                ItemStack held;
                if (amount >= slotStack.getCount()) {
                    held = slotStack;
                    setSlotStack(owner, decoded[1], ItemStack.EMPTY);
                } else {
                    held = slotStack.split(amount);
                }
                cursors.put(requester.getUUID(), new CursorState(name, encoded, held));
            } else {
                ItemStack held = cursor.stack;
                if (!canPlace(bot, decoded, held)) {
                    return "gui.bots.notice.cannot_place";
                }
                if (slotStack == null || slotStack.isEmpty()) {
                    int amount = right ? 1 : held.getCount();
                    if (amount >= held.getCount()) {
                        setSlotStack(owner, decoded[1], held);
                        cursors.remove(requester.getUUID());
                    } else {
                        setSlotStack(owner, decoded[1], held.split(amount));
                    }
                } else if (sameItem(slotStack, held)) {
                    int room = Math.min(held.getMaxStackSize(), slotStack.getMaxStackSize())
                            - slotStack.getCount();
                    if (room <= 0) {
                        return "";
                    }
                    int amount = Math.min(right ? 1 : held.getCount(), room);
                    slotStack.grow(amount);
                    held.shrink(amount);
                    if (held.isEmpty()) {
                        cursors.remove(requester.getUUID());
                    }
                } else {
                    if (right) {
                        // Vanilla: right-clicking a different item does nothing.
                        return "";
                    }
                    setSlotStack(owner, decoded[1], held);
                    cursor.stack = slotStack;
                    cursor.sourceEncodedSlot = encoded;
                }
            }
            afterTransfer(requester, bot);
            return "";
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Click failed for bot {}", name, e);
            return "gui.bots.notice.transfer_failed";
        }
    }

    /**
     * Release after dragging the cursor stack over slots. Left drag splits
     * the stack evenly over the eligible slots (remainder stays on the
     * cursor; fewer items than slots puts one in each of the first slots).
     * Right drag puts one in each slot until the cursor runs out. Only
     * empty or same-item slots with room, passing the equipment rules, are
     * eligible; placements are computed in full before any item moves.
     */
    public String dragDistribute(ServerPlayer requester, String name,
                                 List<Integer> encodedSlots, boolean right) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        CursorState cursor = cursors.get(requester.getUUID());
        if (cursor == null || !cursor.botName.equals(name)
                || cursor.stack == null || cursor.stack.isEmpty()) {
            return "";
        }
        try {
            ItemStack held = cursor.stack;
            // First pass: eligible slots with their room, in drag order.
            List<int[]> eligible = new ArrayList<>(); // {encoded, room}
            Set<Integer> seen = new LinkedHashSet<>();
            if (encodedSlots != null) {
                for (int encoded : encodedSlots) {
                    if (!seen.add(encoded) || seen.size() > 77) {
                        continue;
                    }
                    int[] decoded = decodeSlot(encoded);
                    if (decoded == null || !canPlace(bot, decoded, held)) {
                        continue;
                    }
                    ItemStack slotStack = getSlotStack(ownerOf(requester, bot, decoded), decoded[1]);
                    int room;
                    if (slotStack == null || slotStack.isEmpty()) {
                        room = held.getMaxStackSize();
                    } else if (sameItem(slotStack, held)) {
                        room = Math.min(held.getMaxStackSize(), slotStack.getMaxStackSize())
                                - slotStack.getCount();
                    } else {
                        continue;
                    }
                    if (room > 0) {
                        eligible.add(new int[]{encoded, room});
                    }
                }
            }
            if (eligible.isEmpty()) {
                return "";
            }
            // Second pass: exact placement amounts, capped by room and by
            // what the cursor actually holds.
            int total = held.getCount();
            int perSlot = right ? 1 : total / eligible.size();
            List<int[]> placements = new ArrayList<>(); // {encoded, amount}
            int remaining = total;
            for (int[] entry : eligible) {
                if (remaining <= 0) {
                    break;
                }
                int amount = perSlot == 0 ? 1 : Math.min(perSlot, entry[1]);
                amount = Math.min(amount, remaining);
                if (amount > 0) {
                    placements.add(new int[]{entry[0], amount});
                    remaining -= amount;
                }
            }
            // Apply: split/grow/shrink conserve the total count exactly.
            for (int[] placement : placements) {
                int[] decoded = decodeSlot(placement[0]);
                ServerPlayer owner = ownerOf(requester, bot, decoded);
                ItemStack slotStack = getSlotStack(owner, decoded[1]);
                if (slotStack == null || slotStack.isEmpty()) {
                    setSlotStack(owner, decoded[1], held.split(placement[1]));
                } else {
                    slotStack.grow(placement[1]);
                    held.shrink(placement[1]);
                }
            }
            if (held.isEmpty()) {
                cursors.remove(requester.getUUID());
            }
            afterTransfer(requester, bot);
            return "";
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Drag failed for bot {}", name, e);
            return "gui.bots.notice.transfer_failed";
        }
    }

    /** Return the held stack when it belongs to a different bot's page. */
    public void returnCursorIfOtherBot(ServerPlayer requester, String name) {
        CursorState cursor = cursors.get(requester.getUUID());
        if (cursor != null && !cursor.botName.equals(name)) {
            returnCursor(requester);
        }
    }

    /**
     * Give the cursor stack back, never voiding it: source slot first
     * (whole, or merged as far as it fits), then the player's inventory,
     * and only if both are completely full is the remainder dropped at
     * the player's feet in the world.
     */
    public void returnCursor(ServerPlayer requester) {
        CursorState cursor = cursors.remove(requester.getUUID());
        if (cursor == null || cursor.stack == null || cursor.stack.isEmpty()) {
            return;
        }
        ItemStack held = cursor.stack;
        try {
            int[] decoded = decodeSlot(cursor.sourceEncodedSlot);
            ServerPlayer bot = findOnlineBot(cursor.botName);
            ServerPlayer owner = decoded == null ? null
                    : decoded[0] == 1 ? bot : requester;
            if (owner != null && canPlace(bot != null ? bot : requester, decoded, held)) {
                ItemStack slotStack = getSlotStack(owner, decoded[1]);
                if (slotStack == null || slotStack.isEmpty()) {
                    setSlotStack(owner, decoded[1], held);
                    held = ItemStack.EMPTY;
                } else if (sameItem(slotStack, held)) {
                    int room = Math.min(held.getMaxStackSize(), slotStack.getMaxStackSize())
                            - slotStack.getCount();
                    int amount = Math.min(room, held.getCount());
                    if (amount > 0) {
                        slotStack.grow(amount);
                        held.shrink(amount);
                    }
                }
            }
            if (!held.isEmpty()) {
                int inserted = insertInto(requester.getInventory(), held.copy());
                if (inserted > 0) {
                    held.shrink(inserted);
                }
            }
            if (!held.isEmpty()) {
                requester.drop(held, false);
            }
            requester.getInventory().setChanged();
            requester.inventoryMenu.broadcastChanges();
            if (bot != null) {
                bot.getInventory().setChanged();
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Returning cursor stack failed", e);
            // Last resort: still try to drop it rather than lose it.
            try {
                if (!held.isEmpty()) {
                    requester.drop(held, false);
                }
            } catch (Exception ignored) {
                // Nothing further can be done without risking a crash loop.
            }
        }
    }

    /**
     * Run one Carpet /player action for an online bot, as the server.
     * Syntax (fabric-carpet): attack/use accept once|continuous|interval,
     * sneak/unsneak are states, jump/drop/swapHands fire once, stop
     * cancels every action. There is no per-action stop in Carpet, so
     * toggling continuous attack/use off issues the same action as
     * "once", which replaces the continuous action in the action pack
     * (one final swing/use, then it stops).
     */
    public String botCommand(String name, int code) {
        if (!isValidName(name)) {
            return "gui.bots.notice.invalid_name";
        }
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        BotActionState state = actionStates.computeIfAbsent(name, k -> new BotActionState());
        String suffix;
        switch (code) {
            case CMD_ATTACK_ONCE -> suffix = "attack once";
            case CMD_ATTACK_CONTINUOUS -> {
                suffix = "attack continuous";
                state.attackContinuous = true;
            }
            case CMD_ATTACK_STOP -> {
                suffix = "attack once";
                state.attackContinuous = false;
            }
            case CMD_USE_ONCE -> suffix = "use once";
            case CMD_USE_CONTINUOUS -> {
                suffix = "use continuous";
                state.useContinuous = true;
            }
            case CMD_USE_STOP -> {
                suffix = "use once";
                state.useContinuous = false;
            }
            case CMD_SNEAK -> {
                suffix = "sneak";
                state.sneaking = true;
            }
            case CMD_UNSNEAK -> {
                suffix = "unsneak";
                state.sneaking = false;
            }
            case CMD_JUMP -> suffix = "jump";
            case CMD_DROP -> suffix = "drop";
            case CMD_SWAP_HANDS -> suffix = "swapHands";
            case CMD_STOP_ALL -> {
                suffix = "stop";
                state.attackContinuous = false;
                state.useContinuous = false;
                state.sneaking = false;
            }
            default -> {
                return "gui.bots.notice.unknown_action";
            }
        }
        execute("player " + name + " " + suffix);
        if (code == CMD_STOP_ALL) {
            // stop cancels actions/movement; make sure sneak is cleared too.
            execute("player " + name + " unsneak");
        }
        return "";
    }

    private void afterTransfer(ServerPlayer requester, ServerPlayer bot) {
        bot.getInventory().setChanged();
        requester.getInventory().setChanged();
        requester.inventoryMenu.broadcastChanges();
        if (requester.containerMenu != requester.inventoryMenu) {
            requester.containerMenu.broadcastChanges();
        }
    }

    /** How many of {@code stack} the inventory could still take. */
    private static int capacity(Inventory inventory, ItemStack stack) {
        int max = stack.getMaxStackSize();
        int capacity = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack existing = inventory.getItem(i);
            if (existing.isEmpty()) {
                capacity += max;
            } else if (sameItem(existing, stack)) {
                capacity += Math.max(0, Math.min(max, existing.getMaxStackSize()) - existing.getCount());
            }
        }
        return capacity;
    }

    /** Insert as much as fits (merge first, then empty slots); returns count inserted. */
    private static int insertInto(Inventory inventory, ItemStack moving) {
        int remaining = moving.getCount();
        int max = moving.getMaxStackSize();
        for (int i = 0; i < 36 && remaining > 0; i++) {
            ItemStack existing = inventory.getItem(i);
            if (!existing.isEmpty() && sameItem(existing, moving)) {
                int add = Math.min(remaining,
                        Math.min(max, existing.getMaxStackSize()) - existing.getCount());
                if (add > 0) {
                    existing.grow(add);
                    remaining -= add;
                }
            }
        }
        for (int i = 0; i < 36 && remaining > 0; i++) {
            if (inventory.getItem(i).isEmpty()) {
                int add = Math.min(remaining, max);
                ItemStack placed = moving.copy();
                placed.setCount(add);
                inventory.setItem(i, placed);
                remaining -= add;
            }
        }
        return moving.getCount() - remaining;
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        //? if >=1.20.5 {
        return ItemStack.isSameItemSameComponents(a, b);
        //?} else {
        /*return ItemStack.isSameItemSameTags(a, b);
        *///?}
    }

    // ----------------------------------------------------------- persistence

    /** Old batch bots (batch=true, no group) migrate into one 小组. */
    private void migrateBatchGroup() {
        Group migrated = null;
        for (FakePlayerRecord record : records.values()) {
            boolean noGroup = record.groupId == null || record.groupId.isEmpty();
            if (record.batch && noGroup) {
                if (migrated == null) {
                    migrated = createGroup();
                    if (migrated == null) {
                        return;
                    }
                }
                record.groupId = migrated.id;
            } else if (!noGroup && !groups.containsKey(record.groupId)) {
                // Dangling group id: keep the bot, drop the reference.
                record.groupId = "";
                record.batch = false;
            }
        }
    }

    private void load() {
        if (!Files.exists(saveFile)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(saveFile)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("bots");
            if (arr == null) {
                // Valid JSON but not our format: treat as corrupt instead of
                // silently starting empty and overwriting it on next save.
                throw new IllegalStateException("missing \"bots\" array");
            }
            JsonArray groupArr = root.getAsJsonArray("groups");
            if (groupArr != null) {
                for (JsonElement element : groupArr) {
                    try {
                        JsonObject obj = element.getAsJsonObject();
                        String id = obj.get("id").getAsString();
                        String name = obj.has("name") ? obj.get("name").getAsString() : "小组";
                        long created = obj.has("created") ? obj.get("created").getAsLong() : 0L;
                        Group group = new Group(id, name, created);
                        group.remark = obj.has("remark")
                                ? sanitizeRemark(obj.get("remark").getAsString()) : "";
                        groups.put(id, group);
                    } catch (Exception ignored) {
                        // Skip one corrupt group entry.
                    }
                }
            }
            for (JsonElement element : arr) {
                try {
                    FakePlayerRecord record = FakePlayerRecord.fromJson(element.getAsJsonObject());
                    if (isValidName(record.name)) {
                        record.remark = sanitizeRemark(record.remark);
                        records.put(record.name, record);
                    }
                } catch (Exception ignored) {
                    // Skip one corrupt entry instead of losing the whole list.
                }
            }
            migrateBatchGroup();
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Load failed: {}", e.getMessage());
            records.clear();
            // Only reset to an empty list once the corrupt original is safely
            // backed up; if the backup fails, block saving entirely so the
            // original file is never overwritten and lost.
            if (!backupCorruptFile()) {
                saveBlockedByCorruptFile = true;
                CarpetGUI.LOGGER.error("[FakePlayers] Could not back up corrupt {}; "
                        + "saving is disabled to preserve the original file", saveFile);
            }
        }
    }

    /** Copies the (corrupt) save file aside; returns true when a copy exists. */
    private boolean backupCorruptFile() {
        try {
            if (!Files.exists(saveFile)) {
                return true;
            }
            String base = saveFile.getFileName() + ".corrupt-" + System.currentTimeMillis() + ".bak";
            Path backup = saveFile.resolveSibling(base);
            for (int i = 1; Files.exists(backup); i++) {
                backup = saveFile.resolveSibling(base + "." + i);
            }
            Files.copy(saveFile, backup);
            CarpetGUI.LOGGER.warn("[FakePlayers] Corrupt save file backed up to {}", backup);
            return true;
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Backup of corrupt save file failed: {}", e.getMessage());
            return false;
        }
    }

    private void save() {
        if (saveBlockedByCorruptFile) {
            // Retry the backup; only resume saving once the original is safe.
            if (!backupCorruptFile()) {
                CarpetGUI.LOGGER.error("[FakePlayers] Save skipped: corrupt {} still not backed up", saveFile);
                return;
            }
            saveBlockedByCorruptFile = false;
        }
        Path tmp = saveFile.resolveSibling(saveFile.getFileName() + ".tmp");
        try {
            Files.createDirectories(saveFile.getParent());
            JsonObject root = new JsonObject();
            JsonArray arr = new JsonArray();
            records.values().forEach(record -> arr.add(record.toJson()));
            root.add("bots", arr);
            JsonArray groupArr = new JsonArray();
            for (Group group : groups.values()) {
                JsonObject obj = new JsonObject();
                obj.addProperty("id", group.id);
                obj.addProperty("name", group.name);
                obj.addProperty("remark", group.remark == null ? "" : group.remark);
                obj.addProperty("created", group.created);
                groupArr.add(obj);
            }
            root.add("groups", groupArr);
            // Write to a sibling temp file, then move over the real one, so a
            // crash mid-write can never leave a truncated save file behind.
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root));
            try {
                Files.move(tmp, saveFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, saveFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Save failed: {}", e.getMessage());
            try {
                Files.deleteIfExists(tmp);
            } catch (Exception ignored) {
                // Leftover .tmp is harmless; it is overwritten by the next save.
            }
        }
    }
}
