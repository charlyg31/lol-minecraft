package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Balance;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Leona, valeurs du wiki LoL. */
public final class Leona extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public Leona() {
        super("leona", "Leona", ChampionRole.SUPPORT,
            new ChampionStats(646,60,0,43,32,0.625,0,335,1.25,8.5));
        getStats().setGrowthStats(101,3,4.8,2.05,0.029,0.85);
        setLolAttackRange(125); // stats LoL (wiki)
    }
    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 302, 40, 6, 0.8);
    }

    // Passif Lumière du Soleil : les SORTS de Leona marquent les ennemis (pas ses attaques).
    // Un ALLIÉ qui frappe un ennemi marqué inflige 35-80 dégâts magiques bonus (pas Leona elle-même).
    static final java.util.Map<java.util.UUID, Long> sunlightMark
        = new java.util.concurrent.ConcurrentHashMap<>();
    static final java.util.Map<java.util.UUID, java.util.UUID> markOwner
        = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, List<Display>> SUNS = new java.util.concurrent.ConcurrentHashMap<>(); // soleil affiché sur la cible
    private static void hideSun(java.util.UUID id) { var old = SUNS.remove(id); if (old != null) Fx.clear(old); }
    @Override public void resetState(java.util.UUID id)  { sunlightMark.remove(id); markOwner.remove(id); hideSun(id); }
    @Override public void resetAllState()                 { sunlightMark.clear(); markOwner.clear(); SUNS.values().forEach(Fx::clear); SUNS.clear(); }
    public static void applyMark(Player leona, org.bukkit.entity.LivingEntity target) {
        sunlightMark.put(target.getUniqueId(), System.currentTimeMillis() + 2500L); // 2.5 s (wiki)
        markOwner.put(target.getUniqueId(), leona.getUniqueId());
        hideSun(target.getUniqueId());
        if (Kit.alive(target)) SUNS.put(target.getUniqueId(), Fx.itemOn(target, Material.SUNFLOWER, 2.7, 0.6, 50));
    }
    /** Un allié de Leona (pas elle) frappe la cible marquée : la marque est consommée. */
    public static boolean consumeMark(Player attacker, org.bukkit.entity.LivingEntity target) {
        Long exp = sunlightMark.get(target.getUniqueId());
        if (exp == null || System.currentTimeMillis() > exp) return false;
        java.util.UUID owner = markOwner.get(target.getUniqueId());
        if (owner == null || owner.equals(attacker.getUniqueId())) return false;
        Player leona = org.bukkit.Bukkit.getPlayer(owner);
        if (leona == null || !LolPlugin.getInstance().getTeamManager().areAllies(leona, attacker)) return false;
        sunlightMark.remove(target.getUniqueId());
        markOwner.remove(target.getUniqueId());
        hideSun(target.getUniqueId());
        Fx.scatter(target.getLocation().add(0, 0.8, 0), 1, Material.YELLOW_STAINED_GLASS, 6);
        return true;
    }

    static class AA extends BasicAttackAbility {
        AA(){super("leona",Material.IRON_SWORD,2.0f,DamageType.PHYSICAL);}
        // (LoL : seuls les sorts de Leona appliquent Lumière du Soleil, pas ses attaques)
    }

    static class Q extends BaseAbility {
        private final List<Display> ready = new ArrayList<>(); // bouclier illuminé
        Q(){super("q_leona","Bouclier de l'Aube",Material.GOLD_INGOT,AbilitySlot.Q,
            new double[]{5,5,5,5,5},5,0,DamageType.MAGICAL);
            resourceCost = 30; resourceCosts = new double[]{30,35,40,45,50};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : la prochaine attaque (6 s, remise à zéro de l'attaque) inflige en plus 10-110
            // (+30 % AP) dégâts magiques et étourdit 1 s. Avant : frappe immédiate de la cible visée.
            double[] base=fr.lolmc.util.Balance.base("q_leona",new double[]{10,35,60,85,110});
            final double dmg=base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("q_leona","ap",0.3);
            fr.lolmc.champion.base.EmpoweredAttack.arm(c, 6000L, (att, tgt, normal) -> {
                TargetingUtil.dealDamage(att, tgt, dmg, TargetingUtil.DmgType.MAGICAL);
                fr.lolmc.LolPlugin.getInstance().getCCManager().stun(tgt, 20); // stun 1s
                applyMark(att, tgt); // marque Lumière du Soleil
                Fx.clear(ready);
                Fx.thrust(att.getLocation().add(0, 1, 0), Kit.toward(att.getLocation(), tgt.getLocation()), 2, 0.9, Material.GOLD_BLOCK);
                Fx.explode(tgt.getLocation(), 1.4, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                Kit.sound(att, Sound.ITEM_SHIELD_BLOCK, 1f, 0.7f);
                return false; // s'ajoute aux dégâts de l'attaque
            });
            Fx.clear(ready);
            ready.addAll(Fx.itemOn(c, Material.SHIELD, 2.8, 0.8, 120));
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 10);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 1.2f);
            c.sendActionBar(Component.text("☀ Bouclier de l'Aube : prochaine attaque renforcée",NamedTextColor.GOLD));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_leona",new double[]{10,35,60,85,110});
            return String.format("Prochaine attaque: %.0f dégâts (+30%%AP) + stun 1s.",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("q_leona","ap",0.3));
        }
    }

    static class W extends BaseAbility {
        W(){super("w_leona","Éclipse",Material.GOLDEN_CHESTPLATE,AbilitySlot.W,
            new double[]{14,13,12,11,10},0,3,DamageType.MAGICAL);
            resourceCost = 60;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : +20-50 armure et RM (+20 % des bonus) pendant 3 s (+3 s si l'explosion touche)
            double baseRes = Kit.at(getLevel(), 20, 27.5, 35, 42.5, 50);
            final double res = baseRes + s.getBonusArmor() * 0.20, resMR = baseRes + s.getBonusMagicResistValue() * 0.20;
            final double flatRed = Kit.at(getLevel(), 8, 12, 16, 20, 24); // réduction fixe de dégâts
            s.addBonusArmor(res); s.addBonusMR(resMR); s.addFlatDamageReduction(flatRed);
            Runnable revert = () -> { s.addBonusArmor(-res); s.addBonusMR(-resMR); s.addFlatDamageReduction(-flatRed); };
            c.sendActionBar(Component.text("🛡 Éclipse! +" + (int) res + " Armure/RM + explosion dans 3s", NamedTextColor.GOLD));
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 0.8f);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 60);
            Fx.ringOn(c, 4.5, Material.YELLOW_STAINED_GLASS, 60); // rayon de l'explosion à venir
            double dmg = Balance.base("w_leona", new double[]{55, 85, 115, 145, 175})[getLevel() - 1] + s.getFinalAP() * Balance.ratio("w_leona", "ap", 0.4);
            Kit.later(60, () -> {
                boolean hit = false;
                if (Kit.alive(c) && Kit.hasChampion(c)) {
                    for (var e : TargetingUtil.enemiesAround(c, 5.15)) { // rayon 450 + collision (65)
                        TargetingUtil.dealDamage(c, e, dmg, TargetingUtil.DmgType.MAGICAL);
                        applyMark(c, e);
                        hit = true;
                    }
                    Fx.explode(c.getLocation(), 4.5, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                }
                if (!hit) { revert.run(); return; }
                Fx.shield(c, Material.ORANGE_STAINED_GLASS, 60); // touché : la garde tient 3 s de plus
                Kit.later(60, revert);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("w_leona",new double[]{55,85,115,145,175});
            return String.format("Armure/RM + réduction de dégâts 3s, puis explosion %.0f dégâts (+40%%AP).",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("w_leona","ap",0.4));
        }
    }

    static class E extends BaseAbility {
        E(){super("e_leona","Lame du Zénith",Material.BLAZE_ROD,AbilitySlot.E,
            new double[]{12,10.5,9,7.5,6},20,0,DamageType.MAGICAL);
            resourceCost = 40; resourceCosts = new double[]{40,45,50,55,60};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : skillshot ligne 60-200 + 40% AP, dash sur le DERNIER ennemi touché + root 0.5s
            double[] base=fr.lolmc.util.Balance.base("e_leona",new double[]{50,90,130,170,210});double dmg=base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("e_leona","ap",0.4);
            // Lame de 9 blocs à 20 blocs/s qui traverse ; à la fin, Leona fonce sur le dernier champion touché
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            Fx.Model blade = Fx.model(from, from.getYaw(), 1.2, 14, List.of(new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.5, 0.35, 0.1, 2.2),
                    new Fx.Part(Material.GOLD_BLOCK, 0, 0, 1.8, 0.2, 0.08, 0.6), new Fx.Part(Material.ORANGE_CONCRETE, 0, 0, -0.65, 1, 0.16, 0.2),
                    new Fx.Part(Material.ORANGE_CONCRETE, 0, 0, -1, 0.14, 0.14, 0.6), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0.6, 0.8, 0.35, 2.7)));
            blade.pose(from.getYaw(), from.getPitch(), 1.2, 1);
            Kit.repeat(0, 1, 10, i -> { if (blade.alive()) blade.move(from.clone().add(dir.clone().multiply(Math.min(9, i + 1)))); });
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.2f);
            Kit.shotFrom(c, from, dir, 9, 1.0, 20, true, null, null,
                    e -> { TargetingUtil.dealDamage(c, e, dmg, TargetingUtil.DmgType.MAGICAL); applyMark(c, e); Fx.cut(e, Material.YELLOW_STAINED_GLASS, 1); },
                    (hits, at) -> {
                        blade.remove();
                        LivingEntity champ = null;
                        for (var h : hits) if (h instanceof Player) champ = h;
                        if (champ == null) { c.sendActionBar(Component.text(hits.isEmpty() ? "⚔ Lame manquée!" : "⚔ Aucun champion touché", NamedTextColor.GRAY)); return; }
                        zenithDash(c, champ);
                    });
        }

        private void zenithDash(Player c, org.bukkit.entity.LivingEntity last){
            // Aucun champion touché : pas de bond (avant : erreur, last était null)
            if (!Kit.alive(c) || !Kit.alive(last) || !c.getWorld().equals(last.getWorld())) return;
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 8);
            Fx.ringOn(last, 0.9, Material.GOLD_BLOCK, 10);
            // Ruée jusqu'à 225 unités au-delà de la cible (wiki), à 2000 unités/s (paramètre « speed »
            // du modèle du wiki, qui couvre projectile et ruée ; aucune autre valeur publiée)
            dashToward(c, dashPoint(c, last, 2.25), 2000, null);
            if(last instanceof Player __p){
                fr.lolmc.LolPlugin.getInstance().getCCManager().root(__p, 10); // root 0.5s
                __p.sendActionBar(Component.text("⚔ Enraciné — Lame du Zénith!",NamedTextColor.YELLOW));
            }
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("e_leona",new double[]{50,90,130,170,210});
            return String.format("Skillshot: %.0f dégâts (+40%%AP), dash sur le dernier ennemi touché + root.",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("e_leona","ap",0.4));
        }
    }

    static class R extends BaseAbility {
        R(){super("r_leona","Éruption Solaire",Material.SUNFLOWER,AbilitySlot.R,
            new double[]{90,75,60},25,4,DamageType.MAGICAL);
            resourceCost = 100;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : zone au sol visée, 150/250/350 + 100% AP. Centre = STUN, extérieur = ralentit 80%
            Location loc=TargetingUtil.getAimedGroundLocation(c, 12.0); // 1200 unités
            double[] base=fr.lolmc.util.Balance.base("r_leona",new double[]{150,225,300});int r=Math.min(getLevel()-1,2);double dmg=base[r]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("r_leona","ap",0.8);
            Kit.ring(loc, 3.25, Material.YELLOW_STAINED_GLASS, 13);
            Fx.disc(loc, 3.25, Material.YELLOW_STAINED_GLASS, 13);
            Kit.ring(loc, 1.5, Material.ORANGE_CONCRETE, 13); // centre qui étourdit
            fallingSun(loc);
            loc.getWorld().playSound(loc, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 0.7f);
            Kit.later(13, () -> { // délai de 0,625 s
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : TargetingUtil.entitiesInRadius(c, loc, 3.9)) { // rayon 325 + collision
                    TargetingUtil.dealDamage(c, e, dmg, TargetingUtil.DmgType.MAGICAL);
                    applyMark(c, e);
                    if (!Kit.alive(e)) continue;
                    boolean center = e.getLocation().distance(loc) <= 1.5;
                    if (center) Kit.stun(e, 35); else Kit.slow(e, 0.80, 35);
                    if (e instanceof Player p) p.sendActionBar(Component.text(center ? "☀ ÉRUPTION SOLAIRE! Étourdi 1,75 s" : "☀ Éruption Solaire! Ralenti 80%", NamedTextColor.GOLD));
                }
                Fx.explode(loc, 3.25, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                Fx.pillar(loc, 3, 14, Material.YELLOW_STAINED_GLASS, 18);
                Fx.pillar(loc, 1.5, 14, Material.ORANGE_STAINED_GLASS, 22);
                loc.getWorld().playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1f);
            });
        }
        /** Petit soleil qui tombe du ciel et touche le sol à l'instant de l'impact. */
        private void fallingSun(Location loc) {
            Material gold = Material.GOLD_BLOCK, fire = Material.ORANGE_STAINED_GLASS;
            Fx.Model sun = Fx.model(loc.clone().add(0, 13, 0), 0, 1.1, 16, List.of(new Fx.Part(Material.SHROOMLIGHT, 0, 0, 0, 1.2, 1.2, 1.2), new Fx.Part(Material.SHROOMLIGHT, 0, 0, 0, 1.2, 1.2, 1.2, 0.78),
                    new Fx.Part(fire, 0, 0, 0, 1.8, 1.8, 1.8, 0.4), new Fx.Part(gold, 0, 0, 0, 3.4, 0.2, 0.2), new Fx.Part(gold, 0, 0, 0, 0.2, 3.4, 0.2),
                    new Fx.Part(gold, 0, 0, 0, 0.2, 0.2, 3.4), new Fx.Part(gold, 0, 0, 0, 0.2, 0.2, 3.2, 0.78), new Fx.Part(gold, 0, 0, 0, 0.2, 0.2, 3.2, -0.78)));
            Kit.repeat(0, 1, 13, i -> {
                sun.move(loc.clone().add(0, 13 - (i + 1), 0));
                if (i % 3 == 0) sun.pose(25 * i, 0, 1.1, 3);
                if (i == 12) sun.remove();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_leona",new double[]{150,225,300});int r=Math.min(getLevel()-1,2);
            return String.format("Zone visée: %.0f dégâts (+80%%AP). Centre = stun, extérieur = ralentit 80%%.",base[r]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("r_leona","ap",0.8));
        }
    }
}