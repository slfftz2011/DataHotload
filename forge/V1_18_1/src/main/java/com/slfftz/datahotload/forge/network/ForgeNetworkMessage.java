package com.slfftz.datahotload.forge.network;

import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.forge.client.DataHotloadForgeClient;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.network.NetworkEvent;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public class ForgeNetworkMessage {

    static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    private final DataHotloadPayload payload;

    public ForgeNetworkMessage(DataHotloadPayload payload) {
        this.payload = payload;
    }

    public DataHotloadPayload getPayload() {
        return payload;
    }

    public static void encode(ForgeNetworkMessage message, FriendlyByteBuf buf) {
        byte[] data = message.payload.encode();
        buf.writeVarInt(data.length);
        buf.writeBytes(data);
    }

    public static ForgeNetworkMessage decode(FriendlyByteBuf buf) {
        int length = buf.readVarInt();
        if (length < 0 || length > DataHotloadPayload.MAX_ENCODED_BYTES) {
            throw new DecoderException("Invalid DataHotload payload length: " + length);
        }
        byte[] data = new byte[length];
        buf.readBytes(data);
        try {
            return new ForgeNetworkMessage(DataHotloadPayload.decode(data));
        } catch (IllegalArgumentException e) {
            throw new DecoderException("Malformed DataHotload payload", e);
        }
    }

    public static void handle(ForgeNetworkMessage message, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        if (context.getDirection().getReceptionSide() == LogicalSide.CLIENT) {
            context.enqueueWork(() -> DataHotloadForgeClient.onPayloadReceived(message.payload));
        }
        context.setPacketHandled(true);
    }
}
