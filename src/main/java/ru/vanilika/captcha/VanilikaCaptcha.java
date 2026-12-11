package ru.vanilika.captcha;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class VanilikaCaptcha extends JavaPlugin {
    static final String BRAND = "<gradient:#ffd86f:#ff7eb3><bold>Vanilika</bold></gradient>";

    private Store store;
    private CaptchaManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        store = new Store(this);
        store.load();
        manager = new CaptchaManager(this, store);
        getServer().getPluginManager().registerEvents(manager, this);
        PluginCommand command = getCommand("vcaptcha");
        if (command != null) {
            CaptchaCommand handler = new CaptchaCommand(this, store, manager);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }
        getServer().getScheduler().runTaskTimer(this, manager::tick, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, store::saveIfDirty, 1200L, 1200L);
        // если плагин включили при работающем сервере (/reload), проверяем тех, кто уже онлайн
        getServer().getOnlinePlayers().forEach(manager::begin);
    }

    @Override
    public void onDisable() {
        if (manager != null) manager.shutdown();
        if (store != null) store.saveIfDirty();
    }

    static int noisePercent() {
        return getPlugin(VanilikaCaptcha.class).getConfig().getInt("noise-percent", 22);
    }

    static Component mm(String text) {
        return MiniMessage.miniMessage().deserialize(text);
    }

    static void send(CommandSender to, String text) {
        to.sendMessage(mm(BRAND + " <dark_gray>»</dark_gray> <gray>" + text));
    }
}
