package fr.lolmc.champion.impl.jungle;

import org.bukkit.scheduler.BukkitTask;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Kit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Display;
import java.util.ArrayList;
import java.util.List;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

public final class Warwick extends BaseChampion {
    private static final List<Part> UPPER = List.of( // crocs du haut
            new Part(Material.GRAY_CONCRETE, 0, 0, 0, 0.9, 0.22, 1.1), new Part(Material.BONE_BLOCK, 0.36, -0.25, 0.45, 0.13, 0.45, 0.13), new Part(Material.BONE_BLOCK, -0.36, -0.25, 0.45, 0.13, 0.45, 0.13),
            new Part(Material.BONE_BLOCK, 0.12, -0.2, 0.5, 0.1, 0.25, 0.1), new Part(Material.BONE_BLOCK, -0.12, -0.2, 0.5, 0.1, 0.25, 0.1));
    private static final List<Part> LOWER = List.of( // crocs du bas
            new Part(Material.GRAY_CONCRETE, 0, 0, 0, 0.8, 0.18, 1.0), new Part(Material.RED_CONCRETE, 0, 0.1, 0, 0.5, 0.08, 0.8),
            new Part(Material.BONE_BLOCK, 0.32, 0.22, 0.4, 0.12, 0.38, 0.12), new Part(Material.BONE_BLOCK, -0.32, 0.22, 0.4, 0.12, 0.38, 0.12));
    private static final List<Part> WOLF = List.of( // tête de loup spectrale, gueule vers l'avant
            new Part(Material.GRAY_CONCRETE, 0, 0, 0, 1.1, 1.0, 1.0), new Part(Material.LIGHT_GRAY_CONCRETE, 0, -0.1, 0.8, 0.6, 0.4, 0.9, -0.15), new Part(Material.BLACK_CONCRETE, 0, 0.05, 1.28, 0.25, 0.2, 0.15),
            new Part(Material.GRAY_CONCRETE, 0, -0.45, 0.65, 0.5, 0.18, 0.8, 0.4), new Part(Material.GRAY_CONCRETE, 0.38, 0.75, -0.1, 0.28, 0.6, 0.18), new Part(Material.GRAY_CONCRETE, -0.38, 0.75, -0.1, 0.28, 0.6, 0.18),
            new Part(Material.REDSTONE_BLOCK, 0.3, 0.2, 0.5, 0.2, 0.12, 0.06), new Part(Material.REDSTONE_BLOCK, -0.3, 0.2, 0.5, 0.2, 0.12, 0.06),
            new Part(Material.BONE_BLOCK, 0.22, -0.38, 1.1, 0.1, 0.3, 0.1), new Part(Material.BONE_BLOCK, -0.22, -0.38, 1.1, 0.1, 0.3, 0.1), new Part(Material.RED_STAINED_GLASS, 0, 0, -0.8, 0.9, 0.9, 0.9));

    @Override public void onDeath(Player self, Player killer) {
        huntTarget.remove(self.getUniqueId());
        if (getAbility(3) instanceof E e) e.finish(self);
    }

    public Warwick() {
        super("warwick", "Warwick", ChampionRole.JUNGLE,
                new ChampionStats(620,65,0,33,32,0.638,0,335,1.25,4));
        getStats().setGrowthStats(99,2.5,4.4,2.05,0.02,0.75);
        setLolAttackRange(125); // stats LoL (wiki)
    }
    // Passif de W, Traque sanglante (données du jeu) : dès que W est appris, révèle les ennemis sous
    // 50 % de PV, +35-65 % de vitesse vers eux et +70-110 % de vitesse d'attaque contre eux.
    // Avant : actif sans W, potion Vitesse II, et sans le bonus de vitesse d'attaque.
    private static final java.util.Map<java.util.UUID, Double> bloodHuntAS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, ChampionStats> bloodHuntStats = new java.util.concurrent.ConcurrentHashMap<>();

