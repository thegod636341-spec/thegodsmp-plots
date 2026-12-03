package com.thegodsmp.plots;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlotsPlugin extends JavaPlugin implements Listener {

    private static class Plot {
        int cx, cz, half, level;
    }

    private final Map<UUID, Plot> plots = new HashMap<>();
    private Economy econ;
    private File dataFile;
    private YamlConfiguration data;
    private World world;
    private Material borderBlock;
    private Material groundBlock;
    private int nextIndex;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        world = getServer().getWorld(getConfig().getString("world", "world"));
        if (world == null) {
            getLogger().severe("World not found. Check 'world' in config.yml");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        borderBlock = Material.matchMaterial(getConfig().getString("border-block", "RED_WOOL"));
        groundBlock = Material.matchMaterial(getConfig().getString("ground-block", "GRASS_BLOCK"));
        if (borderBlock == null) borderBlock = Material.RED_WOOL;
        if (groundBlock == null) groundBlock = Material.GRASS_BLOCK;

        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) {
            econ = rsp.getProvider();
        } else {
            getLogger().warning("Vault economy not found. /plot upgrade is disabled.");
        }

        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        nextIndex = data.getInt("next-index", 0);
        if (data.isConfigurationSection("players")) {
            for (String key : data.getConfigurationSection("players").getKeys(false)) {
                Plot p = new Plot();
                p.cx = data.getInt("players." + key + ".cx");
                p.cz = data.getInt("players." + key + ".cz");
                p.half = data.getInt("players." + key + ".half");
                p.level = data.getInt("players." + key + ".level", 1);
                plots.put(UUID.fromString(key), p);
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void save() {
        data.set("next-index", nextIndex);
        for (Map.Entry<UUID, Plot> e : plots.entrySet()) {
            String k = "players." + e.getKey();
            data.set(k + ".cx", e.getValue().cx);
            data.set(k + ".cz", e.getValue().cz);
            data.set(k + ".half", e.getValue().half);
            data.set(k + ".level", e.getValue().level);
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Could not save data.yml: " + ex.getMessage());
        }
    }

    @Override
    public void onDisable() {
        if (data != null) save();
    }

    private void setAtSurface(int x, int z, Material m) {
        int y = world.getHighestBlockYAt(x, z);
        Block b = world.getBlockAt(x, y, z);
        b.setType(m, false);
    }

    private int borderWidth() {
        return Math.max(1, getConfig().getInt("border-width", 3));
    }

    private void drawRing(int cx, int cz, int half, Material m) {
        for (int layer = 0; layer < borderWidth(); layer++) {
            int h = half - layer;
            for (int x = cx - h; x <= cx + h; x++) {
                setAtSurface(x, cz - h, m);
                setAtSurface(x, cz + h, m);
            }
            for (int z = cz - h + 1; z <= cz + h - 1; z++) {
                setAtSurface(cx - h, z, m);
                setAtSurface(cx + h, z, m);
            }
        }
    }

    private Plot createPlot(UUID id) {
        int spacing = getConfig().getInt("spacing", 200);
        int perRow = 50;
        Plot p = new Plot();
        p.cx = ((nextIndex % perRow) + 1) * spacing;
        p.cz = ((nextIndex / perRow) + 1) * spacing;
        p.half = getConfig().getInt("start-half", 12);
        p.level = 1;
        nextIndex++;
        plots.put(id, p);
        drawRing(p.cx, p.cz, p.half, borderBlock);
        save();
        return p;
    }

    private Location centerOf(Plot p) {
        int y = world.getHighestBlockYAt(p.cx, p.cz) + 1;
        return new Location(world, p.cx + 0.5, y, p.cz + 0.5);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player pl = e.getPlayer();
        if (!plots.containsKey(pl.getUniqueId())) {
            Plot p = createPlot(pl.getUniqueId());
            pl.teleport(centerOf(p));
            pl.sendMessage("Your plot is ready! Use /plot upgrade to make it bigger.");
        }
    }

    private boolean canBuild(Player pl, Location loc) {
        if (pl.hasPermission("thegodsmp.bypass")) return true;
        if (!loc.getWorld().equals(world)) return true;
        Plot p = plots.get(pl.getUniqueId());
        if (p == null) return false;
        int dx = Math.abs(loc.getBlockX() - p.cx);
        int dz = Math.abs(loc.getBlockZ() - p.cz);
        if (dx > p.half || dz > p.half) return false;
        boolean onRing = dx > p.half - borderWidth() || dz > p.half - borderWidth();
        return !onRing;
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (!canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("You can only build inside your own plot.");
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (!canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
            e.getPlayer().sendMessage("You can only build inside your own plot.");
        }
    }

    @EventHandler
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (!canBuild(e.getPlayer(), e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player pl)) {
            sender.sendMessage("Players only.");
            return true;
        }
        Plot p = plots.get(pl.getUniqueId());
        if (p == null) {
            p = createPlot(pl.getUniqueId());
        }
        String sub = args.length > 0 ? args[0].toLowerCase() : "info";
        int size = p.half * 2 + 1;
        int max = getConfig().getInt("max-half", 90);
        double cost = getConfig().getDouble("base-cost", 500) * p.level;

        switch (sub) {
            case "home" -> {
                pl.teleport(centerOf(p));
                pl.sendMessage("Teleported to your plot.");
            }
            case "upgrade" -> {
                if (econ == null) {
                    pl.sendMessage("Economy is not available right now.");
                    return true;
                }
                int step = getConfig().getInt("step", 5);
                if (p.half + step > max) {
                    pl.sendMessage("Your plot is already at the maximum size.");
                    return true;
                }
                if (!econ.has(pl, cost)) {
                    pl.sendMessage("You need " + cost + " coins. You have " + econ.getBalance(pl) + ".");
                    return true;
                }
                econ.withdrawPlayer(pl, cost);
                drawRing(p.cx, p.cz, p.half, groundBlock);
                p.half += step;
                p.level++;
                drawRing(p.cx, p.cz, p.half, borderBlock);
                save();
                int ns = p.half * 2 + 1;
                pl.sendMessage("Plot upgraded to " + ns + "x" + ns + "! Next upgrade costs "
                        + (getConfig().getDouble("base-cost", 500) * p.level) + " coins.");
            }
            default -> {
                pl.sendMessage("Plot size: " + size + "x" + size);
                pl.sendMessage("Next upgrade costs: " + cost + " coins (/plot upgrade)");
                pl.sendMessage("/plot home - go to your plot");
            }
        }
        return true;
    }
                    }
