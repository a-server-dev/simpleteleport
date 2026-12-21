package com.alpha6000.simpleteleport.command;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.book.TeleportBooks;
import com.alpha6000.simpleteleport.data.PlayerSlots;
import com.alpha6000.simpleteleport.menu.EffectShop;
import com.alpha6000.simpleteleport.menu.PersonalMenu;
import com.alpha6000.simpleteleport.menu.WorldTeleportMenu;
import com.alpha6000.simpleteleport.teleport.Teleporter;
import com.alpha6000.simpleteleport.util.Args;
import com.alpha6000.simpleteleport.util.Locations;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.util.Perms;
import com.alpha6000.simpleteleport.world.WorldRules;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /stp for players; /stp admin is handed to {@link AdminCommand}. */
public final class StpCommand implements CommandExecutor, TabCompleter {
    private final Settings settings;
    private final PlayerSlots slots;
    private final Teleporter teleporter;
    private final WorldRules worldRules;
    private final TeleportBooks books;
    private final PersonalMenu menu;
    private final EffectShop effectShop;
    private final WorldTeleportMenu worldMenu;
    private final AdminCommand admin;

    public StpCommand(Settings settings, PlayerSlots slots, Teleporter teleporter, WorldRules worldRules,
                      TeleportBooks books, PersonalMenu menu, EffectShop effectShop, WorldTeleportMenu worldMenu,
                      AdminCommand admin) {
        this.settings = settings;
        this.slots = slots;
        this.teleporter = teleporter;
        this.worldRules = worldRules;
        this.books = books;
        this.menu = menu;
        this.effectShop = effectShop;
        this.worldMenu = worldMenu;
        this.admin = admin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) {
            sendHelp(sender);
            return true;
        }
        if (sub.equals("admin")) {
            admin.handle(sender, args);
            return true;
        }

        if (!(sender instanceof Player player)) {
            Msg.error(sender, "このコマンドはプレイヤーのみ使用できます。");
            return true;
        }
        slots.remember(player);

        // Run by the clickable links in teleport books; not meant to be typed.
        if (sub.equals("warp")) {
            return books.teleport(player, args, teleporter::shared);
        }

        // Like the shared teleport, the world teleport and event work from every world.
        if (sub.equals("world") || sub.equals("worlds")) {
            worldMenu.open(player);
            return true;
        }
        if (sub.equals("event")) {
            teleporter.toEvent(player);
            return true;
        }
        if (sub.equals("effects") || sub.equals("effect")) {
            effectShop.open(player);
            return true;
        }

        // The menu itself opens anywhere, so the shared teleport is always reachable.
        if (!sub.isEmpty() && !worldRules.canUse(player.getWorld())) {
            Msg.error(player, "このワールドでは個人テレポートを使えません。/stp から共有テレポートは使えます。");
            return true;
        }

