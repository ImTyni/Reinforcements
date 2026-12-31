package me.reinforce;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.List;

public class ReinforcePlugin extends JavaPlugin {
    private Items items;
    private Menu menu;
    private Mining mining;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        items = new Items(this);
        menu = new Menu(this, items);
        mining = new Mining(this, items);
        mining.load();
        getServer().getPluginManager().registerEvents(menu, this);
        getServer().getPluginManager().registerEvents(mining, this);
        Bukkit.getScheduler().runTaskTimer(this,
                () -> Bukkit.getOnlinePlayers().forEach(mining::update), 1L, 1L);
    }

    @Override
    public void onDisable() {
        if (menu != null) menu.closeAll();
        if (mining != null) Bukkit.getOnlinePlayers().forEach(mining::reset);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player p)) sender.sendMessage("Players only.");
            else if (p.hasPermission("reinforce.menu")) menu.open(p);
            else p.sendMessage(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                    .deserialize(String.valueOf(getConfig().getString("messages.no-permission"))));
            return true;
        }
        if (!sender.hasPermission("reinforce.admin")) {
            sender.sendMessage("No permission.");
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            mining.load();
            sender.sendMessage("Reinforce reloaded.");
            return true;
        }
        if (args[0].equalsIgnoreCase("give") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[1]);
            Tier tier = Tier.parse(args[2]);
            int amount = 1;
            try {
                if (args.length > 3) amount = Math.clamp(Integer.parseInt(args[3]), 1, 64);
            } catch (NumberFormatException ex) {
                return false;
            }
            if (target == null || tier == null) {
                sender.sendMessage("Unknown player or tier.");
                return true;
            }
            for (int i = 0; i < amount; i++)
                target.getInventory().addItem(items.createReinforcement(tier)).values()
                        .forEach(x -> target.getWorld().dropItemNaturally(target.getLocation(), x));
            sender.sendMessage("Gave " + amount + " " + tier.id() + " reinforcement(s).");
            return true;
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] args) {
        if (!s.hasPermission("reinforce.admin")) return List.of();
        String last = args[args.length - 1].toLowerCase();
        List<String> options = switch (args.length) {
            case 1 -> List.of("give", "reload");
            case 2 -> Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            case 3 -> Arrays.stream(Tier.values()).map(Tier::id).toList();
            default -> List.of();
        };
        return options.stream().filter(o -> o.toLowerCase().startsWith(last)).toList();
    }
}
