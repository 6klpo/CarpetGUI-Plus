package ml.mypals.carpetgui.fakePlayer;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
     * Singleplayer owner always may manage bots (the integrated server is
     * theirs); on a real server OP level 2+ is required.
     */
    public boolean isAllowed(ServerPlayer requester) {
        if (server.isSingleplayer()) {
            return true;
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

    // -------------------------------------------------------------- tracking

    public void onJoin(ServerPlayer player) {
        if (!isFakePlayer(player)) {
            return;
        }
        FakePlayerRecord record = records.computeIfAbsent(player.getName().getString(), FakePlayerRecord::new);
        updateFromPlayer(record, player);
        record.lastJoin = System.currentTimeMillis();
        save();
    }

    public void onLeave(ServerPlayer player) {
        if (!isFakePlayer(player)) {
            return;
        }
        FakePlayerRecord record = records.computeIfAbsent(player.getName().getString(), FakePlayerRecord::new);
        updateFromPlayer(record, player);
        record.lastLeave = System.currentTimeMillis();
        save();
    }

    /** Called when the server closes so still-online bots keep their spot. */
    public void recordAllOnlineAsLeft() {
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
        bots.sort(Comparator.comparing((FakePlayersSyncPayload.BotInfo b) -> !b.online())
                .thenComparing(FakePlayersSyncPayload.BotInfo::name, String.CASE_INSENSITIVE_ORDER));
        return bots;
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
        return findOnlineBot(name) != null
                ? "gui.bots.notice.spawned"
                : "gui.bots.notice.spawn_failed";
    }

    public String kill(String name) {
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        FakePlayerRecord record = records.computeIfAbsent(name, FakePlayerRecord::new);
        updateFromPlayer(record, bot);
        record.lastLeave = System.currentTimeMillis();
        save();
        execute("player " + name + " kill");
        return "gui.bots.notice.killed";
    }

    public String deleteRecord(String name) {
        if (findOnlineBot(name) != null) {
            return "gui.bots.notice.online_cannot_delete";
        }
        if (records.remove(name) != null) {
            save();
            return "gui.bots.notice.deleted";
        }
        return "gui.bots.notice.not_found";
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
        ServerPlayer bot = findOnlineBot(name);
        List<FakePlayerInventoryPayload.SlotInfo> botSlots = bot != null
                ? snapshot(bot, true) : List.of();
        return new FakePlayerInventoryPayload(name, bot != null, botSlots,
                snapshot(requester, false), noticeKey == null ? "" : noticeKey);
    }

    private List<FakePlayerInventoryPayload.SlotInfo> snapshot(ServerPlayer player, boolean botSide) {
        int size = botSide ? 41 : 36;
        List<FakePlayerInventoryPayload.SlotInfo> slots = new ArrayList<>(size);
        for (int slot = 0; slot < size; slot++) {
            ItemStack stack = getSlotStack(player, slot);
            if (stack == null || stack.isEmpty()) {
                slots.add(new FakePlayerInventoryPayload.SlotInfo(slot, "", 0, ""));
            } else {
                Object key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                slots.add(new FakePlayerInventoryPayload.SlotInfo(slot,
                        key == null ? "" : key.toString(),
                        stack.getCount(),
                        stack.getHoverName().getString()));
            }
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
        ServerPlayer bot = findOnlineBot(name);
        if (bot == null) {
            return "gui.bots.notice.not_online";
        }
        int maxSlot = fromBot ? 40 : 35;
        if (slot < 0 || slot > maxSlot) {
            return "gui.bots.notice.invalid_slot";
        }
        try {
            ServerPlayer sourceOwner = fromBot ? bot : requester;
            ItemStack source = getSlotStack(sourceOwner, slot);
            if (source == null || source.isEmpty()) {
                return "";
            }
            int amount = half ? (source.getCount() + 1) / 2 : source.getCount();

            if (!fromBot && amount == source.getCount()) {
                // Giving an equippable item to the bot equips it when the
                // matching equipment slot is free (armor / shield offhand).
                EquipmentSlot equipment = LivingEntity.getEquipmentSlotForItem(source);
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

    private void load() {
        if (!Files.exists(saveFile)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(saveFile)).getAsJsonObject();
            JsonArray arr = root.getAsJsonArray("bots");
            if (arr != null) {
                for (JsonElement element : arr) {
                    try {
                        FakePlayerRecord record = FakePlayerRecord.fromJson(element.getAsJsonObject());
                        if (isValidName(record.name)) {
                            records.put(record.name, record);
                        }
                    } catch (Exception ignored) {
                        // Skip one corrupt entry instead of losing the whole list.
                    }
                }
            }
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Load failed: {}", e.getMessage());
        }
    }

    private void save() {
        try {
            Files.createDirectories(saveFile.getParent());
            JsonObject root = new JsonObject();
            JsonArray arr = new JsonArray();
            records.values().forEach(record -> arr.add(record.toJson()));
            root.add("bots", arr);
            Files.writeString(saveFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (Exception e) {
            CarpetGUI.LOGGER.error("[FakePlayers] Save failed: {}", e.getMessage());
        }
    }
}
