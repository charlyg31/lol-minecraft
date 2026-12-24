package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

public final class MasterYi extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public MasterYi() {
        super("masteryi", "Master Yi", ChampionRole.JUNGLE,
            new ChampionStats(640,65,0,33,32,0.679,0,355,1.75,7.5));
        getStats().setGrowthStats(105,2.5,5,2.05,0.025,0.65);
        setLolAttackRange(175); // stats LoL (wiki)
    }
    @Override public void resetState(java.util.UUID id) { aaCount.remove(id); aaLast.remove(id); channeling.remove(id); twinReady(id, false); wujuUntil.remove(id); highlanderUntil.remove(id); }
    @Override public void resetAllState() { aaCount.clear(); aaLast.clear(); channeling.clear(); twin.values().forEach(Fx::clear); twin.clear(); wujuUntil.clear(); highlanderUntil.clear(); }
    /** Méditation en cours : réduction de dégâts appliquée (moitié contre les tourelles, données du jeu). */
    private static final java.util.Map<java.util.UUID, Double> meditate = new java.util.concurrent.ConcurrentHashMap<>();
    public static double meditateDR(java.util.UUID id) { return meditate.getOrDefault(id, 0.0); }
    /** Joueurs en Méditation : les en retirer l'interrompt (attaque ou autre sort). */
    private static final java.util.Set<java.util.UUID> channeling = java.util.concurrent.ConcurrentHashMap.newKeySet();
    @Override public void onAbilityCast(Player c, int slot) { if (slot != 2) channeling.remove(c.getUniqueId()); }
    @Override public void onDeath(Player c, Player killer) {
        channeling.remove(c.getUniqueId());
        twinReady(c.getUniqueId(), false);
    }
    /** Double lame au-dessus de la tête quand la prochaine attaque frappe deux fois. */
    private static final java.util.Map<java.util.UUID, java.util.List<org.bukkit.entity.Display>> twin = new java.util.concurrent.ConcurrentHashMap<>();
    private static void twinReady(java.util.UUID id, boolean on) {
        var old = twin.remove(id);
        if (old != null) Fx.clear(old);
        Player p = on ? Bukkit.getPlayer(id) : null;
        if (p != null && !Stealth.is(p)) twin.put(id, Fx.itemOn(p, Material.IRON_SWORD, 2.6, 0.6, 80));
    }
    /** Coup double : instant du dernier effet (les effets durent 4 s). */
    private static final java.util.Map<java.util.UUID, Long> aaLast = new java.util.concurrent.ConcurrentHashMap<>();
    /** Highlander : fin de l'effet (prolongée de 7 s par élimination). */
    private static final java.util.Map<java.util.UUID, Long> highlanderUntil = new java.util.concurrent.ConcurrentHashMap<>();
    /** Ajoute un effet de Coup double (3 max, 4 s). */
    static void addDoubleStrikeStack(java.util.UUID id) {
        long now = System.currentTimeMillis();
        Long last = aaLast.put(id, now);
        if (last == null || now - last > 4000) aaCount.put(id, 0);
        if (aaCount.merge(id, 1, (a, b) -> Math.min(3, a + b)) == 3) twinReady(id, true);
    }
    /**
     * Effets à l'impact d'un coup de Frappe alpha à {@code eff} d'efficacité (75 % ou 18.75 %) :
     * Style Wuju et effets à l'impact des objets.
     */
    static void alphaOnHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg, double eff) {
        if (wujuUntil.getOrDefault(c.getUniqueId(), 0L) > System.currentTimeMillis()) {
            var cmW = LolPlugin.getInstance().getChampionManager();
            int er = cmW.hasChampion(c) ? Math.max(1, cmW.getChampion(c).getAbility(3).getLevel()) : 1;
            DamageUtil.damageEntity(c, tgt, (new double[]{20,25,30,35,40}[Math.min(er,5)-1] + s.getBonusAD() * 0.35) * eff, false, DamageUtil.Type.TRUE);
        }
        fr.lolmc.item.ItemEffects.applyOnHit(c, tgt, dmg, eff);
    }
    // Style Wuju actif (5 s) : vrais dégâts à chaque attaque
    private static final java.util.Map<java.util.UUID, Long> wujuUntil = new java.util.concurrent.ConcurrentHashMap<>();

    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 251, 42, 7.25, 0.45);
    }

    // Passif Double Frappe (LoL) : la 4e attaque consécutive frappe deux fois (2e coup : 50 % AD physique)
    private static final java.util.Map<java.util.UUID, Integer> aaCount
        = new java.util.concurrent.ConcurrentHashMap<>();

    static class AA extends BasicAttackAbility {
        AA(){super("masteryi",Material.IRON_SWORD,2.5f,DamageType.PHYSICAL);} // mêlée (avant : 6 blocs)
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg) {
            channeling.remove(c.getUniqueId()); // attaquer interrompt la Méditation
            // Style Wuju : vrais dégâts bonus à l'impact (18-50 + 35 % AD bonus)
            if (wujuUntil.getOrDefault(c.getUniqueId(), 0L) > System.currentTimeMillis()) {
                var cmW = LolPlugin.getInstance().getChampionManager();
                int er = cmW.hasChampion(c) ? Math.max(1, cmW.getChampion(c).getAbility(3).getLevel()) : 1;
                double[] tb = {20,25,30,35,40}; // wiki
                DamageUtil.damageEntity(c, tgt, tb[Math.min(er,5)-1] + s.getBonusAD() * 0.35, false, DamageUtil.Type.TRUE);
                Fx.cut(tgt, Material.LIME_STAINED_GLASS, 1);
            }
            // Frappe alpha : chaque attaque réduit sa recharge de 1 s (données du jeu ; manquait)
            var cmQ = LolPlugin.getInstance().getChampionManager();
            if (cmQ.hasChampion(c)) {
                var q = cmQ.getChampion(c).getAbility(1);
                if (q != null) q.reduceCooldown(c, 1.0);
            }
            // Coup double (wiki) : 1 effet par attaque (4 s, 3 max) ; à 3, l'attaque suivante frappe deux fois
            long now = System.currentTimeMillis();
            Long last = aaLast.get(c.getUniqueId());
            int stacks = (last == null || now - last > 4000) ? 0 : aaCount.getOrDefault(c.getUniqueId(), 0);
            if (stacks < 3) { addDoubleStrikeStack(c.getUniqueId()); }
            else {
                aaCount.put(c.getUniqueId(), 0); aaLast.remove(c.getUniqueId());
                twinReady(c.getUniqueId(), false);
                // Double Frappe : 2e coup = 50 % AD physiques (avant : vrais dégâts, à la 3e attaque)
                DamageUtil.damageEntity(c, tgt, s.getFinalAD() * 0.50, false, DamageUtil.Type.PHYSICAL);
                Fx.cut(tgt, Material.YELLOW_STAINED_GLASS, 2);
                c.sendActionBar(Component.text("⚔⚔ Double Frappe!", NamedTextColor.YELLOW));
            }
        }
    }

    static class Q extends BaseAbility {
        Q(){super("q_masteryi","Frappe Alpha",Material.ENDER_PEARL,AbilitySlot.Q,
            new double[]{20,19.5,19,18.5,18},15,0,DamageType.TRUE);
            resourceCost = 50; resourceCosts = new double[]{50,55,60,65,70};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,6.65); if(tgt==null){cancelCast();return;}
            // Wiki : il disparaît, puis 4 marques, une toutes les 0.231 s (la 1re après 0.231 s) : la cible,
            // puis l'ennemi non marqué le plus proche (600 unités) ; sans autre ennemi, une cible déjà
            // marquée est reprise pour 25 % des dégâts et 18.75 % des effets à l'impact (75 % sur la 1re
            // marque de chaque cible). Peut critiquer. Il réapparaît 0.165 s après la dernière (1.087 s en tout).
            fr.lolmc.util.Untargetable.apply(c, 22);
            Stealth.set(c, 21, 0, false); // il s'efface vraiment aux yeux des ennemis
            Kit.disarm(c, 22);
            Fx.explode(c.getLocation(), 1, Material.YELLOW_STAINED_GLASS, Material.WHITE_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.8f);
            final Location start=c.getLocation().add(0,1,0);
            int rank=getLevel()-1;
            double[] base=fr.lolmc.util.Balance.base("q_masteryi",new double[]{20,40,60,80,100});
            final double full=base[rank]+s.getFinalAD()*0.70;
            final double monsterBonus=new double[]{60,85,110,135,160}[rank];
            final org.bukkit.entity.LivingEntity primary=tgt;
            final java.util.List<org.bukkit.entity.LivingEntity> marked=new java.util.ArrayList<>();
            new org.bukkit.scheduler.BukkitRunnable(){
                int n=0, t=0; org.bukkit.entity.LivingEntity last=primary; Location from=start;
                @Override public void run(){
                    t++;
                    if(!Kit.alive(c) || !Kit.hasChampion(c)){ cancel(); return; }
                    if(n>=4){ if(t>=22){ finish(); cancel(); } return; }
                    if(t<Math.round(4.62*(n+1))) return;
                    org.bukkit.entity.LivingEntity next=null;
                    if(n==0 && Kit.alive(primary)) next=primary;
                    else {
                        double best=36;
                        for(var e : TargetingUtil.entitiesInRadius(c, last.getLocation(), 6.0)){
                            if(marked.contains(e)) continue;
                            double d=e.getLocation().distanceSquared(last.getLocation());
                            if(d<best){best=d;next=e;}
                        }
                        if(next==null){
                            var alive=marked.stream().filter(e -> e.isValid() && !e.isDead()).toList();
                            if(!alive.isEmpty()) next=alive.get(n % alive.size());
                        }
                    }
                    if(next==null){ finish(); cancel(); return; }
                    boolean repeat=marked.contains(next);
                    if(!repeat) marked.add(next);
                    double dmg=repeat ? full*0.25 : full;
                    if(Math.random()<s.getFinalCritChance()) dmg*=s.getFinalCritDamage(); // critique (wiki)
                    if(!repeat && fr.lolmc.game.JungleManager.isJungleMonster(next)) dmg+=monsterBonus;
                    TargetingUtil.dealDamage(c, next, dmg, TargetingUtil.DmgType.PHYSICAL);
                    alphaOnHit(c, s, next, dmg, repeat ? 0.1875 : 0.75);
                    // Trait de lame d'une cible à l'autre (il tourne autour d'une cible seule)
                    Location at=next.getLocation().add(0,1,0);
                    if(from.getWorld()!=at.getWorld() || from.distance(at)<1.2){
                        double turn=n*2.2; from=at.clone().add(Math.cos(turn)*2.2, 0.3, Math.sin(turn)*2.2);
                    }
                    org.bukkit.util.Vector path=at.toVector().subtract(from.toVector());
                    Fx.beam(from, path, path.length()+1.2, 0.3, Material.WHITE_CONCRETE, Material.YELLOW_STAINED_GLASS, 7);
                    Fx.cut(next, Material.YELLOW_STAINED_GLASS, repeat ? 2 : 3);
                    Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.8f, 1.5f+0.1f*n);
                    from=at.clone();
                    last=next; n++;
                }
                void finish(){
                    if(!c.isOnline()) return;
                    var anchor=primary.isValid() ? primary : last;
                    Location dest=safeTeleport(c.getLocation(), anchor.getLocation());
                    c.teleport(dest);
                    Fx.slash(c, 1.8, 220, Material.YELLOW_STAINED_GLASS);
                    fr.lolmc.LolPlugin.getInstance().getRuneManager().onDash(c); // Impact soudain
                }
            }.runTaskTimer(LolPlugin.getInstance(), 1L, 1L);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_masteryi",new double[]{20,40,60,80,100});
            return String.format("4 marques : %.0f dégâts physiques (+70%%AD) par cible, 25%% sur une cible reprise. Peut critiquer, disparaît et reste intouchable 1,1 s.",base[getLevel()-1]+s.getFinalAD()*0.70);
        }
    }
    static class W extends BaseAbility {
        W(){super("w_masteryi","Méditation",Material.GOLDEN_APPLE,AbilitySlot.W,
            new double[]{10,10,10,10,10},0,0,DamageType.TRUE);
            resourceCost = 40;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : canalisation de 4 s, -70 % de dégâts la 1re demi-seconde puis -45 à -55 % ; soin
            // 120-440 (+100 % AP) toutes les 0.5 s. Se déplacer interrompt la canalisation (avant :
            // Yi pouvait marcher et combattre avec la réduction de dégâts et le soin)
            double[] drArr={0.45,0.475,0.50,0.525,0.55};
            final double dr=drArr[getLevel()-1];
            double[] heals={120,200,280,360,440};
            final double perTick=(heals[getLevel()-1]+s.getFinalAP()*1.0)/8.0;
            final Location anchor=c.getLocation().clone();
            final java.util.UUID id=c.getUniqueId();
            channeling.add(id);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.BLOCK_BEACON_AMBIENT, 1f, 1.6f);
            final java.util.List<org.bukkit.entity.Display> halo=Fx.ringOn(c, 1.3, Material.LIME_STAINED_GLASS, 80);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 10); // les 0,5 s à 70 %
            s.addPercentDamageReduction(0.70);
            meditate.put(c.getUniqueId(), 0.70);
            new org.bukkit.scheduler.BukkitRunnable(){
                int t=0; double applied=0.70;
                void end(){
                    cancel(); channeling.remove(id); Fx.clear(halo);
                    final double left=applied; // la réduction persiste 0,5 s
                    Kit.later(10, () -> { s.addPercentDamageReduction(-left); meditate.remove(id); });
                }
                @Override public void run(){
                    var cm=LolPlugin.getInstance().getChampionManager();
                    t+=2;
                    if(t>80 || !channeling.contains(id) || !Kit.alive(c)
                            || !LolPlugin.getInstance().getCCManager().canCastAbility(id) || !c.isOnline() || !cm.hasChampion(c) || c.getGameMode()==GameMode.SPECTATOR
                            || !c.getWorld().equals(anchor.getWorld())
                            || c.getLocation().distanceSquared(anchor)>0.25){ end(); return; }
                    // Style Wuju et Highlander sont en pause pendant la canalisation
                    wujuUntil.computeIfPresent(id, (k,v) -> v>System.currentTimeMillis() ? v+100 : v);
                    highlanderUntil.computeIfPresent(id, (k,v) -> v>System.currentTimeMillis() ? v+100 : v);
                    if(t==10){ s.addPercentDamageReduction(dr-applied); applied=dr; meditate.put(c.getUniqueId(), dr); }
                    if(t%20==0) addDoubleStrikeStack(c.getUniqueId()); // 1 effet de Coup double par seconde (wiki)
                    if(t%10==0){
                        Fx.rise(c, t%20==0 ? Material.LIME_STAINED_GLASS : Material.YELLOW_STAINED_GLASS, 6);
                        // Soin augmenté de 1 % par 1 % de PV manquants (jusqu'à +100 %, données du jeu)
                        var hp=cm.getChampion(c).getHPSystem();
                        hp.heal(perTick*(2.0-hp.getHPRatio()));
                    }
                }}.runTaskTimer(LolPlugin.getInstance(), 2L, 2L);
            c.sendActionBar(Component.text("🧘 Méditation 4s (bouger interrompt)...",NamedTextColor.AQUA));
        }
        @Override public String getDynamicDescription(ChampionStats s){return "Canalise 4s (bouger interrompt) : régénère des PV, réduit les dégâts de 70% puis 45-55% (et 0,5 s de plus). Met en pause Style Wuju et Highlander.";}
    }

    static class E extends BaseAbility {
        E(){super("e_masteryi","Style Wuju",Material.BLAZE_ROD,AbilitySlot.E,
            new double[]{14,14,14,14,14},0,0,DamageType.TRUE);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Avant : potion de Force (aucun vrai dégât) et vol de vie retiré (ancienne version)
            wujuUntil.put(c.getUniqueId(), System.currentTimeMillis() + 5000L);
            Fx.orbit(c, Material.LIME_STAINED_GLASS_PANE, 3, 0.9, 100);
            Fx.rise(c, Material.LIME_STAINED_GLASS, 6);
            Kit.sound(c, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.5f);
            c.sendActionBar(Component.text("⚔ Style Wuju 5s! Vrais dégâts à chaque attaque",NamedTextColor.YELLOW));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] tb={20,25,30,35,40};
            return String.format("5s: +%.0f dégâts vrais par AA (+35%%AD bonus).",tb[getLevel()-1]+s.getBonusAD()*0.35);
        }
    }

    static class R extends BaseAbility {
        R(){super("r_masteryi","Highlander",Material.FEATHER,AbilitySlot.R,
            new double[]{85,85,85},0,0,DamageType.TRUE);
            resourceCost = 100;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : 7 s (+7 s par élimination de champion), +25/45/65 % de vitesse d'attaque,
            // +40/50/60 % de vitesse, insensible aux ralentissements
            int r=Math.min(getLevel()-1,2);
            final double asBonus=new double[]{0.25,0.45,0.65}[r];
            final double ms=new double[]{0.40,0.50,0.60}[r];
            final java.util.UUID id=c.getUniqueId();
            boolean active=highlanderUntil.getOrDefault(id,0L)>System.currentTimeMillis();
            highlanderUntil.merge(id, System.currentTimeMillis()+7000L, Math::max);
            blades(c);
            Fx.wave(c.getLocation(), 2.2, Material.YELLOW_STAINED_GLASS, 9);
            Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.7f);
            if(active) return; // déjà lancé : la durée seule repart
            s.addBonusAttackSpeed(asBonus);
            var cc=fr.lolmc.LolPlugin.getInstance().getCCManager();
            new org.bukkit.scheduler.BukkitRunnable(){
                Location last=c.getLocation();
                @Override public void run(){
                    if(!c.isOnline() || !Kit.alive(c) || System.currentTimeMillis()>=highlanderUntil.getOrDefault(id,0L)){
                        s.addBonusAttackSpeed(-asBonus); highlanderUntil.remove(id); cancel(); return;
                    }
                    Location now=c.getLocation(); // traînée d'images rémanentes quand il court
                    if(now.getWorld()==last.getWorld() && now.distanceSquared(last)>0.16 && !Stealth.is(c)) Fx.trail(c, Material.YELLOW_STAINED_GLASS, 5);
                    last=now;
                    cc.speedPct(c, ms, 6);
                    c.removePotionEffect(PotionEffectType.SLOWNESS);
                    cc.clearSlows(id);
                }}.runTaskTimer(LolPlugin.getInstance(), 0L, 5L);
        }
        /** Grande épée courbe qui s'élève derrière lui à l'activation. */
        private static void blades(Player c) {
            Material steel = Material.IRON_BLOCK, gold = Material.GOLD_BLOCK;
            var m = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.2, 24, java.util.List.of(
                    new Fx.Part(Material.BROWN_CONCRETE, 0, 0.35, -0.9, 0.14, 0.7, 0.14), new Fx.Part(gold, 0, 0.75, -0.9, 0.7, 0.12, 0.25),
                    new Fx.Part(steel, 0, 1.35, -0.9, 0.32, 1.1, 0.1), new Fx.Part(steel, 0.06, 2.25, -0.9, 0.34, 0.8, 0.1), new Fx.Part(steel, 0.16, 2.95, -0.9, 0.28, 0.7, 0.1),
                    new Fx.Part(steel, 0.28, 3.45, -0.9, 0.16, 0.4, 0.1), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0.08, 2.1, -0.9, 0.6, 2.9, 0.05)));
            Kit.repeat(1, 1, 22, i -> {
                if (!Kit.alive(c)) { m.remove(); return; }
                m.move(c.getLocation());
                if (i % 2 == 0) m.pose(c.getLocation().getYaw(), 0, i < 16 ? 1.1 : 0.05, i < 16 ? 4 : 6);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){return "7s (+7 s par élimination) : +25-65% vitesse d'attaque, +40-60% vitesse, insensible aux ralentissements. Passif : les éliminations réduisent les sorts de 70%.";}
    }
    /** Appelé par EntityDeathListener sur kill ou assist de MasterYi pendant Highlander. */
    public static void onKillDuringHighlander(Player yi) {
        // Passif du Highlander (wiki) : dès que R est appris, un takedown réduit de 70 % la recharge
        // actuelle de Q, W et E (avant : Q/E remis à zéro, et seulement pendant l'ultime)
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(yi)) return;
        var champ = cm.getChampion(yi);
        if (champ.getLevelSystem().getAbilityRank(4) <= 0) return;
        // Highlander actif : +7 s par élimination de champion (wiki)
        Long until = highlanderUntil.get(yi.getUniqueId());
        if (until != null && until > System.currentTimeMillis()) highlanderUntil.put(yi.getUniqueId(), until + 7000L);
        for (int i = 1; i <= 3; i++) {
            var a = champ.getAbility(i);
            if (a != null) a.reduceCooldown(yi, a.getRemainingCooldown(yi) * 0.70);
        }
        yi.sendActionBar(Component.text("⚡ HIGHLANDER — Sorts -70% de recharge!", NamedTextColor.GOLD));
    }
}