package vn.nvnmc;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class MassDestructionBosses extends JavaPlugin implements Listener, CommandExecutor {

    private static final List<String> BOSSES = List.of("lich", "gauntlet", "obsidilith", "blossom");
    private static final List<String> ITEMS = List.of("soul_star", "frost_staff", "gauntlet_fist", "obsidilith_armor", "void_crown");

    private NamespacedKey bossKey;
    private NamespacedKey itemKey;
    private final Map<UUID, BossBar> bossBars = new HashMap<>();
    private final Map<UUID, Boolean> shieldActive = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Random random = new Random();

    @Override
    public void onEnable() {
        bossKey = new NamespacedKey(this, "bomd_boss_type");
        itemKey = new NamespacedKey(this, "bomd_item_id");
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("spawnbomd") != null) getCommand("spawnbomd").setExecutor(this);
        registerRecipes();
        startBossTask();
    }

    @Override
    public void onDisable() {
        bossBars.values().forEach(BossBar::removeAll);
    }

    private String itemId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    public ItemStack createCustomItem(String id) {
        Material material;
        String name, lore;
        NamedTextColor color;
        int model;
        switch (id) {
            case "soul_star" -> { material = Material.NETHER_STAR; color = NamedTextColor.AQUA; model = 2001;
                name = "Ngôi Sao Linh Hồn"; lore = "§7Chuột phải vào §fBone Block §7để triệu hồi Night Lich"; }
            case "frost_staff" -> { material = Material.BREEZE_ROD; color = NamedTextColor.AQUA; model = 2002;
                name = "Quyền Trượng Băng Giá (Night Lich)"; lore = "§7Chuột phải: §fĐóng băng & gây sát thương mọi kẻ địch xung quanh (Hồi 8s)"; }
            case "gauntlet_fist" -> { material = Material.BLAZE_POWDER; color = NamedTextColor.GOLD; model = 2003;
                name = "Găng Tay Địa Ngục (Nether Gauntlet)"; lore = "§7Đánh thường: §cTạo vụ nổ lửa & hất tung kẻ địch"; }
            case "obsidilith_armor" -> { material = Material.NETHERITE_CHESTPLATE; color = NamedTextColor.DARK_PURPLE; model = 2004;
                name = "Giáp Hắc Diện Thạch (Obsidilith)"; lore = "§7Bị động: §dKháng đẩy lùi & giáng sét phản đòn khi bị đánh"; }
            default -> { material = Material.SPORE_BLOSSOM; color = NamedTextColor.LIGHT_PURPLE; model = 2005;
                name = "Vương Miện Hoa Hư Không (Void Blossom)"; lore = "§7Đội trên đầu: §aMiễn nhiễm Độc & Héo Mòn"; }
        }
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color));
        meta.lore(List.of(Component.text(lore)));
        meta.setCustomModelData(model);
        if (id.equals("obsidilith_armor")) {
            // Adding any modifier replaces the defaults, so armor values are added back
            addModifier(meta, Attribute.ARMOR, "armor", 8.0);
            addModifier(meta, Attribute.ARMOR_TOUGHNESS, "toughness", 3.0);
            addModifier(meta, Attribute.KNOCKBACK_RESISTANCE, "kb_res", 1.0);
        }
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }

    private void addModifier(ItemMeta meta, Attribute attribute, String key, double amount) {
        meta.addAttributeModifier(attribute, new AttributeModifier(new NamespacedKey(this, key), amount,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.CHEST));
    }

    private void registerRecipes() {
        ShapedRecipe recipe = new ShapedRecipe(new NamespacedKey(this, "craft_soul_star"), createCustomItem("soul_star"));
        recipe.shape(" S ", "SDS", " S ");
        recipe.setIngredient('S', Material.SOUL_SAND);
        recipe.setIngredient('D', Material.DIAMOND);
        Bukkit.addRecipe(recipe);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null) return;
        String id = itemId(item);
        boolean onBlock = event.getAction() == Action.RIGHT_CLICK_BLOCK;

        if ((onBlock || event.getAction() == Action.RIGHT_CLICK_AIR) && "frost_staff".equals(id)) {
            long now = System.currentTimeMillis();
            if (cooldowns.getOrDefault(player.getUniqueId(), 0L) > now) {
                player.sendMessage("§cKỹ năng đang hồi!");
                return;
            }
            cooldowns.put(player.getUniqueId(), now + 8000);
            player.getWorld().spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, 1, 0), 80, 4, 1, 4, 0.1);
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.0f, 0.5f);
            for (Entity e : player.getNearbyEntities(7, 4, 7)) {
                if (e instanceof LivingEntity target && e != player) {
                    target.damage(14.0, player);
                    target.setFreezeTicks(200);
                    target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 3));
                }
            }
            return;
        }

        if (!onBlock) return;
        Block block = event.getClickedBlock();
        if (block == null) return;
        World.Environment env = player.getWorld().getEnvironment();
        String type;
        String message;

        if (block.getType() == Material.BONE_BLOCK && "soul_star".equals(id)) {
            type = "lich"; message = "§b☠ " + player.getName() + " đã đánh thức Night Lich!";
        } else if (block.getType() == Material.GILDED_BLACKSTONE && item.getType() == Material.BLAZE_ROD && env == World.Environment.NETHER) {
            type = "gauntlet"; message = "§6🔥 " + player.getName() + " đã triệu hồi Nether Gauntlet!";
        } else if (block.getType() == Material.CRYING_OBSIDIAN && item.getType() == Material.ENDER_EYE && env == World.Environment.THE_END) {
            type = "obsidilith"; message = "§5❖ " + player.getName() + " đã kích hoạt Obsidilith!";
        } else if (block.getType() == Material.MOSS_BLOCK && item.getType() == Material.SPORE_BLOSSOM && id == null && block.getY() < 20) {
            type = "blossom"; message = "§d✿ " + player.getName() + " đã đánh thức Void Blossom!";
        } else {
            return;
        }
        event.setCancelled(true);
        Location spawnLoc = block.getLocation().add(0.5, 1.2, 0.5);
        item.setAmount(item.getAmount() - 1);
        block.setType(Material.AIR);
        spawnLoc.getWorld().strikeLightningEffect(spawnLoc);
        spawnLoc.getWorld().playSound(spawnLoc, Sound.ENTITY_WITHER_SPAWN, 1.0f, 0.8f);
        spawnBoss(spawnLoc, type);
        Bukkit.broadcast(Component.text(message));
    }

    public void spawnBoss(Location loc, String type) {
        EntityType entityType;
        String displayName;
        BarColor color;
        double maxHp;
        switch (type) {
            case "lich" -> { entityType = EntityType.STRAY; displayName = "§b☠ Night Lich ☠"; color = BarColor.BLUE; maxHp = 600; }
            case "gauntlet" -> { entityType = EntityType.BLAZE; displayName = "§6🔥 Nether Gauntlet 🔥"; color = BarColor.RED; maxHp = 750; }
            case "obsidilith" -> { entityType = EntityType.IRON_GOLEM; displayName = "§5❖ Obsidilith ❖"; color = BarColor.PURPLE; maxHp = 900; }
            default -> { entityType = EntityType.RAVAGER; displayName = "§d✿ Void Blossom ✿"; color = BarColor.PINK; maxHp = 800; }
        }
        LivingEntity boss = (LivingEntity) loc.getWorld().spawnEntity(loc, entityType);
        if (type.equals("lich") && boss.getEquipment() != null) {
            boss.getEquipment().setHelmet(new ItemStack(Material.NETHERITE_HELMET));
            boss.getEquipment().setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
        }
        boss.customName(Component.text(displayName));
        boss.setCustomNameVisible(true);
        boss.setRemoveWhenFarAway(false);
        if (boss.getAttribute(Attribute.SCALE) != null) boss.getAttribute(Attribute.SCALE).setBaseValue(1.9);
        if (boss.getAttribute(Attribute.MAX_HEALTH) != null) {
            boss.getAttribute(Attribute.MAX_HEALTH).setBaseValue(maxHp);
            boss.setHealth(maxHp);
        }
        boss.getPersistentDataContainer().set(bossKey, PersistentDataType.STRING, type);
        bossBars.put(boss.getUniqueId(), Bukkit.createBossBar(displayName, color, BarStyle.SEGMENTED_10));
    }

    @EventHandler
    public void onCombat(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && event.getEntity() instanceof LivingEntity target
                && "gauntlet_fist".equals(itemId(player.getInventory().getItemInMainHand()))) {
            target.setFireTicks(100);
            target.setVelocity(player.getLocation().getDirection().multiply(1.3).setY(0.6));
            target.getWorld().spawnParticle(Particle.FLAME, target.getLocation().add(0, 1, 0), 25, 0.4, 0.4, 0.4, 0.1);
            event.setDamage(event.getDamage() + 10.0);
        }
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof LivingEntity attacker
                && "obsidilith_armor".equals(itemId(victim.getInventory().getChestplate()))
                && random.nextInt(100) < 35) {
            attacker.getWorld().strikeLightningEffect(attacker.getLocation());
            attacker.damage(6.0, victim);
        }
        if (event.getEntity() instanceof LivingEntity boss) {
            String type = boss.getPersistentDataContainer().get(bossKey, PersistentDataType.STRING);
            if (type == null) return;
            if (type.equals("gauntlet") && event.getDamager() instanceof Projectile) {
                event.setCancelled(true);
                boss.getWorld().playSound(boss.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.0f);
                return;
            }
            if (shieldActive.getOrDefault(boss.getUniqueId(), false)) {
                if (boss.getNearbyEntities(18, 12, 18).stream().anyMatch(e -> e instanceof EnderCrystal)) {
                    event.setCancelled(true);
                    boss.getWorld().playSound(boss.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.7f, 1.5f);
                } else {
                    shieldActive.put(boss.getUniqueId(), false);
                }
            }
        }
    }

    private void startBossTask() {
        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if ("void_crown".equals(itemId(p.getInventory().getHelmet()))) {
                        p.removePotionEffect(PotionEffectType.POISON);
                        p.removePotionEffect(PotionEffectType.WITHER);
                    }
                }
                Iterator<Map.Entry<UUID, BossBar>> it = bossBars.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<UUID, BossBar> entry = it.next();
                    Entity entity = Bukkit.getEntity(entry.getKey());
                    BossBar bar = entry.getValue();
                    if (!(entity instanceof LivingEntity boss) || boss.isDead()) {
                        bar.removeAll();
                        shieldActive.remove(entry.getKey());
                        it.remove();
                        continue;
                    }
                    double hpRatio = boss.getHealth() / boss.getAttribute(Attribute.MAX_HEALTH).getValue();
                    bar.setProgress(Math.max(0.0, Math.min(1.0, hpRatio)));
                    bar.removeAll();
                    List<Player> nearby = new ArrayList<>();
                    for (Player p : boss.getWorld().getPlayers()) {
                        if (p.getLocation().distance(boss.getLocation()) <= 45) {
                            bar.addPlayer(p);
                            nearby.add(p);
                        }
                    }
                    if (!nearby.isEmpty() && random.nextInt(100) < 45) castSkill(boss, nearby, hpRatio);
                }
            }
        }.runTaskTimer(this, 20L, 40L);
    }

    private void castSkill(LivingEntity boss, List<Player> targets, double hpRatio) {
        String type = boss.getPersistentDataContainer().get(bossKey, PersistentDataType.STRING);
        if (type == null) return;
        Location loc = boss.getLocation();
        switch (type) {
            case "lich" -> {
                boss.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 40, 1));
                loc.getWorld().spawnEntity(loc, EntityType.SKELETON);
                targets.forEach(p -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1)));
            }
            case "gauntlet" -> {
                Vector dir = targets.get(0).getLocation().toVector().subtract(loc.toVector()).normalize();
                boss.setVelocity(dir.clone().multiply(1.2).setY(0.4));
                Fireball fireball = boss.launchProjectile(Fireball.class, dir.multiply(1.6));
                fireball.setIsIncendiary(false);
            }
            case "obsidilith" -> {
                if (hpRatio < 0.5 && !shieldActive.getOrDefault(boss.getUniqueId(), false) && random.nextInt(100) < 35) {
                    shieldActive.put(boss.getUniqueId(), true);
                    int[][] offsets = {{6, 0}, {-6, 0}, {0, 6}, {0, -6}};
                    for (int[] off : offsets) {
                        EnderCrystal crystal = (EnderCrystal) loc.getWorld().spawnEntity(loc.clone().add(off[0], 1, off[1]), EntityType.END_CRYSTAL);
                        crystal.setShowingBottom(false);
                    }
                    targets.forEach(p -> p.sendMessage("§5❖ Obsidilith đã bật Khiên Bất Tử! Hãy đập vỡ 4 Trụ Pha Lê xung quanh!"));
                } else {
                    for (Player p : targets) {
                        if (p.getLocation().distance(loc) <= 14) {
                            loc.getWorld().strikeLightningEffect(p.getLocation());
                            p.damage(9.0);
                            p.setVelocity(new Vector(0, 1.2, 0));
                        }
                    }
                }
            }
            case "blossom" -> {
                for (Player p : targets) {
                    loc.getWorld().spawnEntity(p.getLocation(), EntityType.EVOKER_FANGS);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, 1));
                }
                double maxHp = boss.getAttribute(Attribute.MAX_HEALTH).getValue();
                boss.setHealth(Math.min(maxHp, boss.getHealth() + 20.0));
            }
        }
    }

    @EventHandler
    public void onBossDeath(EntityDeathEvent event) {
        String type = event.getEntity().getPersistentDataContainer().get(bossKey, PersistentDataType.STRING);
        if (type == null) return;
        event.setDroppedExp(2000);
        event.getDrops().add(new ItemStack(Material.NETHERITE_INGOT, 2));
        switch (type) {
            case "lich" -> event.getDrops().add(createCustomItem("frost_staff"));
            case "gauntlet" -> event.getDrops().add(createCustomItem("gauntlet_fist"));
            case "obsidilith" -> event.getDrops().add(createCustomItem("obsidilith_armor"));
            case "blossom" -> event.getDrops().add(createCustomItem("void_crown"));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;
        String arg = args.length == 0 ? "" : args[0].toLowerCase();
        if (arg.equals("star")) arg = "soul_star";
        if (BOSSES.contains(arg)) {
            spawnBoss(player.getLocation(), arg);
        } else if (ITEMS.contains(arg)) {
            ItemStack item = createCustomItem(arg);
            // Spore blossom cannot be worn by hand, so the crown goes straight to an empty head slot
            if (arg.equals("void_crown") && player.getInventory().getHelmet() == null) player.getInventory().setHelmet(item);
            else player.getInventory().addItem(item);
        } else {
            player.sendMessage("§eDùng: /spawnbomd <lich|gauntlet|obsidilith|blossom|star|frost_staff|gauntlet_fist|obsidilith_armor|void_crown>");
        }
        return true;
    }
}
