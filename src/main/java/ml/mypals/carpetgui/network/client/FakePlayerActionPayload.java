package ml.mypals.carpetgui.network.client;

import java.util.ArrayList;
import java.util.List;
import ml.mypals.carpetgui.network.PacketIDs;
import net.minecraft.network.FriendlyByteBuf;

/**
 * One client -> server fake-player operation.
 * action: see constants below. slot is used by the single-slot actions:
 * for the bot 0-35 = main inventory + hotbar, 36 = feet, 37 = legs,
 * 38 = chest, 39 = head, 40 = offhand; for the requesting player 0-35.
 * half = right-click variant (pick up half / place one / drag one each).
 * slots carries encoded slot ids for the batch / drag actions:
 * bot slots as-is (0-40), player slots as 100 + slot (100-135), so one
 * list can span both inventories. For ACTION_BOT_COMMAND, slot is the
 * sub-command code (see FakePlayerManager).
 */
//? if >= 1.20.5 {
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half,
                                      List<Integer> slots, String text) implements CustomPacketPayload {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;
    /** Shift-click / shift-sweep / take-all / give-all: whole stacks, encoded slots. */
    public static final int ACTION_TRANSFER_BATCH = 6;
    /** Vanilla-style click on one encoded slot (pick up / place / merge / swap). */
    public static final int ACTION_CLICK_SLOT = 7;
    /** Release after dragging the cursor stack over encoded slots. */
    public static final int ACTION_DRAG_DISTRIBUTE = 8;
    /** Carpet /player action command; slot = sub-command code. */
    public static final int ACTION_BOT_COMMAND = 9;
    /** Screen closed / switched away: give the cursor stack back. */
    public static final int ACTION_RETURN_CURSOR = 10;
    // Batch summon: name carries the spec (bot*5 / bot1,bot2 / bot1-5).
    public static final int ACTION_BATCH_SPAWN = 11;
    // Summon every recorded offline bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_SPAWN_ALL = 12;
    // Recall every online recorded bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_KILL_ALL = 13;
    // Batch summon by count only: slot = how many (1-20), name ignored.
    // The server auto-generates bot + next free numbers, avoiding existing
    // records and online real players, and marks the new records batch.
    public static final int ACTION_BATCH_SPAWN_AUTO = 14;
    // Set bot remark: name = bot, text = remark ("" clears).
    public static final int ACTION_SET_BOT_REMARK = 15;
    // Set group remark: name = group id, text = remark ("" clears).
    public static final int ACTION_SET_GROUP_REMARK = 16;
    // Delete a whole batch group: name = group id.
    public static final int ACTION_DELETE_GROUP = 17;
    // Care toggle: name = bot, slot = flag (0 restock, 1 tool protect,
    // 2 tool replace), half = on/off.
    public static final int ACTION_SET_CARE = 18;
    // Auto-join toggle: name = bot, half = on/off.
    public static final int ACTION_SET_AUTO_JOIN = 19;
    // Stop every action of every online bot in one group: name = group id
    // ("" = single/manual bots).
    public static final int ACTION_STOP_ALL_GROUP = 20;
    // Remote summon: name = bot name ("" = auto botN), text =
    // "x,y,z,yaw,pitch,dimension" (dimension: current/overworld/nether/end).
    public static final int ACTION_REMOTE_SPAWN = 21;

    public static final Type<FakePlayerActionPayload> ID = new Type<>(PacketIDs.FAKE_PLAYER_ACTION_ID);
    public static final StreamCodec<FriendlyByteBuf, FakePlayerActionPayload> CODEC
            = StreamCodec.ofMember(FakePlayerActionPayload::write, FakePlayerActionPayload::new);

    public FakePlayerActionPayload(FriendlyByteBuf buf) {
        this(buf.readUtf(), buf.readInt(), buf.readInt(), buf.readBoolean(), readSlots(buf), buf.readUtf());
    }

    public FakePlayerActionPayload(String name, int action, int slot, boolean half) {
        this(name, action, slot, half, List.of(), "");
    }

    public FakePlayerActionPayload(String name, int action, int slot, boolean half, String text) {
        this(name, action, slot, half, List.of(), text == null ? "" : text);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
        List<Integer> list = this.slots == null ? List.of() : this.slots;
        buf.writeVarInt(list.size());
        for (int encoded : list) {
            buf.writeVarInt(encoded);
        }
        buf.writeUtf(this.text == null ? "" : this.text);
    }

    static List<Integer> readSlots(FriendlyByteBuf buf) {
        // Cap the list: a full drag over both inventories is 77 slots, so
        // anything far beyond that is a broken / hostile client.
        int size = Math.max(0, Math.min(128, buf.readVarInt()));
        List<Integer> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(buf.readVarInt());
        }
        return list;
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half,
                                      List<Integer> slots, String text) implements FabricPacket {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;
    // Shift-click / shift-sweep / take-all / give-all: whole stacks, encoded slots.
    public static final int ACTION_TRANSFER_BATCH = 6;
    // Vanilla-style click on one encoded slot (pick up / place / merge / swap).
    public static final int ACTION_CLICK_SLOT = 7;
    // Release after dragging the cursor stack over encoded slots.
    public static final int ACTION_DRAG_DISTRIBUTE = 8;
    // Carpet /player action command; slot = sub-command code.
    public static final int ACTION_BOT_COMMAND = 9;
    // Screen closed / switched away: give the cursor stack back.
    public static final int ACTION_RETURN_CURSOR = 10;
    // Batch summon: name carries the spec (bot*5 / bot1,bot2 / bot1-5).
    public static final int ACTION_BATCH_SPAWN = 11;
    // Summon every recorded offline bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_SPAWN_ALL = 12;
    // Recall every online recorded bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_KILL_ALL = 13;
    // Batch summon by count only: slot = how many (1-20), name ignored.
    // The server auto-generates bot + next free numbers, avoiding existing
    // records and online real players, and marks the new records batch.
    public static final int ACTION_BATCH_SPAWN_AUTO = 14;
    // Set bot remark: name = bot, text = remark ("" clears).
    public static final int ACTION_SET_BOT_REMARK = 15;
    // Set group remark: name = group id, text = remark ("" clears).
    public static final int ACTION_SET_GROUP_REMARK = 16;
    // Delete a whole batch group: name = group id.
    public static final int ACTION_DELETE_GROUP = 17;
    // Care toggle: name = bot, slot = flag (0 restock, 1 tool protect,
    // 2 tool replace), half = on/off.
    public static final int ACTION_SET_CARE = 18;
    // Auto-join toggle: name = bot, half = on/off.
    public static final int ACTION_SET_AUTO_JOIN = 19;
    // Stop every action of every online bot in one group: name = group id
    // ("" = single/manual bots).
    public static final int ACTION_STOP_ALL_GROUP = 20;
    // Remote summon: name = bot name ("" = auto botN), text =
    // "x,y,z,yaw,pitch,dimension" (dimension: current/overworld/nether/end).
    public static final int ACTION_REMOTE_SPAWN = 21;

    public static final PacketType<FakePlayerActionPayload> ID = PacketType.create(
            PacketIDs.FAKE_PLAYER_ACTION_ID,
            buf -> new FakePlayerActionPayload(buf.readUtf(), buf.readInt(), buf.readInt(),
                    buf.readBoolean(), readSlots(buf), buf.readUtf())
    );

    public FakePlayerActionPayload(String name, int action, int slot, boolean half) {
        this(name, action, slot, half, List.of(), "");
    }

    public FakePlayerActionPayload(String name, int action, int slot, boolean half, String text) {
        this(name, action, slot, half, List.of(), text == null ? "" : text);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
        List<Integer> list = this.slots == null ? List.of() : this.slots;
        buf.writeVarInt(list.size());
        for (int encoded : list) {
            buf.writeVarInt(encoded);
        }
        buf.writeUtf(this.text == null ? "" : this.text);
    }

    static List<Integer> readSlots(FriendlyByteBuf buf) {
        // Cap the list: a full drag over both inventories is 77 slots, so
        // anything far beyond that is a broken / hostile client.
        int size = Math.max(0, Math.min(128, buf.readVarInt()));
        List<Integer> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(buf.readVarInt());
        }
        return list;
    }

    @Override
    public PacketType<?> getType() {
        return ID;
    }
}
*///?} else {
/*import net.minecraft.resources.Identifier;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half,
                                      List<Integer> slots, String text) {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;
    // Shift-click / shift-sweep / take-all / give-all: whole stacks, encoded slots.
    public static final int ACTION_TRANSFER_BATCH = 6;
    // Vanilla-style click on one encoded slot (pick up / place / merge / swap).
    public static final int ACTION_CLICK_SLOT = 7;
    // Release after dragging the cursor stack over encoded slots.
    public static final int ACTION_DRAG_DISTRIBUTE = 8;
    // Carpet /player action command; slot = sub-command code.
    public static final int ACTION_BOT_COMMAND = 9;
    // Screen closed / switched away: give the cursor stack back.
    public static final int ACTION_RETURN_CURSOR = 10;
    // Batch summon: name carries the spec (bot*5 / bot1,bot2 / bot1-5).
    public static final int ACTION_BATCH_SPAWN = 11;
    // Summon every recorded offline bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_SPAWN_ALL = 12;
    // Recall every online recorded bot of one group (name = group id,
    // "" = single/manual bots).
    public static final int ACTION_KILL_ALL = 13;
    // Batch summon by count only: slot = how many (1-20), name ignored.
    // The server auto-generates bot + next free numbers, avoiding existing
    // records and online real players, and marks the new records batch.
    public static final int ACTION_BATCH_SPAWN_AUTO = 14;
    // Set bot remark: name = bot, text = remark ("" clears).
    public static final int ACTION_SET_BOT_REMARK = 15;
    // Set group remark: name = group id, text = remark ("" clears).
    public static final int ACTION_SET_GROUP_REMARK = 16;
    // Delete a whole batch group: name = group id.
    public static final int ACTION_DELETE_GROUP = 17;
    // Care toggle: name = bot, slot = flag (0 restock, 1 tool protect,
    // 2 tool replace), half = on/off.
    public static final int ACTION_SET_CARE = 18;
    // Auto-join toggle: name = bot, half = on/off.
    public static final int ACTION_SET_AUTO_JOIN = 19;
    // Stop every action of every online bot in one group: name = group id
    // ("" = single/manual bots).
    public static final int ACTION_STOP_ALL_GROUP = 20;
    // Remote summon: name = bot name ("" = auto botN), text =
    // "x,y,z,yaw,pitch,dimension" (dimension: current/overworld/nether/end).
    public static final int ACTION_REMOTE_SPAWN = 21;

    public static final Identifier ID = PacketIDs.FAKE_PLAYER_ACTION_ID;

    public FakePlayerActionPayload(String name, int action, int slot, boolean half) {
        this(name, action, slot, half, List.of(), "");
    }

    public FakePlayerActionPayload(String name, int action, int slot, boolean half, String text) {
        this(name, action, slot, half, List.of(), text == null ? "" : text);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
        List<Integer> list = this.slots == null ? List.of() : this.slots;
        buf.writeVarInt(list.size());
        for (int encoded : list) {
            buf.writeVarInt(encoded);
        }
        buf.writeUtf(this.text == null ? "" : this.text);
    }

    static List<Integer> readSlots(FriendlyByteBuf buf) {
        // Cap the list: a full drag over both inventories is 77 slots, so
        // anything far beyond that is a broken / hostile client.
        int size = Math.max(0, Math.min(128, buf.readVarInt()));
        List<Integer> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(buf.readVarInt());
        }
        return list;
    }

    public static FakePlayerActionPayload read(FriendlyByteBuf buf) {
        return new FakePlayerActionPayload(buf.readUtf(), buf.readInt(), buf.readInt(),
                buf.readBoolean(), readSlots(buf), buf.readUtf());
    }
}
*///?}
