package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Senna, valeurs du wiki LoL. */
public final class Senna extends BaseChampion {

    // Passif Absolution : la Brume récoltée donne AD, portée et critique, pour toujours
    private int mist = 0;
    private double overflow = 0; // vol de vie tiré des critiques au-delà de 100 %
    private final Stacks marks = new Stacks(1, 4000);
    private final Map<UUID, Long> immune = new HashMap<>();
    private final List<Wraith> wraiths = new ArrayList<>();
    /** Unité ennemie vue près de Senna : combien de spectres sa mort peut donner. */
    private record Seen(LivingEntity entity, Location at, boolean epic, boolean large, boolean monster) {}
    private final Map<UUID, Seen> near = new HashMap<>();
    private final Set<UUID> killedByMe = new HashSet<>();

    public Senna() {
        super("senna", "Senna", ChampionRole.SUPPORT,
                new ChampionStats(530, 50, 0, 25, 33, 0.625, 0, 330, 6, 3.5));
        // Ratio de vitesse d'attaque de 0,4 au lieu de 0,625 : la croissance est réduite d'autant
        getStats().setGrowthStats(89, 0, 4, 1.1, 0.026 * 0.4 / 0.625, 0.55);
        setLolAttackRange(600);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 350, 45, 11.5, 0.7);
        getStats().setCritDamageScale(0.8);
    }

    // ── Brume ──
    private void addMist(Player c, int n) {
        for (int i = 0; i < n; i++) {
            mist++;
            getStats().addBonusAD(0.75);
            if (mist % 20 == 0) { autoAttackRange += 0.20; getStats().addBonusCritChance(0.10); }
        }
        Kit.msg(c, "🌫 Brume : " + mist, NamedTextColor.DARK_AQUA);
    }
    /** Attaque ou sort sur un champion : pose la marque, ou la consomme pour récolter la Brume. */
    private void absolve(Player c, LivingEntity t) {
        if (!Kit.isChampion(t) || !Kit.alive(t) || immune.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        if (marks.consume(t) == 0) { marks.add(t); return; }
        immune.put(t.getUniqueId(), System.currentTimeMillis() + (long) Kit.byStep(c, new int[]{6, 11}, 6000, 5000, 4000));
        addMist(c, 1);
        Kit.phys(c, t, Kit.byLevel(c, 0.01, 0.10) * Kit.hp(t));
        Kit.impact(t, Material.TINTED_GLASS);
    }

    @Override public void onTick(Player self) {
        double want = Math.max(0, getStats().getUncappedCritChance() - 1) * 0.35;
        if (want != overflow) { getStats().addBonusLifeSteal(want - overflow); overflow = want; }
        // Morts survenues près de Senna depuis le dernier passage
        near.values().removeIf(u -> {
            if (Kit.alive(u.entity())) return u.at().getWorld().equals(self.getWorld()) && u.entity().getLocation().distance(self.getLocation()) > 20;
            if (u.entity().isDead()) death(self, u);
            return true;
        });
        for (var e : Kit.enemies(self, self.getLocation(), 20)) {
            if (!Kit.isMinion(e) && !Kit.isMonster(e)) continue;
            String type = MinionManager.getMinionTypeTag(e);
            boolean large = "cannon".equals(type) || "super".equals(type) || Kit.isMonster(e) && Kit.maxHp(e) >= 1000;
            near.put(e.getUniqueId(), new Seen(e, e.getLocation(), Kit.isEpic(e), large, Kit.isMonster(e)));
        }
        if (near.isEmpty()) killedByMe.clear();
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) { killedByMe.add(victim.getUniqueId()); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { wraith(self, victim.getLocation()); }
    @Override public void onDeath(Player self, Player killer) { near.clear(); killedByMe.clear(); }
    private void death(Player c, Seen u) {
        boolean mine = killedByMe.remove(u.entity().getUniqueId());
        if (u.epic()) { wraith(c, u.at()); wraith(c, u.at().clone().add(1, 0, 0)); }
        else if (u.large() && (u.monster() || !mine) || Math.random() < (mine ? 0.084 : 0.28)) wraith(c, u.at());
    }

    /** Spectre de Brume : 8 s, récolté en le frappant (clic gauche) ou avec Q et R ; 8 or et 1 Brume. */
    private final class Wraith {
        private final Location at;
        private final BlockDisplay display;
        private final BukkitTask task;
        private float lastSwing = 1;
        private int lastSlot = -1;
        private boolean gone = false;
        Wraith(Player c, Location where) {
            at = where.clone();
            display = Kit.display(at.clone().add(0, 0.6, 0), Material.SEA_LANTERN, 0.45f, 0.45f);
            task = Kit.repeat(1, 1, 160, i -> {
                if (i >= 159 || !c.isOnline() || Kit.champ(c) != Senna.this) { remove(); return; }
                float swing = c.getAttackCooldown();
                int slot = c.getInventory().getHeldItemSlot();
                boolean hit = swing < lastSwing && slot == lastSlot; // changer d'objet n'est pas une attaque
                lastSwing = swing; lastSlot = slot;
                if (!hit || !Kit.alive(c) || Kit.immobilized(c) || !at.getWorld().equals(c.getWorld())
                        || at.distance(c.getLocation()) > getAutoAttackRange()) return;
                Vector to = at.clone().add(0, 0.8, 0).toVector().subtract(c.getEyeLocation().toVector());
                if (to.lengthSquared() < 1e-6 || to.normalize().dot(c.getEyeLocation().getDirection()) > 0.97) collect(c);
            });
        }
        void collect(Player c) {
            if (gone) return;
            remove();
            Kit.burst(at, Material.TINTED_GLASS, 0.6);
            LolPlugin.getInstance().getGoldManager().addGold(c.getUniqueId(), 8);
            addMist(c, 1);
        }
        void remove() { if (gone) return; gone = true; task.cancel(); display.remove(); wraiths.remove(this); }
    }
    private void wraith(Player c, Location at) { wraiths.add(new Wraith(c, at)); }

    /** Ce point est-il dans la bande partant de {@code from} ? */
    private static boolean inBand(Location from, Vector dir, double length, double half, Location p) {
        Vector to = p.toVector().subtract(from.toVector()).setY(0);
        double along = to.dot(dir);
        return along > -0.5 && along <= length + 0.5 && to.subtract(dir.clone().multiply(along)).length() <= half + 0.5;
    }
    private void collectInLine(Player c, Location from, Vector dir, double length, double half) {
        for (Wraith w : new ArrayList<>(wraiths))
            if (w.at.getWorld().equals(from.getWorld()) && inBand(from, dir, length, half, w.at)) w.collect(c);
    }

    class AA extends BasicAttackAbility {
        AA() { super("senna", Material.CROSSBOW, 7.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Kit.phys(c, t, 0.20 * s.getFinalAD()); // Canon relique
            Kit.speed(c, Kit.byStep(c, new int[]{6, 11}, 0.10, 0.15, 0.20), 10);
            getAbility(1).reduceCooldown(c, 1);
            absolve(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_senna", "Ombre perforante", Material.ECHO_SHARD, AbilitySlot.Q,
                    new double[]{15, 15, 15, 15, 15}, 13, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewLine(13, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 55, 80, 105, 130) + 0.60 * s.getBonusAD(); }
        private double heal(ChampionStats s) {
            return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.40 * s.getBonusAD() + 0.35 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), heal = heal(s), slow = Math.min(0.99, 0.15 + 0.0015 * s.getBonusAD() + 0.0007 * s.getFinalAP());
            int slowTicks = (int) Kit.at(getLevel(), 20, 25, 30, 35, 40);
            int delay = (int) Math.max(2, Math.round(8 * 0.625 / s.getFinalAttackSpeed()));
            Kit.later(delay, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Vector dir = Kit.facing(c);
                Location from = c.getLocation().clone();
                for (var e : Kit.inLine(c, from, dir, 13, 0.5)) {
                    Kit.phys(c, e, dmg);
                    Kit.slow(e, slow, slowTicks);
                    if (Kit.isChampion(e)) Kit.onHitEffects(c, e); // marque comprise
                }
                for (Player a : Kit.allies(c, from, 14, true))
                    if (a.equals(c) || inBand(from, dir, 13, 0.5, a.getLocation())) Kit.heal(c, a, heal);
                collectInLine(c, from, dir, 13, 0.5);
                Kit.beam(c.getEyeLocation(), dir, 13, Material.TINTED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.5f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon perforant : %.0f dégâts physiques et ralentissement ; soigne Senna et les alliés touchés de %.0f. Chaque attaque réduit la recharge de 1 s. Brume : %d.",
                    dmg(s), heal(s), mist);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_senna", "Dernière étreinte", Material.INK_SAC, AbilitySlot.W,
                    new double[]{11, 11, 11, 11, 11}, 13, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(13, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int root = (int) Kit.at(getLevel(), 25, 30, 35, 40, 45);
            Kit.sound(c, Sound.ENTITY_SQUID_SQUIRT, 1f, 0.6f);
            Kit.shot(c, 13, 0.7, 12, false, Material.INK_SAC, e -> {
                Kit.phys(c, e, dmg);
                absolve(c, e);
                Location[] at = {e.getLocation()};
                BukkitTask[] task = new BukkitTask[1];
                task[0] = Kit.repeat(0, 2, 11, i -> { // la Brume s'étend après 1 s, ou dès la mort de la cible
                    boolean alive = Kit.alive(e);
                    if (alive) at[0] = e.getLocation();
                    if (alive && i < 10) return;
                    task[0].cancel();
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    for (var x : Kit.enemies(c, at[0], 2.8)) Kit.root(x, root);
                    Kit.burst(at[0], Material.TINTED_GLASS, 2.8);
                });
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Premier ennemi touché : %.0f dégâts physiques. Après 1 s, lui et les ennemis proches sont immobilisés %.2f s.",
                    dmg(s), Kit.at(getLevel(), 1.25, 1.5, 1.75, 2, 2.25));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_senna", "Malédiction de la Brume noire", Material.GRAY_DYE, AbilitySlot.E,
                    new double[]{26, 24.5, 23, 21.5, 20}, 0, 4, DamageType.PHYSICAL);
            resourceCost = 70;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) Kit.at(getLevel(), 120, 130, 140, 150, 160);
            double speed = 0.20 + 0.0005 * s.getFinalAP();
            Map<UUID, Long> hiddenAgainAt = new HashMap<>(); // joueurs dans la Brume → prochain camouflage
            Set<UUID> hidden = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 1f, 0.5f);
            Kit.repeat(20, 5, ticks / 5, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                int left = ticks - i * 5;
                long now = System.currentTimeMillis();
                if (i % 2 == 0) Kit.ring(c.getLocation(), 4, Material.TINTED_GLASS, 12);
                for (Player p : Kit.allies(c, c.getLocation(), 4, true)) hiddenAgainAt.putIfAbsent(p.getUniqueId(), 0L);
                for (var entry : hiddenAgainAt.entrySet()) {
                    Player p = org.bukkit.Bukkit.getPlayer(entry.getKey());
                    if (p == null || !Kit.alive(p) || !Kit.hasChampion(p)) continue;
                    if (hidden.contains(p.getUniqueId()) && !Stealth.is(p)) { // a attaqué : visible 1,75 s
                        hidden.remove(p.getUniqueId());
                        entry.setValue(now + 1750);
                    }
                    if (now < entry.getValue()) continue;
                    if (hidden.add(p.getUniqueId())) Stealth.camouflage(p, left, 5);
                    Kit.speed(p, speed, 5);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Brume pendant %.1f s : Senna et les alliés qui y entrent sont camouflés et gagnent %.0f%% de vitesse. Attaquer révèle 1,75 s.",
                    Kit.at(getLevel(), 6, 6.5, 7, 7.5, 8), 20 + 0.05 * s.getFinalAP());
        }
    }

    class R extends BaseAbility {
        private static final double LENGTH = 200;
        R() {
            super("r_senna", "Ténèbres aveuglantes", Material.BEACON, AbilitySlot.R,
                    new double[]{140, 120, 100}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(30, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 250, 400, 550) + 1.15 * s.getBonusAD() + 0.70 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 120, 160, 200) + 0.50 * s.getFinalAP() + 1.5 * mist; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c);
            double dmg = dmg(s), shield = shield(s);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 0.6f);
            Kit.beam(c.getEyeLocation(), dir, 30, Material.TINTED_GLASS, 20);
            Location start = c.getLocation().clone();
            Kit.slow(c, 0.99, 20);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !start.getWorld().equals(c.getWorld())) return;
                Location from = c.getLocation().clone();
                // Rayon quasi instantané (200 blocs/s) qui traverse les murs
                for (var e : Kit.inLine(c, from, dir, LENGTH, 1.6)) {
                    if (!Kit.isChampion(e)) continue;
                    Kit.phys(c, e, dmg);
                    Kit.reveal(c, e, 60);
                    absolve(c, e);
                }
                for (Player a : Kit.allies(c, from, LENGTH, true))
                    if (a.equals(c) || inBand(from, dir, LENGTH, 12, a.getLocation())) Kit.shield(c, a, shield, 60);
                collectInLine(c, from, dir, LENGTH, 1.6);
                for (int k = 0; k < 4; k++)
                    Kit.beam(c.getEyeLocation().add(dir.clone().multiply(20 * k)), dir, 20, Material.WHITE_STAINED_GLASS, 10);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 2f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, rayon qui traverse la carte : %.0f dégâts physiques aux champions ennemis ; bouclier de %.0f (3 s) à Senna et aux alliés dans une large bande.",
                    dmg(s), shield(s));
        }
    }
}
