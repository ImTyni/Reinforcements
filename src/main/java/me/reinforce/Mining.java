package me.reinforce;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.util.EnumMap;
import java.util.Map;

public class Mining implements Listener {
    private record Rule(Tier tier, double hardness) {}

    private final ReinforcePlugin plugin;
    private final Items items;
    private final NamespacedKey speedKey;
    private final Map<Material, Rule> rules = new EnumMap<>(Material.class);

    public Mining(ReinforcePlugin plugin, Items items) {
        this.plugin = plugin;
        this.items = items;
        speedKey = new NamespacedKey(plugin, "hardness");
    }

    public void load() {
        rules.clear();
        var section = plugin.getConfig().getConfigurationSection("blocks");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            Tier tier = Tier.parse(section.getString(key + ".tier"));
            if (m == null || !m.isBlock() || tier == null) {
                plugin.getLogger().warning("Invalid block entry: " + key);
                continue;
            }
            rules.put(m, new Rule(tier, section.getDouble(key + ".hardness", m.getHardness())));
        }
    }

    private boolean allowed(Player p, Rule rule) {
        Tier t = items.pickaxeTier(p.getInventory().getItemInMainHand());
        return t != null && t.level() >= rule.tier().level();
    }

    private void deny(Player p) {
        p.sendActionBar(MiniMessage.miniMessage().deserialize(plugin.getConfig().getString("message", "")));
    }

    // Changes the player's break speed, not the item
    private void setSpeed(Player p, double factor) {
        AttributeInstance attr = p.getAttribute(Attribute.BLOCK_BREAK_SPEED);
        if (attr == null) return;
        attr.addTransientModifier(new AttributeModifier(speedKey, factor - 1,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    public void reset(Player p) {
        AttributeInstance attr = p.getAttribute(Attribute.BLOCK_BREAK_SPEED);
        if (attr != null) attr.removeModifier(speedKey);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(BlockDamageEvent e) {
        Player p = e.getPlayer();
        reset(p);
        Rule rule = rules.get(e.getBlock().getType());
        if (rule == null || p.getGameMode() == GameMode.CREATIVE) return;
        if (!allowed(p, rule)) {
            e.setCancelled(true);
            setSpeed(p, 0);
            deny(p);
            return;
        }
        double vanilla = e.getBlock().getType().getHardness();
        if (vanilla > 0 && rule.hardness() > 0) setSpeed(p, vanilla / rule.hardness());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Rule rule = rules.get(e.getBlock().getType());
        if (rule != null && p.getGameMode() != GameMode.CREATIVE && !allowed(p, rule)) {
            e.setCancelled(true);
            deny(p);
        }
        reset(p);
    }

    @EventHandler public void onAbort(BlockDamageAbortEvent e) { reset(e.getPlayer()); }
    @EventHandler public void onHeld(PlayerItemHeldEvent e) { reset(e.getPlayer()); }
    @EventHandler public void onSwap(PlayerSwapHandItemsEvent e) { reset(e.getPlayer()); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { reset(e.getPlayer()); }
}
