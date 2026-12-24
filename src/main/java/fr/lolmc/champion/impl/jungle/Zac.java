package fr.lolmc.champion.impl.jungle;

import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Frog;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Zac, valeurs du wiki LoL. Aucun mana : ses sorts coûtent une part de ses PV actuels. */
public final class Zac extends BaseChampion {

    private static final class Chunk {
        final Location at; final BlockDisplay display; boolean gone;
        Chunk(Location at) { this.at = at; display = Kit.display(at, Material.SLIME_BLOCK, 0.5f, 0.5f); }
        void remove() { gone = true; display.remove(); }
    }
    /** Boule de gelée avec deux yeux, étirée ou écrasée selon l'échelle. */
    private static final List<Fx.Part> BLOB = List.of(
            new Fx.Part(Material.LIME_STAINED_GLASS, 0, 0.6, 0, 1.6, 1.15, 1.6), new Fx.Part(Material.SLIME_BLOCK, 0, 0.45, 0, 1.2, 0.75, 1.2),
            new Fx.Part(Material.LIME_CONCRETE, 0, 0.08, 0, 1.9, 0.14, 1.9), new Fx.Part(Material.WHITE_CONCRETE, 0.35, 0.8, 0.82, 0.28, 0.3, 0.06),
            new Fx.Part(Material.WHITE_CONCRETE, -0.35, 0.8, 0.82, 0.28, 0.3, 0.06), new Fx.Part(Material.BLACK_CONCRETE, 0.35, 0.78, 0.86, 0.12, 0.16, 0.05),
            new Fx.Part(Material.BLACK_CONCRETE, -0.35, 0.78, 0.86, 0.12, 0.16, 0.05));
    private final List<Chunk> chunks = new ArrayList<>();
    private long divisionReadyAt = 0; // passif Division cellulaire : 5 min
    private boolean divided = false, bouncing = false;

