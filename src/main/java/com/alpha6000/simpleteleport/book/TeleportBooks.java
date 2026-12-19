package com.alpha6000.simpleteleport.book;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.util.Locations;
import com.alpha6000.simpleteleport.util.Yamls;
import com.alpha6000.simpleteleport.util.Args;
import com.alpha6000.simpleteleport.util.Perms;
import com.alpha6000.simpleteleport.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.plugin.Plugin;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Shared destinations use opaque IDs so names never become YAML paths or commands. */
public final class TeleportBooks {
    private final Plugin plugin;
    private final File file;
    private YamlConfiguration data;
    private Editor editor;
    /** Told after books.yml changed (saved or reloaded); the wiki page listens. */
    private Runnable onChange = () -> {
    };

    public TeleportBooks(Plugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "books.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    public void setEditor(Editor editor) {
        this.editor = editor;
    }

    Editor editor() {
        return editor;
    }

    /** Re-reads books.yml; keeps the current data if the file cannot be parsed. */
    public boolean reload() {
        try {
            data = Yamls.load(file);
            onChange.run();
            return true;
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().warning("books.yml の再読み込みに失敗しました: " + exception.getMessage());
            return false;
        }
    }

    /**
     * Unlike YamlConfiguration.loadConfiguration, fails on a broken file instead of returning
     * an empty config that a later save would write over the user's data.
     */

    /** /stp admin point add|remove|list ... */
    public void point(CommandSender sender, String[] args) {
        String action = args.length < 3 ? "" : args[2].toLowerCase(Locale.ROOT);
        List<String> values = Args.parse(args, 3);
        if (values == null) {
            Msg.error(sender, "引用符 \" が閉じられていません。");
            return;
        }
        switch (action) {
            case "add" -> addPoint(sender, values);
            case "remove" -> removePoint(sender, values);
            case "list" -> listPoints(sender, values.isEmpty() ? null : String.join(" ", values));
            default -> Msg.usage(sender, "/stp admin point add <グループ> <名前> / remove <グループ> <名前> / list [グループ]");
        }
    }

