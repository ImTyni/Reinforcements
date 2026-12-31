package me.reinforce;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public class Menu implements Listener {
    private static final int TOP = 0, LEFT = 1, RIGHT = 2;
    private static final String[] INPUTS = {"top", "left", "right"};
    private final ReinforcePlugin plugin;
    private final Items items;

    public Menu(ReinforcePlugin plugin, Items items) {
        this.plugin = plugin;
        this.items = items;
    }

    private static class Holder implements InventoryHolder {
        Inventory inv;
        final ItemStack[] in = new ItemStack[3]; // the player's real items
        boolean locked; // stops a double click on Confirm from undoing and charging again
        @Override public Inventory getInventory() { return inv; }
    }

    private int slot(String name) { return plugin.getConfig().getInt("gui.slots." + name); }

    private Component text(String s) {
        String filled = s.replace("{reinforce}", money("reinforce")).replace("{remove}", money("remove"));
        return MiniMessage.miniMessage().deserialize(filled).decoration(TextDecoration.ITALIC, false);
    }

    private String money(String key) {
        double v = plugin.getConfig().getDouble("cost." + key);
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format("%.2f", v);
    }

    private ItemStack button(String name) {
        var c = plugin.getConfig();
        String path = "gui." + name + ".";
        Material m = Material.matchMaterial(String.valueOf(c.getString(path + "material")));
        ItemStack item = new ItemStack(m == null || m.isAir() ? Material.STONE : m);
        ItemMeta meta = item.getItemMeta();
        String title = c.getString(path + "name");
        if (title == null || title.isEmpty()) meta.setHideTooltip(true);
        else meta.customName(text(title));
        meta.lore(c.getStringList(path + "lore").stream().map(this::text).toList());
        String model = c.getString(path + "item-model");
        if (model != null && !model.isEmpty()) meta.setItemModel(NamespacedKey.fromString(model));
        item.setItemMeta(meta);
        return item;
    }

    public void open(Player p) {
        Holder h = new Holder();
        int size = Math.clamp(plugin.getConfig().getInt("gui.rows"), 1, 6) * 9;
        h.inv = Bukkit.createInventory(h, size,
                MiniMessage.miniMessage().deserialize(String.valueOf(plugin.getConfig().getString("gui.title"))));
        ItemStack filler = button("filler");
        for (int i = 0; i < size; i++) h.inv.setItem(i, filler);
        for (String name : new String[]{"info", "confirm", "close"}) h.inv.setItem(slot(name), button(name));
        render(h);
        p.openInventory(h.inv);
    }

    private void render(Holder h) {
        for (int i = 0; i < 3; i++)
            h.inv.setItem(slot(INPUTS[i]), h.in[i] != null ? h.in[i] : button(INPUTS[i]));
    }

    private boolean accepts(int input, ItemStack item) {
        return switch (input) {
            case TOP -> items.pickaxeTier(item) != null;
            case LEFT -> items.isPickaxe(item) && items.pickaxeTier(item) == null;
            default -> items.reinforcementTier(item) != null;
        };
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        Player p = (Player) e.getWhoClicked();
        int raw = e.getRawSlot();
        InventoryAction a = e.getAction();

        if (a == InventoryAction.COLLECT_TO_CURSOR) { e.setCancelled(true); return; }

        if (raw < 0 || raw >= h.inv.getSize()) { // player's own inventory
            if (a != InventoryAction.MOVE_TO_OTHER_INVENTORY) return;
            e.setCancelled(true);
            ItemStack item = e.getCurrentItem();
            if (Items.empty(item)) return;
            for (int i = 0; i < 3; i++) {
                if (h.in[i] != null || !accepts(i, item)) continue;
                h.in[i] = item.clone();
                e.setCurrentItem(null);
                h.locked = false;
                render(h);
                break;
            }
            return;
        }

        e.setCancelled(true); // everything inside the menu is handled by hand
        if (raw == slot("close")) { Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory()); return; }
        if (raw == slot("confirm")) { if (e.isLeftClick()) confirm(p, h); return; }

        int input = -1;
        for (int i = 0; i < 3; i++) if (raw == slot(INPUTS[i])) input = i;
        if (input < 0 || !(e.isLeftClick() || e.isRightClick())) return;

        ItemStack stored = h.in[input];
        ItemStack cursor = e.getCursor();
        if (e.isShiftClick()) {
            if (stored == null) return;
            var rest = p.getInventory().addItem(stored.clone());
            h.in[input] = rest.isEmpty() ? null : rest.get(0);
        } else if (Items.empty(cursor)) {
            if (stored == null) return;
            e.getView().setCursor(stored);
            h.in[input] = null;
        } else {
            if (!accepts(input, cursor)) return;
            if (stored == null) {
                h.in[input] = cursor.clone();
                e.getView().setCursor(null);
            } else if (stored.isSimilar(cursor) && stored.getAmount() + cursor.getAmount() <= stored.getMaxStackSize()) {
                stored.setAmount(stored.getAmount() + cursor.getAmount());
                e.getView().setCursor(null);
            } else {
                h.in[input] = cursor.clone();
                e.getView().setCursor(stored);
            }
        }
        h.locked = false;
        render(h);
    }

    private void confirm(Player p, Holder h) {
        if (h.locked) return;
        ItemStack top = h.in[TOP], left = h.in[LEFT], right = h.in[RIGHT];

        if (top != null && left == null) { // remove
            Tier tier = items.pickaxeTier(top);
            if (tier == null || top.getAmount() != 1) return;
            ItemStack back = items.createReinforcement(tier);
            if (right != null && (!right.isSimilar(back) || right.getAmount() >= right.getMaxStackSize())) {
                fail(p, "nothing", 0);
                return;
            }
            if (!pay(p, "remove")) return;
            h.in[LEFT] = items.remove(top);
            if (right != null) back.setAmount(right.getAmount() + 1);
            h.in[RIGHT] = back;
            h.in[TOP] = null;
            success(p, "removed", "remove");
        } else if (top == null && left != null && right != null) { // reinforce
            Tier tier = items.reinforcementTier(right);
            if (tier == null || left.getAmount() != 1 || !accepts(LEFT, left)) return;
            if (!pay(p, "reinforce")) return;
            h.in[TOP] = items.reinforce(left, tier);
            h.in[LEFT] = null;
            right.setAmount(right.getAmount() - 1);
            h.in[RIGHT] = right.getAmount() > 0 ? right : null;
            success(p, "reinforced", "reinforce");
        } else {
            fail(p, "nothing", 0);
            return;
        }
        h.locked = true;
        render(h);
    }

    private boolean pay(Player p, String key) {
        Money.Result result = Money.charge(p, plugin.getConfig().getDouble("cost." + key));
        if (result == Money.Result.PAID) return true;
        fail(p, result == Money.Result.TOO_POOR ? "no-money" : "no-economy",
                plugin.getConfig().getDouble("cost." + key));
        return false;
    }

    private void say(Player p, String message, String cost, String sound) {
        String s = String.valueOf(plugin.getConfig().getString("messages." + message));
        p.sendMessage(MiniMessage.miniMessage().deserialize(s.replace("{cost}", cost)));
        String id = plugin.getConfig().getString("sounds." + sound);
        if (id != null && !id.isEmpty()) p.playSound(p.getLocation(), id, 1f, 1f);
    }

    private void success(Player p, String message, String costKey) { say(p, message, money(costKey), "success"); }

    private void fail(Player p, String message, double cost) {
        say(p, message, cost == Math.rint(cost) ? String.valueOf((long) cost) : String.valueOf(cost), "fail");
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof Holder && e.getRawSlots().stream().anyMatch(s -> s < top.getSize()))
            e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        Player p = (Player) e.getPlayer();
        for (int i = 0; i < 3; i++) {
            ItemStack item = h.in[i];
            if (item == null) continue;
            h.in[i] = null;
            if (p.isDead()) p.getWorld().dropItemNaturally(p.getLocation(), item);
            else p.getInventory().addItem(item).values()
                    .forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
        }
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) p.closeInventory();
    }
}
