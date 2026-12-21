package com.alpha6000.simpleteleport;

import com.alpha6000.simpleteleport.wiki.PlugWikiClient;
import com.alpha6000.simpleteleport.wiki.WikiPages;
import com.alpha6000.simpleteleport.book.Editor;
import com.alpha6000.simpleteleport.book.Requests;
import com.alpha6000.simpleteleport.book.Stands;
import com.alpha6000.simpleteleport.book.TeleportBooks;
import com.alpha6000.simpleteleport.command.AdminCommand;
import com.alpha6000.simpleteleport.command.StpCommand;
import com.alpha6000.simpleteleport.data.DataStore;
import com.alpha6000.simpleteleport.data.Places;
import com.alpha6000.simpleteleport.data.PlayerEffects;
import com.alpha6000.simpleteleport.data.WorldTeleports;
import com.alpha6000.simpleteleport.effect.EffectCatalog;
import com.alpha6000.simpleteleport.effect.Effects;
import com.alpha6000.simpleteleport.effect.VaultWallet;
import com.alpha6000.simpleteleport.effect.Wallet;
import com.alpha6000.simpleteleport.data.PlayerSlots;
import com.alpha6000.simpleteleport.map.DynmapBridge;
import com.alpha6000.simpleteleport.map.MapIcons;
import com.alpha6000.simpleteleport.menu.EffectShop;
import com.alpha6000.simpleteleport.menu.PersonalMenu;
import com.alpha6000.simpleteleport.menu.WorldTeleportMenu;
import com.alpha6000.simpleteleport.point.PointCircles;
import com.alpha6000.simpleteleport.point.PointMarkers;
import com.alpha6000.simpleteleport.teleport.Teleporter;
import com.alpha6000.simpleteleport.util.Msg;
import com.alpha6000.simpleteleport.world.VoidRescue;
import com.alpha6000.simpleteleport.world.WorldRules;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.Listener;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/** Creates the parts and connects them; the work itself lives in the sub-packages. */
public final class Simpleteleport extends JavaPlugin {
    private final Settings settings = new Settings();
    private DataStore dataStore;
    private PlayerSlots slots;
    private WorldRules worldRules;
    private TeleportBooks books;
    private Requests requests;
    private Teleporter teleporter;
    private Effects effects;
    private PointMarkers pointMarkers;
    /** Dynmap, when installed; null otherwise. */
    private MapIcons mapIcons;
    private WikiPages wikiPages;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();

        dataStore = new DataStore(this);
        slots = new PlayerSlots(this, dataStore);
        Places places = new Places(dataStore);
        WorldTeleports worldTeleports = new WorldTeleports(dataStore);
        worldRules = new WorldRules(this);
        // Checked here so VaultWallet (which needs Vault's classes) is only loaded when Vault is installed.
        Wallet wallet = getServer().getPluginManager().getPlugin("Vault") != null ? new VaultWallet() : Wallet.NONE;
        effects = new Effects(new PlayerEffects(dataStore), wallet);
        effects.load(getConfig());
        teleporter = new Teleporter(this, settings, worldRules, places, effects);

        books = new TeleportBooks(this);
        requests = new Requests(this);
        books.setEditor(new Editor(this, books, requests, teleporter::immediately));
        Stands stands = new Stands(this, books);

        PointCircles.start(this, books);
        // Checked here so DynmapBridge (which needs Dynmap's classes) is only loaded when Dynmap is installed.
        if (getServer().getPluginManager().getPlugin("dynmap") != null) {
            mapIcons = DynmapBridge.start(this, books);
        }
        pointMarkers = new PointMarkers(this, books, () -> mapIcons);
        slots.refreshGroundIcons();

        PersonalMenu menu = new PersonalMenu(this, settings, slots, places, teleporter, worldRules, books);
        EffectShop effectShop = new EffectShop(this, effects,
                player -> menu.open(player, player.getUniqueId(), player.getName(), false));
        menu.setEffectShop(effectShop);
        WorldTeleportMenu worldMenu = new WorldTeleportMenu(this, settings, worldTeleports, teleporter,
                player -> menu.open(player, player.getUniqueId(), player.getName(), false));
        menu.setWorldMenu(worldMenu);
        AdminCommand admin = new AdminCommand(this, slots, places, worldRules, books, stands, menu);
        StpCommand stp = new StpCommand(settings, slots, teleporter, worldRules, books, menu, effectShop, worldMenu, admin);
        PluginCommand command = getCommand("stp");
        if (command != null) {
            command.setExecutor(stp);
            command.setTabCompleter(stp);
        }

        // PlugWiki: does nothing when PlugWiki is not installed.
        PlugWikiClient wiki = new PlugWikiClient(this, getConfig().getString("wiki-root", "SimpleTeleport"));
        wikiPages = new WikiPages(this, wiki, settings, books, places, worldTeleports, worldRules, effects);
        books.setOnChange(wikiPages::refreshSoon);
        places.setOnChange(wikiPages::refreshSoon);
        worldTeleports.setOnChange(wikiPages::refreshSoon);
        worldRules.setOnChange(wikiPages::refreshSoon);
        wikiPages.start();

        register(worldRules, teleporter, new VoidRescue(worldRules, teleporter), slots, requests,
                stands, pointMarkers, menu, worldMenu, effectShop, new LegacyItems(this));
    }

    private void register(Listener... listeners) {
        PluginManager manager = getServer().getPluginManager();
        for (Listener listener : listeners) {
            manager.registerEvents(listener, this);
        }
    }

    @Override
    public void onDisable() {
        if (wikiPages != null) {
            wikiPages.stop();
        }
        if (mapIcons != null) {
            mapIcons.stop();
        }
        if (pointMarkers != null) {
            pointMarkers.removeAll();
        }
        if (teleporter != null) {
            teleporter.cancelAll();
        }
        EffectCatalog.shutdown();
        if (dataStore != null) {
            dataStore.save();
        }
    }

    private void loadSettings() {
        Msg.load(getConfig());
        settings.load(getConfig());
        if (effects != null) {
            effects.load(getConfig());
        }
    }

    /** /stp admin reload. Returns the files that could not be read (their old contents are kept). */
    public List<String> reloadAll() {
        reloadConfig();
        loadSettings();
        List<String> failed = new ArrayList<>();
        if (dataStore.reload()) {
            slots.rememberOnlinePlayers();
            slots.refreshGroundIcons();
            if (mapIcons != null) {
                mapIcons.reloadIcons();
            }
        } else {
            failed.add("data.yml");
        }
        if (!books.reload()) {
            failed.add("books.yml");
        }
        if (!requests.reload()) {
            failed.add("requests.yml");
        }
        if (!worldRules.reload()) {
            failed.add("worlds.yml");
        }
        if (wikiPages != null) {
            wikiPages.refreshSoon(); // settings and effect prices may have changed
        }
        return failed;
    }
}
