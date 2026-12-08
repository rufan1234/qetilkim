package az.katilkim;

import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** data.yml: koordinatlar, slot atamaları ve istatistikler. */
public class DataStore {

    private final KatilKim plugin;
    private final File file;
    private YamlConfiguration yml;

    public DataStore(KatilKim plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        load();
    }

    public void load() {
        plugin.getDataFolder().mkdirs();
        yml = YamlConfiguration.loadConfiguration(file);
    }

    public void save() {
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("data.yml kaydedilemedi: " + e.getMessage());
        }
    }

    public YamlConfiguration raw() { return yml; }

    public void setLoc(String path, Location loc) {
        yml.set(path, loc);
        save();
    }

    public Location getLoc(String path) {
        return yml.getLocation(path);
    }

    public boolean arenaExists() {
        return yml.getBoolean("arena.created", false);
    }

    public void createArena() {
        yml.set("arena.created", true);
        save();
    }

    public void deleteArena() {
        yml.set("arena", null);
        save();
    }

    public void addStat(UUID id, String key) {
        String p = "stats." + id + "." + key;
        yml.set(p, yml.getInt(p, 0) + 1);
        save();
    }
}
