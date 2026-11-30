package com.example.gravetoraio;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GravetoRaio extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private NamespacedKey wandKey;
    private final Map<UUID, Long> lastUse = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        wandKey = new NamespacedKey(this, "graveto_raio");

        getServer().getPluginManager().registerEvents(this, this);

        var cmd = getCommand("graveto");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    // ---------------------------------------------------------------- item

    private ItemStack createWand() {
        ItemStack item = new ItemStack(Material.STICK);
        item.editMeta(meta -> {
            meta.displayName(Component.text("Graveto do Trovão", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Clique com o botão direito", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("para invocar um raio.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false)
            ));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(wandKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    private boolean isWand(ItemStack item) {
        if (item == null || item.getType() != Material.STICK || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(wandKey, PersistentDataType.BYTE);
    }

    // -------------------------------------------------------------- eventos

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return; // evita disparar duas vezes (mão secundária)

        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = event.getItem();
        if (!isWand(item)) return;

        event.setCancelled(true);

        Player player = event.getPlayer();
        if (!player.hasPermission("gravetoraio.use")) {
            player.sendMessage(msg("messages.no-permission"));
            return;
        }

        // Cooldown
        double cooldownSeconds = getConfig().getDouble("cooldown-seconds", 1.0);
        long now = System.currentTimeMillis();
        long last = lastUse.getOrDefault(player.getUniqueId(), 0L);
        long remainingMs = (long) (cooldownSeconds * 1000) - (now - last);
        if (remainingMs > 0) {
            String secs = String.format("%.1f", remainingMs / 1000.0);
            player.sendMessage(msg("messages.cooldown").replaceText(b -> b.matchLiteral("%seconds%").replacement(secs)));
            return;
        }

        // Descobre onde o jogador está mirando
        double range = getConfig().getDouble("range", 100);
        Location eye = player.getEyeLocation();
        RayTraceResult hit = player.getWorld().rayTrace(
                eye,
                eye.getDirection(),
                range,
                FluidCollisionMode.NEVER,
                true,
                0.0,
                entity -> !entity.equals(player)
        );

        if (hit == null) {
            player.sendMessage(msg("messages.too-far"));
            return;
        }

        World world = player.getWorld();
        Location target = hit.getHitPosition().toLocation(world);

        if (getConfig().getBoolean("real-lightning", true)) {
            world.strikeLightning(target);
        } else {
            world.strikeLightningEffect(target);
        }

        lastUse.put(player.getUniqueId(), now);

        if (getConfig().getBoolean("consume-on-use", false)) {
            item.setAmount(item.getAmount() - 1);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUse.remove(event.getPlayer().getUniqueId());
    }

    // -------------------------------------------------------------- comando

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("gravetoraio.give")) {
            sender.sendMessage(msg("messages.no-permission"));
            return true;
        }

        Player target;
        if (args.length >= 1) {
            target = getServer().getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(msg("messages.player-not-found"));
                return true;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(msg("messages.console-needs-player"));
            return true;
        }

        var leftover = target.getInventory().addItem(createWand());
        leftover.values().forEach(i -> target.getWorld().dropItemNaturally(target.getLocation(), i));

        target.sendMessage(msg("messages.given"));
        if (!target.equals(sender)) {
            sender.sendMessage(msg("messages.given-other")
                    .replaceText(b -> b.matchLiteral("%player%").replacement(target.getName())));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("gravetoraio.give")) {
            String prefix = args[0].toLowerCase();
            return getServer().getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(prefix))
                    .toList();
        }
        return List.of();
    }

    // ------------------------------------------------------------- mensagens

    private Component msg(String path) {
        String raw = getConfig().getString(path, path);
        return LegacyComponentSerializer.legacyAmpersand().deserialize(raw);
    }
}