        switch (sub) {
            case "" -> menu.open(player, player.getUniqueId(), player.getName(), false);
            case "tp" -> {
                if (args.length < 2) {
                    Msg.usage(player, "/stp tp <" + settings.slotRange() + "|home|spawn>");
                } else {
                    teleportToTarget(player, args[1]);
                }
            }
            case "set" -> handleSet(player, args);
            case "delete" -> handleDelete(player, args);
            case "list" -> handleList(player);
            // Shortcut: /stp 1, /stp home, /stp spawn
            default -> teleportToTarget(player, args[0]);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            List<String> suggestions = new ArrayList<>(List.of("help", "tp", "world", "event", "effects", "set", "delete", "list"));
            if (Perms.isAdmin(sender)) {
                suggestions.add("admin");
            }
            return Args.matching(suggestions, args[0]);
        }
        if (args.length == 2) {
            switch (sub) {
                case "tp" -> {
                    List<String> targets = new ArrayList<>(slotNumbers());
                    targets.add("home");
                    targets.add("spawn");
                    return Args.matching(targets, args[1]);
                }
                case "set", "delete" -> {
                    return Args.matching(slotNumbers(), args[1]);
                }
                default -> {
                }
            }
        }
        if (args.length == 3 && sub.equals("set")) {
            return List.of("[名前]");
        }
        if (sub.equals("admin") && Perms.isAdmin(sender)) {
            return admin.complete(args);
        }
        return Collections.emptyList();
    }

    private void sendHelp(CommandSender sender) {
        String range = settings.slotRange();
        sender.sendMessage(ChatColor.AQUA + "==== Simple Teleport ====");
        helpLine(sender, ChatColor.YELLOW, "/stp", "テレポートGUIを開く");
        helpLine(sender, ChatColor.YELLOW, "/stp tp <" + range + "|home|spawn>", "テレポートする（/stp 1 などの省略形も可）");
        helpLine(sender, ChatColor.YELLOW, "/stp world", "ワールドテレポートを開く（スポーンか、遠くのランダムな場所へ）");
        helpLine(sender, ChatColor.YELLOW, "/stp event", "開催中のイベント地へテレポートする");
        helpLine(sender, ChatColor.YELLOW, "/stp set <" + range + "> [名前]", "現在地をスロットに登録する");
        helpLine(sender, ChatColor.YELLOW, "/stp delete <" + range + ">", "スロットの登録を削除する");
        helpLine(sender, ChatColor.YELLOW, "/stp list", "登録したスロットの一覧");
        helpLine(sender, ChatColor.YELLOW, "/stp effects", "ワープ演出のショップを開く");
        if (Perms.isAdmin(sender)) {
            admin.sendHelp(sender);
        }
    }

    static void helpLine(CommandSender sender, ChatColor color, String usage, String description) {
        sender.sendMessage(color + usage + ChatColor.GRAY + " - " + description);
    }

    private void teleportToTarget(Player player, String rawTarget) {
        if (rawTarget.equalsIgnoreCase("home")) {
            teleporter.toRespawn(player);
            return;
        }
        if (rawTarget.equalsIgnoreCase("spawn")) {
            teleporter.toSpawn(player);
            return;
        }
        int slot = parseSlot(rawTarget);
        if (!settings.isEnabledSlot(slot)) {
            Msg.usage(player, "/stp help で使い方を確認できます。");
            return;
        }
        PlayerSlots.TeleportEntry entry = slots.load(player.getUniqueId(), slot);
        if (entry == null) {
            Msg.error(player, "そのスロットは未登録、またはワールドが見つかりません。");
            return;
        }
        teleporter.request(player, entry.location(), entry.name());
    }

    private void handleSet(Player player, String[] args) {
        int slot = args.length < 2 ? -1 : parseSlot(args[1]);
        if (!settings.isEnabledSlot(slot)) {
            Msg.usage(player, "/stp set <" + settings.slotRange() + "> [名前]");
            return;
        }
        if (!worldRules.canRegister(player.getWorld())) {
            Msg.error(player, "このワールドはテレポート先として登録できません。");
            return;
        }
        List<String> words = Args.parse(args, 2);
        if (words == null) {
            Msg.error(player, "引用符 \" が閉じられていません。");
            return;
        }
        String name = words.isEmpty() ? slots.storedName(player.getUniqueId(), slot) : String.join(" ", words);
        if (name.length() > Settings.MAX_NAME_LENGTH) {
            Msg.error(player, "名前は" + Settings.MAX_NAME_LENGTH + "文字以内にしてください。");
            return;
        }
        slots.save(player.getUniqueId(), player.getName(), slot, name, player.getLocation());
        Msg.ok(player, "スロット " + slot + " に「" + name + "」を登録しました。");
    }

    private void handleDelete(Player player, String[] args) {
        int slot = args.length < 2 ? -1 : parseSlot(args[1]);
        if (!settings.isEnabledSlot(slot)) {
            Msg.usage(player, "/stp delete <" + settings.slotRange() + ">");
            return;
        }
        if (!slots.isRegistered(player.getUniqueId(), slot)) {
            Msg.error(player, "スロット " + slot + " は未登録です。");
            return;
        }
        String name = slots.storedName(player.getUniqueId(), slot);
        slots.delete(player.getUniqueId(), slot);
        Msg.warn(player, "スロット " + slot + "「" + name + "」を削除しました。");
    }

    private void handleList(Player player) {
        UUID playerId = player.getUniqueId();
        player.sendMessage(ChatColor.AQUA + "==== 登録スロット ====");
        for (int slot = 1; slot <= settings.slotCount(); slot++) {
            String line;
            if (!slots.isRegistered(playerId, slot)) {
                line = ChatColor.DARK_GRAY + "未登録";
            } else {
                PlayerSlots.TeleportEntry entry = slots.load(playerId, slot);
                line = entry == null
                        ? ChatColor.RED + slots.storedName(playerId, slot) + ChatColor.GRAY
                                + " （ワールドが見つかりません: " + slots.storedWorld(playerId, slot) + "）"
                        : ChatColor.WHITE + entry.name() + ChatColor.GRAY + " （" + Locations.format(entry.location()) + "）";
            }
            player.sendMessage(ChatColor.YELLOW + String.valueOf(slot) + ". " + line);
        }
    }

    private static int parseSlot(String rawSlot) {
        try {
            int slot = Integer.parseInt(rawSlot);
            return slot >= 1 && slot <= Settings.MAX_TELEPORT_SLOTS ? slot : -1;
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    private List<String> slotNumbers() {
        List<String> numbers = new ArrayList<>();
        for (int slot = 1; slot <= settings.slotCount(); slot++) {
            numbers.add(String.valueOf(slot));
        }
        return numbers;
    }
}