    public static void tickWarwickPassive(Player ww) {
        var tm = LolPlugin.getInstance().getTeamManager();
        var cmW = LolPlugin.getInstance().getChampionManager();
        if (!cmW.hasChampion(ww)) return;
        int wRank = cmW.getChampion(ww).getLevelSystem().getAbilityRank(2);
        boolean woundedInMelee = false;
        if (wRank <= 0) { setBloodHuntAS(ww, 0); return; }
        for (Player nearby : ww.getWorld().getPlayers()) {
            if (nearby.equals(ww)) continue;
            if (!tm.areEnemies(ww, nearby)) continue;
            if (ww.getLocation().distance(nearby.getLocation()) > 25) continue;
            var cm = LolPlugin.getInstance().getChampionManager();
            if (!cm.hasChampion(nearby)) continue;
            double hpRatio = cm.getChampion(nearby).getHPSystem().getHPRatio();
            Object[] hunt = huntTarget.get(ww.getUniqueId());
            boolean hunted = hunt != null && nearby.getUniqueId().equals(hunt[0]) && (Long) hunt[1] > System.currentTimeMillis();
            if (hpRatio < 0.50 || hunted) {
                // Révéler via GLOWING
                nearby.addPotionEffect(new org.bukkit.potion.PotionEffect(
                    org.bukkit.potion.PotionEffectType.GLOWING, 25, 0, false, false));
                // Vitesse bonus vers la cible blessée
                double dist = ww.getLocation().distance(nearby.getLocation());
                if (dist < 12) {
                    LolPlugin.getInstance().getCCManager().speedPct(ww, new double[]{0.35,0.425,0.50,0.575,0.65}[wRank-1], 25);
                }
                if (dist < 4) woundedInMelee = true;
                ww.sendActionBar(net.kyori.adventure.text.Component.text(
                    "🐺 Instinct de Chasse! " + nearby.getName() + " (" + (int)(hpRatio*100) + "% HP)",
                    net.kyori.adventure.text.format.NamedTextColor.DARK_RED));
            }
        }
        setBloodHuntAS(ww, woundedInMelee ? new double[]{0.70,0.80,0.90,1.00,1.10}[wRank-1] : 0);
    }

