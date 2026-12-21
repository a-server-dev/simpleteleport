package com.alpha6000.simpleteleport.command;

import com.alpha6000.simpleteleport.Simpleteleport;
import com.alpha6000.simpleteleport.book.Stands;
import com.alpha6000.simpleteleport.book.TeleportBooks;
import com.alpha6000.simpleteleport.data.Places;
import com.alpha6000.simpleteleport.data.PlayerSlots;
import com.alpha6000.simpleteleport.menu.PersonalMenu;
import com.alpha6000.simpleteleport.util.Args;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.util.Perms;
import com.alpha6000.simpleteleport.world.WorldRules;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /stp admin ... */
public final class AdminCommand {
    private final Simpleteleport plugin;
    private final PlayerSlots slots;
    private final Places places;
    private final WorldRules worldRules;
    private final TeleportBooks books;
    private final Stands stands;
    private final PersonalMenu menu;

    public AdminCommand(Simpleteleport plugin, PlayerSlots slots, Places places, WorldRules worldRules,
                        TeleportBooks books, Stands stands, PersonalMenu menu) {
        this.plugin = plugin;
        this.slots = slots;
        this.places = places;
        this.worldRules = worldRules;
        this.books = books;
        this.stands = stands;
        this.menu = menu;
    }

    void handle(CommandSender sender, String[] args) {
        if (!Perms.isAdmin(sender)) {
            Msg.error(sender, "このコマンドを実行する権限がありません。");
            return;
        }
        String target = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        switch (target) {
            case "reload" -> reload(sender);
            case "point" -> books.point(sender, args);
            case "book" -> books.book(sender, args);
            case "stand" -> stands.give(sender);
            case "event" -> event(sender, args);
            case "player" -> openPlayerMenu(sender, args);
            case "world" -> worldRules.command(sender, args);
            default -> sendHelp(sender);
        }
    }

    List<String> complete(String[] args) {
        if (args.length == 2) {
            // "world" takes no arguments to complete: its subcommands are kept for typing but hidden.
            return Args.matching(List.of("point", "book", "stand", "event", "player", "world", "reload"), args[1]);
        }
        String target = args[1].toLowerCase(Locale.ROOT);
        String last = args[args.length - 1];
        switch (target) {
            case "point" -> {
                if (args.length == 3) {
                    return Args.matching(List.of("add", "remove", "list"), last);
                }
                if (args.length == 4) {
                    return Args.matching(Args.quoted(books.groups()), last);
                }
                if (args.length == 5 && args[2].equalsIgnoreCase("remove")) {
                    return Args.matching(Args.quoted(books.names(Args.unquote(args[3]))), last);
                }
                if (args.length == 5 && args[2].equalsIgnoreCase("add")) {
                    return List.of("<名前>");
                }
            }
            case "book" -> {
                if (args.length == 3) {
                    return Args.matching(Args.quoted(books.groups()), last);
                }
            }
            case "player" -> {
                if (args.length == 3) {
                    return Args.matching(slots.knownPlayerNames(), last);
                }
            }
            default -> {
            }
        }
        return Collections.emptyList();
    }

    void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "---- 管理者 ----");
        line(sender, "/stp admin point add <グループ> <名前>", "現在地を共有地点に追加（同名は上書き）");
        line(sender, "/stp admin point remove <グループ> <名前>", "共有地点を削除");
        line(sender, "/stp admin point list [グループ]", "共有地点の一覧");
        line(sender, "/stp admin book [グループ]", "テレポート本をもらう（省略で全グループの目次付き）");
        line(sender, "/stp admin stand", "置くと全グループの行き先一覧になる書見台をもらう");
        line(sender, "/stp world", "ワールドテレポートの行き先はその画面で追加・編集（OP）");
        line(sender, "/stp admin event <日数> [名前]", "現在地をイベント地にする（今日から日数分）");
        line(sender, "/stp admin event end", "イベント地を終了する");
        line(sender, "/stp admin player <プレイヤー名>", "そのプレイヤーのGUIを開く");
        line(sender, "/stp admin world", "ワールドごとの許可・禁止を編集（GUI）");
        line(sender, "/stp admin reload", "設定とデータを読み直す");
        sender.sendMessage(ChatColor.GRAY + "空白を含む名前は \"...\" で囲んでください。");
    }

    private static void line(CommandSender sender, String usage, String description) {
        StpCommand.helpLine(sender, ChatColor.GOLD, usage, description);
    }

    private void reload(CommandSender sender) {
        List<String> failed = plugin.reloadAll();
        if (failed.isEmpty()) {
            Msg.ok(sender, "config.yml / data.yml / books.yml / requests.yml / worlds.yml をリロードしました。");
        } else {
            Msg.error(sender, String.join(", ", failed)
                    + " の読み込みに失敗したため、以前の内容を維持しました。サーバーログを確認してください。");
        }
    }

    private void openPlayerMenu(CommandSender sender, String[] args) {
        if (!(sender instanceof Player admin)) {
            Msg.error(sender, "プレイヤーから実行してください。");
            return;
        }
        if (args.length < 3) {
            Msg.usage(admin, "/stp admin player <プレイヤー名>");
            return;
        }
        UUID targetId = slots.findPlayerId(args[2]);
        if (targetId == null) {
            Msg.error(admin, "保存済みデータ内にそのプレイヤーが見つかりません。");
            return;
        }
        String targetName = slots.storedPlayerName(targetId, args[2]);
        menu.open(admin, targetId, targetName, true);
        Msg.info(admin, targetName + " のGUIを開きました。");
    }

    /** /stp admin event <日数> [名前] | /stp admin event end */
    private void event(CommandSender sender, String[] args) {
        if (args.length >= 3 && args[2].equalsIgnoreCase("end")) {
            places.clearEvent();
            Msg.ok(sender, "イベント地を終了しました。");
            return;
        }
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "このコマンドはプレイヤーのみ使用できます。");
            return;
        }
        if (args.length < 3) {
            Msg.usage(sender, "/stp admin event <日数> [名前]  または  /stp admin event end");
            return;
        }
        int days;
        try {
            days = Integer.parseInt(args[2]);
        } catch (NumberFormatException exception) {
            days = 0;
        }
        if (days < 1 || days > Places.MAX_EVENT_DAYS) {
            Msg.error(sender, "日数は 1～" + Places.MAX_EVENT_DAYS + " で指定してください。");
            return;
        }
        String name = args.length >= 4 ? String.join(" ", Arrays.copyOfRange(args, 3, args.length)) : null;
        Places.EventSpot event = places.setEvent(name, player.getLocation(), days);
        Msg.ok(player, "イベント地「" + event.name() + "」を現在地に設定しました（" + Places.formatDay(event.lastDay()) + "まで）。");
    }
}
