package ml.mypals.carpetgui.network.client;

import ml.mypals.carpetgui.network.PacketIDs;
import net.minecraft.network.FriendlyByteBuf;

/**
 * One client -> server fake-player operation.
 * action: see constants below. slot is only used by the transfer actions:
 * for the bot 0-35 = main inventory + hotbar, 36 = feet, 37 = legs,
 * 38 = chest, 39 = head, 40 = offhand; for the requesting player 0-35.
 * half = right-click transfer (move half of the stack, rounded up).
 */
//? if >= 1.20.5 {
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half) implements CustomPacketPayload {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;

    public static final Type<FakePlayerActionPayload> ID = new Type<>(PacketIDs.FAKE_PLAYER_ACTION_ID);
    public static final StreamCodec<FriendlyByteBuf, FakePlayerActionPayload> CODEC
            = StreamCodec.ofMember(FakePlayerActionPayload::write, FakePlayerActionPayload::new);

    public FakePlayerActionPayload(FriendlyByteBuf buf) {
        this(buf.readUtf(), buf.readInt(), buf.readInt(), buf.readBoolean());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half) implements FabricPacket {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;

    public static final PacketType<FakePlayerActionPayload> ID = PacketType.create(
            PacketIDs.FAKE_PLAYER_ACTION_ID,
            buf -> new FakePlayerActionPayload(buf.readUtf(), buf.readInt(), buf.readInt(), buf.readBoolean())
    );

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
    }

    @Override
    public PacketType<?> getType() {
        return ID;
    }
}
*///?} else {
/*import net.minecraft.resources.Identifier;

public record FakePlayerActionPayload(String name, int action, int slot, boolean half) {

    public static final int ACTION_SPAWN = 0;
    public static final int ACTION_KILL = 1;
    public static final int ACTION_INVENTORY = 2;
    public static final int ACTION_TAKE_FROM_BOT = 3;
    public static final int ACTION_GIVE_TO_BOT = 4;
    public static final int ACTION_DELETE_RECORD = 5;

    public static final Identifier ID = PacketIDs.FAKE_PLAYER_ACTION_ID;

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(this.name);
        buf.writeInt(this.action);
        buf.writeInt(this.slot);
        buf.writeBoolean(this.half);
    }

    public static FakePlayerActionPayload read(FriendlyByteBuf buf) {
        return new FakePlayerActionPayload(buf.readUtf(), buf.readInt(), buf.readInt(), buf.readBoolean());
    }
}
*///?}
