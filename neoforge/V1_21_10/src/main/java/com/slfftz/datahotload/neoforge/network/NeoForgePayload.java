package com.slfftz.datahotload.neoforge.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * NeoForge-wrapped {@link CustomPacketPayload} that carries a core {@link DataHotloadPayload}.
 * <p>
 * Serialization delegates to the core payload's own binary format via
 * {@link DataHotloadPayload#encode()} and {@link DataHotloadPayload#decode(byte[])}.
 * <p>
 * Channel ID: {@value DataHotloadConstants#CHANNEL_ID}
 */
public record NeoForgePayload(DataHotloadPayload inner) implements CustomPacketPayload {

    /** Payload type identifier registered with NeoForge's networking system. */
    public static final CustomPacketPayload.Type<NeoForgePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Objects.requireNonNull(ResourceLocation.tryBuild(
                            DataHotloadConstants.CHANNEL_NAMESPACE,
                            DataHotloadConstants.CHANNEL_PATH
                    ))
            );

    /**
     * Wire format: VarInt length prefix followed by the raw bytes of
     * {@link DataHotloadPayload#encode()}. The length is validated before the array
     * is allocated so a corrupt or hostile packet cannot request an arbitrary buffer.
     */
    public static final StreamCodec<FriendlyByteBuf, NeoForgePayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public void encode(@NotNull FriendlyByteBuf buf, NeoForgePayload payload) {
            byte[] data = payload.inner.encode();
            buf.writeVarInt(data.length);
            buf.writeBytes(data);
        }

        @Override
        public @NotNull NeoForgePayload decode(@NotNull FriendlyByteBuf buf) {
            int length = buf.readVarInt();
            if (length < 0 || length > DataHotloadPayload.MAX_ENCODED_BYTES) {
                throw new DecoderException("Invalid DataHotload payload length: " + length);
            }
            byte[] data = new byte[length];
            buf.readBytes(data);
            try {
                return new NeoForgePayload(DataHotloadPayload.decode(data));
            } catch (IllegalArgumentException e) {
                throw new DecoderException("Malformed DataHotload payload", e);
            }
        }
    };

    public NeoForgePayload {
        Objects.requireNonNull(inner, "inner payload");
    }

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
