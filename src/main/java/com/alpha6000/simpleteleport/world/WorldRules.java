package com.alpha6000.simpleteleport.world;

import com.alpha6000.simpleteleport.util.Yamls;
import com.alpha6000.simpleteleport.util.Perms;
import com.alpha6000.simpleteleport.util.Msg;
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
import org.bukkit.plugin.Plugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which worlds allow what, kept in worlds.yml: one entry per world plus a default for worlds
 * that have no entry. Edited with /stp admin world (dialogs) or its subcommands.
 */
public final class WorldRules implements Listener {
    enum Rule {
        USE("use", "クイックテレポート", "使", "オン", "オフ", true),
        REGISTER("register", "地点の登録", "登", "許可", "禁止", true),
        VOID_RESCUE("void-rescue", "奈落でリスポーン地点へ", "奈", "する", "しない", false);

        final String key;
        final String label;
        final String shortLabel;
        final String onText;
        final String offText;
        /** Used when neither the world nor the default says otherwise. */
        final boolean fallback;

        Rule(String key, String label, String shortLabel, String onText, String offText, boolean fallback) {
            this.fallback = fallback;
            this.key = key;
            this.label = label;
            this.shortLabel = shortLabel;
            this.onText = onText;
            this.offText = offText;
        }

        /** Dialog input keys may only use letters, digits and underscores. */
        String inputKey() {
            return key.replace('-', '_');
        }

        static Rule parse(String raw) {
            for (Rule rule : values()) {
                if (rule.key.equalsIgnoreCase(raw)) {
                    return rule;
                }
            }
            return null;
        }
    }

    /** Pseudo world name for the rules of worlds without an entry. */
    static final String DEFAULT = "default";
    private static final int SMALL_BUTTON_WIDTH = 80;
    private static final ClickCallback.Options BUTTON_OPTIONS = ClickCallback.Options.builder()
            .uses(1).lifetime(Duration.ofMinutes(10)).build();

    private final Plugin plugin;
    private final File file;
    private YamlConfiguration data;
    /** Told after worlds.yml changed (saved or reloaded); the wiki page listens. */
    private Runnable onChange = () -> {
    };

    public WorldRules(Plugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "worlds.yml");
        if (file.exists()) {
            data = YamlConfiguration.loadConfiguration(file);
        } else {
            data = migrateFromConfig();
            try {
                data.save(file);
            } catch (IOException exception) {
                plugin.getLogger().warning("worlds.yml の作成に失敗しました: " + exception.getMessage());
            }
        }
        addLoadedWorlds();
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    /** One world's rules, for showing elsewhere (the wiki). */
    public record WorldStatus(String name, boolean loaded, boolean use, boolean register, boolean voidRescue) {
    }

    /** Every world with an entry or loaded, then the default for new worlds (name "default"). */
    public List<WorldStatus> statuses() {
        List<WorldStatus> list = new ArrayList<>();
        for (String name : worldNames()) {
            list.add(new WorldStatus(name, isLoaded(name), allowed(name, Rule.USE), allowed(name, Rule.REGISTER),
                    allowed(name, Rule.VOID_RESCUE)));
        }
        return list;
    }

    /** Every loaded world gets its own entry (copied from the default), so it shows up in the editor. */
    private void addLoadedWorlds() {
        for (World world : Bukkit.getWorlds()) {
            add(world.getName());
        }
    }

