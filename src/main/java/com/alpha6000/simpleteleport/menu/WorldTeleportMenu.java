package com.alpha6000.simpleteleport.menu;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.data.WorldTeleports;
import com.alpha6000.simpleteleport.teleport.RandomSpot;
import com.alpha6000.simpleteleport.teleport.Teleporter;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.util.Perms;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The world teleport menu: one item per world the OPs offer. Left click goes to that world's spawn; right
 * click, after a yes/no, goes to a random spot on the ground far from spawn (with a long cooldown), but only
 * in worlds where an OP has allowed it. OPs add worlds with the button at the bottom and edit one with
 * shift-click.
 *
 * <pre>
 * ▪ ▪ ▪ ▪ [?] ▪ ▪ ▪ ▪
 * [world] [world] ...      (up to 4 rows)
 * [←] ▪ ▪ ▪ [+] ▪ ▪ ▪ [×]
 * </pre>
 */
public final class WorldTeleportMenu implements Listener {
    public static final String RANDOM_WARNING_1 = "遠方にランダムでテレポートします";
    public static final String RANDOM_WARNING_2 = "ロスト時の回収は難しいかもしれません";

    private static final int SIZE = 54;
    private static final int INFO = 4;
    private static final int FIRST = 9;
    private static final int BACK = 45;
    private static final int ADD = 49;
    private static final int CLOSE = 53;

    private static final ClickCallback.Options BUTTON_OPTIONS = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();

    private final Plugin plugin;
    private final Settings settings;
    private final WorldTeleports worlds;
    private final Teleporter teleporter;
    private final Consumer<Player> openMainMenu;
    /** Players whose random spot is being looked for, so a second click does not start another search. */
    private final Set<UUID> searching = new HashSet<>();

    public WorldTeleportMenu(Plugin plugin, Settings settings, WorldTeleports worlds, Teleporter teleporter,
                             Consumer<Player> openMainMenu) {
        this.plugin = plugin;
        this.settings = settings;
        this.worlds = worlds;
        this.teleporter = teleporter;
        this.openMainMenu = openMainMenu;
    }

    // ---- Chest menu

    public void open(Player viewer) {
        Holder holder = new Holder();
        Inventory inventory = Bukkit.createInventory(holder, SIZE, Component.text("ワールドテレポート", NamedTextColor.DARK_AQUA));
        holder.inventory = inventory;
        boolean admin = Perms.isAdmin(viewer);

        ItemStack border = filler(Material.BLACK_STAINED_GLASS_PANE);
        for (int index = 0; index < SIZE; index++) {
            if (index < 9 || index >= 45) {
                inventory.setItem(index, border);
            }
        }
        inventory.setItem(INFO, infoItem(viewer));

        List<WorldTeleports.Entry> entries = worlds.entries();
        for (int i = 0; i < entries.size() && i < WorldTeleports.MAX_ENTRIES; i++) {
            inventory.setItem(FIRST + i, worldItem(viewer, entries.get(i), admin));
            holder.worldAt.add(entries.get(i).worldName());
        }
        if (entries.isEmpty()) {
            inventory.setItem(22, item(Material.GRAY_DYE, plain("行き先はまだありません", NamedTextColor.GRAY),
                    List.of(gray("運営が設定するとここに並びます"))));
        }

        inventory.setItem(BACK, item(Material.ARROW, plain("メニューに戻る", NamedTextColor.WHITE), List.of()));
        if (admin) {
            inventory.setItem(ADD, item(Material.LIME_DYE, plain("ワールドを追加（OP）", NamedTextColor.GREEN), List.of(
                    gray("手に持っているアイテムがアイコンになります"),
                    gray(""),
                    hint("クリック", "追加する"))));
        }
        inventory.setItem(CLOSE, item(Material.BARRIER, plain("閉じる", NamedTextColor.RED), List.of()));
        viewer.openInventory(inventory);
    }

    private ItemStack infoItem(Player viewer) {
        List<Component> lore = new ArrayList<>();
        lore.add(hint("左クリック", "そのワールドのスポーンへ"));
        lore.add(hint("右クリック", "遠くのランダムな場所へ"));
        lore.add(gray("  運営が許可したワールドだけ"));
        lore.add(gray(""));
        lore.add(plain(RANDOM_WARNING_1, NamedTextColor.GOLD));
        lore.add(plain(RANDOM_WARNING_2, NamedTextColor.GOLD));
        lore.add(randomStatus(viewer));
        return item(Material.KNOWLEDGE_BOOK, plain("ワールドテレポートの使い方", NamedTextColor.YELLOW), lore);
    }

