package com.alpha6000.simpleteleport.wiki;

import com.alpha6000.simpleteleport.Settings;
import com.alpha6000.simpleteleport.book.TeleportBooks;
import com.alpha6000.simpleteleport.data.Places;
import com.alpha6000.simpleteleport.data.WorldTeleports;
import com.alpha6000.simpleteleport.effect.EffectCatalog;
import com.alpha6000.simpleteleport.effect.EffectCategory;
import com.alpha6000.simpleteleport.effect.Effects;
import com.alpha6000.simpleteleport.effect.WarpEffect;
import com.alpha6000.simpleteleport.menu.WorldTeleportMenu;
import com.alpha6000.simpleteleport.world.WorldRules;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The live pages on PlugWiki: shared points, the world teleports and event, the effect shop and the settings.
 * Each page is rebuilt when its data changes and sent only if its text is different from last time.
 */
public final class WikiPages {
    /** Catches the event running out at midnight, which no command tells us about. */
    private static final long CHECK_TICKS = 20L * 60 * 10;
    private static final String POINTS = "共有テレポート地点";
    private static final String PLACES = "ワールドテレポートとイベント";
    /** The page this one replaced; removed once at start. */
    private static final String OLD_PLACES = "ロビーとイベント";

    private final Plugin plugin;
    private final PlugWikiClient wiki;
    private final Settings settings;
    private final TeleportBooks books;
    private final Places places;
    private final WorldTeleports worldTeleports;
    private final WorldRules worldRules;
    private final Effects effects;
    private final Map<String, Supplier<String>> pages = new LinkedHashMap<>();
    /** Parts (facts the explanation pages embed with #part): name → summary and body. */
    private final Map<String, Part> parts = new LinkedHashMap<>();
    private final Map<String, String> sent = new HashMap<>();
    /** Group pages sent so far, so a group that is gone can have its page removed. */
    private final Set<String> sentGroups = new HashSet<>();
    private boolean refreshQueued;
    private BukkitTask timer;

    public WikiPages(Plugin plugin, PlugWikiClient wiki, Settings settings, TeleportBooks books, Places places,
                     WorldTeleports worldTeleports, WorldRules worldRules, Effects effects) {
        this.plugin = plugin;
        this.wiki = wiki;
        this.settings = settings;
        this.books = books;
        this.places = places;
        this.worldTeleports = worldTeleports;
        this.worldRules = worldRules;
        this.effects = effects;
        pages.put(POINTS, this::pointsPage);
        pages.put(PLACES, this::placesPage);
        pages.put("ワープ演出の品揃え", this::effectsPage);
        pages.put("設定値", this::settingsPage);
        parts.put("演出と値段", new Part("ワープ演出の種類ごとの品揃えと値段", this::effectTables));
        parts.put("設定値の表", new Part("テレポートの待ち時間・クールダウン・登録できる数などの今の設定", this::settingsTable));
    }

    private record Part(String summary, Supplier<String> body) {
    }

