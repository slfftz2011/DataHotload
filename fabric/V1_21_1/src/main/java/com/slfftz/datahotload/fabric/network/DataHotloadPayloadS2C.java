package com.slfftz.datahotload.fabric.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Fabric network payload that wraps the loader-agnostic
 * {@link DataHotloadPayload} for S2C (server-to-client) transmission.
 * <p>
 * Implements the 1.21.1 {@link CustomPayload} API with a registered
 * {@link CustomPayload.Id} and {@link PacketCodec} for serialization.
 * <p>
 * The wire format delegates to {@link DataHotloadPayload#encode()} /
 * {@link DataHotloadPayload#decode(byte[])} for cross-loader compatibility:
 * a VarInt length prefix followed by the raw encoded bytes.
 */
public record DataHotloadPayloadS2C(DataHotloadPayload payload) implements CustomPayload {

    /**
     * Unique channel identifier for this payload type.
     * Matches {@link DataHotloadConstants#CHANNEL_ID}.
     */
    public static final CustomPayload.Id<DataHotloadPayloadS2C> ID =
            new CustomPayload.Id<>(Identifier.of(
                    DataHotloadConstants.CHANNEL_NAMESPACE,
                    DataHotloadConstants.CHANNEL_PATH
            ));

    public static final PacketCodec<PacketByteBuf, DataHotloadPayloadS2C> CODEC = PacketCodec.of(
            (value, buf) -> {
                byte[] data = value.payload.encode();
                buf.writeVarInt(data.length);
                buf.writeBytes(data);
            },
            buf -> {
                int length = buf.readVarInt();
                // Never trust the announced length: a hostile or corrupt packet could
                // otherwise allocate an arbitrary buffer on the client.
                if (length < 0 || length > DataHotloadPayload.MAX_ENCODED_BYTES) {
                    throw new DecoderException("Invalid DataHotload payload length: " + length);
                }
                byte[] data = new byte[length];
                buf.readBytes(data);
                try {
                    return new DataHotloadPayloadS2C(DataHotloadPayload.decode(data));
                } catch (IllegalArgumentException e) {
                    throw new DecoderException("Malformed DataHotload payload", e);
                }
            }
    );

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