    private Component randomStatus(Player viewer) {
        long wait = worlds.randomCooldownSeconds(viewer.getUniqueId());
        if (wait > 0) {
            return plain("ランダム: あと " + WorldTeleports.formatWait(wait) + " で使えます", NamedTextColor.RED);
        }
        int minutes = settings.randomCooldownMinutes();
        return minutes > 0
                ? plain("ランダム: 使えます（使うと " + WorldTeleports.formatWait(minutes * 60L) + " 待ち）", NamedTextColor.GREEN)
                : plain("ランダム: 使えます", NamedTextColor.GREEN);
    }

    private ItemStack worldItem(Player viewer, WorldTeleports.Entry entry, boolean admin) {
        World world = entry.world();
        List<Component> lore = new ArrayList<>();
        if (world == null) {
            lore.add(plain("ワールドが読み込まれていません: " + entry.worldName(), NamedTextColor.RED));
            if (admin) {
                lore.add(gray(""));
                lore.add(hint("シフト+クリック", "設定（OP）"));
            }
            return item(Material.BARRIER, plain(entry.name(), NamedTextColor.RED), lore);
        }
        Location spawn = world.getSpawnLocation();
        lore.add(info("ワールド", worldLabel(world)));
        lore.add(info("スポーン", spawn.getBlockX() + ", " + spawn.getBlockY() + ", " + spawn.getBlockZ()));
        lore.add(gray(""));
        lore.add(hint("左クリック", "スポーンへテレポート"));
        if (entry.random()) {
            lore.add(hint("右クリック", "ランダムテレポート"));
            lore.add(gray("  " + RANDOM_WARNING_1));
            lore.add(gray("  " + RANDOM_WARNING_2));
            lore.add(randomStatus(viewer));
        } else {
            lore.add(gray("ランダムテレポート: このワールドでは使えません"));
        }
        if (admin) {
            lore.add(gray(""));
            lore.add(hint("シフト+クリック", "設定（OP）"));
        }
        return item(entry.icon(), plain(entry.name(), NamedTextColor.AQUA).decoration(TextDecoration.BOLD, true), lore);
    }