    /** At enable: the explanation pages from the jar, then the live pages, then the periodic check. */
    public void start() {
        wiki.publishResources();
        wiki.deletePage(OLD_PLACES);
        refreshSoon();
        timer = Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, CHECK_TICKS, CHECK_TICKS);
    }

    /** At disable: waits a few seconds for pages still being sent. */
    public void stop() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        wiki.close();
    }

    /** Something changed: rebuild on the next tick, so a burst of changes sends once. */
    public void refreshSoon() {
        if (refreshQueued || !plugin.isEnabled()) {
            return;
        }
        refreshQueued = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            refreshQueued = false;
            refresh();
        });
    }

    private void refresh() {
        Map<String, Supplier<String>> all = new LinkedHashMap<>(pages);
        Set<String> groupPages = new HashSet<>();
        for (String group : books.groups()) {
            String name = POINTS + "/" + groupPageName(group);
            groupPages.add(name);
            all.put(name, () -> groupPage(group));
        }
        for (String gone : sentGroups) {
            if (!groupPages.contains(gone)) {
                sent.remove(gone);
                wiki.deletePage(gone);
            }
        }
        sentGroups.clear();
        sentGroups.addAll(groupPages);
        for (Map.Entry<String, Supplier<String>> page : all.entrySet()) {
            String text;
            try {
                text = page.getValue().get();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("[PlugWiki] " + page.getKey() + " のページを作れませんでした: " + exception);
                continue;
            }
            if (!text.equals(sent.get(page.getKey()))) {
                sent.put(page.getKey(), text);
                wiki.putPage(page.getKey(), text);
            }
        }
        for (Map.Entry<String, Part> part : parts.entrySet()) {
            String text;
            try {
                text = part.getValue().body().get();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("[PlugWiki] 部品 " + part.getKey() + " を作れませんでした: " + exception);
                continue;
            }
            String key = "_parts/" + part.getKey();
            if (!text.equals(sent.get(key))) {
                sent.put(key, text);
                wiki.putPart(part.getKey(), part.getValue().summary(), text);
            }
        }
    }

    // ---- Pages

    /** The list page: one link per group, each to its own page. */
    private String pointsPage() {
        List<String> groups = books.groups();
        StringBuilder md = new StringBuilder("# 共有テレポート地点\n\n")
                .append("ゲーム内の [[共有テレポートの本>{{root}}/共有テレポートの本]] から飛べる場所を、グループごとのページにまとめています。")
                .append("地点が追加・変更されると、ページも自動で変わります。\n\n");
        if (groups.isEmpty()) {
            return md.append("まだ共有地点はありません。\n").toString();
        }
        md.append("全部で **").append(books.pointIds().size()).append(" か所**（").append(groups.size()).append(" グループ）\n\n")
                .append("| グループ | 地点の数 |\n|:--|--:|\n");
        for (String group : groups) {
            md.append("| [[").append(heading(group)).append(">{{root}}/").append(POINTS).append('/').append(groupPageName(group))
                    .append("]] | ").append(pointsIn(group).size()).append(" |\n");
        }
        return md.toString();
    }

    private String groupPage(String group) {
        List<String> inGroup = pointsIn(group);
        StringBuilder md = new StringBuilder("# ").append(heading(group)).append("\n\n")
                .append("[[共有テレポート地点>{{root}}/").append(POINTS).append("]] のうち、このグループの ")
                .append(inGroup.size()).append(" か所です。\n\n")
                .append("| 地点 | ワールド | 座標 | 登録者 |\n|:--|:--|:--|:--|\n");
        for (String id : inGroup) {
            Location location = books.pointLocation(id);
            String creator = books.pointCreator(id);
            md.append("| ").append(cell(books.pointName(id)))
                    .append(" | ").append(location == null ? "（読み込まれていないワールド）" : cell(location.getWorld().getName()))
                    .append(" | ").append(location == null ? "" : coordinates(location))
                    .append(" | ").append(creator == null || creator.isBlank() ? "" : cell(creator))
                    .append(" |\n");
        }
        return md.toString();
    }

    private List<String> pointsIn(String group) {
        List<String> inGroup = new ArrayList<>();
        for (String id : books.pointIds()) {
            if (group.equals(books.pointGroup(id))) {
                inGroup.add(id);
            }
        }
        return inGroup;
    }

    /** A group name as a page name: no slashes, which would make deeper pages, and never empty. */
    private static String groupPageName(String group) {
        String name = heading(group).replace("/", "／").replace("[", "［").replace("]", "］").replace(">", "＞");
        return name.startsWith("_") ? "＿" + name.substring(1) : name;
    }

    private String placesPage() {
        StringBuilder md = new StringBuilder("# ワールドテレポートとイベント\n\n")
                .append("どちらも、どのワールドからでも飛べます（[[メニューの使い方>{{root}}/メニューの使い方]]）。\n\n");
        md.append("## ワールドテレポート\n\n")
                .append(":ender_eye: メニューのエンダーアイか `/stp world` で開きます。")
                .append("行き先を **左クリック** でそのワールドのスポーン、**右クリック** でスポーンから遠く離れたランダムな地上へ飛びます。")
                .append("ランダムテレポートは、運営が許可したワールド（下の表で「使える」）だけで使えます。\n\n")
                .append("**").append(WorldTeleportMenu.RANDOM_WARNING_1).append("。").append(WorldTeleportMenu.RANDOM_WARNING_2).append("。**");
        int minutes = settings.randomCooldownMinutes();
        if (minutes > 0) {
            md.append("一度使うと、次に使えるのは ").append(WorldTeleports.formatWait(minutes * 60L)).append(" 後です。");
        }
        md.append("\n\n");
        List<WorldTeleports.Entry> entries = worldTeleports.entries();
        if (entries.isEmpty()) {
            md.append("今は行き先が設定されていません。\n\n");
        } else {
            md.append("| 行き先 | ワールド | スポーンの座標 | ランダム |\n|:--|:--|:--|:--|\n");
            for (WorldTeleports.Entry entry : entries) {
                org.bukkit.World world = entry.world();
                md.append("| ").append(emoji(entry.icon())).append(cell(entry.name()))
                        .append(" | ").append(cell(entry.worldName()))
                        .append(" | ").append(world == null ? "（読み込まれていないワールド）" : coordinates(world.getSpawnLocation()))
                        .append(" | ").append(entry.random() ? "使える" : "使えない")
                        .append(" |\n");
            }
            md.append('\n');
        }
        md.append("## 開催中のイベント\n\n");
        Places.EventSpot event = places.activeEvent();
        if (event == null) {
            md.append("今は開催中のイベントはありません。\n");
        } else {
            md.append(":firework_rocket: メニューの花火か `/stp event` で飛べます。期限の日が終わると飛べなくなります。\n\n")
                    .append("| イベント | 期限 | ワールド | 座標 |\n|:--|:--|:--|:--|\n")
                    .append("| ").append(cell(event.name()))
                    .append(" | ").append(Places.formatDay(event.lastDay())).append("まで")
                    .append(" | ").append(cell(event.location().getWorld().getName()))
                    .append(" | ").append(coordinates(event.location())).append(" |\n");
        }
        return md.toString();
    }

    private String effectsPage() {
        return "# ワープ演出の品揃え\n\n"
                + "ショップで買える演出の一覧です。買い方や付け方は [[ワープ演出>{{root}}/ワープ演出]] を見てください。\n\n"
                + "それぞれの種類で、同時に **" + effects.maxEquipped() + " 個**まで付けられます。"
                + "何も付けていない種類は、いちばん上の無料の演出になります。\n\n"
                + "#contents\n\n"
                + effectTables("##");
    }

    /** The part: the same tables one heading level lower, to sit under a heading of the page. */
    private String effectTables() {
        return effectTables("###");
    }

    /** One table per category, the free plain effect first. */
    private String effectTables(String heading) {
        StringBuilder md = new StringBuilder();
        for (EffectCategory category : EffectCategory.values()) {
            List<WarpEffect> sold = EffectCatalog.sold(category);
            md.append(heading).append(' ').append(category.label()).append("\n\n")
                    .append(category.description()).append("。").append(sold.size()).append(" 種類\n\n")
                    .append("| 演出 | どんな演出か | 値段 |\n|:--|:--|--:|\n");
            WarpEffect plain = EffectCatalog.plain(category);
            if (plain != null) {
                md.append(effectRow(plain, "無料（最初から）"));
            }
            for (WarpEffect effect : sold) {
                double price = effects.price(effect);
                md.append(effectRow(effect, price <= 0 ? "無料" : effects.wallet().format(price)));
            }
            md.append('\n');
        }
        return md.toString();
    }

    private static String effectRow(WarpEffect effect, String price) {
        return "| " + emoji(effect.icon()) + cell(effect.name()) + " | " + cell(effect.description()) + " | " + price + " |\n";
    }

    private String settingsPage() {
        return "# 設定値\n\n"
                + "このサーバーでの今の設定です。運営が変えると、このページも自動で変わります。\n\n"
                + settingsTable() + "\n"
                + worldTable();
    }

    /** Waiting time, cooldown and counts. Also sent as a part. */
    private String settingsTable() {
        StringBuilder md = new StringBuilder("| 項目 | 今の値 |\n|:--|:--|\n");
        int warmup = settings.warmupSeconds();
        md.append("| テレポートするまでの待ち時間 | ")
                .append(warmup <= 0 ? "なし（すぐ飛ぶ）" : warmup + " 秒（スニーク2回かダメージでキャンセル）").append(" |\n");
        int cooldown = settings.cooldownSeconds();
        md.append("| 次にテレポートできるまで | ").append(cooldown <= 0 ? "待たなくてよい" : cooldown + " 秒").append(" |\n")
                .append("| 自分で登録できる地点の数 | ").append(settings.slotCount()).append(" か所 |\n")
                .append("| ランダムテレポートを次に使えるまで | ")
                .append(settings.randomCooldownMinutes() <= 0 ? "待たなくてよい" : WorldTeleports.formatWait(settings.randomCooldownMinutes() * 60L))
                .append(" |\n")
                .append("| ワープ演出を同時に付けられる数 | 種類ごとに ").append(effects.maxEquipped()).append(" 個 |\n");
        return md.toString();
    }

    private String worldTable() {
        StringBuilder md = new StringBuilder("## ワールドごとの設定\n\n")
                .append("- **クイックテレポート**: `/stp` のメニューから自分の地点・スポーン・リスポーン地点へ飛べるか。")
                .append("使えないワールドでも、共有テレポート・ワールドテレポート・イベントへは少し待てば飛べます\n")
                .append("- **地点の登録**: そのワールドの場所を自分の地点に登録できるか\n")
                .append("- **奈落で助ける**: 奈落に落ちた時、リスポーン地点へ戻してくれるか\n\n")
                .append("| ワールド | クイックテレポート | 地点の登録 | 奈落で助ける |\n|:--|:-:|:-:|:-:|\n");
        for (WorldRules.WorldStatus world : worldRules.statuses()) {
            if (!world.loaded()) {
                continue;
            }
            md.append("| ").append(cell(world.name()))
                    .append(" | ").append(mark(world.use()))
                    .append(" | ").append(mark(world.register()))
                    .append(" | ").append(mark(world.voidRescue())).append(" |\n");
        }
        return md.toString();
    }

    // ---- Markdown helpers

    private static String coordinates(Location location) {
        return location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ();
    }

    private static String mark(boolean on) {
        return on ? "○" : "×";
    }

    /** ":diamond: " so the wiki shows the item picture before the name. */
    private static String emoji(Material material) {
        if (material == null) {
            return "";
        }
        String key = material.getKey().getKey();
        // Heads, banners, signs and shields are drawn specially by the game and have no wiki picture.
        if (key.endsWith("_skull") || key.endsWith("_head") || key.endsWith("_banner") || key.endsWith("_sign")
                || key.equals("shield")) {
            return "";
        }
        return ":" + key + ": ";
    }

    /** Text inside a table cell: no pipes or line breaks, which would break the row. */
    private static String cell(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("|", "｜").replace("\r", " ").replace("\n", " ").trim();
    }

    private static String heading(String text) {
        String clean = cell(text);
        return clean.isEmpty() ? "（名前なし）" : clean;
    }
}
