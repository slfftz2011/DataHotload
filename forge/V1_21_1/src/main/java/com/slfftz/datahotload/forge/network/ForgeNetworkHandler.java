package com.slfftz.datahotload.forge.network;

import com.mojang.logging.LogUtils;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

public class ForgeNetworkHandler implements NetworkHandler<ServerPlayer> {

    private static final Logger LOGGER = LogUtils.getLogger();

    private final MinecraftServer server;

    public ForgeNetworkHandler(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public void sendToPlayer(ServerPlayer player, DataHotloadPayload payload) {
        if (player == null || payload == null) {
            return;
        }
        try {
            player.connection.send(new ClientboundCustomPayloadPacket(new ForgePayload(payload)));
        } catch (UnsupportedOperationException e) {
            LOGGER.debug("[DataHotload] {} cannot receive the payload channel: {}", player.getName().getString(), e.getMessage());
        } catch (RuntimeException e) {
            LOGGER.warn("[DataHotload] Failed to send payload to {}: {}", player.getName().getString(), e.getMessage());
        }
    }

    @Override
    public void sendToAllPlayers(DataHotloadPayload payload) {
        if (payload == null || server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendToPlayer(player, payload);
        }
    }

    @Override
    public void register() {
    }
}
