package com.alpha6000.simpleteleport.teleport;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.plugin.Plugin;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Finds a safe spot on the ground far from a world's spawn. Chunks load asynchronously, one try at a time;
 * an ocean, lava or a hole in the End just means another try.
 */
public final class RandomSpot {
    private static final int TRIES = 16;
    /** Keep this far inside the world border. */
    private static final int BORDER_MARGIN = 32;
    private static final Set<Material> UNSAFE_GROUND = Set.of(
            Material.MAGMA_BLOCK, Material.CACTUS, Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.POWDER_SNOW,
            Material.SWEET_BERRY_BUSH, Material.POINTED_DRIPSTONE, Material.FIRE, Material.SOUL_FIRE,
            Material.BEDROCK, Material.WITHER_ROSE);

    private RandomSpot() {
    }

    /** Calls {@code done} on the main thread with the spot, or with null if every try failed. */
    public static void find(Plugin plugin, World world, int minDistance, int maxDistance, Consumer<Location> done) {
        attempt(plugin, world, minDistance, maxDistance, TRIES, done);
    }

    private static void attempt(Plugin plugin, World world, int minDistance, int maxDistance, int triesLeft,
                                Consumer<Location> done) {
        if (triesLeft <= 0 || !plugin.isEnabled()) {
            done.accept(null);
            return;
        }
        Location center = world.getSpawnLocation();
        int[] xz = pick(world, center, minDistance, maxDistance);
        world.getChunkAtAsync(xz[0] >> 4, xz[1] >> 4).whenComplete((chunk, error) -> {
            Runnable next = () -> {
                if (!plugin.isEnabled()) {
                    return;
                }
                Location spot = error == null ? safeSpot(world, xz[0], xz[1]) : null;
                if (spot != null) {
                    done.accept(spot);
                } else {
                    attempt(plugin, world, minDistance, maxDistance, triesLeft - 1, done);
                }
            };
            if (Bukkit.isPrimaryThread()) {
                next.run();
            } else if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, next);
            }
        });
    }

    /** A point at a random angle, between the two distances from spawn, kept inside the border. */
    private static int[] pick(World world, Location center, int minDistance, int maxDistance) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        WorldBorder border = world.getWorldBorder();
        double borderX = border.getCenter().getX();
        double borderZ = border.getCenter().getZ();
        double half = border.getSize() / 2 - BORDER_MARGIN;
        // How far the border lets us go from spawn in the worst direction.
        double room = half - Math.max(Math.abs(center.getX() - borderX), Math.abs(center.getZ() - borderZ));
        double max = Math.min(maxDistance, Math.max(16, room));
        double min = Math.min(minDistance, max * 0.5);
        double angle = random.nextDouble(Math.PI * 2);
        double distance = min + random.nextDouble() * (max - min);
        double x = center.getX() + Math.cos(angle) * distance;
        double z = center.getZ() + Math.sin(angle) * distance;
        x = Math.max(borderX - half, Math.min(borderX + half, x));
        z = Math.max(borderZ - half, Math.min(borderZ + half, z));
        return new int[]{(int) Math.floor(x), (int) Math.floor(z)};
    }

    /** Standing room on solid ground at this column, or null. */
    private static Location safeSpot(World world, int x, int z) {
        if (world.getEnvironment() == World.Environment.NETHER) {
            // The roof is bedrock: look down from below it for an open floor.
            int top = Math.min(world.getLogicalHeight(), world.getMaxHeight()) - 3;
            for (int y = top; y > world.getMinHeight() + 1; y--) {
                if (standable(world, x, y, z)) {
                    return center(world, x, y + 1, z);
                }
            }
            return null;
        }
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (y <= world.getMinHeight() || y >= world.getMaxHeight() - 2) {
            return null;
        }
        return standable(world, x, y, z) ? center(world, x, y + 1, z) : null;
    }

    /** Solid, harmless ground at y with two open, dry blocks above it. */
    private static boolean standable(World world, int x, int y, int z) {
        Block ground = world.getBlockAt(x, y, z);
        Material type = ground.getType();
        if (!type.isSolid() || ground.isLiquid() || UNSAFE_GROUND.contains(type)) {
            return false;
        }
        Block feet = ground.getRelative(0, 1, 0);
        Block head = ground.getRelative(0, 2, 0);
        return open(feet) && open(head);
    }

    private static boolean open(Block block) {
        Material type = block.getType();
        return block.isPassable() && !block.isLiquid() && type != Material.FIRE && type != Material.SOUL_FIRE
                && type != Material.POWDER_SNOW && type != Material.SWEET_BERRY_BUSH && type != Material.WITHER_ROSE;
    }

    private static Location center(World world, int x, int y, int z) {
        return new Location(world, x + 0.5, y, z + 0.5);
    }
}
