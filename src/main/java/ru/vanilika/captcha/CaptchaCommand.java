package ru.vanilika.captcha;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class CaptchaCommand implements TabExecutor {
    private final VanilikaCaptcha plugin;
    private final Store store;
    private final CaptchaManager manager;

    CaptchaCommand(VanilikaCaptcha plugin, Store store, CaptchaManager manager) {
        this.plugin = plugin;
        this.store = store;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!s.hasPermission("vanilikacaptcha.admin")) {
            VanilikaCaptcha.send(s, "<red>Нет прав.");
            return true;
        }
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                plugin.reloadConfig();
                VanilikaCaptcha.send(s, "<green>Настройки перечитаны.");
            }
            case "status" -> VanilikaCaptcha.send(s, "Прошли проверку (в пределах срока): <white>" + store.count()
                    + "<gray>, проходят сейчас: <white>" + manager.pendingCount());
            case "reset" -> {
                if (a.length < 2) {
                    VanilikaCaptcha.send(s, "Использование: /" + label + " reset <ник|all>");
                    return true;
                }
                if (a[1].equalsIgnoreCase("all")) {
                    VanilikaCaptcha.send(s, "Сброшено записей: <white>" + store.resetAll()
                            + "<gray>. Игроки пройдут капчу при следующем входе.");
                    return true;
                }
                OfflinePlayer op = Bukkit.getOfflinePlayer(a[1]);
                if (!op.isOnline() && !op.hasPlayedBefore()) {
                    VanilikaCaptcha.send(s, "<red>Игрок не найден.");
                    return true;
                }
                VanilikaCaptcha.send(s, store.reset(op.getUniqueId())
                        ? "<green>Готово: игрок пройдёт капчу при следующем входе."
                        : "У игрока и так нет действующей проверки.");
            }
            default -> {
                VanilikaCaptcha.send(s, "/" + label + " status <dark_gray>— сколько прошло проверку");
                VanilikaCaptcha.send(s, "/" + label + " reset <ник|all> <dark_gray>— заставить пройти заново");
                VanilikaCaptcha.send(s, "/" + label + " reload <dark_gray>— перечитать настройки");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission("vanilikacaptcha.admin")) return out;
        if (a.length == 1) {
            for (String x : List.of("status", "reset", "reload")) if (x.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(x);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("reset")) {
            out.add("all");
            Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
            out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT)));
        }
        return out;
    }
}
