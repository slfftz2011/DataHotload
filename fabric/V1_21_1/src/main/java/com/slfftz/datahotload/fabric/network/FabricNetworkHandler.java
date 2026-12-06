package com.slfftz.datahotload.fabric.network;

import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Fabric implementation of {@link NetworkHandler} for sending
 * {@link DataHotloadPayload} to connected clients.
 * <p>
 * The payload type itself is registered in
 * {@link com.slfftz.datahotload.fabric.DataHotloadFabric#onInitialize()}, so
 * {@link #register()} here is a no-op that only exists to satisfy the interface
 * contract.
 * <p>
 * Vanilla clients that do not have the channel cannot decode the payload; they are
 * skipped via {@link ServerPlayNetworking#canSend} instead of throwing.
 */
public class FabricNetworkHandler implements NetworkHandler<ServerPlayerEntity> {

    private volatile MinecraftServer server;

    public void setServer(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public void sendToPlayer(ServerPlayerEntity player, DataHotloadPayload payload) {
        if (player == null || payload == null) {
            return;
        }
        if (!ServerPlayNetworking.canSend(player, DataHotloadPayloadS2C.ID)) {
            return;
        }
        ServerPlayNetworking.send(player, new DataHotloadPayloadS2C(payload));
    }

    @Override
    public void sendToAllPlayers(DataHotloadPayload payload) {
        MinecraftServer current = this.server;
        if (current == null || payload == null) {
            return;
        }
        DataHotloadPayloadS2C wrapper = new DataHotloadPayloadS2C(payload);
        for (ServerPlayerEntity player : current.getPlayerManager().getPlayerList()) {
            if (ServerPlayNetworking.canSend(player, DataHotloadPayloadS2C.ID)) {
                ServerPlayNetworking.send(player, wrapper);
            }
        }
    }

    @Override
    public void register() {
        // Payload type registration happens in DataHotloadFabric.onInitialize()
        // via PayloadTypeRegistry.playS2C().register(ID, CODEC).
    }
}
