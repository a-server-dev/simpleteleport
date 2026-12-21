package com.alpha6000.simpleteleport.data;

import com.alpha6000.simpleteleport.util.Yamls;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;

/** data.yml: player slots and names, the world teleports and random cooldowns, and the event location. */
public final class DataStore {
    private final Plugin plugin;
    private final File file;
    private FileConfiguration config;

    public DataStore(Plugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "data.yml");
        config = YamlConfiguration.loadConfiguration(file);
    }

    /** Replaced on reload, so always fetch it again rather than keeping it. */
    FileConfiguration config() {
        return config;
    }

    /** False (keeping the current data) if the file cannot be read. */
    public boolean reload() {
        try {
            config = Yamls.load(file);
            return true;
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().warning("data.yml の再読み込みに失敗しました: " + exception.getMessage());
            return false;
        }
    }

    public void save() {
        try {
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            config.save(file);
        } catch (IOException exception) {
            plugin.getLogger().warning("data.yml の保存に失敗しました: " + exception.getMessage());
        }
    }
}
