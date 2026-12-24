package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Nasus extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public Nasus() {
        super("nasus", "Nasus", ChampionRole.TOP,
            new ChampionStats(650,67,0,34,32,0.638,0,350,1.25,9));
        getStats().setGrowthStats(104,4,4.7,2.05,0.0348,0.9);
        setLolAttackRange(125); // stats LoL (wiki)
    }
    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 326, 62, 7.45, 0.5);
    }

    // Stacks Q globaux par UUID
    public static final Map<UUID,Integer> qStacks=new java.util.concurrent.ConcurrentHashMap<>();
    private static final int MAX_Q_STACKS = Integer.MAX_VALUE; // pas de plafond dans LoL (avant : 500)
    /** Réinitialise les stacks de ce joueur (fin de partie / déconnexion). */
    @Override public void resetState(UUID id){ qStacks.remove(id); }
    @Override public void resetAllState(){ qStacks.clear(); }

    /** Portée d'attaque bonus temporaire (Q, R) : retirée après {@code ticks} (0 = tout de suite, sans retrait différé). */
    private static final Map<UUID,Double> rangeApplied = new java.util.concurrent.ConcurrentHashMap<>();
    static void addRange(Player p, double blocks, long ticks) {
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(p)) return;
        var ch = cm.getChampion(p);
        double cur = rangeApplied.getOrDefault(p.getUniqueId(), 0.0);
        if (blocks < 0 && cur <= 0) return; // déjà retiré
        ch.setAutoAttackRange(ch.getAutoAttackRange() + blocks);
        rangeApplied.put(p.getUniqueId(), cur + blocks);
        if (ticks > 0) new org.bukkit.scheduler.BukkitRunnable() { @Override public void run() {
            if (rangeApplied.getOrDefault(p.getUniqueId(), 0.0) >= blocks - 1e-9 && cm.getChampion(p) == ch) {
                ch.setAutoAttackRange(ch.getAutoAttackRange() - blocks);
                rangeApplied.merge(p.getUniqueId(), -blocks, Double::sum);
            }
        }}.runTaskLater(LolPlugin.getInstance(), ticks);
    }
    static class AA extends BasicAttackAbility {
        AA(){super("nasus",Material.BONE,2.5f,DamageType.PHYSICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg){
            soulEater(c, dmg);
        }
    }

    /** Passif Mangeur d'âmes : vol de vie de 10/15/20 % (niveaux 1/7/13), attaques et Frappe siphon. */
    static void soulEater(Player c, double dmg) {
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(c)) return;
        int lvl = cm.getChampion(c).getLevelSystem().getLevel();
        double vamp = lvl >= 13 ? 0.20 : (lvl >= 7 ? 0.15 : 0.10);
        cm.getChampion(c).getHPSystem().heal(dmg * vamp);
    }

    static class Q extends BaseAbility {
        Q(){super("q_nasus","Frappe Siphon",Material.BONE,AbilitySlot.Q,
            new double[]{7.5,6.5,5.5,4.5,3.5},5,0,DamageType.PHYSICAL);
            resourceCost = 20;}
        private final List<Display> ready = new ArrayList<>();
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : la prochaine attaque (10 s, remise à zéro de l'attaque) inflige AD + 30-110 +
            // stacks. Avant : frappe immédiate de la cible visée.
            double[] bonus={30,50,70,90,110}; // wiki
            final double flat=bonus[getLevel()-1];
            addRange(c, 0.5, 200L); // +50 de portée d'attaque pour l'attaque renforcée (données du jeu)
            Fx.clear(ready);
            ready.addAll(Fx.itemOn(c, Material.GOLDEN_AXE, 2.6, 0.9, 200)); // hache chargée jusqu'au coup
            fr.lolmc.champion.base.EmpoweredAttack.arm(c, 10_000L, (att, tgt, normal) -> {
                Fx.clear(ready);
                addRange(att, -0.5, 0L);
                int stacks=qStacks.getOrDefault(att.getUniqueId(),0);
                double dmg=s.getFinalAD()+flat+stacks;
                TargetingUtil.dealDamage(att, tgt, dmg, TargetingUtil.DmgType.PHYSICAL);
                soulEater(att, Math.max(0, dmg-normal)); // le passif couvre déjà les dégâts normaux de l'attaque
                boolean kills = tgt.isDead() || TargetingUtil.getRealHealth(tgt) <= 0;
                // Stacks (wiki) : +10 sur champion, gros sbire (canon/super) ou gros monstre, +4 sinon
                if(kills){
                    String mt = fr.lolmc.game.MinionManager.getMinionTypeTag(tgt);
                    boolean big = (tgt instanceof Player) || fr.lolmc.game.JungleManager.isJungleMonster(tgt)
                            || "cannon".equals(mt) || "super".equals(mt);
                    qStacks.merge(att.getUniqueId(), big?10:4, Integer::sum);
                    if(qStacks.get(att.getUniqueId()) > MAX_Q_STACKS) qStacks.put(att.getUniqueId(), MAX_Q_STACKS);
                    att.sendActionBar(Component.text("💀 Stacks Q: "+qStacks.get(att.getUniqueId()),NamedTextColor.GOLD));
                }
                Fx.slash(att, 3, 130, Material.YELLOW_STAINED_GLASS);
                Fx.cut(tgt, Material.GOLD_BLOCK, 2);
                if(kills) Fx.link(tgt, att, Material.LIGHT_BLUE_STAINED_GLASS, 0.2, 8); // âme siphonnée
                if(kills) Fx.rise(att, Material.LIGHT_BLUE_STAINED_GLASS, 8);
                att.getWorld().playSound(att.getLocation(), Sound.ENTITY_SKELETON_HURT, 1f, 0.6f);
                return true;
            });
            c.sendActionBar(Component.text("💀 Frappe Siphon : prochaine attaque renforcée",NamedTextColor.GOLD));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] bonus={30,50,70,90,110};
            return String.format("AD + %.0f + stacks. +4/kill (+10 champion/gros). RESET attaque.",bonus[getLevel()-1]);
        }
    }

    static class W extends BaseAbility {
        W(){super("w_nasus","Flétrissure",Material.WITHER_ROSE,AbilitySlot.W,
            new double[]{15,14,13,12,11},6.0,0,DamageType.MAGICAL);
            resourceCost = 80;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,7.65); if(tgt==null){cancelCast();c.sendActionBar(Component.text("💀 Aucune cible",NamedTextColor.GRAY));return;}
            // LoL : ralentit 35% montant jusqu'à 95% sur 5s (+ ralentit vitesse d'attaque)
            // Approximation : lenteur progressive (amplifier croît) sur 5s
            Fx.ringOn(tgt, 0.9, Material.GRAY_STAINED_GLASS, 100);
            Fx.itemOn(tgt, Material.WITHER_ROSE, 2.6, 0.8, 100);
            new BukkitRunnable(){
                int sec=0;
                @Override public void run(){
                    if(sec>=5 || !Kit.alive(tgt)){cancel();return;}
                    // Wiki : +3/6/9/12/15 % par seconde jusqu'à 47/59/71/83/95 %
                    double[] maxSlow={0.47,0.59,0.71,0.83,0.95}; double[] perSec={0.03,0.06,0.09,0.12,0.15};
                    int r=getLevel()-1;
                    double slow=maxSlow[r]-perSec[r]*(4-sec);
                    fr.lolmc.LolPlugin.getInstance().getCCManager().slowPct(tgt, slow, sec==4 ? 20 : 25); // 5 s en tout
                    // Vitesse d'attaque réduite de 75 % du ralentissement (données du jeu ; manquait)
                    var cmW=LolPlugin.getInstance().getChampionManager();
                    if(tgt instanceof Player wp && cmW.hasChampion(wp)){
                        var st=cmW.getChampion(wp).getStats(); double asMult=1.0-slow*0.75;
                        st.multiplyAS(asMult);
                        new BukkitRunnable(){@Override public void run(){ st.multiplyAS(1.0/asMult); }}.runTaskLater(LolPlugin.getInstance(),20L);
                    }
                    Fx.rise(tgt, sec % 2 == 0 ? Material.GRAY_CONCRETE : Material.PURPLE_STAINED_GLASS, 4 + 2 * sec); // de plus en plus dense
                    sec++;
                }
            }.runTaskTimer(LolPlugin.getInstance(),0L,20L);
            if(tgt instanceof Player _tp)_tp.sendActionBar(Component.text("💀 Flétri! Ralentissement croissant",NamedTextColor.DARK_PURPLE));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_WITHER_SHOOT, 0.8f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s){return "Ralentit 35% montant à 95% sur 5s (déplacement + vitesse d'attaque).";}
    }

    static class E extends BaseAbility {
        E(){super("e_nasus","Feu Spirituel",Material.SOUL_LANTERN,AbilitySlot.E,
            new double[]{12,12,12,12,12},0,3,DamageType.MAGICAL);
            resourceCost = 60; resourceCosts = new double[]{60,70,80,90,100};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : burst initial + dot/s pendant 5s + réduction armure 30-50%
            Location loc=TargetingUtil.getAimedGroundLocation(c, 6.5); // 650 unités
            int rank=getLevel()-1;
            double[] burstBase={50,80,110,140,170};
            double[] dotBase={10,16,22,28,34};
            double burst=burstBase[rank]+s.getFinalAP()*0.6;
            double perSec=dotBase[rank]+s.getFinalAP()*0.12;
            double shred=new double[]{0.30,0.35,0.40,0.45,0.50}[rank]; // wiki
            c.getWorld().playSound(loc, Sound.ENTITY_BLAZE_SHOOT, 1f, 0.8f);
            Kit.ring(loc, 4, Material.YELLOW_STAINED_GLASS, 6);
            // Impact 0,264 s après le lancer, puis zone de 5 s : dégâts à chaque seconde (5 fois),
            // armure réduite dans la zone et encore 1 s après en être sorti
            Map<ChampionStats, Double> taken=new HashMap<>();   // armure retirée, à rendre exactement
            Map<ChampionStats, Integer> lastIn=new HashMap<>(); // dernier passage dans la zone
            Kit.later(5, () -> {
                Fx.explode(loc, 4, Material.LIGHT_BLUE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS);
                Kit.zone(c, loc, 4, 100, 20, Material.YELLOW_STAINED_GLASS, l -> {});
            });
            Kit.repeat(5, 5, 25, i -> {
                if(i<=20 && c.isOnline() && Kit.hasChampion(c)) for(LivingEntity e : TargetingUtil.entitiesInRadius(c, loc, 4.45)){ // rayon 400 + collision
                    if(i%4==0) TargetingUtil.dealDamage(c, e, i==0 ? burst : perSec, TargetingUtil.DmgType.MAGICAL);
                    if(!(e instanceof Player p) || !Kit.hasChampion(p) || !Kit.alive(p)) continue;
                    ChampionStats st=Kit.stats(p);
                    lastIn.put(st, i);
                    if(taken.containsKey(st)) continue;
                    double amount=Math.max(0, st.getFinalArmor())*shred;
                    st.addBonusArmor(-amount);
                    taken.put(st, amount);
                }
                taken.entrySet().removeIf(en -> {
                    if(i<24 && i-lastIn.get(en.getKey())<4) return false;
                    en.getKey().addBonusArmor(en.getValue());
                    return true;
                });
                if(i<20 && i%2==0) flame(loc);
            });
        }
        /** Flamme d'âme qui s'élève au hasard dans la zone. */
        private static void flame(Location loc){
            for(int k=0;k<3;k++){
                double a=Math.random()*2*Math.PI, r=3.6*Math.sqrt(Math.random());
                Fx.pillar(loc.clone().add(Math.cos(a)*r, 0, Math.sin(a)*r), 0.4, 1.2+Math.random(), k==0 ? Material.YELLOW_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, 14);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s){
            int rank=getLevel()-1;double[] burstBase={50,80,110,140,170};double[] dotBase={10,16,22,28,34};
            return String.format("Burst %.0f (+60%%AP) puis %.0f/s sur 5s (+12%%AP). Armure -30 à -50%%.",burstBase[rank]+s.getFinalAP()*0.6,dotBase[rank]+s.getFinalAP()*0.12);
        }
    }

    static class R extends BaseAbility {
        R(){super("r_nasus","Furie des Sables",Material.GOLDEN_HELMET,AbilitySlot.R,
            new double[]{120,100,80},120,3,DamageType.MAGICAL);
            resourceCost = 100;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            int rank=Math.min(getLevel()-1,2);
            // LoL : +HP 300/450/600, +Armure/MR 40/55/70, 15s
            double[] hpBonus={300,450,600};
            double[] pctArr={0.03,0.04,0.05};
            double pctHP=pctArr[rank]; // 3/4/5% HP max/s
            double[] resists={40,55,70}; // wiki
            double resist=resists[Math.min(rank,2)];
            c.sendActionBar(Component.text("☀ Furie des Sables! (15s, recharge du Q divisée par 2)",NamedTextColor.GOLD));
            s.addBonusHP(hpBonus[rank]); s.addBonusArmor(resist); s.addBonusMR(resist);
            // Recharge du Q réduite de 50 % pendant la durée
            final BaseAbility qAbil = Kit.champ(c).getAbility(1);
            if(qAbil!=null) qAbil.setDynamicCooldown(Math.max(0.5, qAbil.getCurrentCooldown(s)*0.5));
            addRange(c, 0.5, 300L); // +50 de portée d'attaque pendant 15 s (données du jeu)
            double size=new double[]{0.30,0.35,0.40}[rank], radius=4+0.8*size; // Nasus grandit, l'aura aussi
            var attr=c.getAttribute(Attribute.SCALE);
            if(attr!=null){
                attr.removeModifier(sizeKey());
                attr.addTransientModifier(new AttributeModifier(sizeKey(), size, AttributeModifier.Operation.ADD_SCALAR));
            }
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_HUSK_CONVERTED_TO_ZOMBIE, 1.2f, 0.5f);
            obelisks(c.getLocation());
            Fx.tornado(c.getLocation(), 2.2, 4, Material.SAND, 30);
            List<Display> aura=Fx.ringOn(c, radius, Material.YELLOW_STAINED_GLASS, 300);
            new BukkitRunnable(){
                int tick=0;
                @Override public void run(){
                    tick+=10;
                    boolean alive=c.isOnline() && Kit.hasChampion(c) && Kit.alive(c);
                    if(alive){
                        double pct=pctHP/2+0.005*s.getFinalAP()/100; // par demi-seconde
                        for(var e : TargetingUtil.entitiesInRadius(c, c.getLocation(), radius)){
                            double dmg=TargetingUtil.getRealMaxHealth(e)*pct;
                            // Plafond de 240/s contre les sbires et monstres seulement (wiki)
                            if(!(e instanceof Player)) dmg=Math.min(dmg, 120);
                            TargetingUtil.dealDamage(c, e, dmg, TargetingUtil.DmgType.MAGICAL);
                        }
                        // Sable soulevé autour de lui
                        if(!Stealth.is(c)) Fx.scatter(c.getLocation(), radius, tick%20==0 ? Material.SAND : Material.YELLOW_STAINED_GLASS, 7);
                    }
                    if(alive && tick<300) return;
                    cancel(); // fin des 15 s, ou mort
                    Fx.clear(aura);
                    if(qAbil!=null) qAbil.setDynamicCooldown(-1); // recharge normale
                    s.addBonusHP(-hpBonus[rank]); s.addBonusArmor(-resist); s.addBonusMR(-resist);
                    var a=c.getAttribute(Attribute.SCALE);
                    if(a!=null) a.removeModifier(sizeKey());
                }
            }.runTaskTimer(LolPlugin.getInstance(),10L,10L);
        }
        private static NamespacedKey sizeKey(){ return new NamespacedKey(LolPlugin.getInstance(), "nasus_r"); }
        /** Quatre obélisques de Shurima sortent du sable, puis s'enfoncent. */
        private static void obelisks(Location at){
            for(int k=0;k<4;k++){
                double yaw=45+90*k;
                Fx.Model m=Fx.model(at.clone().subtract(0,3.4,0), yaw, 1, 44, List.of(
                        new Fx.Part(Material.SMOOTH_SANDSTONE, 0, 1.3, 3, 0.6, 2.6, 0.6), new Fx.Part(Material.GOLD_BLOCK, 0, 2.8, 3, 0.4, 0.5, 0.4),
                        new Fx.Part(Material.LAPIS_BLOCK, 0, 1.7, 3, 0.64, 0.25, 0.64)));
                Kit.repeat(1, 1, 42, i -> m.move(at.clone().subtract(0, i<6 ? 3.4*(1-(i+1)/6.0) : i<32 ? 0 : 0.34*(i-31), 0)));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s){
            return "15s : +HP/Armure/MR, inflige 3-5% des PV max par seconde (deux fois par seconde) aux ennemis autour, Q -50% CD.";
        }
    }
}