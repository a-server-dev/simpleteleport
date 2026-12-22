package com.alpha6000.simpleteleport.menu;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.book.TeleportBooks;
import com.alpha6000.simpleteleport.data.Places;
import com.alpha6000.simpleteleport.data.PlayerSlots;
import com.alpha6000.simpleteleport.teleport.Teleporter;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.util.Perms;
import com.alpha6000.simpleteleport.world.WorldRules;
import org.bukkit.plugin.Plugin;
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
import org.bukkit.Sound;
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
import org.bukkit.inventory.meta.SkullMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The personal /stp menu: a 6-row chest view with the player's slots, spawn and respawn point.
 * Left click teleports; right click opens a dialog to rename, re-icon, move, or delete a slot.
 *
 * <pre>
 * ▪ ▪ ▪ ▪ [頭] ▪ ▪ ▪ ▪
 * [スポーン] [ワールド] [共有] [イベント] [リスポーン]
 *
 * [1]   [2]   [3]   [4]   [5]
 *
 * [演出] ▪ ▪ ▪ [?] ▪ ▪ ▪ [×]
 * </pre>
 */
public final class PersonalMenu implements Listener {
    private static final int SIZE = 54;
    private static final int HEAD = 4;
    private static final int SPAWN = 9;
    private static final int WORLDS = 11;
    private static final int SHARED = 13;
    private static final int EVENT = 15;
    private static final int HOME = 17;
    private static final int FIRST_SLOT = 27;
    private static final int EFFECTS = 45;
    private static final int HELP = 49;
    private static final int CLOSE = 53;

    private static final ClickCallback.Options BUTTON_OPTIONS = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();

    /** Icons offered in the slot dialog; "auto" picks one from the slot's world. */
    private static final List<IconChoice> ICONS = List.of(
            new IconChoice("auto", "自動（登録した地面のブロック）", null),
            new IconChoice("red_bed", "家", Material.RED_BED),
            new IconChoice("chest", "倉庫", Material.CHEST),
            new IconChoice("wheat", "畑", Material.WHEAT),
            new IconChoice("iron_pickaxe", "採掘場", Material.IRON_PICKAXE),
            new IconChoice("oak_log", "森", Material.OAK_LOG),
            new IconChoice("water_bucket", "海・川", Material.WATER_BUCKET),
            new IconChoice("beacon", "拠点", Material.BEACON),
            new IconChoice("crafting_table", "作業場", Material.CRAFTING_TABLE),
            new IconChoice("diamond", "宝物", Material.DIAMOND),
            new IconChoice("netherrack", "ネザー", Material.NETHERRACK),
            new IconChoice("end_stone", "エンド", Material.END_STONE));

    private record IconChoice(String id, String label, Material material) {
    }

    private final Plugin plugin;
    private final Settings settings;
    private final PlayerSlots slots;
    private final Places places;
    private final Teleporter teleporter;
    private final WorldRules worldRules;
    private final TeleportBooks books;
    private EffectShop effectShop;
    private WorldTeleportMenu worldMenu;

    public PersonalMenu(Plugin plugin, Settings settings, PlayerSlots slots, Places places, Teleporter teleporter,
                        WorldRules worldRules, TeleportBooks books) {
        this.plugin = plugin;
        this.settings = settings;
        this.slots = slots;
        this.places = places;
        this.teleporter = teleporter;
        this.worldRules = worldRules;
        this.books = books;
    }

    /** Set after construction: its back button opens this menu. */
    public void setWorldMenu(WorldTeleportMenu worldMenu) {
        this.worldMenu = worldMenu;
    }

    /** Set after construction: the shop's back button opens this menu. */
    public void setEffectShop(EffectShop effectShop) {
        this.effectShop = effectShop;
    }

    // ---- Chest menu

