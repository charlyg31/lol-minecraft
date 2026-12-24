package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.game.MinionManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Syndra, valeurs du wiki LoL. */
public final class Syndra extends BaseChampion {

    // Passif Transcendance : éclats de courroux (120 au plus), qui améliorent chaque sort par paliers
    private int splinters = 0, rankSplinters = 0;
    private boolean transcended = false;
    private final Stacks strikes = new Stacks(2, 4000);
    private final Map<UUID, Long> nextSplinter = new HashMap<>();

    private final List<Sphere> spheres = new ArrayList<>();

    /** Sphère noire au sol pendant 6 s. */
    private final class Sphere {
        Location at;
        final BlockDisplay display;
        private BukkitTask expiry;
        Sphere(Location at) {
            this.at = at.clone();
            display = Kit.display(at.clone().add(0, 0.4, 0), Material.CRYING_OBSIDIAN, 0.8f, 0.8f);
            refresh();
            spheres.add(this);
        }
        void refresh() {
            if (expiry != null) expiry.cancel();
            expiry = Kit.later(120, this::remove);
        }
        void hold() { spheres.remove(this); if (expiry != null) expiry.cancel(); }
        void moveTo(Location l) { at = l.clone(); display.teleport(flatLook(l.clone().add(0, 0.4, 0))); }
        void remove() { hold(); display.remove(); }
    }

    private static Location flatLook(Location l) { l.setYaw(0); l.setPitch(0); return l; }

