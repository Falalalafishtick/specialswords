package me.ranked.swords;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;

public final class RankedSwords extends JavaPlugin implements Listener, TabExecutor {

    // ---- Tunables ----
    private static final double STRIKE_CHANCE = 0.15;       // lightning
    private static final double STRIKE_BONUS_DAMAGE = 3.0;
    private static final double LIFESTEAL_CHANCE = 0.20;
    private static final double LIFESTEAL_HEAL = 4.0;       // 4 HP = 2 hearts
    private static final double FROST_CHANCE = 0.25;        // slowness
    private static final double VENOM_CHANCE = 0.25;        // poison
    private static final double BLAZE_CHANCE = 0.25;        // fire
    private static final long DASH_COOLDOWN_MS = 45_000L;
    private static final double DASH_POWER = 2.5;
    private static final long BLINK_COOLDOWN_MS = 30_000L;
    private static final double BLINK_DISTANCE = 8.0;

    private static final double SHOCKWAVE_CHANCE = 0.20;
    private static final double SHOCKWAVE_RADIUS = 4.0;
    private static final double SHOCKWAVE_POWER = 1.4;
    private static final long MACE_DASH_COOLDOWN_MS = 45_000L;
    private static final long SKYFALL_COOLDOWN_MS = 30_000L;
    private static final double SKYFALL_POWER = 1.8;
    private static final long NOFALL_WINDOW_MS = 12_000L;

    private static final long HARPOON_COOLDOWN_MS = 25_000L;
    private static final double HARPOON_RANGE = 20.0;
    private static final double HARPOON_POWER = 1.7;
    private static final double BLEED_CHANCE = 0.25;

    private final Map<UUID, Long> noFallUntil = new HashMap<>();
    private final Map<UUID, Set<SwordType>> lastHeld = new HashMap<>();
    private boolean useModels = true;
    private NamespacedKey key;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Random random = new Random();

    private static final TextColor GOLD = TextColor.color(0xFFAA00);
    private static final TextColor PINK = TextColor.color(0xFF5599);
    private static final TextColor PURPLE = TextColor.color(0x9B8CFF);
    private static final TextColor AQUA = TextColor.color(0x55FFFF);
    private static final TextColor YELLOW = TextColor.color(0xFFFF55);
    private static final TextColor ICE = TextColor.color(0x55CCFF);
    private static final TextColor GREEN = TextColor.color(0x55FF55);
    private static final TextColor ORANGE = TextColor.color(0xFF6A00);
    private static final TextColor TEAL = TextColor.color(0x00E5B0);
    private static final TextColor CRIMSON = TextColor.color(0xFF4444);
    private static final TextColor LIME = TextColor.color(0xBFFF3F);

    public enum SwordType { STRIKE, LIFESTEALER, DASH, FROST, VENOM, BLAZE, BLINK, MACE, SPEAR }

    // ---- Small caps ----
    private static final String NORMAL = "abcdefghijklmnopqrstuvwxyz";
    private static final String SMALL = "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280s\u1D1B\u1D1C\u1D20\u1D21x\u028F\u1D22";

    private static String sc(String text) {
        StringBuilder sb = new StringBuilder();
        for (char ch : text.toLowerCase(Locale.ROOT).toCharArray()) {
            int i = NORMAL.indexOf(ch);
            sb.append(i >= 0 ? SMALL.charAt(i) : ch);
        }
        return sb.toString();
    }

    // Spears were added in 1.21.11; looked up by name so a missing material can't break the build.
    private static Material spearMaterial() {
        Material m = Material.matchMaterial("NETHERITE_SPEAR");
        return m != null ? m : Material.TRIDENT;
    }

    private static boolean isLegendaryMaterial(Material m) {
        return m == Material.NETHERITE_SWORD || m == Material.MACE || m == spearMaterial();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        useModels = getConfig().getBoolean("custom-models", true);
        key = new NamespacedKey(this, "sword_type");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::scanPlayers, 20L, 20L);
        var cmd = getCommand("swords");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    // ---- Item creation ----
    private static Component line(String text, TextColor color) {
        return Component.text(sc(text), color).decoration(TextDecoration.ITALIC, false);
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(sc(text), color).decoration(TextDecoration.ITALIC, false);
    }

    private static Component divider() {
        return Component.text("--------------------", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false);
    }

