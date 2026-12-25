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

public record FakePlayersSyncPayload(List<BotInfo> bots, List<GroupInfo> groups, List<String> dimensions, String noticeKey, String noticeArg) implements CustomPacketPayload {

    public static final Type<FakePlayersSyncPayload> ID = new Type<>(PacketIDs.FAKE_PLAYERS_SYNC_ID);
    public static final StreamCodec<FriendlyByteBuf, FakePlayersSyncPayload> CODEC = StreamCodec.ofMember(FakePlayersSyncPayload::write, FakePlayersSyncPayload::new);

    public FakePlayersSyncPayload(FriendlyByteBuf buf) {
        this(buf.readList(BotInfo::read), buf.readList(GroupInfo::read), buf.readList(b -> b.readUtf()), buf.readUtf(), buf.readUtf());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeCollection(groups, (b, group) -> group.write(b));
        buf.writeCollection(dimensions == null ? List.of() : dimensions, (b, dim) -> b.writeUtf(dim));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() { return ID; }
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record FakePlayersSyncPayload(List<BotInfo> bots, List<GroupInfo> groups, List<String> dimensions, String noticeKey, String noticeArg) implements FabricPacket {

    public static final PacketType<FakePlayersSyncPayload> ID = PacketType.create(
            PacketIDs.FAKE_PLAYERS_SYNC_ID,
            buf -> new FakePlayersSyncPayload(buf.readList(BotInfo::read), buf.readList(GroupInfo::read), buf.readList(b -> b.readUtf()), buf.readUtf(), buf.readUtf())
    );

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeCollection(groups, (b, group) -> group.write(b));
        buf.writeCollection(dimensions == null ? List.of() : dimensions, (b, dim) -> b.writeUtf(dim));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    @Override
    public PacketType<?> getType() { return ID; }
*///?} else {
/*import net.minecraft.resources.Identifier;

public record FakePlayersSyncPayload(List<BotInfo> bots, List<GroupInfo> groups, List<String> dimensions, String noticeKey, String noticeArg) {
    public static final Identifier ID = PacketIDs.FAKE_PLAYERS_SYNC_ID;

    public void write(FriendlyByteBuf buf) {
        buf.writeCollection(bots, (b, bot) -> bot.write(b));
        buf.writeCollection(groups, (b, group) -> group.write(b));
        buf.writeCollection(dimensions == null ? List.of() : dimensions, (b, dim) -> b.writeUtf(dim));
        buf.writeUtf(noticeKey);
        buf.writeUtf(noticeArg);
    }

    public static FakePlayersSyncPayload read(FriendlyByteBuf buf) {
        return new FakePlayersSyncPayload(buf.readList(BotInfo::read), buf.readList(GroupInfo::read), buf.readList(b -> b.readUtf()), buf.readUtf(), buf.readUtf());
    }
*///?}

    // One batch-summon group (小组): id, auto name, user remark, creation order.
    public record GroupInfo(String id, String name, String remark, long created) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(id == null ? "" : id);
            buf.writeUtf(name == null ? "" : name);
            buf.writeUtf(remark == null ? "" : remark);
            buf.writeLong(created);
        }

        public static GroupInfo read(FriendlyByteBuf buf) {
            return new GroupInfo(buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readLong());
        }
    }

    // batch: summoned via batch summon; groupId says which 小组 it is in.
    public record BotInfo(String name, boolean online, double x, double y, double z,
                          String dimension, float yaw, float pitch, String gameMode,
                          long lastJoin, long lastLeave, boolean batch, String groupId, String remark,
                          int careFlags, boolean autoJoin) {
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
            buf.writeUtf(groupId == null ? "" : groupId);
            buf.writeUtf(remark == null ? "" : remark);
            buf.writeInt(careFlags);
            buf.writeBoolean(autoJoin);
        }

        public static BotInfo read(FriendlyByteBuf buf) {
            return new BotInfo(buf.readUtf(), buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readUtf(), buf.readFloat(), buf.readFloat(), buf.readUtf(),
                    buf.readLong(), buf.readLong(), buf.readBoolean(), buf.readUtf(), buf.readUtf(),
                    buf.readInt(), buf.readBoolean());
        }
    }
}
