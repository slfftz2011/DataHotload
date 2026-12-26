package com.slfftz.datahotload.forge.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;
import com.slfftz.datahotload.forge.DataHotloadForge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public class ForgeNetworkHandler implements NetworkHandler<ServerPlayer> {

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(DataHotloadConstants.CHANNEL_NAMESPACE, DataHotloadConstants.CHANNEL_PATH),
            () -> String.valueOf(DataHotloadConstants.PROTOCOL_VERSION),
            NetworkRegistry.acceptMissingOr(String.valueOf(DataHotloadConstants.PROTOCOL_VERSION)),
            NetworkRegistry.acceptMissingOr(String.valueOf(DataHotloadConstants.PROTOCOL_VERSION))
    );

    public static void init() {
        if (ForgeNetworkMessage.REGISTERED.compareAndSet(false, true)) {
            CHANNEL.registerMessage(0, ForgeNetworkMessage.class,
                    ForgeNetworkMessage::encode,
                    ForgeNetworkMessage::decode,
                    ForgeNetworkMessage::handle);
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, DataHotloadPayload payload) {
        if (player == null || payload == null) {
            return;
        }
        try {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new ForgeNetworkMessage(payload));
        } catch (RuntimeException e) {
            DataHotloadForge.LOGGER.debug("[DataHotload] Failed to send payload to {}: {}",
                    player.getName().getString(), e.getMessage());
        }
    }

    @Override
    public void sendToAllPlayers(DataHotloadPayload payload) {
        if (payload == null) {
            return;
        }
        CHANNEL.send(PacketDistributor.ALL.noArg(), new ForgeNetworkMessage(payload));
    }

    @Override
    public void register() {
        init();
    }
}
