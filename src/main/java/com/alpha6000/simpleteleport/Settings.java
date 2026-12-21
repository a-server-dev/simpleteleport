package com.alpha6000.simpleteleport;

import org.bukkit.configuration.file.FileConfiguration;

/** Values from config.yml's teleport section, read again on /stp admin reload. */
public final class Settings {
    /** Most slots the menu has room for. */
    public static final int MAX_TELEPORT_SLOTS = 5;
    public static final int MAX_NAME_LENGTH = 64;

    private int cooldownSeconds;
    private int warmupSeconds;
    private int slotCount;
    private int randomCooldownMinutes;
    private int randomMinDistance;
    private int randomMaxDistance;

    public void load(FileConfiguration config) {
        cooldownSeconds = Math.max(0, config.getInt("teleport.cooldown-seconds", 30));
        warmupSeconds = Math.max(0, config.getInt("teleport.warmup-seconds", 3));
        slotCount = Math.max(1, Math.min(MAX_TELEPORT_SLOTS, config.getInt("teleport.slot-count", MAX_TELEPORT_SLOTS)));
        randomCooldownMinutes = Math.max(0, config.getInt("world-teleport.random-cooldown-minutes", 180));
        randomMinDistance = Math.max(0, config.getInt("world-teleport.random-min-distance", 3000));
        randomMaxDistance = Math.max(randomMinDistance + 1, config.getInt("world-teleport.random-max-distance", 6000));
    }

    /** Minutes a player waits between random world teleports; 0 for none. */
    public int randomCooldownMinutes() {
        return randomCooldownMinutes;
    }

    /** A random world teleport lands at least this far (blocks) from the world spawn. */
    public int randomMinDistance() {
        return randomMinDistance;
    }

    /** ...and at most this far, unless the world border is closer. */
    public int randomMaxDistance() {
        return randomMaxDistance;
    }

    /** Seconds after a personal teleport before the next one; 0 for none. */
    public int cooldownSeconds() {
        return cooldownSeconds;
    }

    /** Countdown before a personal teleport; 0 for instant. */
    public int warmupSeconds() {
        return warmupSeconds;
    }

    /** Slots each player can register, 1 to {@link #MAX_TELEPORT_SLOTS}. */
    public int slotCount() {
        return slotCount;
    }

    public boolean isEnabledSlot(int slot) {
        return slot >= 1 && slot <= slotCount;
    }

    /** "1-5", or "1" with a single slot. */
    public String slotRange() {
        return slotCount == 1 ? "1" : "1-" + slotCount;
    }
}
