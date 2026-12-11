package ru.vanilika.captcha;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Пока капча не пройдена: игрок заморожен, не видит чат, не может писать и ничего делать. */
final class CaptchaManager implements Listener {
    private final VanilikaCaptcha plugin;
    private final Store store;
    private final Map<UUID, Challenge> pending = new ConcurrentHashMap<>();
    private final Map<UUID, Component> heldJoin = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> wasInvulnerable = new ConcurrentHashMap<>();

    CaptchaManager(VanilikaCaptcha plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
    }

    boolean isPending(Player p) {
        return pending.containsKey(p.getUniqueId());
    }

    int pendingCount() {
        return pending.size();
    }

    // ---------- начало проверки ----------

    private String ipOf(Player p) {
        var addr = p.getAddress();
        return Store.hash(addr == null ? "unknown" : addr.getAddress().getHostAddress());
    }

    /** Запускает проверку, если она нужна */
    void begin(Player p) {
        if (p.hasPermission("vanilikacaptcha.bypass")) return;
        if (store.valid(p.getUniqueId(), ipOf(p))) return;
        if (pending.containsKey(p.getUniqueId())) return;
        Challenge c = new Challenge(p);
        pending.put(p.getUniqueId(), c);
        wasInvulnerable.put(p.getUniqueId(), p.isInvulnerable());
        p.setInvulnerable(true);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && pending.get(p.getUniqueId()) == c) p.openInventory(c.getInventory());
        }, 10L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        begin(p);
        if (isPending(p) && plugin.getConfig().getBoolean("announce-join-after", true)) {
            Component msg = e.joinMessage();
            if (msg != null) heldJoin.put(p.getUniqueId(), msg);
            e.joinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (pending.remove(id) != null) {
            e.quitMessage(null);
            restoreInvulnerable(e.getPlayer());
        }
        heldJoin.remove(id);
    }

    private void restoreInvulnerable(Player p) {
        Boolean was = wasInvulnerable.remove(p.getUniqueId());
        p.setInvulnerable(was != null && was);
    }

    // ---------- меню ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Challenge c)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(c.player.getUniqueId())) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (pending.get(p.getUniqueId()) != c) return;
        // только обычный клик левой или правой кнопкой
        switch (e.getClick()) {
            case LEFT, RIGHT -> {
            }
            default -> {
                return;
            }
        }
        int slot = e.getRawSlot();
        if (slot == Challenge.REFRESH_SLOT) {
            if (c.refreshes >= plugin.getConfig().getInt("max-refresh", 3)) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
                return;
            }
            c.refreshes++;
            c.generate();
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            return;
        }
        if (slot < Challenge.PAD_START || slot >= Challenge.PAD_START + 9) return;
        Challenge.Result r = c.press(slot - Challenge.PAD_START,
                plugin.getConfig().getLong("min-first-click-ms", 1200), plugin.getConfig().getLong("min-click-ms", 350));
        switch (r) {
            case OK_PART -> p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.4f);
            case OK_DONE -> pass(p, c);
            case WRONG, TOO_FAST -> fail(p, c);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Challenge) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Challenge c)) return;
        Player p = c.player;
        if (c.solved || pending.get(p.getUniqueId()) != c || !p.isOnline()) return;
        c.closes++;
        if (c.closes > plugin.getConfig().getInt("max-closes", 8)) {
            Bukkit.getScheduler().runTask(plugin, () -> kick(p, "Проверка не пройдена. Зайдите снова и нажмите нужные цифры."));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && pending.get(p.getUniqueId()) == c) p.openInventory(c.getInventory());
        });
    }

    private void fail(Player p, Challenge c) {
        c.fails++;
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
        if (c.fails >= plugin.getConfig().getInt("max-fails", 3)) {
            kick(p, "Проверка не пройдена. Зайдите снова и попробуйте ещё раз.");
            return;
        }
        c.generate();
    }

    private void kick(Player p, String text) {
        pending.remove(p.getUniqueId());
        restoreInvulnerable(p);
        heldJoin.remove(p.getUniqueId());
        p.kick(VanilikaCaptcha.mm("<red>" + text));
    }

    private void pass(Player p, Challenge c) {
        pending.remove(p.getUniqueId());
        restoreInvulnerable(p);
        store.mark(p.getUniqueId(), ipOf(p));
        // ИСПРАВЛЕНО: лямбда вместо ссылки на метод, чтобы выбрать перегрузку с Runnable
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
        // чат пока был закрыт: убираем всё, что накопилось
        int lines = Math.max(0, Math.min(300, plugin.getConfig().getInt("clear-chat-lines", 100)));
        Component blank = Component.space();
        for (int i = 0; i < lines; i++) p.sendMessage(blank);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
        VanilikaCaptcha.send(p, "<green>✔ Проверка пройдена. Приятной игры!");
        Component join = heldJoin.remove(p.getUniqueId());
        if (join != null) Bukkit.broadcast(join);
    }

    /** Раз в секунду: время вышло, выбрасываем */
    void tick() {
        long limit = plugin.getConfig().getLong("timeout-seconds", 90) * 1000L;
        long now = System.currentTimeMillis();
        Iterator<Challenge> it = pending.values().iterator();
        while (it.hasNext()) {
            Challenge c = it.next();
            if (now - c.started > limit) {
                Player p = c.player;
                it.remove();
                restoreInvulnerable(p);
                heldJoin.remove(p.getUniqueId());
                if (p.isOnline()) p.kick(VanilikaCaptcha.mm("<red>Время на проверку вышло. Зайдите снова."));
            }
        }
    }

    void shutdown() {
        for (Challenge c : pending.values()) restoreInvulnerable(c.player);
        pending.clear();
    }

    // ---------- ограничения, пока идёт проверка ----------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        if (pending.containsKey(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        // сообщения игроков не видят те, кто ещё проходит капчу
        e.viewers().removeIf((Audience a) -> a instanceof Player p && pending.containsKey(p.getUniqueId()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent e) {
        if (!isPending(e.getPlayer())) return;
        var from = e.getFrom();
        var to = e.getTo();
        if (to != null && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
            e.setTo(from.clone().setDirection(to.getDirection()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && isPending(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        if (isPending(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && isPending(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && isPending(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && isPending(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() instanceof Player p && isPending(p)) e.setCancelled(true);
    }
}
