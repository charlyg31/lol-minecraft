package fr.lolmc.champion.impl.support;

import java.util.ArrayList;
import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.MobCombat;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Rell, valeurs du wiki LoL. À cheval ou en armure, le W change de forme. */
public final class Rell extends BaseChampion {

    // Mise en pièces : résistances volées à chaque cible, 5 cumuls, 5 s
    private static final class Theft {
        ChampionStats victim; double armor, mr; // par cumul, d'après les résistances au premier coup
        int stacks = 0; BukkitTask expiry;
    }
    private final Map<UUID, Theft> thefts = new HashMap<>();

    private boolean dismounted = false;
    private BaseAbility crashDown, mountUp;              // les deux formes du W, chacune sa recharge
    private double armorForm = 0, mrForm = 0, mountSpeed = 0;
    private double crashShield = 0;
    private BukkitTask chargeRange;                      // portée bonus de l'attaque « à cheval »
    private long tiltUntil = 0;                          // Joute endiablée : prochain coup explosif
    private List<Display> tiltMark = new ArrayList<>();

    private static final List<Fx.Part> LANCE = List.of( // lance de 5,2 blocs, pointe vers l'avant
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 2.0, 0.2, 0.2, 4.0), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.7, 0.8, 0.8, 0.16),
            new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, 0, 1.3, 0.55, 0.55, 1.0), new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, 0, 2.3, 0.38, 0.38, 1.0),
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 4.2, 0.5, 0.12, 0.8), new Fx.Part(Material.IRON_BLOCK, 0, 0, 4.85, 0.22, 0.1, 0.7));
    private static final List<Fx.Part> LANE = List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.06, 2.6, 1.5, 0.04, 5.2));
    private static final List<Fx.Part> STEED = List.of( // destrier de fer
            new Fx.Part(Material.POLISHED_DEEPSLATE, 0, 1.0, 0, 0.75, 0.75, 1.7), new Fx.Part(Material.IRON_BLOCK, 0, 1.55, 0.95, 0.4, 0.95, 0.45, 0.5),
            new Fx.Part(Material.IRON_BLOCK, 0, 1.95, 1.4, 0.36, 0.38, 0.75, 0.3), new Fx.Part(Material.RED_CONCRETE, 0, 1.75, 0.68, 0.12, 0.9, 0.2, 0.5),
            new Fx.Part(Material.GOLD_BLOCK, 0, 1.2, 0.9, 0.82, 0.45, 0.12), new Fx.Part(Material.GOLD_BLOCK, 0, 1.4, 0, 0.8, 0.1, 0.7),
            new Fx.Part(Material.POLISHED_DEEPSLATE, 0.27, 0.35, 0.65, 0.2, 0.75, 0.2, -0.3), new Fx.Part(Material.POLISHED_DEEPSLATE, -0.27, 0.35, 0.65, 0.2, 0.75, 0.2, 0.3),
            new Fx.Part(Material.POLISHED_DEEPSLATE, 0.27, 0.35, -0.65, 0.2, 0.75, 0.2, 0.3), new Fx.Part(Material.POLISHED_DEEPSLATE, -0.27, 0.35, -0.65, 0.2, 0.75, 0.2, -0.3),
            new Fx.Part(Material.RED_CONCRETE, 0, 1.0, -1.0, 0.15, 0.7, 0.2, 0.4));
    private static final List<Fx.Part> MAGNET = List.of( // aimant en fer à cheval, pôles vers le bas
            new Fx.Part(Material.RED_CONCRETE, 0, 1.2, 0, 1.7, 0.5, 0.5), new Fx.Part(Material.RED_CONCRETE, 0.6, 0.7, 0, 0.5, 0.7, 0.5),
            new Fx.Part(Material.RED_CONCRETE, -0.6, 0.7, 0, 0.5, 0.7, 0.5), new Fx.Part(Material.IRON_BLOCK, 0.6, 0.2, 0, 0.5, 0.35, 0.5),
            new Fx.Part(Material.IRON_BLOCK, -0.6, 0.2, 0, 0.5, 0.35, 0.5));

    public Rell() {
        super("rell", "Rell", ChampionRole.SUPPORT,
                new ChampionStats(620, 55, 0, 30, 28, 0.625, 0, 315, 1.75, 7.5));
        getStats().setGrowthStats(104, 3, 4, 1.8, 0.02, 0.85);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new CrashDown()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 320, 40, 7, 0.7);
    }

    @Override public void onTick(Player c) {
        // À cheval : vitesse bonus (15 tant que le W n'est pas appris)
        int w = Kit.rank(c, 2);
        double speed = dismounted ? 0 : w == 0 ? 15 : Kit.at(w, 20, 25, 30, 35, 40);
        if (speed != mountSpeed) { getStats().addBonusMoveSpeed(speed - mountSpeed); mountSpeed = speed; }
    }

    @Override public void onDeath(Player c, Player killer) {
        tiltUntil = 0;
        Fx.clear(tiltMark);
        if (dismounted) { mount(c); mountUp.resetCooldown(c); }
        dropShield();
        endChargeRange();
    }

    // ── Passif ──
    private void shatter(Player c, LivingEntity t) {
        if (Kit.isMinion(t) || !Kit.alive(t)) return;
        Theft th = thefts.get(t.getUniqueId());
        if (th == null) {
            th = new Theft();
            double floor = Kit.byLevel(c, 1.5, 3), armor, mr;
            if (t instanceof Player p && Kit.hasChampion(p)) {
                th.victim = Kit.stats(p);
                armor = th.victim.getFinalArmor(); mr = th.victim.getFinalMagicResist();
            } else { armor = MobCombat.getArmor(t); mr = MobCombat.getMR(t); }
            th.armor = Math.max(floor, armor * 0.03);
            th.mr = Math.max(floor, mr * 0.03);
            thefts.put(t.getUniqueId(), th);
        }
        if (th.stacks < 5) { th.stacks++; steal(th, 1); }
        if (th.expiry != null) th.expiry.cancel();
        Theft mine = th;
        th.expiry = Kit.later(100, () -> { thefts.remove(t.getUniqueId(), mine); steal(mine, -mine.stacks); });
    }
    private void steal(Theft th, int stacks) {
        getStats().addBonusArmor(th.armor * stacks); getStats().addBonusMR(th.mr * stacks);
        if (th.victim != null) { th.victim.addBonusArmor(-th.armor * stacks); th.victim.addBonusMR(-th.mr * stacks); }
    }

    // ── Changement de forme ──
    private void dismount(Player c) {
        if (dismounted) return;
        dismounted = true;
        ChampionStats s = getStats();
        armorForm = s.getFinalArmor() * 0.15; mrForm = s.getFinalMagicResist() * 0.15;
        s.addBonusArmor(armorForm); s.addBonusMR(mrForm); s.addBonusAttackSpeed(0.20);
        setAutoAttackRange(getAutoAttackRange() + 0.75);
        crashDown = getAbility(2);
        if (mountUp == null) mountUp = new MountUp();
        swapW(c, mountUp);
    }
    private void mount(Player c) {
        if (!dismounted) return;
        dismounted = false;
        ChampionStats s = getStats();
        s.addBonusArmor(-armorForm); s.addBonusMR(-mrForm); s.addBonusAttackSpeed(-0.20);
        setAutoAttackRange(getAutoAttackRange() - 0.75);
        dropShield();
        swapW(c, crashDown);
    }
    private void swapW(Player c, BaseAbility next) {
        next.setLevel(Math.max(1, getLevelSystem().getAbilityRank(2)));
        setAbility(2, next);
        refreshSlot(c, 2);
    }
    private void dropShield() {
        if (crashShield > 0) { getStats().addShield(-crashShield); crashShield = 0; }
    }
    private void endChargeRange() {
        if (chargeRange == null) return;
        chargeRange.cancel(); chargeRange = null;
        setAutoAttackRange(getAutoAttackRange() - 1);
    }

    /** Joute endiablée : l'attaque ou la Frappe dislocatrice explose sur la cible. */
    private void explode(Player c, LivingEntity t) {
        if (System.currentTimeMillis() >= tiltUntil) return;
        tiltUntil = 0;
        Fx.clear(tiltMark);
        double pct = ((E) getAbility(3)).pct(getStats());
        Fx.explode(t.getLocation(), 3, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
        Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
        for (LivingEntity e : Kit.enemies(c, t.getLocation(), 3)) {
            double dmg = pct * Kit.maxHp(e);
            Kit.magic(c, e, Kit.isChampion(e) ? dmg : Math.min(Kit.byLevel(c, 150, 300), dmg));
            shatter(c, e);
        }
    }

    class AA extends BasicAttackAbility {
        AA() { super("rell", Material.IRON_SPEAR, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Kit.magic(c, t, 0.05 * (s.getFinalArmor() + s.getFinalMagicResist()));
            shatter(c, t);
            explode(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_rell", "Frappe dislocatrice", Material.TRIDENT, AbilitySlot.Q,
                    new double[]{11, 10.5, 10, 9.5, 9}, 5.2, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(5.2, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Kit.dash(c, c.getLocation().add(dir), 5, null);
            // 0,4 s d'élan : le couloir est tracé au sol, la lance recule puis jaillit
            double yaw = c.getLocation().setDirection(dir).getYaw();
            Fx.Model lane = Fx.model(c.getLocation(), yaw, 1, 9, LANE), lance = Fx.model(c.getLocation().add(0, 1, 0), yaw, 0.45, 18, LANCE);
            Kit.repeat(0, 1, 8, i -> {
                if (!Kit.alive(c)) { lane.remove(); lance.remove(); return; }
                lane.move(c.getLocation());
                lance.move(c.getLocation().add(0, 1, 0).subtract(dir.clone().multiply(0.12 * i)));
            });
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                lance.move(from.clone().add(0, 1, 0));
                lance.pose(yaw, 0, 1, 2);
                Kit.later(6, () -> lance.pose(yaw, 0, 0.05, 3));
                Fx.thrust(from.clone().add(0, 1, 0), dir, 5.2, 1.5, Material.YELLOW_STAINED_GLASS);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.6f);
                LivingEntity first = null;
                for (LivingEntity e : Kit.inLine(c, from, dir, 5.2, 0.75)) {
                    if (e instanceof Player p && Kit.hasChampion(p)) Kit.stats(p).reduceShield(1); // brise les boucliers
                    Kit.magic(c, e, dmg);
                    Kit.stun(e, 13);
                    Fx.scatter(e.getLocation().add(0, 0.8, 0), 1, Material.IRON_BLOCK, 5);
                    shatter(c, e);
                    if (first == null || !Kit.isChampion(first) && Kit.isChampion(e)) first = e;
                }
                if (first != null) explode(c, first);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de lance en ligne : brise les boucliers, %.0f dégâts magiques et étourdit 0,65 s.", dmg(s));
        }
    }

    /** W à cheval : saut, bouclier, puis combat en armure. */
    class CrashDown extends BaseAbility {
        CrashDown() {
            super("w_rell", "Ferromancie : Descendre en piqué", Material.ANVIL, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 4, 1.8, DamageType.MAGICAL);
            resourceCost = 40;
            previewCircle(4, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.60 * s.getFinalAP(); }
        private double shield() { return Kit.at(getLevel(), 20, 40, 60, 80, 100) + 0.11 * getHPSystem().getMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), shield = shield() * (1 + s.getHealShieldPower());
            Location aim = Kit.ground(c, 4);
            Vector dir = Kit.flatDistance(c.getLocation(), aim) < 0.2 ? Kit.facing(c) : Kit.toward(c.getLocation(), aim);
            double dist = Math.clamp(Kit.flatDistance(c.getLocation(), aim), 1, 4);
            dropShield();
            s.addShield(shield); // tient jusqu'à être brisé ou à la remontée en selle
            crashShield = shield;
            Kit.sound(c, Sound.ENTITY_HORSE_JUMP, 1f, 0.7f);
            Location land = c.getLocation().add(dir.clone().multiply(dist));
            Kit.ring(land, 1.8, Material.YELLOW_STAINED_GLASS, 13); // zone d'atterrissage, puis glissade
            Fx.disc(land, 1.8, Material.YELLOW_STAINED_GLASS, 13);
            Fx.crack(land, dir, 3.2, Material.YELLOW_STAINED_GLASS, 10);
            Fx.shield(c, Material.LIGHT_GRAY_STAINED_GLASS, 30);
            Fx.Model steed = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 20, STEED); // le destrier bondit avec elle
            Kit.repeat(0, 1, 13, i -> {
                if (!Kit.alive(c)) { steed.remove(); return; }
                steed.move(c.getLocation().add(0, 1.8 * Math.sin(Math.PI * (i + 1) / 13), 0));
            });
            Kit.dash(c, c.getLocation().add(dir.clone().multiply(dist)), dist / 0.625, () -> {
                steed.remove(); // il se disloque et devient l'armure
                if (!Kit.alive(c)) return;
                dismount(c);
                Fx.explode(c.getLocation(), 1.8, Material.LIGHT_GRAY_STAINED_GLASS, Material.IRON_BLOCK);
                Fx.spikes(c.getLocation(), 1.6, 8, Material.IRON_BLOCK, 8);
                Fx.trail(c, Material.IRON_BLOCK, 10);
                Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 1f, 0.7f);
                java.util.Set<UUID> struck = new java.util.HashSet<>();
                java.util.function.Consumer<LivingEntity> hit = e -> {
                    if (!struck.add(e.getUniqueId())) return;
                    Kit.magic(c, e, dmg);
                    Kit.knockup(e, 8);
                    Kit.stun(e, 16);
                    shatter(c, e);
                };
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 1.8)) hit.accept(e);
                Kit.dashThrough(c, dir, 3.2, 6.4, 0.9, e -> { hit.accept(e); return false; }, null); // glissade
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("À cheval : +%.0f de vitesse. Actif : saute, gagne un bouclier de %.0f, %.0f dégâts magiques et étourdit 0,8 s, puis combat en armure (+15%% d'armure et de RM, +20%% de vitesse d'attaque, portée accrue).",
                    Kit.at(getLevel(), 20, 25, 30, 35, 40), shield(), dmg(s));
        }
    }

    /** W en armure : remonte en selle et charge avec la prochaine attaque. */
    class MountUp extends BaseAbility {
        MountUp() {
            super("w2_rell", "Ferromancie : Monter à cheval", Material.SADDLE, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 0, 0, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 25, 40, 55, 70) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            mount(c);
            Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 16, STEED).ride(c, 1, 14); // le destrier se reforme sous elle
            Fx.rise(c, Material.IRON_BLOCK, 10);
            Fx.trail(c, Material.LIGHT_GRAY_STAINED_GLASS, 20);
            Kit.speedDecaying(c, 0.30, 40);
            endChargeRange();
            setAutoAttackRange(getAutoAttackRange() + 1);
            chargeRange = Kit.later(70, Rell.this::endChargeRange);
            EmpoweredAttack.arm(c, 3500, (a, target, normal) -> {
                endChargeRange();
                Vector over = Kit.toward(target.getLocation(), a.getLocation());
                Fx.trail(a, Material.IRON_BLOCK, 8);
                Fx.explode(target.getLocation(), 1.3, Material.LIGHT_GRAY_STAINED_GLASS, Material.GOLD_BLOCK);
                Kit.dashTo(a, target, 20, null);
                Kit.magic(a, target, dmg);
                Kit.push(target, over, 1.5, 3.75, null); // projetée par-dessus Rell
                Kit.stun(target, 12);
                Kit.sound(a, Sound.ENTITY_HORSE_ANGRY, 1f, 0.8f);
                return false;
            });
            Kit.sound(c, Sound.ENTITY_HORSE_ARMOR, 1f, 0.8f);
            Kit.msg(c, "🐎 En selle : prochaine attaque renforcée (3,5 s)", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Remonte en selle : +30%% de vitesse (dégressif, 2 s). La prochaine attaque charge : +%.0f dégâts magiques, étourdit 0,6 s et projette la cible.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_rell", "Joute endiablée", Material.GOLDEN_HORSE_ARMOR, AbilitySlot.E,
                    new double[]{14, 13, 12, 11, 10}, 12, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        double pct(ChampionStats s) {
            return Kit.at(getLevel(), 0.05, 0.055, 0.06, 0.065, 0.07) + 0.03 * s.getFinalAP() / 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 12);
            tiltUntil = System.currentTimeMillis() + 5000;
            Fx.clear(tiltMark);
            tiltMark = Fx.itemOn(c, Material.GOLDEN_HORSE_ARMOR, 2.7, 0.8, 100); // coup explosif prêt
            Fx.rise(c, Material.GOLD_BLOCK, 8);
            if (ally != null) {
                Fx.link(c, ally, Material.YELLOW_STAINED_GLASS, 0.2, 16);
                Fx.rise(ally, Material.GOLD_BLOCK, 8);
            }
            Kit.repeat(0, 5, 12, i -> {
                boost(c, ally);
                if (ally != null) boost(ally, c);
            });
            if (ally != null) Kit.msg(ally, "🐎 Joute endiablée de Rell !", NamedTextColor.GOLD);
            Kit.msg(c, "🐎 Prochain coup explosif (5 s)", NamedTextColor.GOLD);
            Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 1f, 1.2f);
        }
        /** +15 % de vitesse, doublée face au partenaire ou à un champion ennemi visible. */
        private void boost(Player p, Player partner) {
            if (!Kit.alive(p) || !Kit.hasChampion(p)) return;
            Vector look = Kit.facing(p);
            boolean facing = partner != null && Kit.alive(partner) && partner.getWorld().equals(p.getWorld())
                    && look.dot(Kit.toward(p.getLocation(), partner.getLocation())) > 0.5;
            if (!facing) for (Player e : Kit.enemyChampions(p, p.getLocation(), 16))
                if (p.canSee(e) && look.dot(Kit.toward(p.getLocation(), e.getLocation())) > 0.5) { facing = true; break; }
            Kit.speed(p, facing ? 0.30 : 0.15, 5);
            if (!fr.lolmc.champion.kit.Stealth.is(p)) Fx.trail(p, facing ? Material.GOLD_BLOCK : Material.YELLOW_STAINED_GLASS, 5);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rell et l'allié visé gagnent 15%% de vitesse pendant 3 s (30%% l'un vers l'autre ou vers un champion ennemi). Sa prochaine attaque ou Frappe dislocatrice (5 s) explose : %.1f%% des PV max en dégâts magiques.", pct(s) * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_rell", "Tempête magnétique", Material.LODESTONE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 4.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 1.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = dmg(s) / 8;
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.5f);
            // L'aimant se dresse au-dessus d'elle pendant tout le sort
            Fx.Model magnet = Fx.model(c.getLocation().add(0, 2.4, 0), 0, 0.2, 48, MAGNET);
            magnet.pose(90, 0, 1.2, 5);
            Kit.repeat(0, 1, 46, i -> {
                if (!Kit.alive(c) || i == 45) { magnet.remove(); return; }
                magnet.move(c.getLocation().add(0, 2.4, 0));
                if (i >= 6 && i % 4 == 0) magnet.pose(90 + 15 * i, 0, 1.2, 4);
            });
            Kit.ring(c.getLocation(), 4.5, Material.RED_STAINED_GLASS, 6);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                int links = 0;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4.5)) {
                    if (links++ < 6) Fx.link(e, c, Material.RED_STAINED_GLASS, 0.18, 14); // champ magnétique
                    if (Kit.flatDistance(e.getLocation(), c.getLocation()) > 2.25) Kit.pull(e, c.getLocation(), 2.25, 12);
                    shatter(c, e);
                }
                Fx.wave(c.getLocation(), 4.5, Material.LIGHT_GRAY_STAINED_GLASS, 8);
                Fx.ringOn(c, 4.5, Material.IRON_BLOCK, 40);
                Fx.orbit(c, Material.IRON_INGOT, 6, 2.25, 40); // ferraille aspirée
                Fx.orbit(c, Material.IRON_BLOCK, 7, 4, 40);
                Kit.aura(c, 4.5, 40, 5, null, hit -> {
                    var cc = fr.lolmc.LolPlugin.getInstance().getCCManager();
                    for (LivingEntity e : hit) {
                        Kit.magic(c, e, tick);
                        // Attraction continue : la cible peut encore agir
                        if (cc.isCcImmune(e) || Kit.isEpic(e) || Kit.flatDistance(e.getLocation(), c.getLocation()) < 1.5) continue;
                        e.setVelocity(Kit.toward(e.getLocation(), c.getLocation()).multiply(0.25).setY(e.getVelocity().getY()));
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attire violemment les ennemis proches puis les entraîne vers Rell pendant 2 s : %.0f dégâts magiques au total.", dmg(s));
        }
    }
}