    public Syndra() {
        super("syndra", "Syndra", ChampionRole.MID,
                new ChampionStats(583, 54, 0, 25, 30, 0.658, 0, 330, 6.5, 6.5));
        getStats().setGrowthStats(100, 2.9, 4, 1.3, 0.02, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("syndra", Material.ENDER_PEARL, 6.8, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 480, 40, 8, 0.8);
    }

    private void addSplinters(int n) {
        if (n <= 0) return;
        double perSplinter = 20 + 179 * (getLevelSystem().getLevel() - 1) / 17.0;
        getResourceSystem().addCurrent(perSplinter * n);
        splinters = Math.min(120, splinters + n);
        ((Q) getAbility(1)).updateCharges();
        if (splinters >= 120 && !transcended) { transcended = true; getStats().multiplyAP(1.15); }
    }

    @Override public void onAbilityRanksChanged() {
        int total = 0;
        for (int i = 1; i <= 4; i++) total += 5 * Math.max(0, getLevelSystem().getAbilityRank(i) - 1);
        int gain = Math.min(85, total) - rankSplinters;
        if (gain > 0) { rankSplinters += gain; addSplinters(gain); }
    }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (!ability || !Kit.isChampion(target)) return;
        long now = System.currentTimeMillis();
        if (nextSplinter.getOrDefault(target.getUniqueId(), 0L) > now || strikes.add(target) < 2) return;
        strikes.consume(target);
        nextSplinter.put(target.getUniqueId(), now + 8000);
        addSplinters((int) Kit.byStep(self, new int[]{11, 16}, 1, 2, 3));
        Kit.msg(self, "🔮 Éclats de courroux : " + splinters + "/120", NamedTextColor.LIGHT_PURPLE);
    }

    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (!Kit.isMinion(victim) || MinionManager.KEY_TYPE == null) return;
        String type = victim.getPersistentDataContainer().get(MinionManager.KEY_TYPE, PersistentDataType.STRING);
        if ("cannon".equals(type) || "super".equals(type)) addSplinters(1);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_syndra", "Sphère noire", Material.CRYING_OBSIDIAN, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 8, 2.1, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            chargeLockout = 1.25;
            previewCircle(8, 2.1);
        }
        void updateCharges() { if (splinters >= 40) maxCharges = 2; }
        /** L'ultime donne 10/20/30 d'accélération à la Sphère noire. */
        @Override public double getCurrentCooldown(ChampionStats s) {
            double cd = super.getCurrentCooldown(s);
            int r = getLevelSystem().getAbilityRank(4);
            if (r <= 0) return cd;
            double haste = s == null ? 0 : s.getFinalAbilityHaste();
            return cd * (100 + haste) / (100 + haste + 10 * r);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 125, 160, 195, 230) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 8);
            Kit.blast(c, at, 2.1, 12, Material.PURPLE_STAINED_GLASS, l -> {
                for (var e : l) Kit.magic(c, e, dmg);
                new Sphere(at);
                at.getWorld().playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Invoque une sphère (6 s) : %.0f dégâts magiques dans la zone. 40 éclats : 2 charges.", dmg(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private Sphere heldSphere;
        private LivingEntity heldUnit;
        private BukkitTask holding;
        W() {
            super("w_syndra", "Force de la volonté", Material.ENDER_EYE, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 9.25, 2.25, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(9.5, 2.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) { recast.close(); clearCostOverride(); hurl(c, s); return; }
            Location aim = Kit.ground(c, 9.25);
            heldSphere = spheres.stream().filter(x -> x.at.getWorld().equals(aim.getWorld()) && x.at.distance(aim) <= 5)
                    .min(Comparator.comparingDouble(x -> x.at.distance(aim))).orElse(null);
            heldUnit = null;
            if (heldSphere == null)
                for (var e : Kit.enemies(c, aim, 5))
                    if ((Kit.isMinion(e) || Kit.isMonster(e) && !Kit.isEpic(e)) && (heldUnit == null
                            || e.getLocation().distance(aim) < heldUnit.getLocation().distance(aim))) heldUnit = e;
            if (heldSphere == null && heldUnit == null) {
                cancelCast();
                Kit.msg(c, "Rien à saisir ici", NamedTextColor.GRAY);
                return;
            }
            if (heldSphere != null) heldSphere.hold();
            else Kit.stun(heldUnit, 110);
            holding = Kit.repeat(0, 1, 102, i -> { if (Kit.alive(c)) carry(c.getLocation().add(0, 2.3, 0)); });
            deferCooldown();
            overrideCost(0);
            recast.open(100, () -> { // jamais lancée : elle retombe
                holding.cancel();
                land(c.getLocation());
                clearCostOverride();
                triggerCooldown(c, s);
            });
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_PREPARE_MIRROR, 1f, 1.2f);
        }
        private void carry(Location l) {
            if (heldSphere != null) heldSphere.moveTo(l);
            else if (Kit.alive(heldUnit)) heldUnit.teleport(l);
        }
        private void land(Location at) {
            if (heldSphere != null) { heldSphere.moveTo(at); heldSphere.refresh(); spheres.add(heldSphere); }
            else if (Kit.alive(heldUnit)) { heldUnit.teleport(at); Kit.cleanse(heldUnit); }
            heldSphere = null; heldUnit = null;
        }
        private void hurl(Player c, ChampionStats s) {
            holding.cancel();
            double dmg = dmg(s), pure = splinters >= 60 ? dmg * (0.12 + 0.02 * s.getFinalAP() / 100) : 0;
            Location to = Kit.ground(c, 9.5), from = c.getLocation().add(0, 2.3, 0);
            int flight = (int) Math.max(4, from.distance(to) / 14.5 * 20);
            Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / flight);
            Kit.repeat(0, 1, flight - 1, i -> carry(from.clone().add(step.clone().multiply(i + 1))));
            Kit.ring(to, 2.25, Material.PURPLE_STAINED_GLASS, flight);
            Kit.later(flight, () -> {
                land(to);
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.burst(to, Material.PURPLE_STAINED_GLASS, 2.25);
                Kit.reveal(c, to, 2.25, 20);
                for (var e : Kit.enemies(c, to, 2.25)) {
                    Kit.magic(c, e, dmg);
                    if (pure > 0) Kit.pure(c, e, pure);
                    Kit.slow(e, 0.25, 30);
                }
            });
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Saisit une sphère, un sbire ou un monstre ; relance pour le projeter : %.0f dégâts magiques et ralentissement de 25%% (1,5 s). 60 éclats : dégâts bruts en plus.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_syndra", "Dispersion des faibles", Material.AMETHYST_CLUSTER, AbilitySlot.E,
                    new double[]{17, 16.5, 16, 15.5, 15}, 7, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(7, 4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), minDot = Math.cos(Math.toRadians(splinters >= 80 ? 42 : 28));
            boolean slows = splinters >= 80;
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Vector look = Kit.facing(c);
                Set<UUID> hurt = new HashSet<>(); // dégâts une seule fois, par la vague ou par une sphère
                for (int a = -20; a <= 20; a += 20)
                    Kit.beam(from.clone().add(0, 1, 0), look.clone().rotateAroundY(Math.toRadians(a)), 7, Material.PURPLE_STAINED_GLASS, 6);
                for (Sphere sp : new ArrayList<>(spheres)) {
                    if (!sp.at.getWorld().equals(from.getWorld())) continue;
                    double d = Kit.flatDistance(from, sp.at);
                    if (d > 7.5 || d > 1.5 && Kit.toward(from, sp.at).dot(look) < minDot) continue;
                    Vector dir = d < 0.3 ? look : Kit.toward(from, sp.at);
                    launch(c, sp, dir, Math.min(9.5, 12 - d), dmg, hurt);
                }
                for (var e : Kit.enemies(c, from, 7)) {
                    double d = Kit.flatDistance(from, e.getLocation());
                    if (d > 1 && Kit.toward(from, e.getLocation()).dot(look) < minDot) continue;
                    if (hurt.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                    if (slows) Kit.slow(e, 0.70, 25);
                    Kit.knockback(e, from, 8 - 4 * Math.min(1, d / 7), 20);
                }
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.6f, 1.6f);
            });
        }
        private void launch(Player c, Sphere sp, Vector dir, double dist, double dmg, Set<UUID> hurt) {
            sp.hold();
            sp.display.setVisibleByDefault(false);
            Location start = sp.at.clone().add(0, 1, 0);
            Kit.shotFrom(c, start, dir, dist, 1.0, 20, true, Material.CRYING_OBSIDIAN, null, e -> {
                if (hurt.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                Kit.stun(e, 25);
                Kit.reveal(c, e, 25);
            }, (hit, end) -> {
                sp.display.setVisibleByDefault(true);
                sp.moveTo(end.clone().subtract(0, 1, 0));
                sp.refresh();
                spheres.add(sp);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde en cône : %.0f dégâts magiques, repousse ennemis et sphères. Une sphère projetée étourdit 1,25 s. 80 éclats : cône élargi et ralentissement de 70%%.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_syndra", "Déchaînement de puissance", Material.DRAGON_BREATH, AbilitySlot.R,
                    new double[]{120, 100, 80}, 6.75, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160) + 0.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 7.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            List<Location> from = new ArrayList<>();
            spheres.stream().filter(x -> x.at.getWorld().equals(c.getWorld()) && x.at.distance(c.getLocation()) <= 30)
                    .sorted(Comparator.comparingDouble(x -> x.at.distance(c.getLocation()))).limit(4).toList()
                    .forEach(x -> { from.add(x.at.clone().add(0, 1, 0)); x.remove(); });
            for (int i = 0; i < 3; i++) from.add(c.getEyeLocation().add(i - 1, 0.6, 0));
            Kit.repeat(5, 3, from.size(), i -> {
                if (!Kit.alive(target)) return;
                Kit.homingFrom(c, from.get(i), target, 22, Material.CRYING_OBSIDIAN, () -> {
                    Kit.magic(c, target, dmg);
                    double a = 2 * Math.PI * i / from.size();
                    new Sphere(target.getLocation().add(Math.cos(a) * 1.8, 0, Math.sin(a) * 1.8));
                    if (splinters >= 100 && Kit.alive(target) && Kit.hpRatio(target) < 0.15) // exécution
                        Kit.pure(c, target, Kit.hp(target) + Kit.stats(target).getShield() + 1);
                });
            });
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projette 3 à 7 sphères sur un champion : %.0f dégâts magiques chacune (%.0f à %.0f). 100 éclats : exécute sous 15%% des PV.",
                    dmg(s), 3 * dmg(s), 7 * dmg(s));
        }
    }
}
