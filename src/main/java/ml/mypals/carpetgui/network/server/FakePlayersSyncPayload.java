package ml.mypals.carpetgui.network.server;

import ml.mypals.carpetgui.network.PacketIDs;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;

/**
 * Server -> client list of recorded fake players for this world.
 * noticeKey/noticeArg carry an optional one-line feedback message
 * (translation key + one argument, empty key = no notice).
 */
//? if >= 1.20.5 {
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record FakePlayersSyncPayload(List<BotInfo> bots, String noticeKey, String noticeArg) implements CustomPacketPayload {

    public static final Type<FakePlayersSyncPayload> ID = new Type<>(PacketIDs.FAKE_PLAYERS_SYNC_ID);
    public static final StreamCodec<FriendlyByteBuf, FakePlayersSyncPayload> CODEC = StreamCodec.ofMember(FakePlayersSyncPayload::write, FakePlayersSyncPayload::new);

    public FakePlayersSyncPayload(FriendlyByteBuf buf) {
        this(buf.readList(BotInfo::read), buf.readUtf(), buf.readUtf());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() { return ID; }
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record FakePlayersSyncPayload(List<BotInfo> bots, String noticeKey, String noticeArg) implements FabricPacket {

    public static final PacketType<FakePlayersSyncPayload> ID = PacketType.create(
            PacketIDs.FAKE_PLAYERS_SYNC_ID,
            buf -> new FakePlayersSyncPayload(buf.readList(BotInfo::read), buf.readUtf(), buf.readUtf())
    );

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    @Override
    public PacketType<?> getType() { return ID; }
*///?} else {
/*import net.minecraft.resources.Identifier;

public record FakePlayersSyncPayload(List<BotInfo> bots, String noticeKey, String noticeArg) {
    public static final Identifier ID = PacketIDs.FAKE_PLAYERS_SYNC_ID;

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    public static FakePlayersSyncPayload read(FriendlyByteBuf buf) {
        return new FakePlayersSyncPayload(buf.readList(BotInfo::read), buf.readUtf(), buf.readUtf());
    }
*///?}

    // batch: summoned via batch summon, shown in the separate batch group.
    public record BotInfo(String name, boolean online, double x, double y, double z,
                          String dimension, float yaw, float pitch, String gameMode,
                          long lastJoin, long lastLeave, boolean batch) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(name);
            buf.writeBoolean(online);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeUtf(dimension);
            buf.writeFloat(yaw);
            buf.writeFloat(pitch);
            buf.writeUtf(gameMode);
            buf.writeLong(lastJoin);
            buf.writeLong(lastLeave);
            buf.writeBoolean(batch);
        }

        public static BotInfo read(FriendlyByteBuf buf) {
            return new BotInfo(buf.readUtf(), buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readUtf(), buf.readFloat(), buf.readFloat(), buf.readUtf(),
                    buf.readLong(), buf.readLong(), buf.readBoolean());
        }
    }
}
