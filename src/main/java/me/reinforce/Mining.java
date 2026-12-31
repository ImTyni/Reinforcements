package me.reinforce;

import net.kyori.adventure.text.minimessage.MiniMessage;
import com.nexomc.nexo.api.NexoBlocks;
import com.nexomc.nexo.api.events.custom_block.NexoBlockBreakEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;

public class Mining implements Listener {
    private record Rule(Tier tier, double hardness) {}

    private final ReinforcePlugin plugin;
    private final Items items;
    private final NamespacedKey speedKey;
    private final Map<String, Rule> rules = new HashMap<>(); // "OBSIDIAN" or "nexo:item_id"
    private final Map<Location, Runnable> pending = new HashMap<>(); // blocks waiting to come back

    public Mining(ReinforcePlugin plugin, Items items) {
        this.plugin = plugin;
        this.items = items;
        speedKey = new NamespacedKey(plugin, "hardness");
        if (nexo()) Bukkit.getPluginManager().registerEvents(new NexoListener(), plugin);
    }

    public void load() {
        rules.clear();
        var section = plugin.getConfig().getConfigurationSection("blocks");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            Tier tier = Tier.parse(section.getString(key + ".tier"));
            if (tier != null && key.startsWith("nexo:")) {
                rules.put(key, new Rule(tier, 0)); // Nexo controls its own hardness
                continue;
            }
            Material m = Material.matchMaterial(key);
            if (m == null || !m.isBlock() || tier == null) {
                plugin.getLogger().warning("Invalid block entry: " + key);
                continue;
            }
            rules.put(m.name(), new Rule(tier, section.getDouble(key + ".hardness", m.getHardness())));
        }
    }

    private boolean nexo() { return Bukkit.getPluginManager().isPluginEnabled("Nexo"); }

    private String nexoId(Block block) {
        if (!nexo() || !NexoBlocks.isCustomBlock(block)) return null;
        var mechanic = NexoBlocks.customBlockMechanic(block);
        return mechanic == null ? null : mechanic.getItemID();
    }

    private Rule ruleFor(Block block) {
        String id = nexoId(block);
        return rules.get(id != null ? "nexo:" + id : block.getType().name());
    }

    /** Turns a mined block into bedrock, then brings the original back. */
    private void regenerate(Block block) {
        Location loc = block.getLocation();
        if (pending.containsKey(loc)) return;
        String id = nexoId(block);
        BlockData data = block.getBlockData();
        long ticks = Math.round(plugin.getConfig().getDouble("regen-seconds", 10) * 20);
        if (ticks <= 0) return;

        Runnable restore = () -> {
            if (pending.remove(loc) == null) return;
            Block b = loc.getBlock();
            if (b.getType() != Material.BEDROCK) return; // changed by someone else
            if (id != null && nexo()) NexoBlocks.place(id, loc);
            else b.setBlockData(data, false);
        };
        pending.put(loc, restore);

        // Wait a tick so the break and drops finish first
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!loc.getBlock().getType().isAir()) { pending.remove(loc); return; }
            loc.getBlock().setType(Material.BEDROCK, false);
            Bukkit.getScheduler().runTaskLater(plugin, restore, ticks);
        });
    }

    private boolean allowed(Player p, Rule rule) {
        Tier t = items.pickaxeTier(p.getInventory().getItemInMainHand());
        return t != null && t.level() >= rule.tier().level();
    }

    private void deny(Player p) {
        p.sendActionBar(MiniMessage.miniMessage().deserialize(plugin.getConfig().getString("message", "")));
    }

    // Changes the player's break speed, not the item. Only sends an update when the value changes.
    private void setSpeed(Player p, double factor) {
        AttributeInstance attr = p.getAttribute(Attribute.BLOCK_BREAK_SPEED);
        if (attr == null) return;
        double amount = factor - 1;
        for (AttributeModifier m : attr.getModifiers()) {
            if (!m.getKey().equals(speedKey)) continue;
            if (Math.abs(m.getAmount() - amount) < 0.0001) return;
            attr.removeModifier(m);
            break;
        }
        if (amount != 0)
            attr.addTransientModifier(new AttributeModifier(speedKey, amount,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    public void reset(Player p) { setSpeed(p, 1); }

    private void apply(Player p, Block block) {
        Rule rule = block == null ? null : ruleFor(block);
        double factor = 1;
        if (rule != null && p.getGameMode() != GameMode.CREATIVE) {
            double vanilla = block.getType().getHardness();
            if (!allowed(p, rule)) factor = 0;
            else if (nexoId(block) == null && vanilla > 0 && rule.hardness() > 0) factor = vanilla / rule.hardness();
        }
        setSpeed(p, factor);
    }

    /** Runs every tick, so the speed is already right before the player starts digging. */
    public void update(Player p) {
        AttributeInstance range = p.getAttribute(Attribute.BLOCK_INTERACTION_RANGE);
        apply(p, p.getTargetBlockExact((int) Math.ceil(range == null ? 4.5 : range.getValue())));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(BlockDamageEvent e) {
        Player p = e.getPlayer();
        apply(p, e.getBlock());
        Rule rule = ruleFor(e.getBlock());
        if (rule != null && p.getGameMode() != GameMode.CREATIVE && !allowed(p, rule)) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Rule rule = ruleFor(e.getBlock());
        if (rule != null && p.getGameMode() != GameMode.CREATIVE && !allowed(p, rule)) {
            e.setCancelled(true);
            deny(p);
        }
    }

    // MONITOR: only runs once every plugin has allowed the break
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterBreak(BlockBreakEvent e) {
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE && ruleFor(e.getBlock()) != null)
            regenerate(e.getBlock());
    }

    @EventHandler
    public void onDisable(PluginDisableEvent e) {
        if (!e.getPlugin().equals(plugin)) return;
        for (Runnable r : java.util.List.copyOf(pending.values())) r.run();
    }

    private class NexoListener implements Listener {
        @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
        public void onBreak(NexoBlockBreakEvent e) {
            Player p = e.getPlayer();
            Rule rule = ruleFor(e.getBlock());
            if (rule == null || p.getGameMode() == GameMode.CREATIVE) return;
            if (!allowed(p, rule)) {
                e.setCancelled(true);
                deny(p);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void afterBreak(NexoBlockBreakEvent e) {
            if (e.getPlayer().getGameMode() != GameMode.CREATIVE && ruleFor(e.getBlock()) != null)
                regenerate(e.getBlock());
        }
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { reset(e.getPlayer()); }
}