    public Zac() {
        super("zac", "Zac", ChampionRole.JUNGLE,
                new ChampionStats(685, 60, 0, 33, 32, 0.736, 0, 340, 1.75, 5));
        getStats().setGrowthStats(109, 3.4, 5.2, 2.05, 0.016, 0.5);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("zac", Material.SLIME_BALL, 3.05, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    /** Dépense une part des PV actuels ; renvoie le montant payé. */
    private double pay(double pct) {
        var hp = getHPSystem();
        double cost = Math.min(hp.getCurrentHP() * pct, hp.getCurrentHP() - 1);
        hp.setCurrentHP(hp.getCurrentHP() - cost);
        return cost;
    }

    // ── Passif : morceaux de gelée ──

    /** Un sort a touché : un morceau tombe à côté de Zac ; le ramasser soigne 4 à 8 % des PV max. */
    private void shed(Player c, Location from) {
        double a = Math.random() * 2 * Math.PI;
        Location l = from.clone().add(Math.cos(a) * 2, 0, Math.sin(a) * 2);
        Chunk k = new Chunk(Kit.free(l) ? l : from.clone());
        chunks.add(k);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Kit.repeat(6, 2, 60, i -> {
            if (!k.gone && Kit.hasChampion(c) && c.getWorld().equals(k.at.getWorld()) && i < 59) {
                if (Kit.alive(c) && !divided && c.getLocation().distance(k.at) <= (bouncing ? 3 : 1.3)) absorb(c, k);
                else for (Player e : Kit.enemyChampions(c, k.at, 0.9)) { if (Kit.alive(e)) k.remove(); } // écrasé par un ennemi
            } else k.remove();
            if (k.gone) { chunks.remove(k); task[0].cancel(); }
        });
    }
    private void absorb(Player c, Chunk k) {
        k.remove();
        Kit.heal(c, c, Kit.byLevel(c, 0.04, 0.08) * Kit.maxHp(c));
        getAbility(2).reduceCooldown(c, 1);
        Fx.rise(c, Material.SLIME_BLOCK, 6);
        Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 0.8f, 1.3f);
    }

    // ── Passif : Division cellulaire ──

    @Override public boolean preventDeath(Player c, Player killer) {
        if (divided) { getHPSystem().setCurrentHP(1); return true; }
        if (System.currentTimeMillis() < divisionReadyAt) return false;
        divisionReadyAt = System.currentTimeMillis() + 300_000;
        divided = true;
        int dur = (int) (Kit.byStep(c, new int[]{5, 9, 13, 17}, 8, 7, 6, 5, 4) * 20);
        double max = Kit.maxHp(c);
        getHPSystem().setCurrentHP(max * 0.5);
        Kit.untargetable(c, dur);
        Location center = c.getLocation().clone();
        List<Summon> blobs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + 0.4;
            Location l = center.clone().add(Math.cos(a) * 4, 0, Math.sin(a) * 4);
            if (!Kit.free(l)) l = center.clone().add(Math.cos(a), 0, Math.sin(a));
            int[] age = {0};
            blobs.add(Summon.of(c, l, Frog.class, "Morceau de Zac").fixed()
                    .hp(max * 0.12).resist(getStats().getFinalArmor() * 0.5, getStats().getFinalMagicResist() * 0.5)
                    .attack(0, 1, 0, DmgType.PHYSICAL).scale(1.6).life(dur + 40).onTick(b -> { // immobile 1,5 s, puis rampe vers le centre
                        if (++age[0] <= 6) return;
                        double d = Kit.flatDistance(b.location(), center);
                        if (d < 0.6) return;
                        Location to = b.location().add(Kit.toward(b.location(), center).multiply(4.0 * 5 / (dur - 30)));
                        if (Kit.free(to)) b.mob().teleport(to);
                    }).spawn());
        }
        Fx.explode(center, 3, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
        Kit.sound(c, Sound.ENTITY_SLIME_DEATH, 1.2f, 0.6f);
        Kit.msg(c, "🟢 Division cellulaire !", NamedTextColor.GREEN);
        BukkitTask[] task = new BukkitTask[1];
        int times = dur / 5;
        task[0] = Kit.repeat(1, 5, times, i -> {
            if (!c.isOnline() || Kit.champ(c) != this) { task[0].cancel(); blobs.forEach(Summon::end); divided = false; return; }
            Kit.stun(c, 6);
            long left = blobs.stream().filter(Summon::alive).count();
            if (left == 0) { // tous les morceaux détruits : vraie mort
                task[0].cancel(); divided = false;
                getHPSystem().setCurrentHP(0);
                LolPlugin.getInstance().getHUDManager().triggerDeath(c, killer);
            } else if (i == times - 1) {
                blobs.forEach(Summon::end);
                divided = false;
                getHPSystem().setCurrentHP(Kit.maxHp(c) * (0.10 + 0.40 * (left - 1) / 3));
                Fx.explode(c.getLocation(), 2, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
                Fx.rise(c, Material.LIME_STAINED_GLASS, 10);
                Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1.2f, 0.6f);
            }
        });
        return true;
    }

    class Q extends BaseAbility {
        Q() {
            super("q_zac", "Étirements", Material.LEAD, AbilitySlot.Q,
                    new double[]{14, 12.5, 11, 9.5, 8}, 8, 0, DamageType.MAGICAL);
            previewLine(8, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.30 * s.getFinalAP() + 0.03 * s.getBonusHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (bouncing) { cancelCast(); return; }
            pay(0.08);
            double dmg = dmg(s);
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_SLIME_ATTACK, 1f, 0.8f);
                // Le bras s'étire derrière le poing, à la même vitesse
                Location hand = c.getEyeLocation().subtract(0, 0.4, 0);
                Vector dir = c.getEyeLocation().getDirection();
                Fx.Model arm = Fx.model(hand, 0, 1, 14, ARM);
                float yaw = c.getEyeLocation().getYaw(), pitch = c.getEyeLocation().getPitch();
                boolean[] stopped = {false};
                Kit.repeat(0, 1, 9, i -> {
                    if (stopped[0]) return;
                    arm.pose(yaw, pitch, Math.min(8, 1.4 * (i + 1)), 1);
                });
                Kit.shotFrom(c, c.getEyeLocation(), dir, 8, 0.8, 28, false, Material.SLIME_BLOCK, null, first -> {
                    Kit.magic(c, first, dmg);
                    Kit.slow(first, 0.40, 10);
                    Kit.reveal(c, first, 40);
                    shed(c, c.getLocation());
                    grab(c, first, dmg);
                }, (hits, end) -> {
                    stopped[0] = true;
                    arm.pose(yaw, pitch, 0.3, 4);
                    Kit.later(4, arm::remove);
                });
            });
        }
        /** Bras d'un bloc de long : l'échelle donne la longueur, l'épaisseur atteint 0,6 bloc à pleine portée. */
        private static final List<Fx.Part> ARM = List.of(
                new Fx.Part(Material.SLIME_BLOCK, 0, 0, 0.5, 0.05, 0.05, 1), new Fx.Part(Material.LIME_STAINED_GLASS, 0, 0, 0.5, 0.075, 0.075, 1));
        /** Lien de 2 s : la prochaine attaque frappe à son tour ; sur une autre cible, les deux sont attirées l'une vers l'autre. */
        private void grab(Player c, LivingEntity first, double dmg) {
            Kit.msg(c, "🟢 Frappe une autre cible !", NamedTextColor.GREEN);
            Fx.link(c, first, Material.SLIME_BLOCK, 0.22, 40); // lien élastique de 2 s
            List<Display> held = Fx.ringOn(first, 0.8, Material.LIME_STAINED_GLASS, 40);
            EmpoweredAttack.arm(c, 2000, (a, second, normal) -> {
                Fx.clear(held);
                Fx.cut(second, Material.LIME_STAINED_GLASS, 2);
                Kit.magic(a, second, dmg);
                shed(a, a.getLocation());
                if (second.equals(first) || !Kit.alive(first) || !first.getWorld().equals(second.getWorld())
                        || a.getLocation().distance(first.getLocation()) > 9.65) return true;
                Kit.root(first, 10); Kit.root(second, 10);
                Fx.link(first, second, Material.SLIME_BLOCK, 0.35, 14);
                Kit.later(8, () -> {
                    if (!Kit.alive(first) || !Kit.alive(second)) return;
                    double d = Kit.flatDistance(first.getLocation(), second.getLocation());
                    Vector dir = Kit.toward(first.getLocation(), second.getLocation());
                    double pull = Math.min(3, Math.max(0, d / 2 - 0.4));
                    if (pull > 0.1) { Kit.push(first, dir, pull, 15, null); Kit.push(second, dir.clone().multiply(-1), pull, 15, null); }
                    if (d <= 7) Kit.later(5, () -> {
                        for (var e : List.of(first, second)) if (Kit.alive(e)) { Kit.knockup(e, 5); Fx.explode(e.getLocation(), 1.2, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK); }
                    });
                });
                return true;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bras élastique : %.0f dégâts magiques et lien. La prochaine attaque inflige autant ; sur une autre cible, "
                    + "les deux sont projetées l'une contre l'autre. Coûte 8%% des PV actuels.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_zac", "Matière instable", Material.SLIME_BLOCK, AbilitySlot.W,
                    new double[]{5, 5, 5, 5, 5}, 0, 3.5, DamageType.MAGICAL);
        }
        private double flat() { return Kit.at(getLevel(), 40, 50, 60, 70, 80); }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.04, 0.05, 0.06, 0.07, 0.08) + 0.03 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            pay(0.04);
            double pct = pct(s), cap = Kit.at(getLevel(), 240, 250, 260, 270, 280);
            var hits = Kit.enemies(c, c.getLocation(), 3.5);
            for (var e : hits) {
                double d = flat() + pct * Kit.maxHp(e);
                Kit.magic(c, e, Kit.isChampion(e) ? d : Math.min(d, cap));
            }
            if (!hits.isEmpty()) shed(c, c.getLocation());
            Fx.explode(c.getLocation(), 3.5, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
            Fx.spikes(c.getLocation(), 3.2, 12, Material.LIME_STAINED_GLASS, 4);
            Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explose : %.0f + %.1f%% des PV max en dégâts magiques autour. Chaque morceau ramassé réduit la recharge de 1 s. Coûte 4%% des PV actuels.",
                    flat(), pct(s) * 100);
        }
    }

    class E extends BaseAbility {
        private final Recast charge = new Recast();
        private BukkitTask channel;
        private long startedAt;
        private double paid;
        private final List<Display> coil = new ArrayList<>();
        E() {
            super("e_zac", "Fronde", Material.BOW, AbilitySlot.E,
                    new double[]{21, 18, 15, 12, 9}, 18, 2.65, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 105, 150, 195, 240) + 0.80 * s.getFinalAP(); }
        private double fullTime() { return Kit.at(getLevel(), 0.9, 1.0, 1.1, 1.2, 1.3); }
        private double maxRange() { return Kit.at(getLevel(), 12, 13.5, 15, 16.5, 18); }
        private double reach() { return maxRange() * Math.max(0.2, Math.min(1, (System.currentTimeMillis() - startedAt) / 1000.0 / fullTime())); }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge.active()) { release(c, s); return; }
            if (bouncing) { cancelCast(); return; }
            paid = pay(0.04);
            startedAt = System.currentTimeMillis();
            deferCooldown();
            charge.open(100, null); // la canalisation (4,5 s) se termine toujours avant
            Kit.msg(c, "🟢 Relance pour bondir", NamedTextColor.GREEN);
            Fx.clear(coil);
            coil.addAll(Fx.ringOn(c, 1, Material.SLIME_BLOCK, 90)); // ressort qui se tend
            channel = Kit.channel(c, 90, 4, true, i -> Kit.ring(Kit.ground(c, reach()), 2.65, Material.LIME_STAINED_GLASS, 5), done -> {
                Fx.clear(coil);
                if (!charge.active()) return;
                charge.close(); // annulé ou jamais relâché : moitié du coût et de la recharge rendue
                getHPSystem().setCurrentHP(getHPSystem().getCurrentHP() + (Kit.alive(c) ? paid * 0.5 : 0));
                triggerCooldown(c, s);
                reduceCooldown(c, getRemainingCooldown(c) * 0.5);
            });
        }
        private void release(Player c, ChampionStats s) {
            charge.close();
            if (channel != null) channel.cancel();
            Fx.clear(coil);
            double dmg = dmg(s);
            int stun = System.currentTimeMillis() - startedAt > 1000 ? 20 : 10;
            Location from = c.getLocation().clone(), aim = Kit.ground(c, reach());
            for (int i = 0; i < 4 && !Kit.free(aim); i++) aim.add(0, 1, 0);
            Location to = Kit.free(aim) ? aim : from.clone();
            int n = (int) Math.max(4, Kit.flatDistance(from, to) / 13.5 * 20);
            LolPlugin.getInstance().getRuneManager().onDash(c);
            Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1.2f, 0.7f);
            Vector path = to.toVector().subtract(from.toVector());
            Kit.ring(to, 2.65, Material.LIME_STAINED_GLASS, n); // zone de chute, visible pendant tout le vol
            Fx.disc(to, 2.65, Material.LIME_STAINED_GLASS, n);
            Fx.scatter(from, 1.5, Material.SLIME_BLOCK, 8);
            float yaw = c.getLocation().getYaw();
            Fx.Model blob = Fx.model(from, yaw, 1.1, n + 4, BLOB);
            Kit.repeat(0, 1, n, i -> { // saut en cloche, par-dessus les murs
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { blob.remove(); return; }
                double k = (i + 1) / (double) n;
                Location l = from.clone().add(path.clone().multiply(k)).add(0, Math.sin(Math.PI * k) * Math.min(6, 2 + n / 6.0), 0);
                l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                c.teleport(l);
                c.setFallDistance(0);
                blob.move(l);
                if (i % 4 == 0) blob.pose(yaw, i * 20 % 360, 1.1, 4);
                if (i < n - 1) return;
                blob.remove();
                for (var e : Kit.enemies(c, to, 2.65)) {
                    Kit.magic(c, e, dmg);
                    Kit.knockup(e, stun);
                    if (Kit.isChampion(e)) shed(c, to);
                }
                Fx.explode(to, 2.65, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
                Fx.spikes(to, 2.3, 10, Material.SLIME_BLOCK, 5);
                Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 1.2f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge (%.1f s pour la portée max de %.1f blocs) puis relance pour bondir : %.0f dégâts magiques, projette en l'air 0,5 s "
                    + "(1 s si chargé plus de 1 s). Coûte 4%% des PV actuels.", fullTime(), maxRange(), dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zac", "Boing !", Material.SLIME_SPAWN_EGG, AbilitySlot.R,
                    new double[]{120, 105, 90}, 0, 3, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 120, 190, 260) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            bouncing = true;
            Kit.disarm(c, 66);
            // Boule de gelée géante qui rebondit avec lui : au sol à chaque impact, en l'air entre deux
            Fx.Model blob = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.6, 76, BLOB);
            Kit.ring(c.getLocation(), 3, Material.LIME_STAINED_GLASS, 6);
            Kit.repeat(1, 1, 72, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || divided) { blob.remove(); return; }
                double phase = i < 5 ? 0 : (i - 5) % 20 / 20.0;
                blob.move(c.getLocation().add(0, i >= 65 ? 0 : Math.sin(Math.PI * phase) * 1.6, 0));
                if (i == 1) blob.pose(c.getLocation().getYaw(), 0, 1.5, 4);
                else if (i >= 5 && i < 65 && (i - 5) % 20 == 0) blob.pose(c.getLocation().getYaw(), 0, 2.1, 3);  // s'étale à l'impact
                else if (i >= 5 && i < 65 && (i - 5) % 20 == 4) blob.pose(c.getLocation().getYaw(), 0, 1.4, 8);
                else if (i == 66) blob.pose(c.getLocation().getYaw(), 0, 0.1, 5);
                if (i > 5 && i < 65 && (i - 5) % 20 == 10) Fx.ringOn(c, 3, Material.LIME_STAINED_GLASS, 10); // annonce le prochain impact
            });
            Kit.repeat(6, 20, 4, i -> { // 4 rebonds : pleins dégâts au premier, moitié ensuite
                if (i == 3) bouncing = false;
                if (!Kit.alive(c) || !Kit.hasChampion(c) || divided) { bouncing = false; return; }
                if (i < 3) Kit.speed(c, 0.20 + 0.15 * i, 20); // 20 à 50 % jusqu'au dernier rebond
                var hits = Kit.enemies(c, c.getLocation(), 3);
                for (var e : hits) {
                    Kit.magic(c, e, i == 0 ? dmg : dmg * 0.5);
                    Kit.knockback(e, c.getLocation(), 1.5, 10);
                    Kit.slow(e, 0.20, 20);
                }
                if (!hits.isEmpty()) shed(c, c.getLocation());
                Fx.wave(c.getLocation(), 3, Material.LIME_STAINED_GLASS, 9);
                Fx.scatter(c.getLocation(), 2.8, Material.SLIME_BLOCK, 10);
                Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1.2f, 0.6f + 0.1f * i);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rebondit 4 fois en 3 s : %.0f dégâts magiques puis %.0f par rebond, repousse et ralentit de 20%%. Zac accélère et absorbe les morceaux proches.",
                    dmg(s), dmg(s) * 0.5);
        }
    }
}
