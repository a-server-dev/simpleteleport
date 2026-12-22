package com.alpha6000.simpleteleport.data;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The worlds OPs offer in the world teleport menu, each with a name and an item icon, and each player's
 * cooldown for the random teleport. The random teleport is off for a world until an OP allows it. Kept in data.yml so the cooldown survives a restart.
 */
public final class WorldTeleports {
    /** Most worlds the menu has room for (four rows). */
    public static final int MAX_ENTRIES = 36;

    /**
     * A world offered in the menu. {@code random} says whether its random teleport may be used: off until an
     * OP allows it. {@code world()} is null while that world is not loaded.
     */
    public record Entry(String worldName, String name, Material icon, boolean random) {
        public World world() {
            return Bukkit.getWorld(worldName);
        }
    }

    private final DataStore store;
    /** Told after the list changed; the wiki page listens. */
    private Runnable onChange = () -> {
    };

    public WorldTeleports(DataStore store) {
        this.store = store;
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    private FileConfiguration data() {
        return store.config();
    }

    public List<Entry> entries() {
        List<Entry> entries = new ArrayList<>();
        for (Map<?, ?> map : data().getMapList("world-teleports")) {
            Object world = map.get("world");
            if (world == null) {
                continue;
            }
            Object name = map.get("name");
            Material icon = map.get("icon") == null ? null : Material.matchMaterial(String.valueOf(map.get("icon")));
            entries.add(new Entry(String.valueOf(world), name == null ? String.valueOf(world) : String.valueOf(name),
                    icon == null || !icon.isItem() || icon.isAir() ? defaultIcon(Bukkit.getWorld(String.valueOf(world))) : icon,
                    Boolean.TRUE.equals(map.get("random"))));
        }
        return entries;
    }

    public Entry find(String worldName) {
        for (Entry entry : entries()) {
            if (entry.worldName().equals(worldName)) {
                return entry;
            }
        }
        return null;
    }

    /** Adds the world, or replaces it if it is already there (keeping its place). */
    public void put(Entry updated) {
        String worldName = updated.worldName();
        List<Entry> entries = entries();
        boolean replaced = false;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).worldName().equals(worldName)) {
                entries.set(i, updated);
                replaced = true;
            }
        }
        if (!replaced) {
            entries.add(updated);
        }
        write(entries);
    }

    public void remove(String worldName) {
        List<Entry> entries = entries();
        entries.removeIf(entry -> entry.worldName().equals(worldName));
        write(entries);
    }

    private void write(List<Entry> entries) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Entry entry : entries) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("world", entry.worldName());
            map.put("name", entry.name());
            map.put("icon", entry.icon().getKey().getKey());
            map.put("random", entry.random());
            list.add(map);
        }
        data().set("world-teleports", list);
        store.save();
        onChange.run();
    }

    /** Grass, netherrack or end stone by the kind of world. */
    public static Material defaultIcon(World world) {
        if (world == null) {
            return Material.GRASS_BLOCK;
        }
        return switch (world.getEnvironment()) {
            case NETHER -> Material.NETHERRACK;
            case THE_END -> Material.END_STONE;
            default -> Material.GRASS_BLOCK;
        };
    }

    // ---- Random teleport cooldown

    /** Seconds until the player may use the random teleport again; 0 when they may now. */
    public long randomCooldownSeconds(UUID playerId) {
        long until = data().getLong("random-cooldowns." + playerId, 0L);
        long remaining = until - System.currentTimeMillis();
        return remaining <= 0 ? 0 : (remaining + 999L) / 1000L;
    }

    public void startRandomCooldown(UUID playerId, int minutes) {
        if (minutes <= 0) {
            return;
        }
        data().set("random-cooldowns." + playerId, System.currentTimeMillis() + minutes * 60_000L);
        store.save();
    }

    /** "2時間13分", "45分", "30秒". */
    public static String formatWait(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600 + 59) / 60;
        if (minutes == 60) {
            hours++;
            minutes = 0;
        }
        if (hours > 0) {
            return minutes > 0 ? hours + "時間" + minutes + "分" : hours + "時間";
        }
        return seconds >= 60 ? minutes + "分" : seconds + "秒";
    }
}