    /** Worlds loaded later (other plugins, new worlds) are added too. */
    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        add(event.getWorld().getName());
    }

    /** Builds the first worlds.yml from the old allowlists in config.yml ([] meant every world). */
    private YamlConfiguration migrateFromConfig() {
        var config = plugin.getConfig();
        List<String> use = lower(config.getStringList("teleport.usable-worlds"));
        List<String> register = lower(config.getStringList("teleport.destination-worlds"));

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "ワールドごとの許可設定。/stp admin world で編集できます。",
                "use: /stp の個人テレポート, register: 個人地点の登録先（共有テレポートはどこでも使えます）",
                "worlds にないワールドには default が使われます。"));
        yaml.set("default.use", use.isEmpty());
        yaml.set("default.register", register.isEmpty());
        Set<String> names = new LinkedHashSet<>();
        Bukkit.getWorlds().forEach(world -> names.add(world.getName().toLowerCase(Locale.ROOT)));
        names.addAll(use);
        names.addAll(register);
        for (String name : names) {
            yaml.set("worlds." + name + ".use", use.isEmpty() || use.contains(name));
            yaml.set("worlds." + name + ".register", register.isEmpty() || register.contains(name));
        }
        return yaml;
    }

    private static List<String> lower(List<String> names) {
        return names.stream().map(name -> name.trim().toLowerCase(Locale.ROOT)).filter(name -> !name.isEmpty()).toList();
    }

    public boolean reload() {
        try {
            data = Yamls.load(file);
            addLoadedWorlds();
            onChange.run();
            return true;
        } catch (IOException | InvalidConfigurationException exception) {
            plugin.getLogger().warning("worlds.yml の再読み込みに失敗しました: " + exception.getMessage());
            return false;
        }
    }

    // ---- Lookup

    /** Whether /stp personal teleports work here. */
    public boolean canUse(World world) {
        return allowed(world, Rule.USE);
    }

    /** Whether slots can be registered here. */
    public boolean canRegister(World world) {
        return allowed(world, Rule.REGISTER);
    }

    boolean allowed(World world, Rule rule) {
        return allowed(world.getName(), rule);
    }

    boolean allowed(String worldName, Rule rule) {
        String name = worldName.toLowerCase(Locale.ROOT);
        String path = (hasEntry(name) ? "worlds." + name : DEFAULT) + "." + rule.key;
        return data.getBoolean(path, data.getBoolean(DEFAULT + "." + rule.key, rule.fallback));
    }

    boolean hasEntry(String worldName) {
        return data.isConfigurationSection("worlds." + worldName.toLowerCase(Locale.ROOT));
    }

    /** Worlds with an entry, then loaded worlds without one. */
    List<String> worldNames() {
        Set<String> names = new LinkedHashSet<>();
        ConfigurationSection worlds = data.getConfigurationSection("worlds");
        if (worlds != null) {
            names.addAll(worlds.getKeys(false));
        }
        Bukkit.getWorlds().forEach(world -> names.add(world.getName().toLowerCase(Locale.ROOT)));
        return new ArrayList<>(names);
    }

    // ---- Changes

    /** Sets one rule; for a world without an entry, the entry is created from the default first. */
    boolean set(String worldName, Rule rule, boolean value) {
        String name = worldName.toLowerCase(Locale.ROOT);
        return update(yaml -> {
            String base = name.equals(DEFAULT) ? DEFAULT : "worlds." + name;
            if (!name.equals(DEFAULT) && !yaml.isConfigurationSection(base)) {
                for (Rule other : Rule.values()) {
                    yaml.set(base + "." + other.key, yaml.getBoolean(DEFAULT + "." + other.key, other.fallback));
                }
            }
            yaml.set(base + "." + rule.key, value);
        });
    }

    /** Adds an entry copying the default; false if it already exists or saving fails. */
    boolean add(String worldName) {
        String name = worldName.toLowerCase(Locale.ROOT);
        if (name.equals(DEFAULT) || hasEntry(name)) {
            return false;
        }
        return update(yaml -> {
            for (Rule rule : Rule.values()) {
                yaml.set("worlds." + name + "." + rule.key, yaml.getBoolean(DEFAULT + "." + rule.key, rule.fallback));
            }
        });
    }

    /** Removes the entry, so the world falls back to the default. */
    boolean remove(String worldName) {
        String name = worldName.toLowerCase(Locale.ROOT);
        return hasEntry(name) && update(yaml -> yaml.set("worlds." + name, null));
    }

    private boolean update(Consumer<YamlConfiguration> change) {
        YamlConfiguration updated = new YamlConfiguration();
        try {
            updated.loadFromString(data.saveToString());
            change.accept(updated);
            updated.save(file);
            data = updated;
            onChange.run();
            return true;
        } catch (Exception exception) {
            plugin.getLogger().warning("worlds.yml の保存に失敗しました: " + exception.getMessage());
            return false;
        }
    }

    // ---- Command: /stp admin world [list | set <ワールド> <use|register|all> <allow|deny> | add <ワールド> | remove <ワールド>]

    public void command(CommandSender sender, String[] args) {
        String action = args.length < 3 ? "" : args[2].toLowerCase(Locale.ROOT);
        switch (action) {
            case "" -> {
                if (sender instanceof Player player) {
                    openList(player);
                } else {
                    sendList(sender);
                }
            }
            case "list" -> sendList(sender);
            case "add" -> {
                if (args.length < 4) {
                    Msg.usage(sender, "/stp admin world add <ワールド>");
                } else if (add(args[3])) {
                    Msg.ok(sender, "ワールド " + args[3] + " を追加しました（初期値は既定と同じ）。");
                } else {
                    Msg.error(sender, "ワールド " + args[3] + " はすでにあるか、保存に失敗しました。");
                }
            }
            case "remove" -> {
                if (args.length < 4) {
                    Msg.usage(sender, "/stp admin world remove <ワールド>");
                } else if (remove(args[3])) {
                    Msg.ok(sender, "ワールド " + args[3] + " の設定を削除しました（既定の設定が使われます）。");
                } else {
                    Msg.error(sender, "ワールド " + args[3] + " の設定はありません。");
                }
            }
            case "set" -> commandSet(sender, args);
            default -> sendUsage(sender);
        }
    }

    private void commandSet(CommandSender sender, String[] args) {
        if (args.length < 6) {
            Msg.usage(sender, "/stp admin world set <ワールド|default> <use|register|all> <allow|deny>");
            return;
        }
        boolean value;
        if (args[5].equalsIgnoreCase("allow")) {
            value = true;
        } else if (args[5].equalsIgnoreCase("deny")) {
            value = false;
        } else {
            Msg.error(sender, "allow か deny を指定してください。");
            return;
        }
        List<Rule> rules = args[4].equalsIgnoreCase("all") ? List.of(Rule.values())
                : Rule.parse(args[4]) == null ? List.of() : List.of(Rule.parse(args[4]));
        if (rules.isEmpty()) {
            Msg.error(sender, "use / register / all のどれかを指定してください。");
            return;
        }
        for (Rule rule : rules) {
            if (!set(args[3], rule, value)) {
                Msg.error(sender, "worlds.yml の保存に失敗しました。");
                return;
            }
        }
        Msg.ok(sender, displayName(args[3]) + " の " + String.join("・", rules.stream().map(rule -> rule.label).toList())
                + " を" + (value ? "許可" : "禁止") + "しました。");
    }

    private void sendUsage(CommandSender sender) {
        Msg.usage(sender, "/stp admin world [list | add <ワールド> | remove <ワールド> | set <ワールド|default> <use|register|all> <allow|deny>]");
    }

    private void sendList(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "---- ワールドの許可設定 ----");
        sender.sendMessage(ChatColor.GRAY + "使=クイックテレポート 登=地点の登録（共有テレポートは全ワールドで使えます）");
        sender.sendMessage(ChatColor.YELLOW + "既定（一覧にないワールド） " + ChatColor.RESET + legacyFlags(DEFAULT));
        for (String name : worldNames()) {
            String state = hasEntry(name) ? "" : ChatColor.GRAY + "（既定を使用）";
            String unloaded = Bukkit.getWorld(name) == null && Bukkit.getWorlds().stream()
                    .noneMatch(world -> world.getName().equalsIgnoreCase(name)) ? ChatColor.DARK_GRAY + " 未読み込み" : "";
            sender.sendMessage(ChatColor.AQUA + name + " " + ChatColor.RESET + legacyFlags(name) + state + unloaded);
        }
    }

    private String legacyFlags(String name) {
        StringBuilder flags = new StringBuilder();
        for (Rule rule : Rule.values()) {
            boolean on = name.equals(DEFAULT) ? data.getBoolean(DEFAULT + "." + rule.key, rule.fallback) : allowed(name, rule);
            flags.append(on ? ChatColor.GREEN + "✔" : ChatColor.RED + "✘").append(rule.shortLabel).append(' ');
        }
        return flags.toString();
    }

    // ---- Dialogs

    void openList(Player player) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button(Component.text("新しいワールドの初期値  ", NamedTextColor.YELLOW).append(shortFlags(DEFAULT)), flags(DEFAULT),
                p -> openWorld(p, DEFAULT)));
        for (String name : worldNames()) {
            Component label = Component.text(name + "  ", isLoaded(name) ? NamedTextColor.AQUA : NamedTextColor.GRAY)
                    .append(shortFlags(name));
            buttons.add(button(label, flags(name), p -> openWorld(p, name)));
        }

        Component legend = Component.text()
                .append(Component.text("✔ 許可  ", NamedTextColor.GREEN))
                .append(Component.text("✘ 禁止\n", NamedTextColor.RED))
                .append(Component.text("使: クイックテレポート　登: 地点の登録\n奈: 奈落でリスポーン地点へ\n共有テレポートはどのワールドからでも使えます。\n", NamedTextColor.GRAY))
                .append(Component.text("ワールドは読み込まれると自動で一覧に入ります（初期値をコピー）。\n灰色は今読み込まれていないワールドです。", NamedTextColor.GRAY))
                .build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("ワールドの許可設定", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(legend, 300)))
                        .build())
                .type(DialogType.multiAction(buttons).columns(1).exitAction(close()).build()));
        player.showDialog(dialog);
    }

    private void openWorld(Player player, String name) {
        boolean isDefault = name.equals(DEFAULT);
        List<DialogInput> inputs = new ArrayList<>();
        Rule[] rules = Rule.values();
        for (int i = 0; i < rules.length; i++) {
            Rule rule = rules[i];
            boolean current = isDefault ? data.getBoolean(DEFAULT + "." + rule.key, rule.fallback) : allowed(name, rule);
            inputs.add(DialogInput.singleOption(rule.inputKey(), Component.text((i + 1) + " " + rule.label), List.of(
                    SingleOptionDialogInput.OptionEntry.create("on", Component.text(rule.onText, NamedTextColor.GREEN), current),
                    SingleOptionDialogInput.OptionEntry.create("off", Component.text(rule.offText, NamedTextColor.RED), !current)))
                    .width(200).build());
        }

        String status;
        if (isDefault) {
            status = "これから新しく読み込まれるワールドは、この設定で始まります。";
        } else if (isLoaded(name)) {
            status = "このワールドの設定です。";
        } else {
            status = "このワールドは今読み込まれていません。\n不要なら削除できます。";
        }

        Component statusText = Component.text(status, NamedTextColor.YELLOW);
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(smallButton(Component.text("保存", NamedTextColor.GREEN), Component.text("選んだ内容を保存"), (p, view) -> {
            for (Rule rule : Rule.values()) {
                String choice = view.getText(rule.inputKey());
                if (choice != null && !set(name, rule, choice.equals("on"))) {
                    Msg.error(p, "worlds.yml の保存に失敗しました。");
                    openWorld(p, name);
                    return;
                }
            }
            Msg.ok(p, displayName(name) + " の許可設定を保存しました。");
            openList(p);
        }));
        if (!isDefault && hasEntry(name) && !isLoaded(name)) {
            buttons.add(smallButton(Component.text("削除", NamedTextColor.RED), Component.text("読み込まれていないこのワールドを一覧から消します"),
                    (p, view) -> confirmRemove(p, name)));
        }
        ActionButton back = button(Component.text("一覧に戻る", NamedTextColor.WHITE), Component.text("ワールドの一覧へ"),
                (p, view) -> openList(p), 170);

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("ワールド: " + displayName(name), NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(statusText, 200)))
                        .inputs(inputs)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(back).build()));
        player.showDialog(dialog);
    }

    private void confirmRemove(Player player, String name) {
        ActionButton yes = button(Component.text("はい、削除する", NamedTextColor.RED),
                Component.text("また読み込まれると初期値で追加されます"), p -> {
                    if (remove(name)) {
                        Msg.ok(p, "ワールド " + name + " の設定を削除しました。");
                    } else {
                        Msg.error(p, "削除に失敗しました。");
                    }
                    openList(p);
                });
        ActionButton no = button(Component.text("やめる", NamedTextColor.WHITE), Component.text("編集画面に戻る"),
                p -> openWorld(p, name));
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("確認", NamedTextColor.RED))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(Component.text(
                                "ワールド「" + name + "」の設定を削除しますか？"))))
                        .build())
                .type(DialogType.confirmation(yes, no)));
        player.showDialog(dialog);
    }

    private Component shortFlags(String name) {
        var builder = Component.text();
        for (Rule rule : Rule.values()) {
            boolean on = name.equals(DEFAULT) ? data.getBoolean(DEFAULT + "." + rule.key, rule.fallback) : allowed(name, rule);
            builder.append(Component.text((on ? "✔" : "✘") + rule.shortLabel + " ", on ? NamedTextColor.GREEN : NamedTextColor.RED));
        }
        return builder.build();
    }

    private Component flags(String name) {
        var builder = Component.text();
        for (Rule rule : Rule.values()) {
            boolean on = name.equals(DEFAULT) ? data.getBoolean(DEFAULT + "." + rule.key, rule.fallback) : allowed(name, rule);
            builder.append(Component.text((on ? "✔" : "✘") + rule.label + "\n", on ? NamedTextColor.GREEN : NamedTextColor.RED));
        }
        if (!name.equals(DEFAULT) && !hasEntry(name)) {
            builder.append(Component.text("（既定を使用）", NamedTextColor.GRAY));
        }
        return builder.build();
    }

    private static boolean isLoaded(String name) {
        return Bukkit.getWorlds().stream().anyMatch(world -> world.getName().equalsIgnoreCase(name));
    }

    private static String displayName(String name) {
        return name.equalsIgnoreCase(DEFAULT) ? "新しいワールドの初期値" : name;
    }

    private ActionButton close() {
        return ActionButton.builder(Component.text("閉じる")).width(150).build();
    }

    @FunctionalInterface
    private interface ButtonAction {
        void run(Player player, DialogResponseView view);
    }

    private ActionButton button(Component label, Component tooltip, Consumer<Player> action) {
        return button(label, tooltip, (player, view) -> action.accept(player));
    }

    private ActionButton button(Component label, Component tooltip, ButtonAction action) {
        return button(label, tooltip, action, 260);
    }

    /** A small button for the two-column row of the world editor. */
    private ActionButton smallButton(Component label, Component tooltip, ButtonAction action) {
        return button(label, tooltip, action, SMALL_BUTTON_WIDTH);
    }

    private ActionButton button(Component label, Component tooltip, ButtonAction action, int width) {
        return ActionButton.builder(label)
                .tooltip(tooltip)
                .width(width)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player player && Perms.isAdmin(player)) {
                        try {
                            action.run(player, view);
                        } catch (RuntimeException exception) {
                            plugin.getLogger().warning("ワールド設定の画面でエラー: " + exception);
                            Msg.error(player, "画面を開けませんでした。サーバーのログを見てください。");
                        }
                    }
                }, BUTTON_OPTIONS))
                .build();
    }
}
