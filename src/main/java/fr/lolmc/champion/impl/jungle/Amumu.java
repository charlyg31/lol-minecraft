package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public final class Amumu extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    private static final List<Fx.Part> ROLL = List.of( // rouleau de bandage lancé
            new Fx.Part(Material.WHITE_WOOL, 0, 0, 0, 0.7, 0.55, 0.55), new Fx.Part(Material.WHITE_WOOL, 0, 0, 0, 0.66, 0.55, 0.55, 0.78),
            new Fx.Part(Material.SANDSTONE, 0, 0, 0, 0.78, 0.2, 0.2), new Fx.Part(Material.WHITE_WOOL, 0, 0.3, -0.5, 0.5, 0.06, 0.8, -0.3));
    private static final List<Fx.Part> WRAPS = List.of( // bandelettes serrées autour d'une victime
            new Fx.Part(Material.WHITE_WOOL, 0, 0.3, 0, 0.8, 0.16, 0.8, 0.15), new Fx.Part(Material.SANDSTONE, 0, 0.65, 0, 0.84, 0.14, 0.84, -0.18),
            new Fx.Part(Material.WHITE_WOOL, 0, 1.0, 0, 0.88, 0.16, 0.88, 0.2), new Fx.Part(Material.SANDSTONE, 0, 1.35, 0, 0.84, 0.14, 0.84, -0.15),
            new Fx.Part(Material.WHITE_WOOL, 0, 1.7, 0, 0.72, 0.14, 0.72, 0.18));

    public Amumu() {
        super("amumu", "Amumu", ChampionRole.JUNGLE,
                new ChampionStats(685,57,0,33,32,0.736,0,335,1.25,9));
        getStats().setGrowthStats(94,3.8,4,2.05,0.0218,0.85);
        setLolAttackRange(125); // stats LoL (wiki)
    }
    // Caprice (wiki) : chaque attaque de base subie réduit la recharge du E de 0.75 s
    @Override public void onBasicAttacked(Player self, Player attacker) {
        var e = getAbility(3);
        if (e != null && getLevelSystem().getAbilityRank(3) > 0) e.reduceCooldown(self, 0.75);
    }

    // Passif de Caprice (données du jeu) : dégâts physiques reçus réduits de 5/7/9/11/13
    // (+3 % de l'armure bonus, +3 % de la RM bonus), 50 % des dégâts au maximum
    private double appliedReduction = 0;
    @Override public void onAbilityRanksChanged() { refreshTantrum(); }
    /** Recalcule la réduction de Caprice (appelé aussi chaque seconde : l'armure et la RM bonus changent). */
    public void refreshTantrum() {
        int r = getLevelSystem().getAbilityRank(3);
        var st = getStats();
        double red = r > 0 ? 3 + 2 * r + 0.03 * st.getBonusArmor() + 0.03 * st.getBonusMagicResistValue() : 0;
        st.addFlatPhysicalReduction(red - appliedReduction);
        appliedReduction = red;
    }

    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 285, 40, 7.4, 0.55);
    }

    // Passif Toucher Maudit : les AA et le R appliquent la Malédiction 3 s. Les cibles maudites
    // subissent 10 % des dégâts magiques reçus en dégâts bruts, de TOUTE source (DamageUtil).
    private static final java.util.Map<java.util.UUID, Long> cursed = new java.util.concurrent.ConcurrentHashMap<>();
    // Désespoir actif (une seule aura par Amumu : la relancer la désactive)
    private static final java.util.Map<java.util.UUID, org.bukkit.scheduler.BukkitTask> despair = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, List<Display>> curseMark = new java.util.concurrent.ConcurrentHashMap<>();
    public static void applyCurse(org.bukkit.entity.LivingEntity tgt) {
        cursed.put(tgt.getUniqueId(), System.currentTimeMillis()+3000L);
        var old = curseMark.put(tgt.getUniqueId(), Fx.itemOn(tgt, Material.GHAST_TEAR, 2.7, 0.6, 60)); // larme au-dessus du maudit
        if (old != null) Fx.clear(old);
        curseMark.keySet().removeIf(id -> !isCursed(id));
    }
    public static boolean isCursed(java.util.UUID id) { Long u=cursed.get(id); return u!=null && u>System.currentTimeMillis(); }
    @Override public void resetState(java.util.UUID id) { cursed.remove(id); curseMark.remove(id); }
    @Override public void resetAllState()                { cursed.clear(); curseMark.clear(); }

    static class AA extends BasicAttackAbility {
        AA(){super("amumu",Material.IRON_SWORD,2.0f,DamageType.PHYSICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg){
            applyCurse(tgt); // Toucher Maudit
        }
    }

    /** Bandelettes qui serrent la cible pendant {@code ticks}. */
    private static void wrap(LivingEntity t, int ticks) {
        Fx.Model m = Fx.model(t.getLocation(), 0, 1.6, ticks + 2, WRAPS);
        m.pose(120, 0, 1, 4);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(t) || t instanceof Player p && fr.lolmc.champion.kit.Stealth.is(p) || i == ticks - 1) { m.remove(); return; }
            m.move(t.getLocation());
        });
    }

    static class Q extends BaseAbility {
        Q(){super("q_amumu","Lancer de Bandage",Material.STRING,AbilitySlot.Q,
                new double[]{16,15,14,13,12},20,0,DamageType.MAGICAL);
            resourceCost = 50; maxCharges = 2; chargeLockout = 3;} // 2 charges, 3 s entre deux (wiki)
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Projectile réel : 1100 unités à 2000 unités/s (esquivable), la bande se déroule derrière lui
            Location eye = c.getEyeLocation();
            Vector v = eye.getDirection();
            Fx.Model roll = Fx.model(eye, eye.getYaw(), 1.2, 14, ROLL);
            BlockDisplay end = Kit.display(eye.clone().subtract(0, 1, 0), Material.WHITE_WOOL, 0f, 0f); // bout de la bande (le lien vise 1 bloc plus haut)
            end.setTeleportDuration(1);
            Fx.link(c, end, Material.WHITE_WOOL, 0.2, 14);
            Kit.repeat(0, 1, 14, i -> {
                if (i == 13) end.remove();
                if (!roll.alive()) return;
                Location at = eye.clone().add(v.clone().multiply(i + 1));
                roll.move(at);
                roll.pose(eye.getYaw(), 60 * i, 1.2, 1);
                at.subtract(0, 1, 0); at.setYaw(0); at.setPitch(0);
                end.teleport(at);
            });
            TargetingUtil.launchSkillshot(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 11.0, 0.8, false, 20.0,
                    null, 0.7f, null,
                    tgt -> bandageHit(c, s, tgt),
                    hits -> { roll.remove(); end.remove(); if(hits.isEmpty()) c.sendActionBar(Component.text("🧻 Bandage manqué!",NamedTextColor.GRAY)); });
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.8f);
        }

        private void bandageHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt){
            Fx.link(c, tgt, Material.WHITE_WOOL, 0.2, (int) Math.ceil(Kit.flatDistance(c.getLocation(), tgt.getLocation()) / 0.9) + 2); // la bande le tire
            Fx.trail(c, Material.WHITE_STAINED_GLASS, 14);
            Fx.scatter(tgt.getLocation().add(0, 0.8, 0), 1.1, Material.WHITE_WOOL, 8);
            wrap(tgt, 20);
            dashToward(c, dashPoint(c, tgt, -1.2), 1800, null); // tiré vers la cible à 1800 unités/s (données du jeu)
            double[] base=fr.lolmc.util.Balance.base("q_amumu",new double[]{70,95,120,145,170});double dmg=base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("q_amumu","ap",0.85);
            TargetingUtil.dealDamage(c, tgt, dmg, TargetingUtil.DmgType.MAGICAL);
            fr.lolmc.LolPlugin.getInstance().getCCManager().stun(tgt, 20);
            fr.lolmc.LolPlugin.getInstance().getCCManager().markCoordinatedFire(c, tgt);
            fr.lolmc.LolPlugin.getInstance().getCCManager().applyZekeConduit(c, tgt);
            fr.lolmc.LolPlugin.getInstance().getCCManager().applyAftershock(c, tgt);
            if(tgt instanceof Player __p) __p.sendActionBar(Component.text("🧻 Lancer de Bandage! Stun 1s!",NamedTextColor.YELLOW));
            c.getWorld().playSound(c.getLocation(), Sound.BLOCK_WOOL_PLACE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_amumu",new double[]{70,95,120,145,170});
            return String.format("Skillshot: %.0f dégâts (+85%%AP), stun 1s + tire Amumu vers la cible.",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("q_amumu","ap",0.85));
        }
    }

    static class W extends BaseAbility {
        W(){super("w_amumu","Désespoir",Material.CRYING_OBSIDIAN,AbilitySlot.W,
                new double[]{1,1,1,1,1},0,3.5,DamageType.MAGICAL);
            resourceCost = 0;} // 8 mana/s prélevés pendant l'aura
        private final List<Display> pool = new ArrayList<>(); // mare de larmes collée à Amumu
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : aura à (dés)activer, 8 mana/s ; toutes les 0.5 s : 5 + 0.5-1 % (+0.25 %/100 AP)
            // des PV max de la cible. Avant : 5 s seulement et 1-3 % des PV max par 0.5 s.
            var running = despair.remove(c.getUniqueId());
            if (running != null && !running.isCancelled()) {
                running.cancel();
                Fx.clear(pool);
                c.sendActionBar(Component.text("😢 Désespoir désactivé",NamedTextColor.GRAY));
                return;
            }
            c.sendActionBar(Component.text("😢 Désespoir activé (8 mana/s)",NamedTextColor.DARK_BLUE));
            double[] pctHP={0.005,0.00625,0.0075,0.00875,0.01};
            final W self=this; final var owner = Kit.champ(c);
            despair.put(c.getUniqueId(), new BukkitRunnable(){
                int ticks=0;
                @Override public void run(){
                    var cm=LolPlugin.getInstance().getChampionManager();
                    if(!c.isOnline() || !cm.hasChampion(c) || Kit.champ(c) != owner || c.getGameMode()==GameMode.SPECTATOR){
                        Fx.clear(pool);
                        despair.remove(c.getUniqueId()); cancel(); return;
                    }
                    // 8 mana par seconde ; arrêt si plus assez de mana
                    if(ticks%2==0){
                        var res=cm.getChampion(c).getResourceSystem();
                        if(res!=null && !res.consume(8)){
                            despair.remove(c.getUniqueId());
                            Fx.clear(pool);
                            c.sendActionBar(Component.text("😢 Désespoir : plus de mana",NamedTextColor.GRAY));
                            cancel(); return;
                        }
                    }
                    double pct=pctHP[self.getLevel()-1]+s.getFinalAP()/100.0*0.0025;
                    boolean hit=false;
                    for(var __t : TargetingUtil.entitiesInRadius(c, c.getLocation(), 4.15)){ // rayon 350 + rayon de collision de la cible (65)
                        hit=true;
                        double dmg=5+TargetingUtil.getRealMaxHealth(__t)*pct;
                        TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.MAGICAL);
                    }
                    // Mare en trois cercles, renouvelée toutes les 10 s, cachée à qui ne voit pas Amumu
                    if(ticks%20==0 || pool.isEmpty() || !pool.getFirst().isValid()){
                        Fx.clear(pool);
                        pool.addAll(Fx.ringOn(c, 3.5, Material.BLUE_STAINED_GLASS, 205));
                        pool.addAll(Fx.ringOn(c, 2.4, Material.LIGHT_BLUE_STAINED_GLASS, 205));
                        pool.addAll(Fx.ringOn(c, 1.2, Material.LIGHT_BLUE_STAINED_GLASS, 205));
                    }
                    fr.lolmc.util.VisualEffectUtil.followVisibility(c, pool);
                    if(hit) Fx.rain(c.getLocation(), 3.3, 6, Material.LIGHT_BLUE_STAINED_GLASS, 9); // les larmes tombent quand elles blessent
                    ticks++;
                }
            }.runTaskTimer(LolPlugin.getInstance(),0L,10L));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] pctHP={0.5,0.625,0.75,0.875,1};
            return String.format("Aura (relancer : désactive, 8 mana/s): 5 + %.2f%% PV max de la cible/0.5s.",pctHP[getLevel()-1]);
        }
    }

    static class E extends BaseAbility {
        E(){super("e_amumu","Caprice",Material.SLIME_BALL,AbilitySlot.E,
                new double[]{9,8,7,6,5},5,3,DamageType.MAGICAL);
            resourceCost = 35;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            double[] base=fr.lolmc.util.Balance.base("e_amumu",new double[]{65,95,125,155,185});double dmg=base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("e_amumu","ap",0.5);
            for(var __t : TargetingUtil.entitiesInRadius(c, c.getLocation(), 4.15)){ // rayon 350 + collision (65)
                TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.MAGICAL);
            }
            // Crise de larmes : tourbillon de bandages et sol martelé
            Fx.slash(c, 3.5, 360, Material.WHITE_WOOL);
            Fx.wave(c.getLocation(), 3.5, Material.LIGHT_GRAY_STAINED_GLASS, 8);
            for(int i=0;i<5;i++) Fx.crack(c.getLocation(), new Vector(Math.cos(i*Math.PI*0.4),0,Math.sin(i*Math.PI*0.4)), 3.4, Material.SANDSTONE, 6);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("e_amumu",new double[]{65,95,125,155,185});
            return String.format("%.0f dégâts magiques autour (+50%%AP). -0.75s de recharge par attaque subie.",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("e_amumu","ap",0.5));
        }
    }

    static class R extends BaseAbility {
        R(){super("r_amumu","Malédiction de la Momie",Material.IRON_NUGGET,AbilitySlot.R,
                new double[]{150,125,100},5,5,DamageType.MAGICAL);
            resourceCost = 100; resourceCosts = new double[]{100,150,200};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            double[] base=fr.lolmc.util.Balance.base("r_amumu",new double[]{200,300,400});int rr=Math.min(getLevel()-1,2);double dmg=base[rr]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("r_amumu","ap",0.8);
            int bound=0;
            for(var __t : TargetingUtil.enemiesAround(c, 6.15)){ // rayon 550 + collision (65)
                if(bound++<6){ // les bandelettes jaillissent d'Amumu et ligotent la cible 1,5 s
                    Fx.link(c, __t, Material.WHITE_WOOL, 0.22, 30);
                    wrap(__t, 30);
                }
                applyCurse(__t); // R applique la Malédiction
                TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.MAGICAL);
                fr.lolmc.LolPlugin.getInstance().getCCManager().stun(__t, 30);
                fr.lolmc.LolPlugin.getInstance().getCCManager().markCoordinatedFire(c, __t);
                fr.lolmc.LolPlugin.getInstance().getCCManager().applyZekeConduit(c, __t);
                fr.lolmc.LolPlugin.getInstance().getCCManager().applyAftershock(c, __t);
                if(__t instanceof Player __p) __p.sendActionBar(Component.text("⛓ MALÉDICTION DE LA MOMIE! Stun 1.5s",NamedTextColor.DARK_PURPLE));
            }
            for(int i=0;i<14;i++) Fx.thrust(c.getLocation().add(0,0.5+0.4*(i%3),0), new Vector(Math.cos(i*Math.PI/7),0,Math.sin(i*Math.PI/7)), 5.5, 0.35, i%2==0 ? Material.WHITE_WOOL : Material.SANDSTONE);
            Kit.ring(c.getLocation(), 5.5, Material.PURPLE_STAINED_GLASS, 30);
            Fx.pillar(c.getLocation(), 1.4, 5, Material.PURPLE_STAINED_GLASS, 20);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_amumu",new double[]{200,300,400});int r=Math.min(getLevel()-1,2);
            return String.format("%.0f dégâts (+80%%AP) + étourdit 1.5s tous les ennemis autour.",base[r]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("r_amumu","ap",0.8));
        }
    }
}