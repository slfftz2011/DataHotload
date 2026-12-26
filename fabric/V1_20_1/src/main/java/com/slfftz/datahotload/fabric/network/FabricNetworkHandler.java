package com.slfftz.datahotload.fabric.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

public class FabricNetworkHandler implements NetworkHandler<ServerPlayerEntity> {

    public static final Identifier CHANNEL = new Identifier(
            DataHotloadConstants.CHANNEL_NAMESPACE, DataHotloadConstants.CHANNEL_PATH);

    private volatile MinecraftServer server;

    public void setServer(MinecraftServer server) {
        this.server = server;
    }

    public static void registerChannel() {
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL, (server, player, handler, buf, responseSender) -> {
            // S2C channel: no serverbound messages expected.
        });
    }

    public static void writePayload(PacketByteBuf buf, DataHotloadPayload payload) {
        byte[] data = payload.encode();
        buf.writeVarInt(data.length);
        buf.writeBytes(data);
    }

    public static DataHotloadPayload readPayload(PacketByteBuf buf) {
        int length = buf.readVarInt();
        if (length < 0 || length > DataHotloadPayload.MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException("Invalid DataHotload payload length: " + length);
        }
        byte[] data = new byte[length];
        buf.readBytes(data);
        return DataHotloadPayload.decode(data);
    }

    @Override
    public void sendToPlayer(ServerPlayerEntity player, DataHotloadPayload payload) {
        if (player == null || payload == null || !ServerPlayNetworking.canSend(player, CHANNEL)) {
            return;
        }
        PacketByteBuf buf = PacketByteBufs.create();
        writePayload(buf, payload);
        ServerPlayNetworking.send(player, CHANNEL, buf);
    }

    @Override
    public void sendToAllPlayers(DataHotloadPayload payload) {
        MinecraftServer current = this.server;
        if (current == null || payload == null) {
            return;
        }
        for (ServerPlayerEntity player : current.getPlayerManager().getPlayerList()) {
            if (ServerPlayNetworking.canSend(player, CHANNEL)) {
                PacketByteBuf buf = PacketByteBufs.create();
                writePayload(buf, payload);
                ServerPlayNetworking.send(player, CHANNEL, buf);
            }
        }
    }

    @Override
    public void register() {
        registerChannel();
    }
}
