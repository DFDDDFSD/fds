package ru.vanilika.captcha;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Кто и когда прошёл капчу. IP хранится только в виде хеша. */
final class Store {
    private record Rec(String ip, long time) {}

    private final VanilikaCaptcha plugin;
    private final File file;
    private final Map<UUID, Rec> map = new HashMap<>();
    private boolean dirty;

    Store(VanilikaCaptcha plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "verified.yml");
    }

    void load() {
        if (!file.exists()) return;
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file);
            ConfigurationSection section = yaml.getConfigurationSection("players");
            if (section == null) return;
            for (String key : section.getKeys(false)) {
                try {
                    map.put(UUID.fromString(key), new Rec(section.getString(key + ".ip", ""), section.getLong(key + ".time")));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (Exception e) {
            // не страшно: просто все пройдут капчу заново
            plugin.getLogger().warning("verified.yml не читается, капчу пройдут заново: " + e.getMessage());
        }
    }

    synchronized boolean valid(UUID id, String ipHash) {
        Rec rec = map.get(id);
        if (rec == null) return false;
        long ms = (long) (plugin.getConfig().getDouble("valid-hours", 6) * 3_600_000L);
        if (System.currentTimeMillis() - rec.time() >= ms) return false;
        return !plugin.getConfig().getBoolean("check-ip", true) || rec.ip().equals(ipHash);
    }

    synchronized void mark(UUID id, String ipHash) {
        map.put(id, new Rec(ipHash, System.currentTimeMillis()));
        dirty = true;
    }

    synchronized boolean reset(UUID id) {
        boolean had = map.remove(id) != null;
        if (had) dirty = true;
        return had;
    }

    synchronized int resetAll() {
        int n = map.size();
        map.clear();
        dirty = true;
        return n;
    }

    synchronized int count() {
        return map.size();
    }

    void saveIfDirty() {
        YamlConfiguration yaml = new YamlConfiguration();
        synchronized (this) {
            if (!dirty) return;
            dirty = false;
            long ms = (long) (plugin.getConfig().getDouble("valid-hours", 6) * 3_600_000L);
            long now = System.currentTimeMillis();
            map.values().removeIf(r -> now - r.time() >= ms);
            for (Map.Entry<UUID, Rec> e : map.entrySet()) {
                yaml.set("players." + e.getKey() + ".ip", e.getValue().ip());
                yaml.set("players." + e.getKey() + ".time", e.getValue().time());
            }
        }
        try {
            plugin.getDataFolder().mkdirs();
            File tmp = new File(plugin.getDataFolder(), "verified.yml.tmp");
            Files.writeString(tmp.toPath(), yaml.saveToString(), StandardCharsets.UTF_8);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить verified.yml: " + e.getMessage());
        }
    }

    static String hash(String ip) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(("vanilika:" + ip).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(ip.hashCode());
        }
    }
}
