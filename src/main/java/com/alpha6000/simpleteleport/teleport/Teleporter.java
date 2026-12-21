package com.alpha6000.simpleteleport.teleport;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.data.Places;
import com.alpha6000.simpleteleport.effect.EffectSet;
import com.alpha6000.simpleteleport.effect.Effects;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.world.WorldRules;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Every teleport goes through here. Personal ones count down and set a cooldown; shared ones (points,
 * world teleports, event) are instant where /stp is allowed and count down elsewhere.
 */
public final class Teleporter implements Listener {
    /** Countdown for a shared teleport started in a world where /stp is not allowed. */
    private static final int SHARED_WARMUP_SECONDS = 3;
    /** Two sneaks within this time cancel the countdown. */
    private static final long DOUBLE_SNEAK_MILLIS = 500L;

    private final Plugin plugin;
    private final Settings settings;
    private final WorldRules worldRules;
    private final Places places;
    private final Effects effects;
    private final Map<UUID, Long> cooldownUntil = new HashMap<>();
    private final Map<UUID, PendingTeleport> pendingTeleports = new HashMap<>();

    public Teleporter(Plugin plugin, Settings settings, WorldRules worldRules, Places places, Effects effects) {
        this.plugin = plugin;
        this.effects = effects;
        this.settings = settings;
        this.worldRules = worldRules;
        this.places = places;
    }

    /** The main world's spawn, or null before any world is loaded. */
    public static Location initialSpawn() {
        World world = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        return world == null ? null : world.getSpawnLocation();
    }

    public long cooldownRemainingSeconds(UUID playerId) {
        long remaining = cooldownUntil.getOrDefault(playerId, 0L) - System.currentTimeMillis();
        return remaining <= 0 ? 0 : (remaining + 999L) / 1000L;
    }

    // ---- Destinations

    public void toSpawn(Player player) {
        request(player, initialSpawn(), "初期スポーン");
    }

    public void toRespawn(Player player) {
        Location respawnLocation = player.getRespawnLocation();
        if (respawnLocation == null) {
            Msg.error(player, "リスポーン地点が設定されていません。");
            return;
        }
        request(player, respawnLocation, "リスポーン地点");
    }


    /** Same rules as the shared teleport: works anywhere, counts down where /stp is not allowed. */
    public void toEvent(Player player) {
        Places.EventSpot event = places.activeEvent();
        if (event == null) {
            Msg.bar(player, NamedTextColor.RED, "開催中のイベントはありません");
            return;
        }
        shared(player, event.location(), event.name());
    }

    // ---- Kinds of teleport

    /** A personal teleport: countdown (if configured) and cooldown. */
    public void request(Player player, Location destination, String label) {
        if (!checkDestination(player, destination) || isWaiting(player) || !checkCooldown(player)) {
            return;
        }
        Location target = destination.clone();
        if (settings.warmupSeconds() <= 0) {
            perform(player, target, label, true, effects.forPlayer(player), null);
            return;
        }
        startWarmup(player, target, label, settings.warmupSeconds(), true, null);
    }

    /** Shared points: instant where /stp is allowed, otherwise a fixed countdown (no cooldown either way). */
    public void shared(Player player, Location destination, String label) {
        shared(player, destination, label, null);
    }

    /** As {@link #shared(Player, Location, String)}, running {@code arrived} once the player has moved. */
    public void shared(Player player, Location destination, String label, Runnable arrived) {
        if (worldRules.canUse(player.getWorld())) {
            if (!checkDestination(player, destination)) {
                return;
            }
            cancelPending(player, null);
            perform(player, destination, label, false, effects.forPlayer(player), arrived);
            return;
        }
        if (!checkDestination(player, destination) || isWaiting(player)) {
            return;
        }
        startWarmup(player, destination.clone(), label, SHARED_WARMUP_SECONDS, false, arrived);
    }

    /** True while the player is counting down to a teleport. */
    public boolean isPending(Player player) {
        return pendingTeleports.containsKey(player.getUniqueId());
    }

    /** Now, with no countdown or cooldown (editors jumping to a point, the void rescue). */
    public void immediately(Player player, Location destination, String label) {
        if (!checkDestination(player, destination)) {
            return;
        }
        // Prevent an earlier personal teleport from firing after the instant move.
        cancelPending(player, null);
        perform(player, destination, label, false, effects.forPlayer(player), null);
    }

    private static boolean checkDestination(Player player, Location destination) {
        if (destination == null || destination.getWorld() == null) {
            Msg.bar(player, NamedTextColor.RED, "テレポート先のワールドが見つかりません");
            return false;
        }
        return true;
    }