    private static String worldLabel(World world) {
        return switch (world.getEnvironment()) {
            case NORMAL -> "オーバーワールド（" + world.getName() + "）";
            case NETHER -> "ネザー（" + world.getName() + "）";
            case THE_END -> "エンド（" + world.getName() + "）";
            default -> world.getName();
        };
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != holder.inventory) {
            return;
        }
        int index = event.getRawSlot();
        if (index == CLOSE) {
            player.closeInventory();
        } else if (index == BACK) {
            openMainMenu.accept(player);
        } else if (index == ADD && Perms.isAdmin(player)) {
            openAddDialog(player);
        } else if (index >= FIRST && index - FIRST < holder.worldAt.size()) {
            WorldTeleports.Entry entry = worlds.find(holder.worldAt.get(index - FIRST));
            if (entry == null) {
                open(player);
            } else if (event.isShiftClick() && Perms.isAdmin(player)) {
                openEditDialog(player, entry);
            } else if (event.isRightClick()) {
                askRandom(player, entry);
            } else {
                toSpawn(player, entry);
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    // ---- Teleports

    private void toSpawn(Player player, WorldTeleports.Entry entry) {
        player.closeInventory();
        World world = entry.world();
        if (world == null) {
            Msg.error(player, "ワールド「" + entry.worldName() + "」が読み込まれていません。");
            return;
        }
        teleporter.shared(player, world.getSpawnLocation(), entry.name() + " のスポーン");
    }

    /** Checks the cooldown, then warns in chat and asks yes or no in a dialog. */
    private void askRandom(Player player, WorldTeleports.Entry entry) {
        player.closeInventory();
        if (!entry.random()) {
            Msg.error(player, "「" + entry.name() + "」ではランダムテレポートは使えません。");
            return;
        }
        if (!canStartRandom(player, entry)) {
            return;
        }
        Msg.warn(player, "「" + entry.name() + "」のランダムテレポート: " + RANDOM_WARNING_1 + "。" + RANDOM_WARNING_2 + "。");
        int minutes = settings.randomCooldownMinutes();
        String cooldown = minutes > 0 ? "使うと、次に使えるのは " + WorldTeleports.formatWait(minutes * 60L) + " 後です。" : "";

        ActionButton yes = button("はい", NamedTextColor.GREEN, "ランダムな場所へテレポートします",
                (p, view) -> startRandom(p, entry));
        ActionButton no = button("いいえ", NamedTextColor.WHITE, "やめてメニューに戻ります", (p, view) -> reopen(p));
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text(entry.name() + " のランダムな場所へテレポートしますか？", NamedTextColor.WHITE)));
        body.add(DialogBody.plainMessage(Component.text(RANDOM_WARNING_1, NamedTextColor.GOLD)));
        body.add(DialogBody.plainMessage(Component.text(RANDOM_WARNING_2, NamedTextColor.GOLD)));
        if (!cooldown.isEmpty()) {
            body.add(DialogBody.plainMessage(Component.text(cooldown, NamedTextColor.GRAY)));
        }
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("ランダムテレポート", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(body)
                        .build())
                .type(DialogType.confirmation(yes, no)));
        player.showDialog(dialog);
    }

    private boolean canStartRandom(Player player, WorldTeleports.Entry entry) {
        if (entry.world() == null) {
            Msg.error(player, "ワールド「" + entry.worldName() + "」が読み込まれていません。");
            return false;
        }
        long wait = worlds.randomCooldownSeconds(player.getUniqueId());
        if (wait > 0) {
            Msg.error(player, "ランダムテレポートは、あと " + WorldTeleports.formatWait(wait) + " で使えます。");
            return false;
        }
        if (searching.contains(player.getUniqueId())) {
            Msg.bar(player, NamedTextColor.YELLOW, "行き先を探しています…");
            return false;
        }
        if (teleporter.isPending(player)) {
            Msg.bar(player, NamedTextColor.RED, "すでにテレポート待機中です");
            return false;
        }
        return true;
    }

    private void startRandom(Player player, WorldTeleports.Entry entry) {
        // Looked up again: an OP may have turned the random teleport off while the dialog was open.
        WorldTeleports.Entry current = worlds.find(entry.worldName());
        if (current == null || !current.random()) {
            Msg.error(player, "「" + entry.name() + "」ではランダムテレポートは使えません。");
            return;
        }
        if (!canStartRandom(player, entry)) {
            return;
        }
        World world = entry.world();
        UUID id = player.getUniqueId();
        searching.add(id);
        Msg.bar(player, NamedTextColor.YELLOW, "安全な場所を探しています…");
        RandomSpot.find(plugin, world, settings.randomMinDistance(), settings.randomMaxDistance(), spot -> {
            searching.remove(id);
            if (!player.isOnline()) {
                return;
            }
            if (spot == null) {
                Msg.error(player, "安全な場所が見つかりませんでした。少し待ってからもう一度試してください（待ち時間は増えていません）。");
                return;
            }
            // Checked again: the cooldown may have started from another click while we were searching.
            if (worlds.randomCooldownSeconds(id) > 0) {
                return;
            }
            teleporter.shared(player, spot, entry.name() + " のどこか", () -> {
                worlds.startRandomCooldown(id, settings.randomCooldownMinutes());
                Msg.info(player, "ランダムテレポート先: " + spot.getWorld().getName() + " " + spot.getBlockX() + ", "
                        + spot.getBlockY() + ", " + spot.getBlockZ() + "（スポーンから約 "
                        + Math.round(horizontal(spot, spot.getWorld().getSpawnLocation())) + " m）");
            });
        });
    }

    private static double horizontal(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---- OP dialogs

    private void openAddDialog(Player player) {
        List<String> offered = new ArrayList<>();
        for (WorldTeleports.Entry entry : worlds.entries()) {
            offered.add(entry.worldName());
        }
        List<World> candidates = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            if (!offered.contains(world.getName())) {
                candidates.add(world);
            }
        }
        if (candidates.isEmpty()) {
            Msg.error(player, "追加できるワールドがありません（読み込まれているワールドは全部並んでいます）。");
            return;
        }
        if (offered.size() >= WorldTeleports.MAX_ENTRIES) {
            Msg.error(player, "これ以上は追加できません（" + WorldTeleports.MAX_ENTRIES + " 個まで）。");
            return;
        }
        List<SingleOptionDialogInput.OptionEntry> options = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            World world = candidates.get(i);
            options.add(SingleOptionDialogInput.OptionEntry.create("w" + i, Component.text(worldLabel(world)),
                    world.equals(player.getWorld()) || (i == 0 && !candidates.contains(player.getWorld()))));
        }
        List<DialogInput> inputs = List.of(
                DialogInput.singleOption("world", Component.text("ワールド"), options).width(300).build(),
                DialogInput.text("name", Component.text("表示名（空ならワールド名）"))
                        .initial("")
                        .maxLength(Settings.MAX_NAME_LENGTH)
                        .width(300)
                        .build());
        ActionButton add = button("追加", NamedTextColor.GREEN, "手に持っているアイテムをアイコンにして追加します", (p, view) -> {
            if (!Perms.isAdmin(p)) {
                return;
            }
            String choice = view.getText("world");
            int index = choice == null || !choice.startsWith("w") ? -1 : parse(choice.substring(1));
            if (index < 0 || index >= candidates.size()) {
                Msg.error(p, "ワールドを選んでください。");
                reopen(p);
                return;
            }
            World world = candidates.get(index);
            String name = text(view, "name");
            Material icon = handIcon(p, world);
            worlds.put(new WorldTeleports.Entry(world.getName(), name.isEmpty() ? world.getName() : name, icon, false));
            Msg.ok(p, "ワールドテレポートに「" + (name.isEmpty() ? world.getName() : name) + "」を追加しました（アイコン: "
                    + icon.getKey().getKey() + "）。");
            reopen(p);
        });
        show(player, "ワールドを追加",
                List.of(DialogBody.plainMessage(Component.text("アイコンには、いま手に持っているアイテムを使います（素手ならワールドの種類から決めます）。",
                        NamedTextColor.GRAY)),
                        DialogBody.plainMessage(Component.text("ランダムテレポートは最初は使えません。許可するときは、追加したあとシフト+クリックの設定から。",
                        NamedTextColor.GRAY))),
                inputs, List.of(add));
    }

    private void openEditDialog(Player player, WorldTeleports.Entry entry) {
        List<DialogInput> inputs = List.of(DialogInput.text("name", Component.text("表示名"))
                .initial(entry.name())
                .maxLength(Settings.MAX_NAME_LENGTH)
                .width(300)
                .build());
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("名前を保存", NamedTextColor.GREEN, "表示名を変えます", (p, view) -> {
            if (!Perms.isAdmin(p)) {
                return;
            }
            String name = text(view, "name");
            worlds.put(new WorldTeleports.Entry(entry.worldName(), name.isEmpty() ? entry.worldName() : name,
                    entry.icon(), entry.random()));
            Msg.ok(p, "表示名を「" + (name.isEmpty() ? entry.worldName() : name) + "」にしました。");
            reopen(p);
        }));
        buttons.add(button("アイコンを変える", NamedTextColor.YELLOW, "いま手に持っているアイテムをアイコンにします", (p, view) -> {
            if (!Perms.isAdmin(p)) {
                return;
            }
            Material icon = handIcon(p, entry.world());
            worlds.put(new WorldTeleports.Entry(entry.worldName(), entry.name(), icon, entry.random()));
            Msg.ok(p, "アイコンを " + icon.getKey().getKey() + " にしました。");
            reopen(p);
        }));
        if (entry.random()) {
            buttons.add(button("ランダムを禁止する", NamedTextColor.GOLD, "このワールドのランダムテレポートを使えなくします", (p, view) -> {
                if (!Perms.isAdmin(p)) {
                    return;
                }
                setRandom(p, entry, false);
            }));
        } else {
            buttons.add(button("ランダムを許可する", NamedTextColor.AQUA, "このワールドでランダムテレポートを使えるようにします", (p, view) -> {
                if (!Perms.isAdmin(p)) {
                    return;
                }
                setRandom(p, entry, true);
            }));
        }
        buttons.add(button("一覧から外す", NamedTextColor.RED, "このワールドをワールドテレポートから外します", (p, view) -> {
            if (!Perms.isAdmin(p)) {
                return;
            }
            confirm(p, "「" + entry.name() + "」をワールドテレポートから外しますか？", () -> {
                worlds.remove(entry.worldName());
                Msg.warn(p, "「" + entry.name() + "」をワールドテレポートから外しました。");
                reopen(p);
            }, () -> openEditDialog(p, entry));
        }));
        show(player, entry.name() + " の設定",
                List.of(DialogBody.plainMessage(Component.text("ワールド: " + entry.worldName(), NamedTextColor.GRAY)),
                        DialogBody.plainMessage(entry.random()
                                ? Component.text("ランダムテレポート: 許可しています", NamedTextColor.AQUA)
                                : Component.text("ランダムテレポート: 禁止しています", NamedTextColor.GRAY))),
                inputs, buttons);
    }

    private void setRandom(Player player, WorldTeleports.Entry entry, boolean allowed) {
        WorldTeleports.Entry current = worlds.find(entry.worldName());
        if (current == null) {
            reopen(player);
            return;
        }
        worlds.put(new WorldTeleports.Entry(current.worldName(), current.name(), current.icon(), allowed));
        if (allowed) {
            Msg.ok(player, "「" + current.name() + "」でランダムテレポートを使えるようにしました。");
        } else {
            Msg.warn(player, "「" + current.name() + "」のランダムテレポートを使えなくしました。");
        }
        reopen(player);
    }

    /** The item in the main hand, or a block that suits the world when the hand is empty. */
    private static Material handIcon(Player player, World world) {
        Material held = player.getInventory().getItemInMainHand().getType();
        return held.isAir() || !held.isItem() ? WorldTeleports.defaultIcon(world) : held;
    }

    private static int parse(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    // ---- Dialog helpers

    @FunctionalInterface
    private interface ButtonAction {
        void run(Player player, DialogResponseView view);
    }

    private static ActionButton button(String label, NamedTextColor color, String tooltip, ButtonAction action) {
        return ActionButton.builder(Component.text(label, color))
                .tooltip(Component.text(tooltip))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player player) {
                        action.run(player, view);
                    }
                }, BUTTON_OPTIONS))
                .build();
    }

    private void show(Player player, String title, List<DialogBody> body, List<DialogInput> inputs,
                      List<ActionButton> buttons) {
        ActionButton back = button("戻る", NamedTextColor.WHITE, "ワールドテレポートに戻る", (p, view) -> reopen(p));
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text(title, NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(body)
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(back).build()));
        player.closeInventory();
        player.showDialog(dialog);
    }

    private static void confirm(Player player, String question, Runnable yes, Runnable no) {
        ActionButton yesButton = button("はい、外す", NamedTextColor.RED, "一覧から外します", (p, view) -> yes.run());
        ActionButton noButton = button("やめる", NamedTextColor.WHITE, "設定画面に戻る", (p, view) -> no.run());
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("確認", NamedTextColor.RED))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(Component.text(question))))
                        .build())
                .type(DialogType.confirmation(yesButton, noButton)));
        player.showDialog(dialog);
    }

    /** Next tick, so the chest opens after the client has closed the dialog. */
    private void reopen(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                open(player);
            }
        });
    }

    private static String text(DialogResponseView view, String key) {
        String value = view.getText(key);
        return value == null ? "" : value.trim();
    }

    // ---- Item helpers

    private static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
        meta.addItemFlags(ItemFlag.values());
        stack.setItemMeta(meta);
        return stack;
    }

    private static ItemStack filler(Material material) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setHideTooltip(true);
        stack.setItemMeta(meta);
        return stack;
    }

    private static Component plain(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static Component gray(String text) {
        return plain(text, NamedTextColor.GRAY);
    }

    private static Component info(String label, String value) {
        return Component.text(label + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }

    private static Component hint(String action, String result) {
        return Component.text("▶ " + action + ": ", NamedTextColor.YELLOW).append(Component.text(result, NamedTextColor.WHITE));
    }

    private static final class Holder implements InventoryHolder {
        private final List<String> worldAt = new ArrayList<>();
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
