package com.slfftz.datahotload.bukkit;

import com.slfftz.datahotload.bukkit.network.BukkitNetworkHandler;
import com.slfftz.datahotload.core.common.DataHotloadConstants;
import com.slfftz.datahotload.core.server.ReloadResult;
import com.slfftz.datahotload.core.server.ServerEntryPoint;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.List;

/**
 * Bukkit/Paper 1.21 entry point for DataHotload.
 * <p>
 * Wires the loader-agnostic {@link ServerEntryPoint} to Bukkit services:
 * <ul>
 *   <li>{@link BukkitNetworkHandler} for plugin-messaging broadcast</li>
 *   <li>{@link BukkitDatapackReloader} for triggering datapack reloads</li>
 *   <li>The primary world's folder as the watched {@code datapacks} root</li>
 * </ul>
 * Bukkit has no client entry point: players must install the matching
 * Fabric/NeoForge mod client-side to decode the pushed payloads.
 */
public final class DataHotloadBukkit extends JavaPlugin {

    private BukkitNetworkHandler networkHandler;
    private BukkitDatapackReloader reloader;
    private ServerEntryPoint<Player> serverEntryPoint;

    @Override
    public void onEnable() {
        List<World> worlds = getServer().getWorlds();
        if (worlds.isEmpty()) {
            getLogger().severe("[DataHotload] No worlds loaded, disabling datapack watcher");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.networkHandler = new BukkitNetworkHandler(this);
        this.reloader = new BukkitDatapackReloader(this);

        // ServerEntryPoint resolves worldDir.resolve("datapacks") internally, so the
        // world root is passed here, not the datapacks subdirectory.
        Path worldDir = worlds.get(0).getWorldFolder().toPath();
        getLogger().info("[DataHotload] World directory: " + worldDir);

        this.serverEntryPoint = new ServerEntryPoint<>(worldDir, reloader, networkHandler);
        this.serverEntryPoint.start();

        getLogger().info("[DataHotload] Enabled on " + Bukkit.getName() + " "
                + getServer().getMinecraftVersion()
                + " (channel: " + DataHotloadConstants.CHANNEL_ID + ", version: "
                + DataHotloadConstants.VERSION + ")");
    }

    @Override
    public void onDisable() {
        if (serverEntryPoint != null) {
            serverEntryPoint.stop();
            serverEntryPoint = null;
        }
        if (networkHandler != null) {
            networkHandler.unregister();
            networkHandler = null;
        }
        getLogger().info("[DataHotload] Disabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("datahotload")) {
            return false;
        }
        if (serverEntryPoint == null) {
            sender.sendMessage("[DataHotload] Plugin is not initialised yet");
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage("[DataHotload] Usage: /" + label + " reload|status");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload": {
                sender.sendMessage("[DataHotload] Triggering manual datapack reload...");
                // ServerEntryPoint.triggerReload() already broadcasts failures to clients.
                ReloadResult result = serverEntryPoint.triggerReload();
                if (result.isSuccess()) {
                    sender.sendMessage("[DataHotload] Reload succeeded in " + result.getDurationMs() + "ms");
                } else {
                    sender.sendMessage("[DataHotload] Reload FAILED: " + result.getErrorMessage());
                }
                return true;
            }
            case "status": {
                sender.sendMessage("[DataHotload] Watching: " + serverEntryPoint.getWatcher().isRunning()
                        + " | Last changed: " + serverEntryPoint.getWatcher().getLastChangedName()
                        + " | Errors: " + serverEntryPoint.getErrorHistory().size());
                return true;
            }
            default:
                sender.sendMessage("[DataHotload] Unknown subcommand: " + args[0]
                        + ". Usage: /" + label + " reload|status");
                return true;
        }
    }

    public ServerEntryPoint<Player> getServerEntryPoint() {
        return serverEntryPoint;
    }
}
