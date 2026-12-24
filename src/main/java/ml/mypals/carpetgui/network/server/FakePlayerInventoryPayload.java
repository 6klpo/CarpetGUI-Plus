package ml.mypals.carpetgui.network.server;

import ml.mypals.carpetgui.network.PacketIDs;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;

/**
 * Server -> client simplified inventory snapshot of one fake player plus the
 * requesting player's own main inventory. Only slot + item id + count +
 * display name are sent (no NBT/components), so the snapshot stays valid
 * across the supported versions; the real stacks never leave the server,
 * transfers move them server-side.
 * Bot slots: 0-35 main + hotbar, 36 feet, 37 legs, 38 chest, 39 head,
 * 40 offhand. Player slots: 0-35.
 * cursor is the stack the server currently holds on the requesting
 * player's mouse for this bot (slot = -1, empty when nothing is held);
 * the three booleans are the bot's continuous-action states so toggle
 * buttons can calibrate against the server instead of trusting local state.
 */
//? if >= 1.20.5 {
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record FakePlayerInventoryPayload(String name, boolean online,
                                         List<SlotInfo> botSlots, List<SlotInfo> playerSlots,
                                         String noticeKey, SlotInfo cursor,
                                         boolean attackContinuous, boolean useContinuous,
                                         boolean sneaking) implements CustomPacketPayload {

    public static final Type<FakePlayerInventoryPayload> ID = new Type<>(PacketIDs.FAKE_PLAYER_INVENTORY_ID);
    public static final StreamCodec<FriendlyByteBuf, FakePlayerInventoryPayload> CODEC = StreamCodec.ofMember(FakePlayerInventoryPayload::write, FakePlayerInventoryPayload::new);

    public FakePlayerInventoryPayload(FriendlyByteBuf buf) {
        this(buf.readUtf(), buf.readBoolean(), buf.readList(SlotInfo::read), buf.readList(SlotInfo::read), buf.readUtf(), SlotInfo.read(buf), buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(name);
        buf.writeBoolean(online);
        buf.writeCollection(botSlots, (b, s) -> s.write(b));
        buf.writeCollection(playerSlots, (b, s) -> s.write(b));
        buf.writeUtf(noticeKey);
        cursor.write(buf);
        buf.writeBoolean(attackContinuous);
        buf.writeBoolean(useContinuous);
        buf.writeBoolean(sneaking);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() { return ID; }
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record FakePlayerInventoryPayload(String name, boolean online,
                                         List<SlotInfo> botSlots, List<SlotInfo> playerSlots,
                                         String noticeKey, SlotInfo cursor,
                                         boolean attackContinuous, boolean useContinuous,
                                         boolean sneaking) implements FabricPacket {

    public static final PacketType<FakePlayerInventoryPayload> ID = PacketType.create(
            PacketIDs.FAKE_PLAYER_INVENTORY_ID,
            buf -> new FakePlayerInventoryPayload(buf.readUtf(), buf.readBoolean(), buf.readList(SlotInfo::read), buf.readList(SlotInfo::read), buf.readUtf(), SlotInfo.read(buf), buf.readBoolean(), buf.readBoolean(), buf.readBoolean())
    );

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(name);
        buf.writeBoolean(online);
        buf.writeCollection(botSlots, (b, s) -> s.write(b));
        buf.writeCollection(playerSlots, (b, s) -> s.write(b));
        buf.writeUtf(noticeKey);
        cursor.write(buf);
        buf.writeBoolean(attackContinuous);
        buf.writeBoolean(useContinuous);
        buf.writeBoolean(sneaking);
    }

    @Override
    public PacketType<?> getType() { return ID; }
*///?} else {
/*import net.minecraft.resources.Identifier;

public record FakePlayerInventoryPayload(String name, boolean online,
                                         List<SlotInfo> botSlots, List<SlotInfo> playerSlots,
                                         String noticeKey, SlotInfo cursor,
                                         boolean attackContinuous, boolean useContinuous,
                                         boolean sneaking) {
    public static final Identifier ID = PacketIDs.FAKE_PLAYER_INVENTORY_ID;

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(name);
        buf.writeBoolean(online);
        buf.writeCollection(botSlots, (b, s) -> s.write(b));
        buf.writeCollection(playerSlots, (b, s) -> s.write(b));
        buf.writeUtf(noticeKey);
        cursor.write(buf);
        buf.writeBoolean(attackContinuous);
        buf.writeBoolean(useContinuous);
        buf.writeBoolean(sneaking);
    }

    public static FakePlayerInventoryPayload read(FriendlyByteBuf buf) {
        return new FakePlayerInventoryPayload(buf.readUtf(), buf.readBoolean(), buf.readList(SlotInfo::read), buf.readList(SlotInfo::read), buf.readUtf(), SlotInfo.read(buf), buf.readBoolean(), buf.readBoolean(), buf.readBoolean());
    }
*///?}

    public record SlotInfo(int slot, String itemId, int count, String displayName) {
        public void write(FriendlyByteBuf buf) {
            buf.writeInt(slot);
            buf.writeUtf(itemId);
            buf.writeInt(count);
            buf.writeUtf(displayName);
        }

        public static SlotInfo read(FriendlyByteBuf buf) {
            return new SlotInfo(buf.readInt(), buf.readUtf(), buf.readInt(), buf.readUtf());
        }

        public boolean isEmpty() {
            return itemId == null || itemId.isEmpty() || count <= 0;
        }
    }
}
