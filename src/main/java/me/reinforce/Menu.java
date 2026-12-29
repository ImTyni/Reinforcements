package me.reinforce;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public class Menu implements Listener {
    private static final int TOP = 4, LEFT = 20, RIGHT = 24;
    private final ReinforcePlugin plugin;
    private final Items items;

    public Menu(ReinforcePlugin plugin, Items items) {
        this.plugin = plugin;
        this.items = items;
    }

    private static class Holder implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public void open(Player p) {
        Holder h = new Holder();
        h.inv = Bukkit.createInventory(h, 27, Component.text("Reinforcement Station"));
        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = filler.getItemMeta();
        meta.setHideTooltip(true);
        filler.setItemMeta(meta);
        for (int i = 0; i < 27; i++)
            if (i != TOP && i != LEFT && i != RIGHT) h.inv.setItem(i, filler);
        p.openInventory(h.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder() instanceof Holder)) return;
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        InventoryAction a = e.getAction();

        if (a == InventoryAction.COLLECT_TO_CURSOR) { e.setCancelled(true); return; }

        if (slot < 0 || slot >= top.getSize()) { // player's own inventory
            if (a != InventoryAction.MOVE_TO_OTHER_INVENTORY) return;
            e.setCancelled(true);
            ItemStack item = e.getCurrentItem();
            if (Items.empty(item)) return;
            int target = items.pickaxeTier(item) != null ? TOP
                    : items.isPickaxe(item) ? LEFT
                    : items.reinforcementTier(item) != null ? RIGHT : -1;
            if (target < 0 || !Items.empty(top.getItem(target))) return;
            top.setItem(target, item.clone());
            e.setCurrentItem(null);
            later(p, top, target);
            return;
        }

        if (slot != TOP && slot != LEFT && slot != RIGHT) { e.setCancelled(true); return; }

        switch (a) {
            case PICKUP_ALL, PICKUP_HALF, PICKUP_ONE, PICKUP_SOME -> { }
            case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> {
                if (slot == TOP && items.pickaxeTier(e.getCursor()) == null) e.setCancelled(true);
                else later(p, top, slot);
            }
            case MOVE_TO_OTHER_INVENTORY -> {
                e.setCancelled(true);
                ItemStack item = top.getItem(slot);
                if (Items.empty(item)) return;
                var left = p.getInventory().addItem(item.clone());
                top.setItem(slot, left.isEmpty() ? null : left.get(0));
            }
            default -> e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof Holder && e.getRawSlots().stream().anyMatch(s -> s < top.getSize()))
            e.setCancelled(true);
    }

    private void later(Player p, Inventory inv, int placed) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().equals(inv)) process(inv, placed);
        });
    }

    private void process(Inventory inv, int placed) {
        ItemStack top = inv.getItem(TOP), left = inv.getItem(LEFT), right = inv.getItem(RIGHT);
        if (placed == TOP) { // undo
            Tier tier = items.pickaxeTier(top);
            if (tier == null || top.getAmount() != 1 || !Items.empty(left) || !Items.empty(right)) return;
            inv.setItem(LEFT, items.remove(top));
            inv.setItem(RIGHT, items.createReinforcement(tier));
            inv.setItem(TOP, null);
        } else { // combine
            Tier tier = items.reinforcementTier(right);
            if (tier == null || !Items.empty(top) || !items.isPickaxe(left)
                    || left.getAmount() != 1 || items.pickaxeTier(left) != null) return;
            inv.setItem(TOP, items.reinforce(left, tier));
            inv.setItem(LEFT, null);
            right.setAmount(right.getAmount() - 1);
            inv.setItem(RIGHT, right.getAmount() > 0 ? right : null);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder)) return;
        Player p = (Player) e.getPlayer();
        for (int slot : new int[]{TOP, LEFT, RIGHT}) {
            ItemStack item = e.getInventory().getItem(slot);
            if (Items.empty(item)) continue;
            e.getInventory().setItem(slot, null);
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