    public void open(Player viewer, UUID ownerId, String ownerName, boolean adminView) {
        Holder holder = new Holder(ownerId, ownerName, adminView);
        String title = adminView ? ownerName + " のテレポート（管理）" : "テレポート";
        Inventory inventory = Bukkit.createInventory(holder, SIZE, Component.text(title, NamedTextColor.DARK_AQUA));
        holder.inventory = inventory;

        ItemStack border = filler(Material.BLACK_STAINED_GLASS_PANE);
        for (int index = 0; index < SIZE; index++) {
            if (index < 9 || index >= 45) {
                inventory.setItem(index, border);
            }
        }

        inventory.setItem(HEAD, headItem(viewer, ownerId, ownerName));
        inventory.setItem(SPAWN, spawnItem(viewer));
        inventory.setItem(HOME, homeItem(viewer, ownerId));
        inventory.setItem(WORLDS, worldsItem());
        inventory.setItem(EVENT, eventItem(viewer));
        ItemStack shared = item(Material.WRITABLE_BOOK, Component.text("共有テレポート", NamedTextColor.LIGHT_PURPLE), List.of(
                gray("運営が登録した共有地点の一覧"),
                gray("どのワールドからでも使えます"),
                gray(""),
                hint("クリック", "本を開く")));
        shared.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        inventory.setItem(SHARED, shared);
        for (int slot = 1; slot <= Settings.MAX_TELEPORT_SLOTS; slot++) {
            inventory.setItem(slotIndex(slot), slotItem(viewer, ownerId, slot));
        }
        inventory.setItem(HELP, item(Material.KNOWLEDGE_BOOK, Component.text("使い方", NamedTextColor.YELLOW), List.of(
                gray("スロット:"),
                hint("左クリック", "テレポート"),
                hint("右クリック", "名前・アイコンの変更、上書き、削除"),
                hint("空きスロット", "現在地を登録"),
                gray(""),
                gray("クリックでコマンド一覧をチャットに表示"))));
        if (effectShop != null) {
            ItemStack effects = item(Material.AMETHYST_CLUSTER, Component.text("ワープ演出", NamedTextColor.LIGHT_PURPLE), List.of(
                    gray("テレポートの音とパーティクルを"),
                    gray("買って付け替えられます"),
                    gray(""),
                    hint("クリック", "ショップを開く")));
            inventory.setItem(EFFECTS, effects);
        }
        inventory.setItem(CLOSE, item(Material.BARRIER, Component.text("閉じる", NamedTextColor.RED), List.of()));

        viewer.openInventory(inventory);
    }

    private ItemStack headItem(Player viewer, UUID ownerId, String ownerName) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(Bukkit.getOfflinePlayer(ownerId));
        meta.displayName(plain(ownerName + " のテレポート", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true));

        int used = 0;
        for (int slot = 1; slot <= settings.slotCount(); slot++) {
            if (slots.isRegistered(ownerId, slot)) {
                used++;
            }
        }
        long cooldown = teleporter.cooldownRemainingSeconds(viewer.getUniqueId());
        List<Component> lore = new ArrayList<>();
        lore.add(info("登録", used + " / " + settings.slotCount()));
        lore.add(cooldown > 0
                ? plain("次のテレポートまで: あと " + cooldown + " 秒", NamedTextColor.RED)
                : plain("テレポート: いつでもOK", NamedTextColor.GREEN));
        if (settings.warmupSeconds() > 0) {
            lore.add(info("待機時間", settings.warmupSeconds() + " 秒（スニーク2回でキャンセル）"));
        }
        meta.lore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private ItemStack spawnItem(Player viewer) {
        Location spawn = Teleporter.initialSpawn();
        List<Component> lore = new ArrayList<>(describe(viewer, spawn));
        lore.add(gray(""));
        lore.add(hint("クリック", "テレポート"));
        return item(Material.COMPASS, plain("初期スポーン", NamedTextColor.GREEN), lore);
    }

    private static ItemStack worldsItem() {
        return item(Material.ENDER_EYE, plain("ワールドテレポート", NamedTextColor.GOLD), List.of(
                gray("運営が用意したワールドへ飛べます"),
                gray("どのワールドからでも使えます"),
                gray(""),
                hint("左クリック", "そのワールドのスポーンへ"),
                hint("右クリック", "遠くのランダムな場所へ"),
                gray("  運営が許可したワールドだけ"),
                gray("  " + WorldTeleportMenu.RANDOM_WARNING_1),
                gray("  " + WorldTeleportMenu.RANDOM_WARNING_2),
                gray(""),
                hint("クリック", "ワールドの一覧を開く")));
    }