    private void addPoint(CommandSender sender, List<String> values) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "現在地を使うため、プレイヤーから実行してください。");
            return;
        }
        if (values.size() < 2) {
            Msg.usage(sender, "/stp admin point add <グループ> <名前>");
            return;
        }
        String group = values.get(0);
        String name = String.join(" ", values.subList(1, values.size()));
        if (group.isBlank() || group.length() > Settings.MAX_NAME_LENGTH
                || name.length() > Settings.MAX_NAME_LENGTH) {
            Msg.error(sender, "グループ名と名前は" + Settings.MAX_NAME_LENGTH + "文字以内で指定してください。");
            return;
        }
        String existing = find(group, name);
        // Reusing the ID keeps already-handed-out books working.
        String id = existing != null ? existing : UUID.randomUUID().toString();
        boolean saved = update(yaml -> {
            yaml.set(id + ".name", name);
            yaml.set(id + ".group", group);
            yaml.set(id + ".location", Locations.tidy(player.getLocation()));
            if (existing == null) {
                yaml.set(id + ".creator", player.getName());
            }
        });
        if (saved) {
            Msg.ok(sender, "「" + group + "」の「" + name + "」を"
                    + (existing != null ? "現在地で上書きしました。" : "追加しました。"));
        } else {
            Msg.error(sender, "保存に失敗しました。サーバーログを確認してください。");
        }
    }

    private void removePoint(CommandSender sender, List<String> values) {
        if (values.size() < 2) {
            Msg.usage(sender, "/stp admin point remove <グループ> <名前>");
            return;
        }
        String group = values.get(0);
        String name = String.join(" ", values.subList(1, values.size()));
        String id = find(group, name);
        if (id == null) {
            Msg.error(sender, "「" + group + "」に「" + name + "」はありません。");
            return;
        }
        if (update(yaml -> yaml.set(id, null))) {
            Msg.warn(sender, "「" + group + "」の「" + name + "」を削除しました。"
                    + "配布済みの本やテレポーターのこの地点は使えなくなります。");
        } else {
            Msg.error(sender, "保存に失敗しました。サーバーログを確認してください。");
        }
    }

    private void listPoints(CommandSender sender, String onlyGroup) {
        List<String> groups = onlyGroup == null ? groups() : List.of(onlyGroup);
        if (groups.isEmpty() || (onlyGroup != null && names(onlyGroup).isEmpty())) {
            Msg.warn(sender, (onlyGroup == null ? "共有地点はまだありません。" : "そのグループには地点がありません。"));
            return;
        }
        sender.sendMessage(ChatColor.AQUA + "==== 共有地点 ====");
        for (String group : groups) {
            sender.sendMessage(ChatColor.GOLD + "■ " + group);
            for (String id : idsIn(group)) {
                sender.sendMessage(ChatColor.YELLOW + "  - " + ChatColor.WHITE + data.getString(id + ".name", "地点") + ChatColor.GRAY + " （" + describe(id) + "）");
            }
        }
    }

    public List<String> pointIds() {
        return ids();
    }

    public String describe(String id) {
        try {
            Location location = data.getLocation(id + ".location");
            if (location != null && location.getWorld() != null) {
                return location.getWorld().getName() + " x:" + location.getBlockX()
                        + " y:" + location.getBlockY() + " z:" + location.getBlockZ();
            }
        } catch (IllegalArgumentException ignored) {
            // The saved world is not loaded.
        }
        return "ワールドが見つかりません";
    }

    /** /stp admin book [グループ]: without a group, the all-groups book with a table of contents. */
    public void book(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "プレイヤーから実行してください。");
            return;
        }
        List<String> values = Args.parse(args, 2);
        if (values == null) {
            Msg.error(sender, "引用符 \" が閉じられていません。");
            return;
        }

        List<ItemStack> books;
        String label;
        if (values.isEmpty()) {
            ItemStack index = createIndexBook(false, false);
            books = index == null ? List.of() : List.of(index);
            label = "全グループ";
        } else {
            label = String.join(" ", values);
            books = createBooks(label);
        }
        if (books.isEmpty()) {
            Msg.error(sender, (values.isEmpty() ? "共有地点がまだありません。" : "そのグループには地点がありません。")
                    + "/stp admin point list で確認できます。");
            return;
        }
        for (ItemStack book : books) {
            player.getInventory().addItem(book).values().forEach(item ->
                    player.getWorld().dropItemNaturally(player.getLocation(), item));
        }
        Msg.ok(sender, "「" + label + "」のテレポート本を受け取りました。");
    }

    // A book page holds 14 lines: title, info, rule, ten entries, footer.
    private static final int LINKS_PER_PAGE = 10;
    private static final int PAGE_LINES = 14;
    private static final int MAX_PAGES = 100;
    /** Strikethrough spaces draw a clean rule across the page width. */
    private static final Component RULE = Component.text(" ".repeat(20), NamedTextColor.GRAY)
            .decoration(TextDecoration.STRIKETHROUGH, true);

    /**
     * One book for every group: table-of-contents pages whose entries jump to each group's pages,
     * then the group pages with their teleport links. Null if there are no points at all.
     */
    /**
     * @param editable   admin view: edit links, the guide and the request review
     * @param requestable player view: a link to request a new point
     */
    /** Opens the table of contents for the player: editable for admins, with the request link for others. */
    public void openIndexFor(Player player) {
        boolean editable = Perms.isAdmin(player);
        ItemStack book = createIndexBook(editable, !editable);
        if (book != null) {
            player.openBook(book);
        } else if (editable && editor != null) {
            editor.openGuide(player);
        } else {
            Msg.error(player, "共有地点がまだありません。");
        }
    }

    ItemStack createIndexBook(boolean editable, boolean requestable) {
        List<String> groups = groups();
        if (groups.isEmpty()) {
            return null;
        }

        int indexPages = pageCount(groups.size());
        List<Integer> firstPage = new ArrayList<>();
        int nextPage = indexPages + 1;
        for (String group : groups) {
            firstPage.add(nextPage);
            nextPage += pageCount(idsIn(group).size());
        }

        List<Component> pages = new ArrayList<>();
        for (int start = 0, pageNo = 1; start < groups.size(); start += LINKS_PER_PAGE, pageNo++) {
            List<Component> lines = new ArrayList<>();
            for (int index = start; index < Math.min(start + LINKS_PER_PAGE, groups.size()); index++) {
                String group = groups.get(index);
                int count = idsIn(group).size();
                Component entry = Component.text("» ", NamedTextColor.GOLD)
                        .append(Component.text(singleLineLabel(group, editable ? 7 : 8), NamedTextColor.DARK_GREEN))
                        .append(Component.text(" " + count, NamedTextColor.GRAY))
                        .hoverEvent(HoverEvent.showText(Component.text(group, NamedTextColor.GOLD)
                                .append(Component.text("\n" + count + "か所", NamedTextColor.GRAY))
                                .append(Component.text("\nクリックでページを開く", NamedTextColor.YELLOW))))
                        .clickEvent(ClickEvent.changePage(firstPage.get(index)));
                lines.add(editable && editor != null ? entry.append(editor.groupLink(group)) : entry);
            }
            String info = groups.size() + "グループ" + pagePosition(pageNo, indexPages);
            Component footer = null;
            if (editor != null && pageNo == 1) {
                if (editable) {
                    footer = Component.textOfChildren(editor.guideLink(), Component.text("  "), editor.reviewLink());
                } else if (requestable) {
                    footer = editor.requestLink();
                }
            }
            pages.add(page("共有テレポート", NamedTextColor.DARK_PURPLE, info, lines, footer));
        }
        for (int index = 0; index < groups.size(); index++) {
            String group = groups.get(index);
            int indexPage = index / LINKS_PER_PAGE + 1;
            pages.addAll(groupPages(group, idsIn(group), indexPage, editable));
        }

        if (pages.size() > MAX_PAGES) {
            plugin.getLogger().warning("共有テレポートの本が" + MAX_PAGES + "ページを超えたため、後ろのページを省略しました。");
            pages = new ArrayList<>(pages.subList(0, MAX_PAGES));
        }
        return book("共有テレポート", pages);
    }

    /** Books linking to every point of the group; empty if the group has none. */
    List<ItemStack> createBooks(String group) {
        List<String> targets = idsIn(group);
        List<ItemStack> books = new ArrayList<>();
        int linksPerBook = LINKS_PER_PAGE * MAX_PAGES;
        for (int start = 0; start < targets.size(); start += linksPerBook) {
            List<String> part = targets.subList(start, Math.min(start + linksPerBook, targets.size()));
            books.add(book(group, groupPages(group, part, 0, false)));
        }
        return books;
    }

    /**
     * Pages of teleport links, ten per page. With {@code indexPage} > 0 each page ends with a link
     * back to that table-of-contents page.
     */
    private List<Component> groupPages(String group, List<String> ids, int indexPage, boolean editable) {
        List<Component> pages = new ArrayList<>();
        int total = pageCount(ids.size());
        for (int start = 0, pageNo = 1; start < ids.size(); start += LINKS_PER_PAGE, pageNo++) {
            List<Component> lines = new ArrayList<>();
            for (int index = start; index < Math.min(start + LINKS_PER_PAGE, ids.size()); index++) {
                String id = ids.get(index);
                String name = data.getString(id + ".name", "地点");
                Component entry = Component.text("» ", NamedTextColor.GOLD)
                        .append(Component.text(singleLineLabel(name, editable ? 8 : 9), NamedTextColor.DARK_BLUE))
                        .hoverEvent(HoverEvent.showText(Component.text(name, NamedTextColor.AQUA)
                                .append(Component.text("\n" + describe(id), NamedTextColor.GRAY))
                                .append(creatorLine(id))
                                .append(Component.text("\nクリックで移動", NamedTextColor.YELLOW))))
                        .clickEvent(ClickEvent.runCommand("/stp warp " + id));
                lines.add(editable && editor != null ? entry.append(editor.pointLink(id)) : entry);
            }
            Component footer = indexPage <= 0 ? null : Component.text("« 目次に戻る", NamedTextColor.DARK_GRAY)
                    .hoverEvent(HoverEvent.showText(Component.text("グループ一覧へ", NamedTextColor.YELLOW)))
                    .clickEvent(ClickEvent.changePage(indexPage));
            String info = ids.size() + "か所" + pagePosition(pageNo, total);
            pages.add(page(singleLineLabel(group), NamedTextColor.DARK_BLUE, info, lines, footer));
        }
        return pages;
    }

    /** Title, gray info line, rule, entries, and an optional footer pinned to the last line. */
    private static Component page(String title, NamedTextColor titleColor, String info,
                                  List<Component> lines, Component footer) {
        Component page = Component.text(title, titleColor).decoration(TextDecoration.BOLD, true)
                .append(Component.newline())
                .append(Component.text(info, NamedTextColor.GRAY))
                .append(Component.newline())
                .append(RULE);
        for (Component line : lines) {
            page = page.append(Component.newline()).append(line);
        }
        if (footer != null) {
            int used = 3 + lines.size();
            page = page.append(Component.text("\n".repeat(PAGE_LINES - used))).append(footer);
        }
        return page;
    }

    private static int pageCount(int entries) {
        return (entries + LINKS_PER_PAGE - 1) / LINKS_PER_PAGE;
    }

    /** " · 2/3" when there is more than one page, otherwise nothing. */
    private static String pagePosition(int page, int total) {
        return total > 1 ? " · " + page + "/" + total : "";
    }

    private static ItemStack book(String title, List<Component> pages) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle(title.length() > 32 ? title.substring(0, 32) : title);
        meta.setAuthor("Simple Teleport");
        meta.pages(pages);
        book.setItemMeta(meta);
        return book;
    }

    /** Writes a copy first so a failed save leaves the in-memory data untouched. */
    private boolean update(java.util.function.Consumer<YamlConfiguration> change) {
        YamlConfiguration updated = new YamlConfiguration();
        try {
            updated.loadFromString(data.saveToString());
            change.accept(updated);
            updated.save(file);
            data = updated;
            onChange.run();
            return true;
        } catch (Exception exception) {
            plugin.getLogger().warning("共有地点の保存に失敗しました: " + exception.getMessage());
            return false;
        }
    }

    /** The ID of the point with this group and name, or null. */
    String find(String group, String name) {
        return ids().stream()
                .filter(id -> group.equals(data.getString(id + ".group")) && name.equals(data.getString(id + ".name")))
                .findFirst().orElse(null);
    }

    public List<String> groups() {
        return ids().stream().map(id -> data.getString(id + ".group")).filter(Objects::nonNull)
                .distinct().sorted().toList();
    }

    public List<String> names(String group) {
        return idsIn(group).stream().map(id -> data.getString(id + ".name")).filter(Objects::nonNull).toList();
    }

    List<String> idsIn(String group) {
        return ids().stream().filter(id -> group.equals(data.getString(id + ".group"))).toList();
    }

    // ---- Editing, used by the edit dialogs. Methods returning String give an error message, or null on success.

    public boolean exists(String id) {
        return data.isConfigurationSection(id);
    }

    public String pointName(String id) {
        return data.getString(id + ".name", "地点");
    }

    /** Who registered the point, or null for points made before this was recorded. */
    public String pointCreator(String id) {
        return data.getString(id + ".creator");
    }

    private Component creatorLine(String id) {
        String creator = pointCreator(id);
        return creator == null ? Component.empty()
                : Component.text("\n制作者: " + creator, NamedTextColor.GRAY);
    }

    public String pointGroup(String id) {
        return data.getString(id + ".group", "");
    }

    /** Null if the point is missing or its world is not loaded. */
    public Location pointLocation(String id) {
        try {
            Location location = data.getLocation(id + ".location");
            return location != null && location.getWorld() != null ? location : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Locations of every shared point whose world is loaded. */
    public List<Location> pointLocations() {
        List<Location> locations = new ArrayList<>();
        for (String id : ids()) {
            Location location = pointLocation(id);
            if (location != null) {
                locations.add(location);
            }
        }
        return locations;
    }

    String editPoint(String id, String group, String name) {
        String error = validate(group, name);
        if (error != null) {
            return error;
        }
        String clash = find(group, name);
        if (clash != null && !clash.equals(id)) {
            return "「" + group + "」にはすでに「" + name + "」があります。";
        }
        return update(yaml -> {
            yaml.set(id + ".group", group);
            yaml.set(id + ".name", name);
        }) ? null : SAVE_FAILED;
    }

    String addPoint(String group, String name, Location location, String creator) {
        String error = validate(group, name);
        if (error != null) {
            return error;
        }
        if (find(group, name) != null) {
            return "「" + group + "」にはすでに「" + name + "」があります。";
        }
        String id = UUID.randomUUID().toString();
        return update(yaml -> {
            yaml.set(id + ".name", name);
            yaml.set(id + ".group", group);
            yaml.set(id + ".location", Locations.tidy(location));
            yaml.set(id + ".creator", creator);
        }) ? null : SAVE_FAILED;
    }

    String setPointLocation(String id, Location location) {
        return update(yaml -> yaml.set(id + ".location", Locations.tidy(location))) ? null : SAVE_FAILED;
    }

    /** The image URL (imgur) shown as this point's map icon, or null. */
    public String pointIconUrl(String id) {
        String url = data.getString(id + ".icon-url");
        return url == null || url.isBlank() ? null : url;
    }

    /** Sets or (with null) clears the map icon URL; returns an error message or null. */
    public String setPointIconUrl(String id, String url) {
        return update(yaml -> yaml.set(id + ".icon-url", url)) ? null : SAVE_FAILED;
    }

    String deletePoint(String id) {
        return update(yaml -> yaml.set(id, null)) ? null : SAVE_FAILED;
    }

    /** Swaps the point with its neighbour in the group; delta is -1 (up) or +1 (down). */
    String movePoint(String id, int delta) {
        List<String> inGroup = idsIn(pointGroup(id));
        int from = inGroup.indexOf(id);
        int to = from + delta;
        if (from < 0 || to < 0 || to >= inGroup.size()) {
            return delta < 0 ? "すでに先頭です。" : "すでに末尾です。";
        }
        List<String> order = new ArrayList<>(ids());
        java.util.Collections.swap(order, order.indexOf(id), order.indexOf(inGroup.get(to)));
        return update(yaml -> {
            // Book order is the key order in books.yml, so rewrite every point in the new order.
            java.util.Map<String, java.util.Map<String, Object>> values = new java.util.LinkedHashMap<>();
            for (String key : order) {
                ConfigurationSection section = yaml.getConfigurationSection(key);
                if (section != null) {
                    values.put(key, section.getValues(false));
                }
                yaml.set(key, null);
            }
            values.forEach((key, fields) -> {
                ConfigurationSection section = yaml.createSection(key);
                fields.forEach(section::set);
            });
        }) ? null : SAVE_FAILED;
    }

    String renameGroup(String from, String to) {
        String error = validate(to, "x");
        if (error != null) {
            return error;
        }
        for (String id : idsIn(from)) {
            String clash = find(to, pointName(id));
            if (clash != null && !clash.equals(id)) {
                return "「" + to + "」にはすでに「" + pointName(id) + "」があります。";
            }
        }
        List<String> moving = idsIn(from);
        return update(yaml -> moving.forEach(id -> yaml.set(id + ".group", to))) ? null : SAVE_FAILED;
    }

    String deleteGroup(String group) {
        List<String> removing = idsIn(group);
        return update(yaml -> removing.forEach(id -> yaml.set(id, null))) ? null : SAVE_FAILED;
    }

    private static final String SAVE_FAILED = "保存に失敗しました。サーバーログを確認してください。";

    private static String validate(String group, String name) {
        if (group == null || name == null || group.isBlank() || name.isBlank()) {
            return "グループ名と名前を入力してください。";
        }
        if (group.length() > Settings.MAX_NAME_LENGTH || name.length() > Settings.MAX_NAME_LENGTH) {
            return "グループ名と名前は" + Settings.MAX_NAME_LENGTH + "文字以内にしてください。";
        }
        return null;
    }

    private static String singleLineLabel(String name) {
        return singleLineLabel(name, 10);
    }

    /** At most {@code max} characters so wide Japanese glyphs stay on one line of a book page. */
    private static String singleLineLabel(String name, int max) {
        String label = name.replaceAll("\\s", " ");
        return label.codePointCount(0, label.length()) <= max ? label
                : label.substring(0, label.offsetByCodePoints(0, max - 1)) + "…";
    }

    public boolean teleport(Player player, String[] args, Warp warp) {
        if (!player.hasPermission(Perms.BOOK_USE)) {
            Msg.error(player, "共通地点へ移動する権限がありません。");
            return true;
        }
        ConfigurationSection entry = args.length == 2 && ids().contains(args[1])
                ? data.getConfigurationSection(args[1]) : null;
        Location location = null;
        if (entry != null) {
            try {
                location = entry.getLocation("location");
            } catch (IllegalArgumentException ignored) {
                // A saved world may have been removed or unloaded.
            }
        }
        if (location == null || location.getWorld() == null) {
            Msg.error(player, "登録地点またはワールドが見つかりません。");
            return true;
        }
        warp.teleport(player, location, entry.getString("name", "共通地点"));
        return true;
    }

    private List<String> ids() {
        return new ArrayList<>(data.getKeys(false));
    }


    @FunctionalInterface
    public interface Warp {
        void teleport(Player player, Location location, String name);
    }
}