    public ItemStack createSword(SwordType type) {
        Material mat = switch (type) {
            case MACE -> Material.MACE;
            case SPEAR -> spearMaterial();
            default -> Material.NETHERITE_SWORD;
        };
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = new ArrayList<>();

        lore.add(line("Ranked SMP \u2022 Legendary Armory", NamedTextColor.DARK_GRAY));
        lore.add(Component.empty());

        switch (type) {
            case STRIKE -> {
                meta.displayName(line("Strike Sword", GOLD));
                lore.add(line("15% chance to strike lightning", NamedTextColor.WHITE));
                lore.add(line("on your target", NamedTextColor.WHITE));
                lore.add(line("+3 damage \u2022 on hit", YELLOW));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case LIFESTEALER -> {
                meta.displayName(line("Lifestealer", PINK));
                lore.add(line("20% chance to restore 2 hearts", NamedTextColor.WHITE));
                lore.add(line("on hit", PINK));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case DASH -> {
                meta.displayName(line("Dash Sword", PURPLE));
                lore.add(line("Surge in the direction you face", NamedTextColor.WHITE));
                lore.add(line("Sneak + right-click", AQUA));
                lore.add(line("45s cooldown", NamedTextColor.DARK_GRAY));
            }
            case FROST -> {
                meta.displayName(line("Frost Sword", ICE));
                lore.add(line("25% chance to freeze your target", NamedTextColor.WHITE));
                lore.add(line("Slowness II for 3s \u2022 on hit", ICE));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case VENOM -> {
                meta.displayName(line("Venom Sword", GREEN));
                lore.add(line("25% chance to poison your target", NamedTextColor.WHITE));
                lore.add(line("Poison II for 4s \u2022 on hit", GREEN));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case BLAZE -> {
                meta.displayName(line("Blaze Sword", ORANGE));
                lore.add(line("25% chance to ignite your target", NamedTextColor.WHITE));
                lore.add(line("Burn for 5s \u2022 on hit", ORANGE));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case SPEAR -> {
                meta.displayName(line("Hunter Spear", LIME));
                lore.add(line("Three legendary abilities", NamedTextColor.WHITE));
                lore.add(Component.empty());
                lore.add(line("Harpoon \u2022 sneak + left-click", AQUA));
                lore.add(line("Yank the target in front of you toward you", NamedTextColor.WHITE));
                lore.add(line("25s cooldown", NamedTextColor.DARK_GRAY));
                lore.add(Component.empty());
                lore.add(line("Bleed \u2022 on hit", LIME));
                lore.add(line("25% chance to inflict wither for 4s", NamedTextColor.WHITE));
                lore.add(Component.empty());
                lore.add(line("Windrunner \u2022 while held", LIME));
                lore.add(line("Gain speed I while holding the spear", NamedTextColor.WHITE));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case MACE -> {
                meta.displayName(line("Titan Mace", CRIMSON));
                lore.add(line("Three legendary abilities", NamedTextColor.WHITE));
                lore.add(Component.empty());
                lore.add(line("Dash \u2022 sneak + right-click", AQUA));
                lore.add(line("Surge in the direction you face", NamedTextColor.WHITE));
                lore.add(line("45s cooldown", NamedTextColor.DARK_GRAY));
                lore.add(Component.empty());
                lore.add(line("Skyfall \u2022 right-click", AQUA));
                lore.add(line("Launch skyward, then smash down", NamedTextColor.WHITE));
                lore.add(line("No fall damage \u2022 30s cooldown", NamedTextColor.DARK_GRAY));
                lore.add(Component.empty());
                lore.add(line("Shockwave \u2022 on hit", CRIMSON));
                lore.add(line("20% chance to blast nearby foes away", NamedTextColor.WHITE));
                lore.add(line("Passive ability", NamedTextColor.DARK_GRAY));
            }
            case BLINK -> {
                meta.displayName(line("Blink Sword", TEAL));
                lore.add(line("Teleport 8 blocks in the direction you face", NamedTextColor.WHITE));
                lore.add(line("Sneak + right-click", AQUA));
                lore.add(line("30s cooldown", NamedTextColor.DARK_GRAY));
            }
        }
        lore.add(Component.empty());
        lore.add(divider());
        meta.lore(lore);
        if (useModels) {
            // Matches assets/rankedswords/items/<type>.json in the resource pack
            meta.setItemModel(new NamespacedKey("rankedswords", type.name().toLowerCase(Locale.ROOT)));
        }
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type.name());
        item.setItemMeta(meta);
        return item;
    }

    private SwordType getType(ItemStack item) {
        if (item == null || !isLegendaryMaterial(item.getType()) || !item.hasItemMeta()) return null;
        String v = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (v == null) return null;
        try { return SwordType.valueOf(v); } catch (IllegalArgumentException e) { return null; }
    }

    // ---- Passive abilities ----
    @EventHandler
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player player)) return;
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        SwordType type = getType(player.getInventory().getItemInMainHand());
        if (type == null) return;

        switch (type) {
            case STRIKE -> {
                e.setDamage(e.getDamage() + STRIKE_BONUS_DAMAGE);
                if (random.nextDouble() < STRIKE_CHANCE) {
                    target.getWorld().strikeLightning(target.getLocation());
                }
            }
            case LIFESTEALER -> {
                if (random.nextDouble() < LIFESTEAL_CHANCE) {
                    double max = player.getAttribute(Attribute.MAX_HEALTH).getValue();
                    player.setHealth(Math.min(max, player.getHealth() + LIFESTEAL_HEAL));
                    player.getWorld().spawnParticle(Particle.HEART, player.getLocation().add(0, 1.8, 0), 6, 0.4, 0.3, 0.4);
                }
            }
            case FROST -> {
                if (random.nextDouble() < FROST_CHANCE) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                    target.getWorld().spawnParticle(Particle.SNOWFLAKE, target.getLocation().add(0, 1, 0), 20, 0.4, 0.5, 0.4, 0.02);
                }
            }
            case VENOM -> {
                if (random.nextDouble() < VENOM_CHANCE) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, 1));
                    target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, target.getLocation().add(0, 1, 0), 12, 0.4, 0.5, 0.4);
                }
            }
            case BLAZE -> {
                if (random.nextDouble() < BLAZE_CHANCE) {
                    target.setFireTicks(100);
                    target.getWorld().spawnParticle(Particle.FLAME, target.getLocation().add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.02);
                }
            }
            case SPEAR -> {
                if (random.nextDouble() < BLEED_CHANCE) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 80, 0));
                    target.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, target.getLocation().add(0, 1, 0), 10, 0.3, 0.5, 0.3);
                }
            }
            case MACE -> {
                if (random.nextDouble() < SHOCKWAVE_CHANCE) {
                    Location center = target.getLocation();
                    for (Entity near : target.getNearbyEntities(SHOCKWAVE_RADIUS, SHOCKWAVE_RADIUS, SHOCKWAVE_RADIUS)) {
                        if (near == player || !(near instanceof LivingEntity)) continue;
                        Vector push = near.getLocation().toVector().subtract(center.toVector());
                        if (push.lengthSquared() < 0.01) push = new Vector(0, 0, 0);
                        else push.normalize();
                        near.setVelocity(push.multiply(SHOCKWAVE_POWER).setY(0.5));
                    }
                    target.getWorld().spawnParticle(Particle.EXPLOSION, center, 1);
                    target.getWorld().playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.2f);
                }
            }
            default -> { }
        }
    }

    // ---- Active abilities (Dash + Blink) ----
    private boolean onCooldown(Player p, SwordType type, long cooldownMs) {
        return onCooldown(p, type, cooldownMs, "main");
    }

    private boolean onCooldown(Player p, SwordType type, long cooldownMs, String ability) {
        String k = p.getUniqueId() + ":" + type.name() + ":" + ability;
        long now = System.currentTimeMillis();
        long ready = cooldowns.getOrDefault(k, 0L);
        if (now < ready) {
            long left = (ready - now + 999) / 1000;
            p.sendActionBar(Component.text(sc("Ability on cooldown: " + left + "s"), NamedTextColor.RED));
            return true;
        }
        cooldowns.put(k, now + cooldownMs);
        return false;
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        SwordType type = getType(p.getInventory().getItemInMainHand());
        if (type == null) return;

        if (type == SwordType.MACE) {
            e.setCancelled(true);
            if (p.isSneaking()) {
                if (onCooldown(p, SwordType.MACE, MACE_DASH_COOLDOWN_MS, "dash")) return;
                Vector dir = p.getLocation().getDirection().normalize().multiply(DASH_POWER);
                if (dir.getY() < 0.25) dir.setY(0.25);
                p.setVelocity(dir);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.5f);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 20, 0.3, 0.2, 0.3, 0.05);
            } else {
                if (onCooldown(p, SwordType.MACE, SKYFALL_COOLDOWN_MS, "skyfall")) return;
                p.setVelocity(new Vector(0, SKYFALL_POWER, 0));
                noFallUntil.put(p.getUniqueId(), System.currentTimeMillis() + NOFALL_WINDOW_MS);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1f, 1f);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 25, 0.4, 0.1, 0.4, 0.05);
            }
            return;
        }

        if (!p.isSneaking()) return;

        if (type == SwordType.DASH) {
            e.setCancelled(true);
            if (onCooldown(p, type, DASH_COOLDOWN_MS)) return;
            Vector dir = p.getLocation().getDirection().normalize().multiply(DASH_POWER);
            if (dir.getY() < 0.25) dir.setY(0.25);
            p.setVelocity(dir);
            p.setFallDistance(0);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.5f);
            p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 20, 0.3, 0.2, 0.3, 0.05);
        } else if (type == SwordType.BLINK) {
            e.setCancelled(true);
            if (onCooldown(p, type, BLINK_COOLDOWN_MS)) return;
            Vector dir = p.getEyeLocation().getDirection().normalize();
            RayTraceResult hit = p.rayTraceBlocks(BLINK_DISTANCE);
            double dist = BLINK_DISTANCE;
            if (hit != null) {
                dist = Math.max(0, hit.getHitPosition().distance(p.getEyeLocation().toVector()) - 1.0);
            }
            p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 30, 0.3, 0.5, 0.3, 0.2);
            p.teleport(p.getLocation().add(dir.multiply(dist)));
            p.setFallDistance(0);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 30, 0.3, 0.5, 0.3, 0.2);
        }
    }

    // Spear ability: sneak + left-click pulls the target in front of you toward you.
    @EventHandler
    public void onLeftClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.LEFT_CLICK_AIR) return;
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        if (getType(p.getInventory().getItemInMainHand()) != SwordType.SPEAR) return;

        RayTraceResult hit = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getEyeLocation().getDirection(),
                HARPOON_RANGE, 0.6, en -> en != p && en instanceof LivingEntity);
        if (hit == null || hit.getHitEntity() == null) return;
        if (onCooldown(p, SwordType.SPEAR, HARPOON_COOLDOWN_MS, "harpoon")) return;

        Entity victim = hit.getHitEntity();
        Vector pull = p.getLocation().toVector().subtract(victim.getLocation().toVector());
        if (pull.lengthSquared() > 0.01) pull.normalize();
        victim.setVelocity(pull.multiply(HARPOON_POWER).setY(0.4));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1f, 0.8f);
        p.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.1);
    }

    // ---- Chat announcements + passive speed (runs every second) ----
    private Set<SwordType> heldTypes(Player p) {
        EnumSet<SwordType> set = EnumSet.noneOf(SwordType.class);
        for (ItemStack it : p.getInventory().getContents()) {
            SwordType t = getType(it);
            if (t != null) set.add(t);
        }
        return set;
    }

    private void scanPlayers() {
        for (Player p : getServer().getOnlinePlayers()) {
            Set<SwordType> now = heldTypes(p);
            Set<SwordType> before = lastHeld.get(p.getUniqueId());
            if (before != null) {
                for (SwordType t : now) {
                    if (!before.contains(t)) announce(p, t);
                }
            }
            lastHeld.put(p.getUniqueId(), now);

            if (getType(p.getInventory().getItemInMainHand()) == SwordType.SPEAR) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true, false, true));
            }
        }
    }

    private void announce(Player p, SwordType t) {
        Component name = createSword(t).getItemMeta().displayName();
        Component msg = Component.text("\u2694 ", NamedTextColor.GOLD)
                .append(Component.text(p.getName(), NamedTextColor.WHITE))
                .append(Component.text(" has obtained the ", NamedTextColor.GRAY))
                .append(name)
                .append(Component.text("!", NamedTextColor.GRAY));
        getServer().broadcast(msg);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        lastHeld.put(e.getPlayer().getUniqueId(), heldTypes(e.getPlayer()));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastHeld.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(e.getEntity() instanceof Player p)) return;
        Long until = noFallUntil.get(p.getUniqueId());
        if (until != null && System.currentTimeMillis() < until) {
            e.setCancelled(true);
            noFallUntil.remove(p.getUniqueId());
        }
    }

    // ---- /swords give <player> <sword> ----
    private static String swordNames() {
        StringBuilder sb = new StringBuilder();
        for (SwordType t : SwordType.values()) {
            if (sb.length() > 0) sb.append("|");
            sb.append(t.name().toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length != 3 || !a[0].equalsIgnoreCase("give")) {
            s.sendMessage(Component.text("Usage: /swords give <player> <" + swordNames() + ">", NamedTextColor.RED));
            return true;
        }
        if (!s.hasPermission("swords.give")) {
            s.sendMessage(Component.text("You don't have permission.", NamedTextColor.RED));
            return true;
        }
        Player target = getServer().getPlayerExact(a[1]);
        if (target == null) {
            s.sendMessage(Component.text("Player not found.", NamedTextColor.RED));
            return true;
        }
        SwordType type;
        try {
            type = SwordType.valueOf(a[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            s.sendMessage(Component.text("Unknown sword. Use: " + swordNames(), NamedTextColor.RED));
            return true;
        }
        Map<Integer, ItemStack> leftover = target.getInventory().addItem(createSword(type));
        leftover.values().forEach(i -> target.getWorld().dropItemNaturally(target.getLocation(), i));
        s.sendMessage(Component.text("Gave " + type.name().toLowerCase(Locale.ROOT) + " sword to " + target.getName(), NamedTextColor.GREEN));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) out.add("give");
        else if (a.length == 2) getServer().getOnlinePlayers().forEach(p -> out.add(p.getName()));
        else if (a.length == 3) for (SwordType t : SwordType.values()) out.add(t.name().toLowerCase(Locale.ROOT));
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