    private ItemStack eventItem(Player viewer) {
        boolean admin = Perms.isAdmin(viewer);
        Places.EventSpot event = places.activeEvent();
        if (event == null) {
            List<Component> lore = new ArrayList<>(List.of(gray("開催中のイベントはありません")));
            if (admin) {
                lore.add(gray(""));
                lore.add(hint("右クリック", "イベント地を設定（OP）"));
            }
            return item(Material.GRAY_DYE, plain("イベント（なし）", NamedTextColor.GRAY), lore);
        }
        List<Component> lore = new ArrayList<>();
        lore.add(info("期限", Places.formatDay(event.lastDay()) + "まで"));
        lore.addAll(describe(viewer, event.location()));
        lore.add(gray("どのワールドからでも使えます"));
        lore.add(gray(""));
        lore.add(hint(admin ? "左クリック" : "クリック", "テレポート"));
        if (admin) {
            lore.add(hint("右クリック", "イベント地の設定（OP）"));
        }
        ItemStack item = item(Material.FIREWORK_ROCKET, plain(event.name(), NamedTextColor.LIGHT_PURPLE), lore);
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    /** OP: set the event at the current location for a number of days, or end it. */
    private void openEventDialog(Player player, Holder holder) {
        Places.EventSpot current = places.storedEvent();
        boolean active = places.activeEvent() != null;
        String status = current == null ? "イベント地は設定されていません。"
                : (active ? "開催中: " : "期限切れ: ") + current.name() + "（" + Places.formatDay(current.lastDay()) + "まで）";

        List<DialogInput> inputs = List.of(
                DialogInput.text("event_name", Component.text("イベント名"))
                        .initial(current == null ? "" : current.name())
                        .maxLength(Settings.MAX_NAME_LENGTH)
                        .width(250)
                        .build(),
                DialogInput.numberRange("days", Component.text("期間（今日から何日）"), 1, Places.MAX_EVENT_DAYS)
                        .step(1f)
                        .initial(7f)
                        .width(250)
                        .labelFormat("%s: %s日")
                        .build());

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("現在地に設定", NamedTextColor.GREEN, "いま立っている場所をイベント地にします", (p, view) -> {
            Float days = view.getFloat("days");
            String name = view.getText("event_name");
            Places.EventSpot event = places.setEvent(name, p.getLocation(), days == null ? 7 : Math.round(days));
            Msg.ok(p, "イベント地「" + event.name() + "」を現在地に設定しました（" + Places.formatDay(event.lastDay()) + "まで）。");
            reopen(p, holder);
        }));
        if (current != null) {
            buttons.add(button("イベントを終了", NamedTextColor.RED, "イベント地を消します", (p, view) ->
                    confirm(p, "イベント地「" + current.name() + "」を終了しますか？", () -> {
                        places.clearEvent();
                        Msg.ok(p, "イベント地を終了しました。");
                        reopen(p, holder);
                    }, () -> openEventDialog(p, holder))));
        }
        show(player, holder, "イベント地の設定",
                List.of(DialogBody.plainMessage(Component.text(status, NamedTextColor.YELLOW))), inputs, buttons);
    }

    private ItemStack homeItem(Player viewer, UUID ownerId) {
        if (!viewer.getUniqueId().equals(ownerId)) {
            return item(Material.GRAY_BED, plain("リスポーン地点", NamedTextColor.GRAY),
                    List.of(gray("自分のリスポーン地点へ移動します")));
        }
        Location home = viewer.getRespawnLocation();
        if (home == null) {
            return item(Material.GRAY_BED, plain("リスポーン地点（未設定）", NamedTextColor.GRAY), List.of(
                    gray("ベッドで寝るか、リスポーンアンカーを"),
                    gray("使うと設定されます")));
        }
        List<Component> lore = new ArrayList<>(describe(viewer, home));
        lore.add(gray(""));
        lore.add(hint("左クリック", "テレポート"));
        return item(Material.RED_BED, plain("リスポーン地点", NamedTextColor.GREEN), lore);
    }