    private boolean isWaiting(Player player) {
        if (pendingTeleports.containsKey(player.getUniqueId())) {
            Msg.bar(player, NamedTextColor.RED, "すでにテレポート待機中です");
            return true;
        }
        return false;
    }

    private boolean checkCooldown(Player player) {
        long remainingSeconds = cooldownRemainingSeconds(player.getUniqueId());
        if (settings.cooldownSeconds() <= 0 || remainingSeconds <= 0) {
            return true;
        }
        Msg.bar(player, NamedTextColor.RED, "次のテレポートまで " + remainingSeconds + " 秒待ってください");
        return false;
    }

    // ---- Countdown

    private void startWarmup(Player player, Location target, String label, int warmupSeconds, boolean applyCooldown,
                             Runnable arrived) {
        Msg.bar(player, NamedTextColor.YELLOW, "スニーク2回でキャンセル（ダメージでもキャンセル）");
        int totalTicks = warmupSeconds * 20;
        EffectSet worn = effects.forPlayer(player);
        PendingTeleport pending = new PendingTeleport(player, TeleportEffects.countdownBar(label, warmupSeconds), worn);
        player.showBossBar(pending.bar);
        worn.start(player);
        int[] elapsed = {0};
        pending.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline()) {
                cancelPending(player, null);
                return;
            }
            int tick = ++elapsed[0];
            if (tick >= totalTicks) {
                PendingTeleport done = pendingTeleports.remove(player.getUniqueId());
                if (done != null) {
                    done.cancel();
                    perform(player, target, label, applyCooldown, worn, arrived);
                }
                return;
            }
            worn.tick(player, target, tick, totalTicks);
            if (tick % 20 == 0) {
                // The bar drops one step per second (a third each second for a 3-second countdown).
                int secondsLeft = (totalTicks - tick + 19) / 20;
                pending.bar.progress(Math.max(0f, (float) secondsLeft / warmupSeconds));
                pending.bar.name(TeleportEffects.countdownTitle(label, secondsLeft));
            }
        }, 1L, 1L);
        pendingTeleports.put(player.getUniqueId(), pending);
    }

    private void perform(Player player, Location destination, String label, boolean applyCooldown, EffectSet worn,
                         Runnable arrived) {
        if (!player.isOnline()) {
            return;
        }
        Location from = player.getLocation();
        if (!player.teleport(destination)) {
            Msg.bar(player, NamedTextColor.RED, "テレポートに失敗しました");
            return;
        }
        worn.departure(player, from);
        worn.arrival(player, destination);
        if (applyCooldown && settings.cooldownSeconds() > 0) {
            cooldownUntil.put(player.getUniqueId(), System.currentTimeMillis() + settings.cooldownSeconds() * 1000L);
        }
        Msg.bar(player, NamedTextColor.GREEN, label + " へテレポートしました");
        if (arrived != null) {
            arrived.run();
        }
    }

    /** Message null: stop quietly (no notice, no cancel effect). */
    private void cancelPending(Player player, String message) {
        PendingTeleport pending = pendingTeleports.remove(player.getUniqueId());
        if (pending == null) {
            return;
        }
        pending.cancel();
        if (message != null && player.isOnline()) {
            Msg.bar(player, NamedTextColor.RED, message);
            TeleportEffects.cancelled(player);
        }
    }

    /** On disable. */
    public void cancelAll() {
        for (PendingTeleport pending : pendingTeleports.values()) {
            pending.cancel();
        }
        pendingTeleports.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancelPending(event.getPlayer(), null);
    }

    /** Pressing sneak twice quickly during the countdown cancels it. */
    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) {
            return;
        }
        Player player = event.getPlayer();
        PendingTeleport pending = pendingTeleports.get(player.getUniqueId());
        if (pending == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - pending.lastSneak <= DOUBLE_SNEAK_MILLIS) {
            cancelPending(player, "テレポートをキャンセルしました");
        } else {
            pending.lastSneak = now;
        }
    }

    // MONITOR + ignoreCancelled: only damage that other plugins let through cancels the warmup.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            cancelPending(player, "ダメージを受けたためテレポートをキャンセルしました");
        }
    }

    private static final class PendingTeleport {
        private final Player player;
        private final BossBar bar;
        private final EffectSet effects;
        private BukkitTask task;
        /** When sneak was last pressed during this countdown (0 = not yet). */
        private long lastSneak;

        private PendingTeleport(Player player, BossBar bar, EffectSet effects) {
            this.player = player;
            this.bar = bar;
            this.effects = effects;
        }

        /** Stops the countdown, removes the bar and stops the effects. */
        private void cancel() {
            task.cancel();
            player.hideBossBar(bar);
            effects.end(player);
        }
    }
}
