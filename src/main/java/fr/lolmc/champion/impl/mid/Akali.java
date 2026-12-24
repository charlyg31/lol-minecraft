package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import java.util.ArrayList;
import java.util.List;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import org.bukkit.Location;
import org.bukkit.util.Vector;

/** Akali, valeurs du wiki LoL. */
public final class Akali extends BaseChampion {

    // Passif Marque d'assassin : sortir de l'anneau renforce la prochaine attaque
    private Location ring;
    private long ringUntil = 0, kamaUntil = 0;
    private boolean ringInside;
    private double lastDistance;
    private boolean kamaHit = false;
    private List<Display> kamaIcon = new ArrayList<>();
    // Linceul nébuleux
    private long hiddenAgainAt = 0;

    /** Nuages du linceul, pour un rayon de 3,5 blocs : une couronne dense et quelques volutes au centre. */
    private static final List<Part> SMOKE = smoke();
    private static List<Part> smoke() {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16, s = 0.9 + 0.35 * (i % 3);
            l.add(new Part(i % 2 == 0 ? Material.LIGHT_GRAY_WOOL : Material.LIGHT_GRAY_STAINED_GLASS, 3.1 * Math.cos(a), s * 0.4, 3.1 * Math.sin(a), s, s * 0.8, s));
        }
        for (int i = 0; i < 7; i++) {
            double a = i * 2.4, r = 0.5 + 0.28 * i, s = 1.0 + 0.2 * (i % 3);
            l.add(new Part(i % 2 == 0 ? Material.GRAY_STAINED_GLASS : Material.LIGHT_GRAY_STAINED_GLASS, r * Math.cos(a), 0.4 + 0.25 * (i % 3), r * Math.sin(a), s, s * 0.6, s));
        }
        return l;
    }

    public Akali() {
        super("akali", "Akali", ChampionRole.MID,
                new ChampionStats(600, 62, 0, 23, 37, 0.625, 0, 345, 1.25, 9));
        getStats().setGrowthStats(119, 3.3, 4.7, 2.05, 0.032, 0.9);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.ENERGY, 200, 0, 50, 0);
    }

    private boolean kama() { return System.currentTimeMillis() < kamaUntil; }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (!ability || kamaHit || kama() || !Kit.isChampion(target)) return;
        long now = System.currentTimeMillis();
        if (ring == null || now > ringUntil) {
            ring = target.getLocation().clone();
            lastDistance = Kit.flatDistance(self.getLocation(), ring);
            ringInside = lastDistance < 5;
            showRing(self, ring);
        }
        ringUntil = now + 4000;
    }

    /** Anneau du passif : seuls Akali et ses alliés le voient. */
    private void showRing(Player self, Location at) {
        List<BlockDisplay> dots = new ArrayList<>();
        List<Player> friends = Kit.allies(self, at, 1e6, true);
        for (int i = 0; i < 32; i++) {
            double a = Math.PI * 2 * i / 32;
            BlockDisplay d = Kit.display(at.clone().add(5 * Math.cos(a), 0.05, 5 * Math.sin(a)), i % 2 == 0 ? Material.LIME_CONCRETE : Material.LIME_STAINED_GLASS, 0.6f, 0.12f);
            d.setVisibleByDefault(false);
            for (Player p : friends) p.showEntity(LolPlugin.getInstance(), d);
            dots.add(d);
        }
        new BukkitRunnable() { @Override public void run() {
            if (ring == at && self.isOnline() && Kit.hasChampion(self) && System.currentTimeMillis() <= ringUntil) return;
            for (BlockDisplay d : dots) d.remove();
            cancel();
        }}.runTaskTimer(LolPlugin.getInstance(), 2L, 2L);
    }

    @Override public void onDeath(Player self, Player killer) { ring = null; kamaUntil = 0; Fx.clear(kamaIcon); }

    @Override public void onTick(Player self) {
        setLolAttackRange(kama() ? 250 : 125);
        if (ring == null) return;
        if (System.currentTimeMillis() > ringUntil || !ring.getWorld().equals(self.getWorld())) { ring = null; return; }
        double d = Kit.flatDistance(self.getLocation(), ring), bonus = Kit.byStep(self, new int[]{6, 11, 16}, 0.30, 0.40, 0.50, 0.60);
        if (d > lastDistance + 0.1) Kit.speed(self, bonus, 5);
        lastDistance = d;
        if (d < 5 == ringInside) return;
        ring = null; // anneau franchi
        kamaUntil = System.currentTimeMillis() + 4000;
        setLolAttackRange(250);
        Fx.clear(kamaIcon);
        kamaIcon = Fx.itemOn(self, Material.IRON_HOE, 2.7, 0.8, 80);
        Kit.speed(self, bonus, 40);
        Kit.msg(self, "🗡 Kama prêt !", NamedTextColor.GREEN);
        Kit.sound(self, Sound.ITEM_TRIDENT_RETURN, 1f, 1.5f);
    }

    @Override public void onAbilityCast(Player self, int slot) { if (slot != 2) breakCover(self); }
    /** Attaquer ou lancer un sort dans le linceul révèle Akali un court instant. */
    private void breakCover(Player c) {
        hiddenAgainAt = System.currentTimeMillis() + (long) Kit.byLevel(c, 1000, 625);
        Stealth.end(c);
    }

    class AA extends BasicAttackAbility {
        AA() { super("akali", Material.IRON_HOE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            breakCover(c);
            if (!kama()) return;
            kamaUntil = 0;
            Fx.clear(kamaIcon);
            setLolAttackRange(125);
            kamaHit = true; // le coup de kama ne crée pas d'anneau
            try { Kit.magic(c, t, Kit.byLevel(c, 35, 182) + 0.60 * s.getBonusAD() + 0.55 * s.getFinalAP()); }
            finally { kamaHit = false; }
            Fx.slash(t.getLocation().add(0, 1.1, 0), Kit.facing(c).multiply(-1), 1.3, 200, Material.LIME_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_akali", "Vague de kunais", Material.IRON_NUGGET, AbilitySlot.Q, new double[]{1.5}, 5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{110, 100, 90, 80, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 70, 95, 120, 145) + 0.65 * s.getFinalAD() + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(4, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.cone(c, 5.65, 40)) {
                    double d = Kit.flatDistance(c.getLocation(), e.getLocation());
                    Kit.magic(c, e, dmg);
                    if (d > 4.2) Kit.slow(e, 0.50, 10); // bout de portée
                    Fx.cut(e, Material.IRON_BLOCK, 1);
                }
                Location hand = c.getEyeLocation().subtract(0, 0.4, 0); Vector dir = Kit.facing(c);
                for (int a = -16; a <= 16; a += 8) // cinq kunais
                    Fx.thrust(hand, dir.clone().rotateAroundY(Math.toRadians(a)), 5, 0.2, a % 16 == 0 ? Material.IRON_BLOCK : Material.LIME_CONCRETE);
                Fx.slash(hand, dir, 5, 40, Material.LIME_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Kunais en éventail : %.0f dégâts magiques ; ralentit de 50%% (0,5 s) en bout de portée.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_akali", "Linceul nébuleux", Material.GRAY_DYE, AbilitySlot.W,
                    new double[]{20, 19, 18, 17, 16}, 2.5, 3.5, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) Kit.at(getLevel(), 100, 110, 120, 130, 140);
            ResourceSystem energy = getResourceSystem();
            Kit.buff(ticks, () -> resize(energy, 100, 100), () -> resize(energy, -100, 0));
            Kit.speedDecaying(c, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 40);
            Location at = Kit.ground(c, 2.5);
            hiddenAgainAt = 0;
            Fx.sphere(at, 2, Material.LIGHT_GRAY_STAINED_GLASS, 12);
            Fx.Model cloud = Fx.model(at, 0, 0.15, ticks, SMOKE);
            Kit.later(1, () -> cloud.pose(25, 0, 1, 6));
            Kit.sound(c, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.7f);
            Kit.repeat(0, 2, ticks / 2, i -> {
                double radius = 3.5 + 2.4 * Math.min(1, i / 50.0); // s'étend pendant 5 s
                // Le nuage s'étend en tournant lentement, au même rythme que la zone
                if (i % 10 == 5) cloud.pose(25 + 2.5 * (i + 5), 0, (3.5 + 2.4 * Math.min(1, (i + 10) / 50.0)) / 3.5, 20);
                if (Kit.alive(c) && Kit.hasChampion(c) && c.getWorld().equals(at.getWorld())
                        && Kit.flatDistance(c.getLocation(), at) <= radius && System.currentTimeMillis() >= hiddenAgainAt)
                    Stealth.invisible(c, 5);
            });
        }
        /** Change l'énergie max sans toucher à l'énergie actuelle, puis en rend {@code gain}. */
        private void resize(ResourceSystem energy, double max, double gain) {
            double cur = energy.getCurrent();
            energy.addMaxResource(max);
            energy.setCurrent(cur + gain);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fumée pendant %.1f s : Akali y est invisible (attaquer ou lancer un sort la révèle brièvement). +100 d'énergie et accélération.",
                    Kit.at(getLevel(), 5, 5.5, 6, 6.5, 7));
        }
    }

    class E extends BaseAbility {
        private final Recast mark = new Recast();
        private LivingEntity target;
        private long flyingUntil = 0;
        private List<Display> star = new ArrayList<>(); // shuriken planté dans la cible
        E() {
            super("e_akali", "Lancer acrobatique", Material.NETHER_STAR, AbilitySlot.E,
                    new double[]{16, 14.5, 13, 11.5, 10}, 8.25, 0, DamageType.MAGICAL);
            resourceCost = 30;
            previewLine(8.25, 1.2);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 21, 42, 63, 84, 105) + 0.30 * s.getFinalAD() + 0.33 * s.getFinalAP(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 49, 98, 147, 196, 245) + 0.70 * s.getFinalAD() + 0.77 * s.getFinalAP(); }
        private void finish(Player c, ChampionStats s) { Fx.clear(star); clearCostOverride(); triggerCooldown(c, s); }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (mark.active()) {
                if (!Kit.alive(target) || fr.lolmc.util.Untargetable.is(target)) { cancelCast(); return; }
                mark.close(); clearCostOverride();
                Fx.clear(star);
                Fx.trail(c, Material.LIME_STAINED_GLASS, 20);
                double dmg = second(s);
                LivingEntity e = target;
                Kit.dashTo(c, e, 15, () -> { Kit.magic(c, e, dmg); Fx.cut(e, Material.LIME_CONCRETE, 3); });
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
                return;
            }
            if (System.currentTimeMillis() < flyingUntil) { cancelCast(); return; }
            flyingUntil = System.currentTimeMillis() + 700;
            deferCooldown();
            target = null;
            double dmg = first(s);
            Kit.shot(c, 8.25, 0.6, 18, false, Material.NETHER_STAR, e -> {
                target = e; // avant les dégâts : la cible peut mourir du coup
                Kit.magic(c, e, dmg);
                if (!Kit.alive(e)) { target = null; return; }
                Kit.reveal(c, e, 60);
                Fx.clear(star);
                star = Fx.itemOn(e, Material.NETHER_STAR, 2.7, 0.8, 60);
                overrideCost(0);
                mark.open(60, () -> finish(c, s));
                Kit.msg(c, "🎯 Marquée : relance pour foncer dessus", NamedTextColor.GREEN);
            }, null);
            Kit.later(13, () -> { if (target == null) finish(c, s); }); // raté
            Vector back = Kit.facing(c).multiply(-4);
            Fx.trail(c, Material.LIME_STAINED_GLASS, 8);
            if (!Kit.immobilized(c)) Kit.dash(c, c.getLocation().add(back), 12, null);
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Saut arrière et shuriken : %.0f dégâts magiques et marque 3 s. Relance : fonce sur la cible marquée, %.0f dégâts magiques.", first(s), second(s));
        }
    }

    class R extends BaseAbility {
        private final Recast second = new Recast();
        private long start;
        private List<Display> blade = new ArrayList<>(); // second assaut disponible
        R() {
            super("r_akali", "Maîtrise absolue", Material.NETHERITE_SWORD, AbilitySlot.R,
                    new double[]{120, 90, 60}, 6.75, 0, DamageType.MAGICAL);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 110, 220, 330) + 0.50 * s.getBonusAD() + 0.30 * s.getFinalAP(); }
        private double last(ChampionStats s) { return Kit.at(getLevel(), 70, 140, 210) + 0.30 * s.getFinalAP(); }
        /** La recharge compte depuis le premier lancer. */
        private void finish(Player c, ChampionStats s) {
            Fx.clear(blade);
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (second.active()) {
                double wait = 2.5 - (System.currentTimeMillis() - start) / 1000.0;
                if (wait > 0) { cancelCast(); Kit.msg(c, String.format("⏳ Second assaut dans %.1fs", wait), NamedTextColor.GRAY); return; }
                second.close();
                deferCooldown();
                finish(c, s);
                double dmg = last(s);
                // Trait d'exécution rouge sur toute la ligne, puis entailles sur chaque touché
                Fx.beam(c.getLocation().add(0, 1, 0), Kit.facing(c), 8, 0.7, Material.RED_CONCRETE, Material.RED_STAINED_GLASS, 14);
                Fx.trail(c, Material.RED_STAINED_GLASS, 8);
                Kit.dashThrough(c, Kit.facing(c), 8, 30, 1.1, e -> {
                    Kit.magic(c, e, dmg * (1 + 2 * (1 - Kit.hpRatio(e))));
                    Fx.cut(e, Material.REDSTONE_BLOCK, 4);
                    Fx.slash(e.getLocation().add(0, 1, 0), Kit.facing(c), 1.9, 300, Material.RED_STAINED_GLASS);
                    return false;
                }, null);
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 1.4f);
                return;
            }
            Player target = Kit.aimedChampion(c, 7.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            start = System.currentTimeMillis();
            deferCooldown();
            second.open(200, () -> finish(c, s));
            long cast = start;
            Kit.later(50, () -> { // prête à être relancée
                if (!second.active() || start != cast || !Kit.alive(c)) return;
                blade = Fx.itemOn(c, Material.NETHERITE_SWORD, 3.3, 0.8, 150);
                Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 0.8f, 0.8f);
            });
            Fx.trail(c, Material.LIME_STAINED_GLASS, 14);
            double dmg = first(s), dist = Math.max(7.5, Kit.flatDistance(c.getLocation(), target.getLocation()) + 1.5);
            Kit.dashThrough(c, Kit.toward(c.getLocation(), target.getLocation()), dist, 15, 1.1, e -> {
                Kit.magic(c, e, dmg);
                Fx.cut(e, Material.LIME_CONCRETE, 2);
                Fx.slash(e.getLocation().add(0, 1, 0), Kit.facing(c), 1.8, 240, Material.LIME_STAINED_GLASS);
                return false;
            }, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce à travers un champion : %.0f dégâts magiques. Relance après 2,5 s : ruée de %.0f à %.0f dégâts magiques selon les PV manquants.",
                    first(s), last(s), 3 * last(s));
        }
    }
}