    private ItemStack slotItem(Player viewer, UUID ownerId, int slot) {
        if (slot > settings.slotCount()) {
            return filler(Material.GRAY_STAINED_GLASS_PANE);
        }

        PlayerSlots.TeleportEntry entry = slots.load(ownerId, slot);
        if (entry == null && slots.isRegistered(ownerId, slot)) {
            ItemStack missing = item(Material.BARRIER, plain(slots.storedName(ownerId, slot), NamedTextColor.RED), List.of(
                    gray("スロット " + slot),
                    plain("ワールドが見つかりません: " + slots.storedWorld(ownerId, slot), NamedTextColor.RED),
                    gray(""),
                    hint("右クリック", "編集・削除")));
            missing.setAmount(slot);
            return missing;
        }
        if (entry == null) {
            ItemStack empty = item(Material.LIME_STAINED_GLASS_PANE, plain("空きスロット " + slot, NamedTextColor.GREEN), List.of(
                    hint("クリック", "現在地を登録")));
            empty.setAmount(slot);
            return empty;
        }

        List<Component> lore = new ArrayList<>();
        lore.add(gray("スロット " + slot));
        lore.addAll(describe(viewer, entry.location()));
        lore.add(gray(""));
        lore.add(hint("左クリック", "テレポート"));
        lore.add(hint("右クリック", "編集"));
        ItemStack stack = item(iconFor(ownerId, slot, entry.location()),
                plain(entry.name(), NamedTextColor.AQUA).decoration(TextDecoration.BOLD, true), lore);
        stack.setAmount(slot);
        return stack;
    }

