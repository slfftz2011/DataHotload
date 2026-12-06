package com.slfftz.datahotload.bukkit.network;

import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.common.network.DataHotloadPayload;
import com.slfftz.datahotload.core.common.network.NetworkHandler;

import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.logging.Level;

/**
 * Bukkit/Paper implementation of {@link NetworkHandler} backed by the
 * Plugin Messaging Channel API.
 * <p>
 * The server registers an <em>outgoing</em> channel named
 * {@value DataHotloadConstants#CHANNEL_ID} and pushes serialized
 * {@link DataHotloadPayload} bytes onto it. Only clients that run the matching
 * Fabric/NeoForge mod can decode these messages; players without the mod ignore
 * the bytes.
 * <p>
 * Bukkit caps a plugin message at {@link #MAX_PLUGIN_MESSAGE_BYTES}, so oversized
 * payloads are sent without their stack trace instead of being dropped by the
 * transport layer.
 */
public class BukkitNetworkHandler implements NetworkHandler<Player> {

    /** Hard limit of the plugin messaging transport. */
    public static final int MAX_PLUGIN_MESSAGE_BYTES = 32767;

    private final JavaPlugin plugin;

    public BukkitNetworkHandler(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void register() {
        plugin.getServer().getMessenger()
                .registerOutgoingPluginChannel(plugin, DataHotloadConstants.CHANNEL_ID);
        plugin.getLogger().info("[DataHotload] Registered outgoing plugin channel: "
                + DataHotloadConstants.CHANNEL_ID);
    }

    @Override
    public void sendToPlayer(Player player, DataHotloadPayload payload) {
        if (player == null || payload == null) {
            return;
        }
        send(player, payload, Level.WARNING);
    }

    @Override
    public void sendToAllPlayers(DataHotloadPayload payload) {
        if (payload == null) {
            return;
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            send(player, payload, Level.FINE);
        }
    }

    private void send(Player player, DataHotloadPayload payload, Level failureLevel) {
        byte[] data = encodeMessage(payload);
        if (data == null) {
            return;
        }
        try {
            player.sendPluginMessage(plugin, DataHotloadConstants.CHANNEL_ID, data);
        } catch (Exception e) {
            // The player may have disconnected mid-send, or the client does not
            // support the channel; either way the remaining players must still get it.
            plugin.getLogger().log(failureLevel,
                    "[DataHotload] Failed to send payload to " + player.getName(), e);
        }
    }

    private byte[] encodeMessage(DataHotloadPayload payload) {
        byte[] body = payload.encode();
        if (body.length + 5 > MAX_PLUGIN_MESSAGE_BYTES) {
            // Keep the message, drop the (large) stack trace so the codec still decodes.
            List<String> trace = payload.getStackTrace();
            int keep = Math.min(trace.size(), 20);
            List<String> trimmed = trace.subList(0, keep);
            body = new DataHotloadPayload(payload.getProtocolVersion(), payload.getTimestamp(),
                    payload.getSeverity(), payload.getDatapackName(),
                    payload.getErrorMessage(), trimmed).encode();
            if (body.length + 5 > MAX_PLUGIN_MESSAGE_BYTES) {
                plugin.getLogger().warning("[DataHotload] Payload still exceeds the plugin message limit, dropping it");
                return null;
            }
        }
        byte[] prefix = encodeVarInt(body.length);
        byte[] result = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(body, 0, result, prefix.length, body.length);
        return result;
    }

    private static byte[] encodeVarInt(int value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(5);
        while (true) {
            if ((value & ~0x7F) == 0) {
                out.write(value);
                break;
            }
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        return out.toByteArray();
    }

    /**
     * Unregister the outgoing channel. Called from {@code onDisable}.
     */
    public void unregister() {
        try {
            plugin.getServer().getMessenger()
                    .unregisterOutgoingPluginChannel(plugin, DataHotloadConstants.CHANNEL_ID);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.FINE, "[DataHotload] Failed to unregister channel", e);
        }
    }
}
