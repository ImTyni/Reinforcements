package me.reinforce;

import com.nexomc.nexo.api.NexoItems;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public class Items {
    private final ReinforcePlugin plugin;
    private final NamespacedKey tierKey, itemKey, oldName, appliedName, oldModel, changedModel, appliedLore;

    public Items(ReinforcePlugin plugin) {
        this.plugin = plugin;
        tierKey = new NamespacedKey(plugin, "tier");
        itemKey = new NamespacedKey(plugin, "reinforcement");
        oldName = new NamespacedKey(plugin, "old_name");
        appliedName = new NamespacedKey(plugin, "applied_name");
        oldModel = new NamespacedKey(plugin, "old_model");
        changedModel = new NamespacedKey(plugin, "changed_model");
        appliedLore = new NamespacedKey(plugin, "applied_lore");
    }

    public static boolean empty(ItemStack i) { return i == null || i.getType().isAir(); }

    public boolean isPickaxe(ItemStack i) { return !empty(i) && Tag.ITEMS_PICKAXES.isTagged(i.getType()); }

    /** Tier applied to a pickaxe, or null. */
    public Tier pickaxeTier(ItemStack i) {
        if (!isPickaxe(i) || !i.hasItemMeta()) return null;
        return Tier.parse(i.getItemMeta().getPersistentDataContainer().get(tierKey, PersistentDataType.STRING));
    }

    private boolean nexo() { return Bukkit.getPluginManager().isPluginEnabled("Nexo"); }

    /** Tier of a reinforcement item, or null. */
    public Tier reinforcementTier(ItemStack i) {
        if (empty(i)) return null;
        if (nexo()) {
            String id = NexoItems.idFromItem(i);
            if (id != null) {
                for (Tier t : Tier.values())
                    if (id.equals(plugin.getConfig().getString("tiers." + t.id() + ".nexo-id"))) return t;
            }
        }
        if (!i.hasItemMeta()) return null;
        return Tier.parse(i.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING));
    }

    public ItemStack createReinforcement(Tier tier) {
        String path = "tiers." + tier.id();
        String id = plugin.getConfig().getString(path + ".nexo-id", "");
        if (nexo() && !id.isEmpty()) {
            var builder = NexoItems.itemFromId(id);
            if (builder != null) return builder.build();
        }
        Material m = Material.matchMaterial(plugin.getConfig().getString(path + ".fallback", "PAPER"));
        ItemStack item = new ItemStack(m == null ? Material.PAPER : m);
        ItemMeta meta = item.getItemMeta();
        meta.customName(plain(tierName(tier) + " Reinforcement"));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, tier.id());
        item.setItemMeta(meta);
        return item;
    }

    private String tierName(Tier t) { return plugin.getConfig().getString("tiers." + t.id() + ".name", t.id()); }

    private static Component plain(String s) {
        return Component.text(s).decoration(TextDecoration.ITALIC, false);
    }

    private static String text(Component c) { return PlainTextComponentSerializer.plainText().serialize(c); }

    public ItemStack reinforce(ItemStack pickaxe, Tier tier) {
        ItemStack out = pickaxe.clone();
        ItemMeta meta = out.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();

        // Renaming changes models in name-based resource packs, so lore is the default
        if (plugin.getConfig().getBoolean("rename-pickaxe")) {
            Component base;
            if (meta.hasCustomName()) {
                base = meta.customName();
                data.set(oldName, PersistentDataType.STRING, GsonComponentSerializer.gson().serialize(base));
            } else {
                base = meta.hasItemName() ? meta.itemName() : Component.translatable(out.translationKey());
            }
            // An anvil name is one unstyled string. Keep it that way so resource packs can match it
            Component name = base instanceof net.kyori.adventure.text.TextComponent t
                    && t.style().isEmpty() && t.children().isEmpty()
                    ? Component.text(tierName(tier) + " Reinforced " + t.content())
                    : plain(tierName(tier) + " Reinforced ").append(base);
            meta.customName(name);
            data.set(appliedName, PersistentDataType.STRING, text(name));
        } else {
            Component line = plain(tierName(tier) + " Reinforced");
            var lore = meta.hasLore() ? new java.util.ArrayList<>(meta.lore()) : new java.util.ArrayList<Component>();
            lore.add(line);
            meta.lore(lore);
            data.set(appliedLore, PersistentDataType.STRING, text(line));
        }
        data.set(tierKey, PersistentDataType.STRING, tier.id());

        String model = plugin.getConfig().getString("pickaxe-model", "")
                .replace("{tier}", tier.id())
                .replace("{pickaxe}", out.getType().getKey().getKey());
        NamespacedKey key = model.isEmpty() ? null : NamespacedKey.fromString(model);
        if (key != null) {
            if (meta.hasItemModel())
                data.set(oldModel, PersistentDataType.STRING, meta.getItemModel().toString());
            data.set(changedModel, PersistentDataType.BOOLEAN, true);
            meta.setItemModel(key);
        }
        out.setItemMeta(meta);
        return out;
    }

    /** Restores the pickaxe. Durability and enchants gained while reinforced are kept. */
    public ItemStack remove(ItemStack reinforced) {
        ItemStack out = reinforced.clone();
        ItemMeta meta = out.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();

        // If the player renamed it in an anvil while reinforced, keep their new name
        if (meta.hasCustomName()
                && text(meta.customName()).equals(data.get(appliedName, PersistentDataType.STRING))) {
            String old = data.get(oldName, PersistentDataType.STRING);
            meta.customName(old == null ? null : GsonComponentSerializer.gson().deserialize(old));
        }
        String line = data.get(appliedLore, PersistentDataType.STRING);
        if (line != null && meta.hasLore()) {
            var lore = new java.util.ArrayList<>(meta.lore());
            for (int i = lore.size() - 1; i >= 0; i--) {
                if (!text(lore.get(i)).equals(line)) continue;
                lore.remove(i);
                break;
            }
            meta.lore(lore.isEmpty() ? null : lore);
        }
        if (data.has(changedModel)) {
            String old = data.get(oldModel, PersistentDataType.STRING);
            meta.setItemModel(old == null ? null : NamespacedKey.fromString(old));
        }
        for (NamespacedKey k : new NamespacedKey[]{tierKey, oldName, appliedName, oldModel, changedModel, appliedLore})
            data.remove(k);
        out.setItemMeta(meta);
        return out;
    }
}
