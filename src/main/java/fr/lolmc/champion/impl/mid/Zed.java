package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import fr.lolmc.champion.kit.EffectTask;
import org.bukkit.util.Vector;
import java.util.*;

public final class Zed extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public Zed() {
        super("zed", "Zed", ChampionRole.MID,
                new ChampionStats(654,63,0,32,29,0.651,0,345,1.25,7));
        getStats().setGrowthStats(99,3.4,4.7,2.05,0.033,0.65);
        setLolAttackRange(125); // stats LoL (wiki)
    }
    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(7, ResourceSystem.ResourceType.ENERGY, 200, 0, 50, 0);
    }

    // Gestion de l'ombre et des cooldowns manuels
    public static final Map<UUID,Location> shadows = new java.util.concurrent.ConcurrentHashMap<>();
    public static final Map<UUID, Long> wCooldowns = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, UUID> shadowEntities = new java.util.concurrent.ConcurrentHashMap<>();
    // Ombre laissée par Marque de Mort à la position de départ de Zed (9 s, wiki)
    private static final Map<UUID, Location> rShadows = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, UUID> rShadowEntities = new java.util.concurrent.ConcurrentHashMap<>();

    /** Ombres actives de Zed (W et R) : elles imitent son Q et son E. */
    static java.util.List<Location> activeShadows(UUID id) {
        var out = new java.util.ArrayList<Location>(2);
        if (shadows.get(id) != null) out.add(shadows.get(id));
        if (rShadows.get(id) != null) out.add(rShadows.get(id));
        return out;
    }

    private static void removeRShadow(UUID id) {
        rShadows.remove(id);
        UUID eid = rShadowEntities.remove(id);
        if (eid != null) { var e = org.bukkit.Bukkit.getEntity(eid); if (e != null) e.remove(); }
    }

    
    public void resetState(UUID id) {
        removeRShadow(id);
        shadows.remove(id);
        wCooldowns.remove(id);
        UUID entityId = shadowEntities.remove(id);
        if (entityId != null) {
            org.bukkit.entity.Entity e = org.bukkit.Bukkit.getEntity(entityId);
            if (e != null) e.remove();
        }
    }
    /** Retourne la position de l'ombre active (pour AbilityPreview). */
    public static org.bukkit.Location getShadowLocation(UUID id) { return shadows.get(id); }
    public static boolean isWOnCooldown(UUID id) {
        Long until = wCooldowns.get(id);
        return until != null && until > System.currentTimeMillis();
    }
    
    public void resetAllState() {
        for (UUID id : new java.util.ArrayList<>(rShadows.keySet())) removeRShadow(id);
        for (UUID entityId : shadowEntities.values()) {
            org.bukkit.entity.Entity e = org.bukkit.Bukkit.getEntity(entityId);
            if (e != null) e.remove();
        }
        shadows.clear(); wCooldowns.clear(); shadowEntities.clear(); contemptReady.clear();
    }

    private static final Map<String, Long> contemptReady = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Ombre vivante (données du jeu) : quand Zed et son ombre touchent le même champion avec le même
     * sort, Zed récupère 30/35/40/45/50 d'énergie (une fois par lancer). Manquait.
     */
    static void restoreDoubleHitEnergy(Player c, boolean[] done) {
        if (done[0]) return;
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(c)) return;
        var champ = cm.getChampion(c);
        int wRank = champ.getLevelSystem().getAbilityRank(2);
        if (wRank <= 0 || champ.getResourceSystem() == null) return;
        done[0] = true;
        champ.getResourceSystem().addCurrent(new double[]{30,35,40,45,50}[wRank-1]);
    }

    private long vanishedUntil = 0; // Marque de Mort : aucun sort pendant sa disparition et sa ruée
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (System.currentTimeMillis() < vanishedUntil) return;
        super.tryUseAbility(c, slot, target);
    }

    /** Shuriken géant à quatre lames. */
    private static final List<Fx.Part> SHURIKEN = List.of(
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 1.25, 0.07, 0.2), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 0.2, 0.07, 1.25),
            new Fx.Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.8, 0.1, 0.3), new Fx.Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.3, 0.1, 0.8),
            new Fx.Part(Material.RED_CONCRETE, 0, 0, 0, 0.18, 0.16, 0.18));
    /** Marque de Mort : shuriken rouge qui tourne au-dessus de la cible. */
    private static final List<Fx.Part> MARK = List.of(
            new Fx.Part(Material.RED_CONCRETE, 0, 2.8, 0, 1.3, 0.08, 0.18), new Fx.Part(Material.RED_CONCRETE, 0, 2.8, 0, 0.18, 0.08, 1.3),
            new Fx.Part(Material.RED_STAINED_GLASS, 0, 2.8, 0, 0.75, 0.14, 0.75), new Fx.Part(Material.BLACK_CONCRETE, 0, 2.8, 0, 0.25, 0.2, 0.25));
    /** Silhouette d'ombre lancée à travers la cible. */
    private static final List<Fx.Part> SHADE = List.of(
            new Fx.Part(Material.BLACK_CONCRETE, 0, 1.0, 0, 0.5, 0.8, 0.3, 0.35), new Fx.Part(Material.BLACK_CONCRETE, 0, 1.6, 0.2, 0.4, 0.4, 0.4),
            new Fx.Part(Material.RED_CONCRETE, 0, 1.63, 0.42, 0.3, 0.08, 0.04), new Fx.Part(Material.GRAY_STAINED_GLASS, 0, 0.5, -0.4, 0.4, 0.4, 1.0, 0.4),
            new Fx.Part(Material.IRON_BLOCK, 0.4, 1.1, 0.6, 0.07, 0.12, 0.9), new Fx.Part(Material.IRON_BLOCK, -0.4, 1.1, 0.6, 0.07, 0.12, 0.9));
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Fumée d'ombre à l'apparition, à l'échange et à la disparition. */
    private static void smoke(Location at) {
        Fx.scatter(at.clone().add(0, 0.6, 0), 1.3, Material.BLACK_CONCRETE, 10);
        Fx.sphere(at.clone().add(0, 1, 0), 0.9, Material.GRAY_STAINED_GLASS, 9);
    }
    /** Double lame tournoyante de Taillade des Ombres. */
    private static void spinSlash(Location at, Vector dir, double radius) {
        Location mid = at.clone().add(0, 1, 0);
        Fx.slash(mid, dir, radius, 180, Material.BLACK_STAINED_GLASS);
        Fx.slash(mid, dir.clone().multiply(-1), radius, 180, Material.RED_STAINED_GLASS);
        Kit.ring(at, radius, Material.GRAY_STAINED_GLASS, 7);
    }

    static class AA extends BasicAttackAbility {
        AA(){super("zed",Material.IRON_SWORD,2.5f,DamageType.PHYSICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg){
            // Échelle LoL réelle (joueur=HPSystem, Baron=virtuel, sbire=vanilla)
            double realMax = TargetingUtil.getRealMaxHealth(tgt);
            double realCur = TargetingUtil.getRealHealth(tgt);

            // Une même cible ne subit le passif qu'une fois toutes les 10 s (wiki ; avant : à
            // chaque attaque, soit 5-10 % des PV max par coup)
            String key=c.getUniqueId()+":"+tgt.getUniqueId();
            if(realCur < realMax * 0.5 && contemptReady.getOrDefault(key,0L) <= System.currentTimeMillis()){
                contemptReady.put(key, System.currentTimeMillis()+10_000L);
                // 5/7.5/10% PV max selon niveau (1/7/17) — LoL
                var cm=LolPlugin.getInstance().getChampionManager();
                int lvl=cm.hasChampion(c)?cm.getChampion(c).getLevelSystem().getLevel():1;
                double pct = lvl>=17 ? 0.10 : (lvl>=7 ? 0.075 : 0.05);
                double bonus = realMax * pct;
                // Contre les monstres : 75 %, plafonné à 175 (wiki, V26.03)
                if (fr.lolmc.game.JungleManager.isJungleMonster(tgt)) bonus = Math.min(175, bonus * 0.75);
                TargetingUtil.dealDamage(c, tgt, bonus, TargetingUtil.DmgType.MAGICAL);
                Fx.cut(tgt, Material.BLACK_CONCRETE, 3);
            }
        }
    }

    static class Q extends BaseAbility {
        Q(){super("q_zed","Shuriken Tranchant",Material.ARROW,AbilitySlot.Q,
                new double[]{6,6,6,6,6},20,0,DamageType.PHYSICAL);
            resourceCost = 75; resourceCosts = new double[]{75,70,65,60,55};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            double[] baseFirst={80,120,160,200,240};
            double[] baseNext={48,72,96,120,144};
            int rank=getLevel()-1;
            // Wiki : 80-240 (+100 % AD bonus), 60 % aux suivants ; portée 925
            double dmgFirst=baseFirst[rank]+s.getBonusAD();
            double dmgNext=baseNext[rank]+s.getBonusAD()*0.6;
            // Projectiles réels (925 unités à 1700/s) ; le 1er ennemi touché prend les dégâts pleins,
            // les suivants 60 %. L'ombre lance aussi un Shuriken dans la même direction (LoL) ; une
            // cible déjà touchée par l'autre ne prend que les dégâts réduits.
            var alreadyHit=java.util.concurrent.ConcurrentHashMap.<UUID>newKeySet();
            final boolean[] energyDone={false};
            var dir=c.getEyeLocation().getDirection();
            java.util.function.Consumer<Location> throwFrom = from -> {
                final boolean[] first={true};
                final boolean[] over={false};
                Fx.Model star=Fx.model(from, 0, 1, 14, SHURIKEN);
                Kit.repeat(0, 1, 13, i -> {
                    if(over[0]){ star.remove(); return; }
                    star.move(from.clone().add(dir.clone().multiply(Math.min(9.25, (i+1)*0.85))));
                    star.pose(i*50, 0, 1, 1);
                });
                TargetingUtil.launchSkillshot(c, from, dir, 9.25, 0.6, true, 17.0, // missile : 925 unités à 1700/s (données du jeu)
                        null, 0.7f, null,
                        __t -> {
                            boolean wasHit = alreadyHit.contains(__t.getUniqueId());
                            boolean full = first[0] && alreadyHit.add(__t.getUniqueId());
                            if(!full) alreadyHit.add(__t.getUniqueId());
                            if(wasHit && __t instanceof Player) restoreDoubleHitEnergy(c, energyDone);
                            first[0]=false;
                            TargetingUtil.dealDamage(c, __t, full?dmgFirst:dmgNext, TargetingUtil.DmgType.PHYSICAL);
                            Fx.cut(__t, Material.RED_STAINED_GLASS, 1);
                        }, hits -> over[0]=true);
            };
            throwFrom.accept(c.getEyeLocation());
            for(Location shadow : activeShadows(c.getUniqueId())) // ombres du W et du R
                if(shadow.getWorld().equals(c.getWorld())) throwFrom.accept(shadow.clone().add(0,1.6,0));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] baseFirst={80,120,160,200,240};
            return String.format("Skillshot: %.0f dégâts au 1er ennemi (+100%%AD bonus), 60%% aux suivants. L'ombre lance aussi.",baseFirst[getLevel()-1]+s.getBonusAD());
        }
    }

    static class W extends BaseAbility {
        W(){
            super("w_zed","Ombre Vivante",Material.GRAY_DYE,AbilitySlot.W,
                    new double[]{0,0,0,0,0},0,0,DamageType.TRUE);
            resourceCost = 0; // géré manuellement : coûte seulement au placement de l'ombre
        }
        @Override public void cast(Player c,ChampionStats s,Player t){
            UUID uuid = c.getUniqueId();
            int rank = Math.min(getLevel() - 1, 4);
            double[] realCooldowns = {20, 19, 18, 17, 16}; // wiki
            double[] energyCost = {40, 35, 30, 25, 20};
            long now = System.currentTimeMillis();

            if (wCooldowns.containsKey(uuid) && wCooldowns.get(uuid) > now && !shadows.containsKey(uuid)) {
                long remaining = (wCooldowns.get(uuid) - now) / 1000;
                c.sendActionBar(Component.text("⏳ Ombre Vivante en récupération (" + remaining + "s)", NamedTextColor.RED));
                return;
            }

            if(shadows.containsKey(uuid)) {
                Location shadowLoc = shadows.get(uuid);
                if (shadowLoc != null) {
                    shadows.remove(uuid);
                    UUID eid = shadowEntities.remove(uuid);
                    if (eid != null) { var se = org.bukkit.Bukkit.getEntity(eid); if (se != null) se.remove(); }
                    c.sendActionBar(Component.text("👤 Échange avec l'ombre !", NamedTextColor.DARK_GRAY));
                    smoke(shadowLoc);
                    smoke(c.getLocation());
                    c.getWorld().playSound(shadowLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 0.8f);
                    // Téléporter le joueur à la position de l'ombre
                    Location dest = shadowLoc.clone();
                    dest.setYaw(c.getLocation().getYaw());
                    dest.setPitch(c.getLocation().getPitch());
                    c.teleport(dest);
                    fr.lolmc.LolPlugin.getInstance().getRuneManager().onDash(c); // Impact soudain
                }
            } else {
                // Coût en énergie uniquement au placement de l'ombre (40/35/30/25/20, wiki)
                int cost = (int) energyCost[rank];
                var cm0 = LolPlugin.getInstance().getChampionManager();
                if (cm0.hasChampion(c)) {
                    var res = cm0.getChampion(c).getResourceSystem();
                    if (res != null && !res.consume(cost)) {
                        c.sendActionBar(Component.text("❌ Pas assez d'énergie (" + cost + ")", NamedTextColor.RED));
                        return;
                    }
                }
                Vector dir = c.getLocation().getDirection().setY(0).normalize();
                Location shadowLoc = c.getLocation().clone().add(dir.multiply(6.5)); // 650 unités

                // CORRECTION : Conserve le Y du joueur pour éviter que l'ombre spawn sur les toits en intérieur
                shadowLoc.setY(c.getLocation().getY());
                shadowLoc.setYaw(c.getLocation().getYaw());
                shadowLoc.setPitch(c.getLocation().getPitch());

                shadows.put(uuid, shadowLoc);
                // La recharge part au lancer (les 3 s rendues par E comptent donc aussitôt)
                wCooldowns.put(uuid, now + (long) (realCooldowns[rank] * s.getCooldownMultiplier() * 1000));
                Location origin = c.getLocation();
                // Spawner un ArmorStand visible représentant l'ombre
                final org.bukkit.entity.ArmorStand shadowStand =
                        shadowLoc.getWorld().spawn(origin, org.bukkit.entity.ArmorStand.class, as -> {
                            // CORRECTION : Supprime la hitbox de l'entité pour ne pas bloquer les événements de clic
                            as.setMarker(true);

                            as.setVisible(true);
                            as.setGravity(false);
                            as.setInvulnerable(true);
                            as.setCustomNameVisible(true);
                            as.customName(shadowName(c));
                            // Armure en cuir noir
                            var eq = as.getEquipment();
                            eq.setHelmet(blackLeather(org.bukkit.Material.LEATHER_HELMET));
                            eq.setChestplate(leather(org.bukkit.Material.LEATHER_CHESTPLATE, teamColor(c)));
                            eq.setLeggings(blackLeather(org.bukkit.Material.LEATHER_LEGGINGS));
                            eq.setBoots(blackLeather(org.bukkit.Material.LEATHER_BOOTS));
                            as.getScoreboardTags().add("zed_shadow");
                        });
                shadowEntities.put(uuid, shadowStand.getUniqueId());
                // L'ombre file jusqu'au point visé à 25 blocs/s
                Fx.trail(shadowStand, Material.BLACK_STAINED_GLASS, 6);
                Vector path = shadowLoc.toVector().subtract(origin.toVector());
                Kit.repeat(0, 1, 5, i -> {
                    if (!shadowStand.isValid()) return;
                    shadowStand.teleport(origin.clone().add(path.clone().multiply((i + 1) / 5.0)));
                    if (i == 4) { smoke(shadowLoc); Kit.ring(shadowLoc, 0.8, Material.BLACK_STAINED_GLASS, 12); }
                });
                c.getWorld().playSound(shadowLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
                c.sendActionBar(Component.text("👤 Ombre créée ! Re-cast pour échanger de place.", NamedTextColor.DARK_GRAY));

                new EffectTask(){
                    @Override public void run(){
                        if (shadows.get(uuid) == shadowLoc) {
                            shadows.remove(uuid);
                            smoke(shadowLoc);
                            UUID entityId = shadowEntities.remove(uuid);
                            if (entityId != null) {
                                org.bukkit.entity.Entity se = org.bukkit.Bukkit.getEntity(entityId);
                                if (se != null) se.remove();
                            }
                        }
                    }
                }.runTaskLater(LolPlugin.getInstance(), 105L); // l'ombre dure 5.25 s (wiki)
            }
        }
        @Override public String getDynamicDescription(ChampionStats s){
            return "Projette une ombre au sol pendant 5,25 s. Relancer pour échanger de position avec elle. La recharge part au premier lancer.";
        }
    }

    static class E extends BaseAbility {
        E(){super("e_zed","Taillade des Ombres",Material.IRON_SWORD,AbilitySlot.E,
                new double[]{5,4.5,4,3.5,3},5,4,DamageType.PHYSICAL);
            resourceCost = 40;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            double[] base=fr.lolmc.util.Balance.base("e_zed",new double[]{70,92.5,115,137.5,160});
            double dmg=base[getLevel()-1]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("e_zed","ad",0.7); // AD bonus (wiki)
            int rank=getLevel()-1;
            int champsHit=0;
            var slashed=new java.util.HashSet<UUID>(); // un ennemi ne subit les dégâts qu'une fois
            final boolean[] energyDone={false};
            for(var __t : TargetingUtil.enemiesAround(c, 3.8)){ // rayon 315
                slashed.add(__t.getUniqueId());
                TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                if(__t instanceof Player) champsHit++; // seule la taillade d'une ombre ralentit (wiki)
            }

            // CORRECTION : Réduction du cooldown en manipulant directement la map manuelle wCooldowns
            if (champsHit > 0) {
                UUID id = c.getUniqueId();
                if (Zed.wCooldowns.containsKey(id)) {
                    long currentCd = Zed.wCooldowns.get(id);
                    long newCd = currentCd - (champsHit * 3000L); // -3 s par champion touché (wiki)
                    // S'assure que le CD ne tombe pas dans le négatif
                    if (newCd < System.currentTimeMillis()) {
                        newCd = System.currentTimeMillis();
                    }
                    Zed.wCooldowns.put(id, newCd);
                }
            }

            spinSlash(c.getLocation(), Kit.facing(c), 3.8);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.9f);

            for (Location shadowLoc : activeShadows(c.getUniqueId())) { // ombres du W et du R
                if (shadowLoc.getWorld().equals(c.getWorld())) {
                    for (Entity entity : shadowLoc.getWorld().getNearbyEntities(shadowLoc, 4.0, 4.0, 4.0)) {
                        // Ennemis uniquement (avant : alliés, sbires alliés et Tibbers étaient touchés)
                        if (entity instanceof org.bukkit.entity.LivingEntity tgtEnnemi
                                && TargetingUtil.isEnemy(c, tgtEnnemi)) {
                            // Déjà tranché par Zed : pas de seconds dégâts, mais ralentissement renforcé
                            // et énergie rendue (avant : dégâts appliqués deux fois)
                            boolean both = !slashed.add(tgtEnnemi.getUniqueId());
                            if (both) {
                                if (tgtEnnemi instanceof Player) restoreDoubleHitEnergy(c, energyDone);
                            } else {
                                TargetingUtil.dealDamage(c, tgtEnnemi, dmg, TargetingUtil.DmgType.PHYSICAL);
                            }
                            if (tgtEnnemi instanceof Player __p) // 2 taillades : 30-60 %, sinon 20-40 % (wiki)
                                fr.lolmc.LolPlugin.getInstance().getCCManager().slowPct(__p, both
                                        ? new double[]{0.30,0.375,0.45,0.525,0.60}[rank]
                                        : new double[]{0.20,0.25,0.30,0.35,0.40}[rank], 30);
                        }
                    }
                    spinSlash(shadowLoc, Kit.facing(c), 3.8);
                    shadowLoc.getWorld().playSound(shadowLoc, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.9f);
                }
            }
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("e_zed",new double[]{70,92.5,115,137.5,160});
            return String.format("%.0f dégâts AoE (+70%%AD bonus) . La taillade des ombres ralentit de 20-40%% (30-60%% si double) 1.5s. -3s de recharge du W par champion.",base[getLevel()-1]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("e_zed","ad",0.7));
        }
    }

    class R extends BaseAbility {
        private long castAt = 0;
        private int casts = 0;
        R(){super("r_zed","Marque de Mort",Material.WITHER_ROSE,AbilitySlot.R,
                new double[]{120,110,100},20,0,DamageType.TRUE);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            UUID uuid=c.getUniqueId();
            // Relance (wiki) : Zed échange sa place avec l'ombre laissée à son point de départ
            Location back=rShadows.get(uuid);
            if(back!=null){
                // Fenêtre (wiki) : 0,5 s après sa réapparition, jusqu'à 1,25 s avant la fin de l'ombre
                long age=System.currentTimeMillis()-castAt;
                if(age<1450||age>7750){cancelCast();c.sendActionBar(Component.text("👤 Échange impossible pour l'instant",NamedTextColor.GRAY));return;}
                removeRShadow(uuid);
                Location dest=back.clone();
                dest.setYaw(c.getLocation().getYaw()); dest.setPitch(c.getLocation().getPitch());
                smoke(c.getLocation());
                smoke(dest);
                c.teleport(dest);
                fr.lolmc.LolPlugin.getInstance().getRuneManager().onDash(c); // Impact soudain
                startCooldownSinceCast(c, s);
                c.getWorld().playSound(c.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
                return;
            }
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,6.9); if(tgt==null){cancelCast();c.sendActionBar(Component.text("💀 Aucune cible visée",NamedTextColor.GRAY));return;} // 625 unités
            // Ombre à la position de départ (9 s) ; la recharge compte depuis le lancer
            final Location start=c.getLocation().clone();
            deferCooldown();
            castAt=System.currentTimeMillis();
            final int id=++casts;
            rShadows.put(uuid, start);
            final org.bukkit.entity.ArmorStand stand = start.getWorld().spawn(start, org.bukkit.entity.ArmorStand.class, as -> {
                as.setMarker(true);
                as.setGravity(false);
                as.setInvulnerable(true);
                as.setCustomNameVisible(true);
                as.customName(shadowName(c));
                var eq = as.getEquipment();
                eq.setHelmet(blackLeather(org.bukkit.Material.LEATHER_HELMET));
                eq.setChestplate(leather(org.bukkit.Material.LEATHER_CHESTPLATE, teamColor(c)));
                eq.setLeggings(blackLeather(org.bukkit.Material.LEATHER_LEGGINGS));
                eq.setBoots(blackLeather(org.bukkit.Material.LEATHER_BOOTS));
                as.getScoreboardTags().add("zed_shadow");
            });
            rShadowEntities.put(uuid, stand.getUniqueId());
            new EffectTask(){@Override public void run(){
                if(start.equals(rShadows.get(uuid))){ smoke(start); removeRShadow(uuid); startCooldownSinceCast(c, s); }
            }}.runTaskLater(LolPlugin.getInstance(), 180L);

            // Wiki : 0,6 s disparu et intouchable, puis ruée de 0,35 s jusqu'à 1,25 bloc derrière la cible
            final int wait=12, rush=7;
            vanishedUntil=castAt+(wait+rush)*50L;
            Kit.untargetable(c, wait+rush);
            Stealth.set(c, wait, 0, false);
            Kit.slow(c, 0.95, wait);
            smoke(start);
            if(tgt instanceof Player _tp)_tp.sendActionBar(Component.text("💀 MARQUE DE MORT",NamedTextColor.DARK_RED));
            final org.bukkit.scheduler.BukkitTask[] task=new org.bukkit.scheduler.BukkitTask[1];
            final List<Fx.Model> shades=new ArrayList<>();
            final Vector[] sides=new Vector[1];
            final boolean[] aimed={false};
            task[0]=Kit.repeat(wait, 1, rush, i -> {
                if(id!=casts||!Kit.alive(c)){ clearShades(shades); task[0].cancel(); return; }
                boolean lost=!Kit.alive(tgt)||!tgt.getWorld().equals(c.getWorld());
                if(!aimed[0]){
                    aimed[0]=true;
                    if(lost||Kit.flatDistance(c.getLocation(),tgt.getLocation())>19.5){ // cible perdue avant la ruée : sort annulé, 0,5 s de recharge
                        task[0].cancel();
                        removeRShadow(uuid);
                        triggerCooldown(c, s);
                        reduceCooldown(c, getRemainingCooldown(c)-0.5);
                        return;
                    }
                    LolPlugin.getInstance().getRuneManager().onDash(c); // Impact soudain
                    Fx.trail(c, Material.BLACK_STAINED_GLASS, rush);
                    // Deux ombres foncent à travers la cible depuis ses flancs
                    Vector d=Kit.toward(c.getLocation(), tgt.getLocation());
                    sides[0]=new Vector(-d.getZ(),0,d.getX());
                    for(int k=-1;k<=1;k+=2) shades.add(Fx.model(tgt.getLocation().add(sides[0].clone().multiply(3.5*k)), yaw(sides[0].clone().multiply(-k)), 1, rush+3, SHADE));
                }
                if(lost){ clearShades(shades); task[0].cancel(); return; }
                double k=(i+1.0)/rush;
                for(int n=0;n<shades.size();n++) shades.get(n).move(tgt.getLocation().add(sides[0].clone().multiply((n==0?-1:1)*3.5*(1-2*k))));
                // Direction fixée au départ : elle s'inverserait une fois la cible dépassée
                Location at=c.getLocation(), dest=tgt.getLocation().add(new Vector(sides[0].getZ(),0,-sides[0].getX()).multiply(1.25));
                if(!Kit.free(dest)) dest=tgt.getLocation();
                Location next=at.clone().add(dest.toVector().subtract(at.toVector()).multiply(1.0/(rush-i)));
                if(i==rush-1) next.setDirection(Kit.toward(next, tgt.getLocation())); // se retourne vers sa cible
                c.teleport(next);
                if(i<rush-1) return;
                clearShades(shades);
                mark(c, s, tgt);
            });
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.7f);
        }
        private void clearShades(List<Fx.Model> l){ for(Fx.Model m:l) m.remove(); l.clear(); }
        /** Recharge comptée depuis le lancer, même si elle n'est posée qu'à l'échange ou à la fin de l'ombre. */
        private void startCooldownSinceCast(Player c, ChampionStats s){
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis()-castAt)/1000.0);
        }
        /** Zed réapparaît : la marque tient 3 s puis détone. */
        private void mark(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt){
            if(fr.lolmc.util.Untargetable.is(tgt)) return; // cible intouchable à l'arrivée : pas de marque
            final double startHP=TargetingUtil.getRealHealth(tgt);
            if(tgt instanceof Player _tp)_tp.sendActionBar(Component.text("💀 MARQUE DE MORT — 3s...",NamedTextColor.DARK_RED));
            Fx.cut(tgt, Material.RED_CONCRETE, 2);
            c.getWorld().playSound(tgt.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.5f);
            Fx.Model sign=Fx.model(tgt.getLocation(), 0, 1, 62, MARK);
            Kit.repeat(0, 1, 60, i -> {
                if(!Kit.alive(tgt)||tgt instanceof Player p&&Stealth.is(p)){ sign.remove(); return; }
                sign.move(tgt.getLocation());
                if(i%2==0) sign.pose(i*(10+i*0.5), 0, 0.9, 2); // tourne de plus en plus vite
            });
            double[] ampPct={0.25,0.40,0.55};
            int rank=Math.min(getLevel()-1,2);
            Kit.later(60, () -> {
                sign.remove();
                if(!Kit.alive(tgt)||!c.isOnline()||!Kit.hasChampion(c)) return;
                double subis=Math.max(0, startHP-TargetingUtil.getRealHealth(tgt));
                double dmg=s.getFinalAD()+subis*ampPct[rank]; // 100 % AD + 25/40/55 % des dégâts stockés (wiki)
                Fx.cut(tgt, Material.RED_CONCRETE, 4);
                Fx.explode(tgt.getLocation(), 1.8, Material.RED_STAINED_GLASS, Material.BLACK_CONCRETE);
                tgt.getWorld().playSound(tgt.getLocation(), Sound.ENTITY_WITHER_BREAK_BLOCK, 0.7f, 1.4f);
                TargetingUtil.dealDamage(c, tgt, dmg, TargetingUtil.DmgType.TRUE);
                if(tgt instanceof Player _tp)_tp.sendMessage(Component.text("☠ DÉTONATION! Marque de Mort",NamedTextColor.DARK_RED));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] ampPct={25,40,55};int r=Math.min(getLevel()-1,2);
            return String.format("Disparaît 0,6s, traverse la cible et la marque 3s (ombre au départ 9s, relancer pour échanger). Détonation: 100%%AD + %.0f%% des dégâts infligés.",ampPct[r]);
        }
    }

    /** Zed contre Zed : le nom et le plastron disent à qui est l'ombre. */
    private static Component shadowName(Player owner) {
        var team = LolPlugin.getInstance().getTeamManager().getTeam(owner);
        return Component.text("👤 Ombre de " + owner.getName(), team != null ? team.chatColor : NamedTextColor.DARK_GRAY);
    }

    private static org.bukkit.Color teamColor(Player owner) {
        var team = LolPlugin.getInstance().getTeamManager().getTeam(owner);
        return team == fr.lolmc.team.TeamManager.Team.BLUE ? org.bukkit.Color.fromRGB(25, 45, 120)
                : team == fr.lolmc.team.TeamManager.Team.RED ? org.bukkit.Color.fromRGB(120, 20, 25)
                : org.bukkit.Color.fromRGB(20, 20, 20);
    }

    private static org.bukkit.inventory.ItemStack blackLeather(org.bukkit.Material mat) {
        return leather(mat, org.bukkit.Color.fromRGB(20, 20, 20));
    }

    private static org.bukkit.inventory.ItemStack leather(org.bukkit.Material mat, org.bukkit.Color color) {
        var is = new org.bukkit.inventory.ItemStack(mat);
        var meta = (org.bukkit.inventory.meta.LeatherArmorMeta) is.getItemMeta();
        if (meta != null) {
            meta.setColor(color);
            is.setItemMeta(meta);
        }
        return is;
    }
}