    /** World, coordinates and the distance from the viewer. */
    private static List<Component> describe(Player viewer, Location location) {
        if (location == null || location.getWorld() == null) {
            return List.of(plain("ワールドが見つかりません", NamedTextColor.RED));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(info("ワールド", worldLabel(location.getWorld())));
        lines.add(info("座標", location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ()));
        if (viewer.getWorld().equals(location.getWorld())) {
            lines.add(info("距離", Math.round(viewer.getLocation().distance(location)) + " m"));
        } else {
            lines.add(info("距離", "別のワールド"));
        }
        return lines;
    }

    private static String worldLabel(World world) {
        return switch (world.getEnvironment()) {
            case NORMAL -> "オーバーワールド";
            case NETHER -> "ネザー";
            case THE_END -> "エンド";
            default -> world.getName();
        };
    }

    private Material iconFor(UUID ownerId, int slot, Location location) {
        Material chosen = slots.icon(ownerId, slot);
        if (chosen != null) {
            return chosen;
        }
        Material ground = slots.ground(ownerId, slot);
        if (ground != null) {
            return ground;
        }
        return switch (location.getWorld().getEnvironment()) {
            case NETHER -> Material.NETHERRACK;
            case THE_END -> Material.END_STONE;
            default -> Material.GRASS_BLOCK;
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
        boolean right = event.isRightClick();
        boolean adminBypass = holder.adminView && Perms.isAdmin(player);
        boolean personal = index == SPAWN || index == HOME || slotAt(index) > 0;
        if (personal && !adminBypass && !worldRules.canUse(player.getWorld())) {
            Msg.error(player, "このワールドでは個人テレポートを使えません（共有テレポートは使えます）。");
            return;
        }

        if (index == CLOSE) {
            player.closeInventory();
        } else if (index == WORLDS && worldMenu != null) {
            worldMenu.open(player);
        } else if (index == EVENT) {
            if (right && Perms.isAdmin(player)) {
                openEventDialog(player, holder);
            } else {
                player.closeInventory();
                teleporter.toEvent(player);
            }
        } else if (index == SHARED) {
            player.closeInventory();
            if (!player.hasPermission(Perms.BOOK_USE)) {
                Msg.error(player, "共有テレポートを使う権限がありません。");
            } else {
                books.openIndexFor(player);
            }
        } else if (index == EFFECTS && effectShop != null) {
            effectShop.open(player);
        } else if (index == HELP) {
            player.closeInventory();
            player.performCommand("stp help");
        } else if (index == SPAWN || index == HOME) {
            player.closeInventory();
            if (index == SPAWN) {
                teleporter.toSpawn(player);
            } else {
                teleporter.toRespawn(player);
            }
        } else if (slotAt(index) > 0) {
            clickSlot(player, holder, slotAt(index), right);
        }
    }

    /** Slots sit one column apart: 1 2 3 4 5 across the middle row. */
    private static int slotIndex(int slot) {
        return FIRST_SLOT + (slot - 1) * 2;
    }

    /** The slot number at an inventory index, or 0. */
    private static int slotAt(int index) {
        int offset = index - FIRST_SLOT;
        if (offset < 0 || offset % 2 != 0 || offset / 2 >= Settings.MAX_TELEPORT_SLOTS) {
            return 0;
        }
        return offset / 2 + 1;
    }

    private void clickSlot(Player player, Holder holder, int slot, boolean right) {
        if (slot > settings.slotCount()) {
            return;
        }
        if (!slots.isRegistered(holder.ownerId, slot)) {
            openRegister(player, holder, slot);
            return;
        }
        if (right) {
            openSlot(player, holder, slot);
            return;
        }
        PlayerSlots.TeleportEntry entry = slots.load(holder.ownerId, slot);
        if (entry == null) {
            Msg.error(player, "このスロットのワールドが見つかりません。右クリックで編集できます。");
            return;
        }
        player.closeInventory();
        teleporter.request(player, entry.location(), entry.name());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    // ---- Dialogs

    private void openRegister(Player player, Holder holder, int slot) {
        if (!worldRules.canRegister(player.getWorld())) {
            Msg.error(player, "このワールドはテレポート先として登録できません。");
            return;
        }
        ActionButton register = button("登録", NamedTextColor.GREEN, "いま立っている場所を登録します", (p, view) -> {
            String name = text(view, "name");
            if (name.isEmpty()) {
                name = "登録地点 " + slot;
            }
            if (!worldRules.canRegister(p.getWorld())) {
                Msg.error(p, "このワールドはテレポート先として登録できません。");
            } else {
                slots.save(holder.ownerId, holder.ownerName, slot, name, p.getLocation());
                slots.setIcon(holder.ownerId, slot, iconChoice(view));
                Msg.ok(p, "スロット " + slot + " に「" + name + "」を登録しました。");
                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.4f);
            }
            reopen(p, holder);
        });

        show(player, holder, "スロット " + slot + " に登録",
                List.of(DialogBody.plainMessage(describeLine(player, player.getLocation(), "現在地"))),
                List.of(nameInput("登録地点 " + slot), iconInput(null)),
                List.of(register));
    }

    private void openSlot(Player player, Holder holder, int slot) {
        String name = slots.storedName(holder.ownerId, slot);
        PlayerSlots.TeleportEntry entry = slots.load(holder.ownerId, slot);
        boolean own = player.getUniqueId().equals(holder.ownerId);

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("保存", NamedTextColor.GREEN, "名前とアイコンを保存", (p, view) -> {
            String renamed = text(view, "name");
            if (renamed.isEmpty()) {
                Msg.error(p, "名前を入力してください。");
            } else {
                slots.rename(holder.ownerId, slot, renamed);
                slots.setIcon(holder.ownerId, slot, iconChoice(view));
                Msg.ok(p, "スロット " + slot + " を「" + renamed + "」にしました。");
            }
            reopen(p, holder);
        }));
        buttons.add(button("現在地で上書き", NamedTextColor.YELLOW, "位置をいま立っている場所に変更", (p, view) -> {
            if (!worldRules.canRegister(p.getWorld())) {
                Msg.error(p, "このワールドはテレポート先として登録できません。");
            } else {
                slots.save(holder.ownerId, holder.ownerName, slot, slots.storedName(holder.ownerId, slot),
                        p.getLocation());
                Msg.ok(p, "スロット " + slot + " の位置を現在地に変更しました。");
            }
            reopen(p, holder);
        }));
        if (entry != null) {
            buttons.add(button("テレポート", NamedTextColor.AQUA, "この場所へ移動", (p, view) ->
                    teleporter.request(p, entry.location(), entry.name())));
        }
        buttons.add(button("削除", NamedTextColor.RED, "このスロットを空にします", (p, view) ->
                confirm(p, "スロット " + slot + "「" + name + "」を削除しますか？", () -> {
                    slots.delete(holder.ownerId, slot);
                    Msg.warn(p, "スロット " + slot + "「" + name + "」を削除しました。");
                    reopen(p, holder);
                }, () -> openSlot(p, holder, slot))));

        Component where = entry == null
                ? plain("ワールドが見つかりません: " + slots.storedWorld(holder.ownerId, slot), NamedTextColor.RED)
                : describeLine(player, entry.location(), "位置");
        show(player, holder, "スロット " + slot + " の編集",
                List.of(DialogBody.plainMessage(where)),
                List.of(nameInput(name), iconInput(slots.icon(holder.ownerId, slot))),
                buttons);
    }

    private static Component describeLine(Player viewer, Location location, String label) {
        Component line = Component.text(label + ": ", NamedTextColor.GRAY)
                .append(Component.text(worldLabel(location.getWorld()) + "  " + location.getBlockX() + ", "
                        + location.getBlockY() + ", " + location.getBlockZ(), NamedTextColor.WHITE));
        if (viewer.getWorld().equals(location.getWorld()) && !label.equals("現在地")) {
            line = line.append(Component.text("  （" + Math.round(viewer.getLocation().distance(location)) + " m）",
                    NamedTextColor.GRAY));
        }
        return line;
    }

    private static DialogInput nameInput(String initial) {
        return DialogInput.text("name", Component.text("名前"))
                .initial(initial)
                .maxLength(Settings.MAX_NAME_LENGTH)
                .width(250)
                .build();
    }

    private static DialogInput iconInput(Material current) {
        List<SingleOptionDialogInput.OptionEntry> options = new ArrayList<>();
        for (IconChoice choice : ICONS) {
            boolean selected = current == null ? choice.material() == null : current == choice.material();
            options.add(SingleOptionDialogInput.OptionEntry.create(choice.id(), Component.text(choice.label()), selected));
        }
        return DialogInput.singleOption("icon", Component.text("アイコン"), options).width(250).build();
    }

    /** The material picked in the icon input, or null for "auto". */
    private static Material iconChoice(DialogResponseView view) {
        String id = view.getText("icon");
        return ICONS.stream().filter(choice -> choice.id().equals(id)).map(IconChoice::material)
                .findFirst().orElse(null);
    }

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

    private void show(Player player, Holder holder, String title, List<DialogBody> body,
                      List<DialogInput> inputs, List<ActionButton> buttons) {
        ActionButton back = button("メニューに戻る", NamedTextColor.WHITE, "テレポートメニューに戻る",
                (p, view) -> reopen(p, holder));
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
        ActionButton yesButton = button("はい、削除する", NamedTextColor.RED, "元に戻せません", (p, view) -> yes.run());
        ActionButton noButton = button("やめる", NamedTextColor.WHITE, "編集画面に戻る", (p, view) -> no.run());
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("確認", NamedTextColor.RED))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(Component.text(question))))
                        .build())
                .type(DialogType.confirmation(yesButton, noButton)));
        player.showDialog(dialog);
    }

    /** Next tick, so the chest opens after the client has closed the dialog. */
    private void reopen(Player player, Holder holder) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                open(player, holder.ownerId, holder.ownerName, holder.adminView);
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
        private final UUID ownerId;
        private final String ownerName;
        private final boolean adminView;
        private Inventory inventory;

        private Holder(UUID ownerId, String ownerName, boolean adminView) {
            this.ownerId = ownerId;
            this.ownerName = ownerName;
            this.adminView = adminView;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
