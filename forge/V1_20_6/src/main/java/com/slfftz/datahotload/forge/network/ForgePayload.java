package com.slfftz.datahotload.forge.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

public record ForgePayload(DataHotloadPayload inner) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ForgePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    Objects.requireNonNull(ResourceLocation.tryBuild(
                            DataHotloadConstants.CHANNEL_NAMESPACE,
                            DataHotloadConstants.CHANNEL_PATH
                    ))
            );

    public static final StreamCodec<RegistryFriendlyByteBuf, ForgePayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public void encode(@NotNull RegistryFriendlyByteBuf buf, ForgePayload payload) {
            byte[] data = payload.inner.encode();
            buf.writeVarInt(data.length);
            buf.writeBytes(data);
        }

        @Override
        public @NotNull ForgePayload decode(@NotNull RegistryFriendlyByteBuf buf) {
            int length = buf.readVarInt();
            if (length < 0 || length > DataHotloadPayload.MAX_ENCODED_BYTES) {
                throw new DecoderException("Invalid DataHotload payload length: " + length);
            }
            byte[] data = new byte[length];
            buf.readBytes(data);
            try {
                return new ForgePayload(DataHotloadPayload.decode(data));
            } catch (IllegalArgumentException e) {
                throw new DecoderException("Malformed DataHotload payload", e);
            }
        }
    };

    public ForgePayload {
        Objects.requireNonNull(inner, "inner payload");
    }

    @Override
    public CustomPacketPayload.@NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
