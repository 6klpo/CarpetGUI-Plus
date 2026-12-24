package ml.mypals.carpetgui.network.client;

import ml.mypals.carpetgui.network.PacketIDs;
import net.minecraft.network.FriendlyByteBuf;

//? if >= 1.20.5 {
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

public record RequestFakePlayersPayload() implements CustomPacketPayload {

    public static final Type<RequestFakePlayersPayload> ID =
            new Type<>(PacketIDs.REQUEST_FAKE_PLAYERS_ID);

    public static final StreamCodec<FriendlyByteBuf, RequestFakePlayersPayload> CODEC =
            StreamCodec.ofMember(RequestFakePlayersPayload::write, b -> new RequestFakePlayersPayload());

    public void write(FriendlyByteBuf buf) {}

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return ID;
    }

}
//?} elif >= 1.19.4 {
/*import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;

public record RequestFakePlayersPayload() implements FabricPacket {

    public static final PacketType<RequestFakePlayersPayload> ID = PacketType.create(PacketIDs.REQUEST_FAKE_PLAYERS_ID,
            byteBuf -> new RequestFakePlayersPayload());

    public void write(FriendlyByteBuf buf) { }

    @Override
    public PacketType<?> getType() {
        return ID;
    }
}
*///?} else {
/*import net.minecraft.resources.Identifier;

public record RequestFakePlayersPayload() {
    public static final Identifier ID = PacketIDs.REQUEST_FAKE_PLAYERS_ID;

    public void write(FriendlyByteBuf buf) {}

    public static RequestFakePlayersPayload read(FriendlyByteBuf buf) {
        return new RequestFakePlayersPayload();
    }
}
*///?}
