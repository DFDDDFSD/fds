package ru.vanilika.captcha;

import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Одна капча. В меню цифры нарисованы светящимися квадратиками того цвета, что у образца.
 * Рядом разбросан разноцветный «шум». Нужно нажать две цифры в правильном порядке.
 */
final class Challenge implements InventoryHolder {
    private static final String[][] FONT = {
            null,
            {"010", "110", "010", "010", "111"},
            {"111", "001", "111", "100", "111"},
            {"111", "001", "111", "001", "111"},
            {"101", "101", "111", "001", "001"},
            {"111", "100", "111", "001", "111"},
            {"111", "100", "111", "101", "111"},
            {"111", "001", "001", "010", "010"},
            {"111", "101", "111", "101", "111"},
            {"111", "101", "111", "001", "111"},
    };
    private static final Material[] COLORS = {
            Material.LIME_STAINED_GLASS_PANE, Material.RED_STAINED_GLASS_PANE, Material.BLUE_STAINED_GLASS_PANE,
            Material.YELLOW_STAINED_GLASS_PANE, Material.WHITE_STAINED_GLASS_PANE, Material.PURPLE_STAINED_GLASS_PANE
    };
    private static final String[] COLOR_NAMES = {"зелёный", "красный", "синий", "жёлтый", "белый", "фиолетовый"};

    static final int PAD_START = 45;
    static final int REFRESH_SLOT = 17;
    static final int SAMPLE_SLOT = 9;

    final Player player;
    private final Random random = new Random();
    private final Inventory inventory;
    final long started = System.currentTimeMillis();
    long lastAction = System.currentTimeMillis();
    int fails, refreshes, closes, entered;
    boolean solved;
    private final int[] code = new int[2];
    private final int[] pad = new int[9];
    private int color;
    private boolean firstClick = true;

    Challenge(Player player) {
        this.player = player;
        this.inventory = Bukkit.createInventory(this, 54,
                VanilikaCaptcha.mm("<dark_gray>Нажми цифры, что светятся как образец"));
        generate();
    }

    /** Новая картинка в том же окне */
    void generate() {
        entered = 0;
        firstClick = true;
        lastAction = System.currentTimeMillis();
        code[0] = 1 + random.nextInt(9);
        code[1] = 1 + random.nextInt(9);
        color = random.nextInt(COLORS.length);
        List<Integer> digits = new ArrayList<>();
        for (int i = 1; i <= 9; i++) digits.add(i);
        Collections.shuffle(digits, random);
        for (int i = 0; i < 9; i++) pad[i] = digits.get(i);
        draw();
    }

    private ItemStack named(Material m, String name, int amount) {
        ItemStack item = new ItemStack(m, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(VanilikaCaptcha.mm(name).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }

    private void draw() {
        int noise = Math.max(0, Math.min(60, VanilikaCaptcha.noisePercent()));
        ItemStack dark = named(Material.BLACK_STAINED_GLASS_PANE, " ", 1);
        for (int i = 0; i < 54; i++) inventory.setItem(i, dark);
        // картинка: 5 строк по 3 столбца на цифру, столбцы 1..3 и 5..7
        for (int d = 0; d < 2; d++) {
            String[] rows = FONT[code[d]];
            int startCol = d == 0 ? 1 : 5;
            for (int r = 0; r < 5; r++) {
                for (int c = 0; c < 3; c++) {
                    if (rows[r].charAt(c) == '1') {
                        inventory.setItem(r * 9 + startCol + c, named(COLORS[color], "<white>●", 1));
                    }
                }
            }
        }
        // шум: любые другие цвета, только не цвет образца
        for (int r = 0; r < 5; r++) {
            for (int c = 1; c <= 7; c++) {
                int slot = r * 9 + c;
                if (inventory.getItem(slot) != null && inventory.getItem(slot).getType() == COLORS[color]) continue;
                if (random.nextInt(100) < noise) {
                    int other;
                    do {
                        other = random.nextInt(COLORS.length);
                    } while (other == color);
                    inventory.setItem(slot, named(COLORS[other], "<white>●", 1));
                }
            }
        }
        inventory.setItem(SAMPLE_SLOT, named(COLORS[color], "<yellow>⇦ Образец цвета", 1));
        inventory.setItem(18, named(Material.ARROW, "<gray>Это цвет светящихся цифр", 1));
        inventory.setItem(REFRESH_SLOT, named(Material.SPECTRAL_ARROW, "<aqua>Другая картинка",
                1));
        drawProgress();
        for (int i = 0; i < 9; i++) {
            inventory.setItem(PAD_START + i, named(Material.PAPER, "<white><bold>" + pad[i], pad[i]));
        }
    }

    private void drawProgress() {
        inventory.setItem(0, named(entered >= 1 ? Material.LIME_DYE : Material.GRAY_DYE,
                entered >= 1 ? "<green>1-я цифра ✔" : "<gray>1-я цифра", 1));
        inventory.setItem(8, named(entered >= 2 ? Material.LIME_DYE : Material.GRAY_DYE,
                entered >= 2 ? "<green>2-я цифра ✔" : "<gray>2-я цифра", 1));
    }

    String colorName() {
        return COLOR_NAMES[color];
    }

    enum Result { OK_PART, OK_DONE, WRONG, TOO_FAST }

    /** Игрок нажал кнопку цифры на нижней строке */
    Result press(int padIndex, long minFirstMs, long minMs) {
        long now = System.currentTimeMillis();
        long need = firstClick ? minFirstMs : minMs;
        if (now - lastAction < need) return Result.TOO_FAST;
        firstClick = false;
        lastAction = now;
        if (pad[padIndex] != code[entered]) return Result.WRONG;
        entered++;
        drawProgress();
        if (entered >= 2) {
            solved = true;
            return Result.OK_DONE;
        }
        return Result.OK_PART;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
