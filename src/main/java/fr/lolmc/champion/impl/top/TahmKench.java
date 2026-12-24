package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.bukkit.entity.Display;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tahm Kench, valeurs du wiki LoL. */
public final class TahmKench extends BaseChampion {

    // Passif Goût acquis : dégâts bonus et cumuls sur les champions (3 : la langue étourdit, Dévoration possible)
    private final Stacks taste = new Stacks(3, 5000);
    private final Map<UUID, List<Display>> ripe = new HashMap<>(); // marque des cibles à 3 cumuls
    // Peau épaisse : PV gris accumulés
    private double grey = 0;
    private long lastDamage = 0;

    public TahmKench() {
        super("tahmkench", "Tahm Kench", ChampionRole.TOP,
                new ChampionStats(640, 56, 0, 39, 32, 0.658, 0, 335, 1.75, 6.5));
        getStats().setGrowthStats(103, 3.2, 4.7, 2.05, 0.025, 0.55);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 325, 50, 8, 1);
    }

    private void addTaste(LivingEntity t) {
        boolean full = taste.add(t) >= 3;
        unmark(t);
        if (full && Kit.alive(t)) ripe.put(t.getUniqueId(), Fx.itemOn(t, Material.SLIME_BALL, 2.7, 0.7, 100));
    }
    private void eatTaste(LivingEntity t) { taste.consume(t); unmark(t); }
    private void unmark(LivingEntity t) { var old = ripe.remove(t.getUniqueId()); if (old != null) Fx.clear(old); }

    /** PV bonus, objets compris. */
    private double bonusHp() { return Math.max(0, getHPSystem().getMaxHP() - 640 - getStats().growthAt(103)); }

    private double tasteDamage() {
        double hp = bonusHp();
        return 5 + 55 * (getStats().getChampionLevel() - 1) / 17.0 + 0.04 * hp + getStats().getFinalAP() * 0.0125 * hp / 100;
    }

    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        lastDamage = System.currentTimeMillis();
        int rank = Kit.rank(self, 3);
        if (rank <= 0) return;
        double pct = Kit.enemyChampions(self, self.getLocation(), 24).stream().filter(p -> Kit.alive(p) && self.canSee(p)).count() >= 2
                ? Kit.at(rank, 0.42, 0.44, 0.46, 0.48, 0.50) : Kit.at(rank, 0.15, 0.23, 0.31, 0.39, 0.47);
        grey = Math.min(3 * Kit.maxHp(self), grey + taken * pct);
    }

    @Override public void onTick(Player self) {
        if (grey <= 0 || System.currentTimeMillis() - lastDamage < 4000 || getAbility(3).isOnCooldown(self)) return;
        double part = Math.min(grey, 0.10 * Kit.maxHp(self));
        grey -= part;
        Kit.heal(self, self, part * Kit.byLevel(self, 0.60, 1.0));
    }

    @Override public void onDeath(Player self, Player killer) {
        grey = 0; taste.clear();
        ripe.values().forEach(Fx::clear); ripe.clear();
        if (getAbility(4) instanceof R r) r.release(self, false);
    }

    /** Neutralisation : la ténacité ne la raccourcit pas. */
    private static void suppress(Player t, int ticks) {
        Kit.stun(t, (int) Math.ceil(ticks / (1 - Kit.stats(t).getFinalTenacity())));
    }

    class AA extends BasicAttackAbility {
        AA() { super("tahmkench", Material.COD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Kit.magic(c, t, tasteDamage());
            if (Kit.isChampion(t)) addTaste(t);
        }
    }

    /** Langue tendue entre la bouche et sa pointe : elle file avec le sort, puis se rétracte. */
    private static final class Tongue {
        private final BlockDisplay tip;
        private final Fx.Model bulb;
        private final BukkitTask flight;
        private Location at;
        Tongue(Player c) {
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            at = from.clone();
            tip = Kit.display(from.clone().subtract(0, 1, 0), Material.PINK_CONCRETE, 0.02f, 0.02f);
            bulb = Fx.model(from, from.getYaw(), 1, 24, List.of(new Fx.Part(Material.PINK_CONCRETE, 0, 0, 0, 0.8, 0.35, 0.8),
                    new Fx.Part(Material.MAGENTA_CONCRETE, 0, 0.05, 0.35, 0.55, 0.4, 0.4)));
            Fx.link(c, tip, Material.PINK_CONCRETE, 0.35, 24);
            flight = Kit.repeat(0, 1, 7, i -> place(from.clone().add(dir.clone().multiply(Math.min(9, 1.4 * (i + 1))))));
            Kit.later(24, tip::remove);
        }
        private void place(Location l) { at = l; if (tip.isValid()) tip.teleport(l.clone().subtract(0, 1, 0)); bulb.move(l); }
        void retract(Player c) {
            flight.cancel();
            Location far = at.clone();
            Kit.repeat(1, 1, 5, i -> {
                if (i == 4 || !c.isOnline() || !c.getWorld().equals(far.getWorld())) { tip.remove(); bulb.remove(); return; }
                Vector back = c.getEyeLocation().toVector().subtract(far.toVector());
                place(far.clone().add(back.multiply((i + 1) / 4.0)));
            });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_tahmkench", "Coup de langue", Material.PINK_DYE, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 46, 42, 38, 34};
            previewLine(9, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 120, 165, 210, 255) + s.getFinalAP() + tasteDamage(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int rank = getLevel();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Tongue tongue = new Tongue(c);
                Kit.shot(c, 9, 0.7, 28, false, null, e -> {
                    boolean champion = Kit.isChampion(e), full = taste.isMax(e);
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.50, 40);
                    if (!champion) return;
                    Kit.heal(c, c, Kit.at(rank, 10, 20, 30, 40, 50) + Kit.at(rank, 0.05, 0.055, 0.06, 0.065, 0.07) * Kit.missingHp(c));
                    if (full) { eatTaste(e); Kit.stun(e, 30); Fx.icon(e, Material.SLIME_BALL, 30); } else addTaste(e);
                }, (hits, at) -> tongue.retract(c));
                Kit.sound(c, Sound.ENTITY_FROG_TONGUE, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Le premier ennemi subit %.0f dégâts magiques et est ralenti de 50%% (2 s). Sur un champion : soigne ; avec 3 cumuls du passif : étourdit 1,5 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_tahmkench", "Plongée abyssale", Material.HEART_OF_THE_SEA, AbilitySlot.W,
                    new double[]{21, 20, 19, 18, 17}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 75, 90, 105, 120};
            previewCircle(12, 2.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 135, 170, 205, 240) + 1.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location dest = Kit.ground(c, Kit.at(getLevel(), 10, 10.5, 11, 11.5, 12));
            double dmg = dmg(s), cost = getResourceCost(), refund = Kit.at(getLevel(), 0.40, 0.425, 0.45, 0.475, 0.50);
            deferCooldown();
            BlockDisplay mark = Kit.display(dest, Material.BLUE_STAINED_GLASS, 1.4f, 0.06f); // lui et ses alliés savent tout de suite où
            mark.setVisibleByDefault(false);
            for (Player p : Kit.allies(c, c.getLocation(), 1e6, true)) p.showEntity(LolPlugin.getInstance(), mark);
            Kit.later(30, mark::remove);
            Fx.tornado(c.getLocation(), 1.4, 1.2, Material.BLUE_STAINED_GLASS, 27);
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1f, 0.6f);
            Kit.channel(c, 27, 5, true, i -> {
                if (i != 3) return; // les ennemis voient la zone après 0,75 s
                Kit.ring(dest, 2.75, Material.BLUE_STAINED_GLASS, 15);
                Fx.disc(dest, 2.75, Material.LIGHT_BLUE_STAINED_GLASS, 15);
            }, done -> {
                triggerCooldown(c, s);
                if (!done) return;
                Kit.burst(c.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, 1.2);
                Kit.later(3, () -> {
                    if (!Kit.alive(c)) return;
                    Kit.blinkTo(c, dest);
                    Fx.explode(dest, 2.75, Material.LIGHT_BLUE_STAINED_GLASS, Material.PRISMARINE);
                    Fx.pillar(dest, 2.4, 5, Material.BLUE_STAINED_GLASS, 16);
                    Kit.sound(c, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.6f);
                    boolean champion = false;
                    for (var e : Kit.enemies(c, dest, 2.75)) {
                        champion |= Kit.isChampion(e);
                        Kit.magic(c, e, dmg);
                        Kit.knockup(e, 20);
                    }
                    if (champion) { Kit.resource(c, 0.40 * cost); reduceCooldown(c, getCurrentCooldown(s) * refund); }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1,35 s, plonge et ressurgit au point visé : %.0f dégâts magiques et projection de 1 s. Toucher un champion rend 40%% du mana et une partie de la recharge.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_tahmkench", "Peau épaisse", Material.TURTLE_SCUTE, AbilitySlot.E,
                    new double[]{3, 3, 3, 3, 3}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (grey < 1) { cancelCast(); Kit.msg(c, "Aucun PV gris", NamedTextColor.GRAY); return; }
            Kit.shield(c, c, grey, 50);
            Fx.shield(c, Material.GREEN_STAINED_GLASS, 50);
            Fx.rise(c, Material.LIGHT_GRAY_STAINED_GLASS, 8);
            Kit.msg(c, String.format("Bouclier de %.0f", grey), NamedTextColor.AQUA);
            grey = 0;
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_TURTLE, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.0f%% des dégâts subis deviennent des PV gris (davantage face à 2 champions), rendus en soin après 4 s sans dégâts. Actif : les PV gris deviennent un bouclier de 2,5 s.",
                    Kit.at(getLevel(), 15, 23, 31, 39, 47));
        }
    }

    class R extends BaseAbility {
        private Player held;
        private boolean enemy;
        private long since;
        private BukkitTask carry;
        private double shield;
        private List<Display> belly = new java.util.ArrayList<>();
        R() {
            super("r_tahmkench", "Dévoration", Material.PUFFERFISH, AbilitySlot.R,
                    new double[]{120, 100, 80}, 2.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double shieldValue(ChampionStats s) { return Kit.at(getLevel(), 650, 800, 950) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (held != null) {
                if (System.currentTimeMillis() - since < 1000) { cancelCast(); return; }
                deferCooldown();
                release(c, true);
                return;
            }
            Player foe = Kit.aimedChampion(c, 3.15);
            if (foe != null && (!taste.isMax(foe) || LolPlugin.getInstance().getCCManager().isCcImmune(foe))) foe = null;
            Player prey = foe != null ? foe : Kit.aimedAlly(c, 3.15);
            if (prey == null) { cancelCast(); Kit.msg(c, "Vise un allié, ou un ennemi avec 3 cumuls", NamedTextColor.GRAY); return; }
            deferCooldown(); overrideCost(0);
            held = prey; enemy = foe != null; since = System.currentTimeMillis();
            jaws(c, prey);
            belly = Fx.itemOn(c, Material.PUFFERFISH, 2.75, 0.9, 60);
            if (enemy) { eatTaste(prey); Kit.slow(c, 0.40, 60); }
            else {
                Kit.speed(c, 0.60, 60);
                shield = shieldValue(s) * (1 + s.getHealShieldPower());
                for (int i = 0; i * 50 < shield; i++) Kit.stats(prey).addShield(part(i));
            }
            suppress(prey, 60);
            Kit.sound(c, Sound.ENTITY_GENERIC_EAT, 1f, 0.5f);
            carry = Kit.repeat(0, 1, 60, i -> {
                if (held == null) return;
                if (!Kit.alive(c) || !Kit.alive(prey) || !c.getWorld().equals(prey.getWorld())) { release(c, false); return; }
                if (i >= 59 || !enemy && i > 10 && prey.isSneaking()) { release(c, true); return; } // un allié sort en s'accroupissant
                Kit.untargetable(prey, 2);
                Location in = c.getLocation();
                in.setYaw(prey.getLocation().getYaw()); in.setPitch(prey.getLocation().getPitch());
                prey.teleport(in);
            });
        }
        /** Gueule géante qui se referme sur la proie. */
        private void jaws(Player c, Player prey) {
            Vector dir = Kit.toward(c.getLocation(), prey.getLocation());
            Location hinge = prey.getLocation().subtract(dir.clone().multiply(1.3)).add(0, 0.9, 0);
            float yaw = hinge.clone().setDirection(dir).getYaw();
            for (int side : new int[]{1, -1}) { // mâchoire du haut, puis du bas
                Fx.Model jaw = Fx.model(hinge, yaw, 1, 12, List.of(
                        new Fx.Part(Material.GREEN_CONCRETE, 0, 0.55 * side, 1.2, 2.2, 0.5, 2.4), new Fx.Part(Material.PINK_CONCRETE, 0, 0.27 * side, 1.15, 1.9, 0.1, 2.1),
                        new Fx.Part(Material.BONE_BLOCK, 0.8, 0.1 * side, 2.1, 0.22, 0.4, 0.22), new Fx.Part(Material.BONE_BLOCK, 0.27, 0.1 * side, 2.2, 0.22, 0.4, 0.22),
                        new Fx.Part(Material.BONE_BLOCK, -0.27, 0.1 * side, 2.2, 0.22, 0.4, 0.22), new Fx.Part(Material.BONE_BLOCK, -0.8, 0.1 * side, 2.1, 0.22, 0.4, 0.22)));
                jaw.pose(yaw, -55 * side, 1, 1);
                Kit.later(3, () -> jaw.pose(yaw, 0, 1, 4));
            }
        }
        /** Le bouclier est fait de tranches de 50, toutes différentes pour être retirées une par une. */
        private double part(int i) { return Math.min(50, shield - i * 50) + i * 1e-3; }

        /** Recrache la proie, une seule fois ; {@code spit} faux : simple libération (mort, déconnexion). */
        void release(Player c, boolean spit) {
            if (held == null) return;
            Player prey = held;
            boolean foe = enemy;
            held = null;
            Fx.clear(belly);
            if (carry != null) { carry.cancel(); carry = null; }
            clearCostOverride();
            triggerCooldown(c, getStats());
            if (!prey.isOnline() || !Kit.hasChampion(prey)) return;
            Kit.cleanse(prey);
            if (!foe) decay(prey);
            if (!spit || !Kit.alive(prey)) return;
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 0.6f);
            var dir = Kit.facing(c);
            Fx.trail(prey, Material.LIME_STAINED_GLASS, 8);
            Fx.scatter(c.getLocation().add(dir), 2, Material.SLIME_BLOCK, 10);
            double base = Kit.at(getLevel(), 100, 250, 400), pct = 0.15 + 0.0007 * getStats().getFinalAP();
            if (!foe) { Kit.dash(prey, prey.getLocation().add(dir.multiply(2.5)), 12, null); return; }
            Kit.later(3, () -> { // l'état intouchable doit être terminé
                if (!Kit.isEnemy(c, prey)) return;
                Kit.push(prey, dir, 2.5, 15, null);
                Kit.magic(c, prey, base + pct * Kit.maxHp(prey));
            });
        }
        private void decay(Player ally) {
            int n = (int) Math.ceil(shield / 50);
            ChampionStats as = Kit.stats(ally);
            Fx.shield(ally, Material.GREEN_STAINED_GLASS, 5 * n);
            Kit.repeat(5, 5, n, i -> { if (Kit.alive(ally)) as.addShield(-part(n - 1 - i)); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Avale un champion jusqu'à 3 s (relancer pour le recracher). Ennemi avec 3 cumuls : neutralisé, puis %.0f dégâts magiques + %.0f%% de ses PV max. Allié : protégé, bouclier de %.0f qui décroît à la sortie.",
                    Kit.at(getLevel(), 100, 250, 400), 15 + 0.07 * s.getFinalAP(), shieldValue(s));
        }
    }
}