    /** Traque sanglante active : Warwick → {cible, fin}. */
    private static final java.util.Map<java.util.UUID, Object[]> huntTarget = new java.util.concurrent.ConcurrentHashMap<>();
    /** Applique (ou retire) le bonus de vitesse d'attaque de Traque sanglante. */
    private static void setBloodHuntAS(Player ww, double want) {
        var id = ww.getUniqueId();
        double prev = bloodHuntAS.getOrDefault(id, 0.0);
        if (prev == want) return;
        var cm = LolPlugin.getInstance().getChampionManager();
        var st = bloodHuntStats.get(id);
        if (st != null) st.addBonusAttackSpeed(-prev);
        bloodHuntAS.remove(id); bloodHuntStats.remove(id);
        if (want > 0 && cm.hasChampion(ww)) {
            st = cm.getChampion(ww).getStats();
            st.addBonusAttackSpeed(want);
            bloodHuntAS.put(id, want); bloodHuntStats.put(id, st);
        }
    }

    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 280, 35, 7.45, 0.6);
    }

    static class AA extends BasicAttackAbility {
        AA(){super("warwick",Material.IRON_SWORD,2.0f,DamageType.PHYSICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg){
            // Passif Faim Éternelle (wiki) : 6-60.76 (+15 % AD bonus +10 % AP) dégâts magiques à
            // l'impact ; sous 50 % de PV il se soigne de 100 % de ces dégâts (250 % sous 25 %).
            var cm=LolPlugin.getInstance().getChampionManager();
            if(!cm.hasChampion(c)) return;
            var champ=cm.getChampion(c);
            int lvl=champ.getLevelSystem().getLevel();
            double bonus=6+(55-6)*(lvl-1)/17.0+s.getBonusAD()*0.15+s.getFinalAP()*0.10; // 6-55 (données du jeu)
            TargetingUtil.dealDamage(c, tgt, bonus, TargetingUtil.DmgType.MAGICAL);
            double ratio=champ.getHPSystem().getHPRatio();
            if(ratio<0.50){
                champ.getHPSystem().heal(bonus*(ratio<0.25?2.5:1.0));
                Fx.rise(c, Material.RED_STAINED_GLASS, 5);
            }
        }
    }

    static class Q extends BaseAbility {
        Q(){super("q_warwick","Crocs de la Bête",Material.BONE,AbilitySlot.Q,
                new double[]{8,7.5,7,6.5,6},20,0,DamageType.MAGICAL);
            resourceCost = 80; resourceCosts = new double[]{80,85,90,95,100};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : bond + morsure, 100% AD + 6-10% PV max de la cible, soigne 100% des dégâts post-mitigation
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,4.3); if(tgt==null){cancelCast();Kit.msg(c, "🐺 Aucune cible", NamedTextColor.GRAY);return;}
            // Bond et mâchoires qui se referment ; la morsure tombe 0,264 s après le lancer
            double yaw=c.getLocation().getYaw();
            Fx.Model up=Fx.model(tgt.getLocation().add(0,2.6,0), yaw, 1.2, 12, UPPER), low=Fx.model(tgt.getLocation(), yaw, 1.2, 12, LOWER);
            Kit.repeat(0,1,9,i -> {
                if(!tgt.isValid()){ up.remove(); low.remove(); return; }
                double gap=i>=4?0.3:1.3-0.25*i;
                Location at=tgt.getLocation().add(0,1.1,0);
                up.move(at.clone().add(0,gap,0)); low.move(at.clone().subtract(0,gap,0));
            });
            Fx.trail(c, Material.GRAY_CONCRETE, 6);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_WOLF_GROWL, 1f, 0.7f);
            if(Kit.flatDistance(c.getLocation(), tgt.getLocation())>1.6)
                Kit.dashTo(c, tgt, Math.max(8, Kit.flatDistance(c.getLocation(), tgt.getLocation())/0.264), null);
            Kit.later(5, () -> bite(c, s, tgt));
        }
        private void bite(Player c, ChampionStats s, LivingEntity tgt){
            if(!Kit.alive(c) || !Kit.hasChampion(c)) return;
            if(!Kit.alive(tgt) || fr.lolmc.util.Untargetable.is(tgt)){ // cible perdue avant la morsure : sort rendu
                resetCooldown(c); Kit.resource(c, getResourceCost()); return;
            }
            double[] pct={0.06,0.07,0.08,0.09,0.10};

            // PV max LoL de la cible (l'attribut Minecraft vaut 40 pour un champion)
            double tgtMaxHealth = TargetingUtil.getRealMaxHealth(tgt);

            // Wiki : 6-10 % des PV max de la cible (+120 % AD +100 % AP), soin 25-75 % des dégâts
            double pctDmg=tgtMaxHealth*pct[getLevel()-1];
            // Contre les monstres, la part en % des PV est plafonnée à 150-210 (données du jeu)
            if(fr.lolmc.game.JungleManager.isJungleMonster(tgt)) pctDmg=Math.min(pctDmg, new double[]{150,165,180,195,210}[getLevel()-1]);
            double dmg=s.getFinalAD()*fr.lolmc.util.Balance.ratio("q_warwick","ad",1.2)+s.getFinalAP()+pctDmg;
            TargetingUtil.dealDamage(c, tgt, dmg, TargetingUtil.DmgType.MAGICAL);
            double[] healPct={0.25,0.375,0.50,0.625,0.75};
            var cm=LolPlugin.getInstance().getChampionManager();
            if(cm.hasChampion(c)) cm.getChampion(c).getHPSystem().heal(dmg*healPct[getLevel()-1]);
            Fx.cut(tgt, Material.RED_CONCRETE, 3);
            Fx.rise(c, Material.RED_STAINED_GLASS, 8); // soin
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_EVOKER_FANGS_ATTACK, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] pct={6,7,8,9,10};
            double[] hp={25,37.5,50,62.5,75};
            return String.format("Bond + morsure: %.0f dégâts (+120%%AD +100%%AP) + %.0f%% PV max cible. Soigne %.1f%% des dégâts.",
                    s.getFinalAD()*1.2+s.getFinalAP(),pct[getLevel()-1],hp[getLevel()-1]);
        }
    }

    static class W extends BaseAbility {
        W(){super("w_warwick","Meute de Prédateurs",Material.RED_WOOL,AbilitySlot.W,
                new double[]{80,70,60,50,40},0,0,DamageType.TRUE);
            resourceCost = 55;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            Kit.slow(c, 0.95, 10); // hume l'air pendant 0,5 s
            Fx.rise(c, Material.RED_STAINED_GLASS, 10);
            Kit.sound(c, Sound.ENTITY_WOLF_PANT, 1f, 0.7f);
            Kit.later(10, () -> { if(Kit.alive(c) && Kit.hasChampion(c)) hunt(c); });
        }
        private void hunt(Player c){
            // Données du jeu : 8 s de traque du champion ennemi le plus proche (effets du passif
            // envers lui) ; sans cible, la recharge est réduite de 70 %
            Player best=null; double bd=40*40;
            for(Player e : c.getWorld().getPlayers()){
                var cmH=LolPlugin.getInstance().getChampionManager();
                if(e.equals(c) || !cmH.hasChampion(e) || e.getGameMode()==GameMode.SPECTATOR
                        || !LolPlugin.getInstance().getTeamManager().areEnemies(c, e)) continue;
                double d=e.getLocation().distanceSquared(c.getLocation());
                if(d<bd){bd=d;best=e;}
            }
            if(best!=null){
                huntTarget.put(c.getUniqueId(), new Object[]{best.getUniqueId(), System.currentTimeMillis()+8000L});
                Fx.itemOn(best, Material.REDSTONE, 2.7, 0.9, 160); // marque de sang
                Kit.msg(c, "🐺 Traque : "+best.getName(), NamedTextColor.DARK_RED);
            } else {
                reduceCooldown(c, getRemainingCooldown(c)*0.70);
                Kit.msg(c, "🐺 Aucune proie à portée", NamedTextColor.GRAY);
            }
            Fx.wave(c.getLocation(), 4, Material.RED_STAINED_GLASS, 14);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1.5f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s){return "Passif : ennemis sous 50% PV révélés, +35-65% vitesse vers eux et +70-110% vitesse d'attaque contre eux. Actif : après 0.5s, traque 8s le champion ennemi le plus proche (mêmes bonus envers lui).";}
    }

    static class E extends BaseAbility {
        E(){super("e_warwick","Hurlement Primal",Material.SPIDER_EYE,AbilitySlot.E,
                new double[]{15,14,13,12,11},5,3,DamageType.PHYSICAL);
            resourceCost = 40;}
        private final Recast howl = new Recast();
        private long start;
        private double guard = 0;                       // réduction de dégâts en cours
        private ChampionStats guarded;
        private List<Display> ring = new ArrayList<>(); // cercle collé à Warwick
        /** Fin de la garde ; la recharge compte depuis le lancer. */
        void finish(Player c){
            if(guard == 0) return;
            howl.close(); clearCostOverride();
            guarded.addPercentDamageReduction(-guard);
            guard = 0;
            Fx.clear(ring);
            triggerCooldown(c, guarded);
            reduceCooldown(c, (System.currentTimeMillis()-start)/1000.0);
        }
        @Override public void cast(Player c,ChampionStats s,Player t){
            if(howl.active()){ // relance possible après 1 s
                if(System.currentTimeMillis()-start < 1000){ cancelCast(); return; }
                deferCooldown();
                finish(c);
                howl(c);
                return;
            }
            // Wiki : 35-55 % de réduction de dégâts pendant 2,75 s, puis hurlement automatique
            start = System.currentTimeMillis();
            deferCooldown(); overrideCost(0);
            guard = Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55); guarded = s;
            s.addPercentDamageReduction(guard);
            howl.open(55, () -> { finish(c); howl(c); });
            Fx.shield(c, Material.GRAY_STAINED_GLASS, 55);
            ring = Fx.ringOn(c, 4, Material.LIGHT_GRAY_STAINED_GLASS, 55); // portée du hurlement
            Kit.msg(c, "🛡 Hurlement Primal ! Relance pour hurler", NamedTextColor.GOLD);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_WOLF_GROWL, 1f, 1f);
        }
        private void howl(Player c){
            if(!Kit.alive(c) || !Kit.hasChampion(c)) return;
            // Peur 1 s et ralentissement de 90 % sur tous les ennemis proches, sbires et monstres compris
            for(var e : TargetingUtil.enemiesAround(c, 4.4)){ // rayon 375 + collision (65)
                Kit.slow(e, 0.90, 20);
                Kit.fear(e, c.getLocation(), 20);
                if(e instanceof Player) Fx.icon(e, Material.WITHER_SKELETON_SKULL, 20);
            }
            Location at = c.getLocation();
            Kit.repeat(0, 3, 3, i -> Fx.wave(at.clone().add(0, 0.6 * i, 0), 4, i == 1 ? Material.WHITE_STAINED_GLASS : Material.LIGHT_GRAY_STAINED_GLASS, 10));
            c.getWorld().playSound(at, Sound.ENTITY_RAVAGER_ROAR, 1.2f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s){return "Réduit les dégâts reçus (35-55%) pendant 2.75s, puis terrifie et ralentit de 90% les ennemis autour 1s. Relance après 1s : hurle tout de suite.";}
    }

    static class R extends BaseAbility {
        R(){super("r_warwick","Emprise Infinie",Material.RED_WOOL,AbilitySlot.R,
                new double[]{110,90,70},25,0,DamageType.MAGICAL);
            resourceCost = 100;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : bond dans la direction visée sur 250 % de la vitesse de déplacement ; le 1er
            // champion ennemi percuté est supprimé (avant : sort ciblé à 8 blocs)
            double leap=Math.max(2.75, s.getFinalMovementSpeed()*2.5/100.0), speed=leap*2; // bond d'environ 0,5 s
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1.5f, 0.5f);
            Kit.later(2, () -> { // 0,1 s de lancer
                if(!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Vector dir=Kit.facing(c);
                Location from=c.getLocation();
                double yaw=Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
                Kit.ccImmune(c, (int) Math.ceil((leap+1.5)/speed*20)+1);
                Fx.trail(c, Material.RED_STAINED_GLASS, 14);
                Fx.Model wolf=Fx.model(from.clone().add(0,2,0), yaw, 1.2, 60, WOLF); // esprit du loup au-dessus de lui
                boolean[] leaping={true};
                Kit.repeat(0,1,20,i -> {
                    if(!leaping[0]) return;
                    if(Kit.alive(c)) wolf.move(c.getLocation().add(0,2,0)); else wolf.remove();
                });
                LivingEntity[] prey={null};
                // Sans collision, il glisse environ 1,5 bloc de plus sans pouvoir saisir personne
                Kit.dashThrough(c, dir, leap+1.5, speed, 0.8, e -> {
                    if(!Kit.isChampion(e) || Kit.flatDistance(from, c.getLocation())>leap+0.3) return false;
                    prey[0]=e;
                    return true;
                }, () -> {
                    leaping[0]=false;
                    if(prey[0]!=null && Kit.alive(prey[0])){ maul(c, s, prey[0], wolf); return; }
                    wolf.remove();
                    Kit.msg(c, "🐺 Emprise Infinie : aucun champion percuté", NamedTextColor.GRAY);
                });
            });
        }
        /** Suppression de 1,5 s : 6 coups toutes les 0,25 s ; un étourdissement ou la mort de l'un des deux y met fin. */
        private void maul(Player c, ChampionStats s, LivingEntity t, Fx.Model wolf){
            double[] base=fr.lolmc.util.Balance.base("r_warwick",new double[]{175,350,525});
            double total=base[Math.min(getLevel()-1,2)]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_warwick","ad",1.67); // AD bonus (wiki)
            // 1er, 3e et 5e coups : 2/9 des dégâts avec les effets à l'impact ; les autres 1/9 ; soin de 100 % des dégâts
            var cc=LolPlugin.getInstance().getCCManager();
            cc.stun(t, 30);
            if(t instanceof Player p) Kit.msg(p, "🐺 EMPRISE INFINIE ! Supprimé 1.5s !", NamedTextColor.DARK_RED);
            Fx.wave(t.getLocation(), 1.6, Material.RED_STAINED_GLASS, 8);
            Vector dir=Kit.toward(c.getLocation(), t.getLocation());
            double yaw=Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
            Location above=t.getLocation().add(0,2.3,0).subtract(dir.clone().multiply(1.1));
            wolf.move(above);
            wolf.pose(yaw, 35, 1.5, 3);
            BukkitTask[] task={null};
            task[0]=Kit.channel(c, 31, 1, true, age -> {
                if(!Kit.alive(t)){ wolf.remove(); task[0].cancel(); return; }
                if(age%5==3) wolf.pose(yaw, 10, 1.5, 2);  // la tête se relève…
                if(age==0 || age%5!=0) return;
                wolf.pose(yaw, 50, 1.6, 2);               // …et mord à chaque coup
                boolean big=(age/5)%2==1;
                double part=total*(big ? 2.0/9.0 : 1.0/9.0);
                TargetingUtil.dealDamage(c, t, part, TargetingUtil.DmgType.MAGICAL);
                if(big) fr.lolmc.item.ItemEffects.applyOnHit(c, t, part, 1.0);
                Kit.champ(c).getHPSystem().heal(part);
                Fx.cut(t, big ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS, big ? 3 : 2);
                if(big) Fx.rise(c, Material.RED_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.9f, 0.7f);
            }, done -> {
                wolf.remove();
                if(!done && Kit.alive(t)) cc.cleanse(t); // emprise rompue : la cible est libérée
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_warwick",new double[]{175,350,525});int r=Math.min(getLevel()-1,2);
            return String.format("Bond (250%% de la vitesse) : supprime le 1er champion percuté 1.5s, %.0f dégâts (+167%%AD bonus), soigne 100%%.",base[r]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_warwick","ad",1.67));
        }
    }
}