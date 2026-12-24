package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.SummonerSpellManager.Spell;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Zoe, valeurs du wiki LoL. */
public final class Zoe extends BaseChampion {

    private static final String FLASH = "FLASH";

    // Passif : prochaine attaque (ou étincelle) renforcée après un sort
    private long sparkleUntil = 0;
    // Voleuse de sorts : étincelles en orbite, éclats au sol, sort volé
    private int bolts = 0;
    private long boltsUntil = 0;
    private record Shard(String spell, BlockDisplay display) {}
    private final List<Shard> shards = new ArrayList<>();
    private String stolen;
    private long stolenUntil = 0;
    private int orbitId = 0; // étincelles affichées : seule la dernière ronde compte
    private final Map<String, Boolean> watched = new HashMap<>(); // sorts d'invocateur vus en recharge

    public Zoe() {
        super("zoe", "Zoe", ChampionRole.MID,
                new ChampionStats(630, 58, 0, 21, 30, 0.658, 0, 340, 5.5, 7.5));
        getStats().setGrowthStats(106, 3.3, 4.7, 1.3, 0.025, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 425, 25, 8, 0.65);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

    /** Modèle qui accompagne un projectile à la même vitesse, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, double scale, double spin, boolean[] over) {
        Vector d = dir.clone().normalize();
        double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), pitch = -Math.toDegrees(Math.asin(d.getY()));
        m.pose(yaw, pitch, scale, 0);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 3, i -> {
            if (over[0] || !m.alive()) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(yaw + spin * (i + 1), pitch, scale, 1);
        });
    }
    /** Les étincelles restantes tournent autour d'elle. */
    private void orbitBolts(Player self) {
        int id = ++orbitId;
        List<Fx.Model> l = new ArrayList<>();
        for (int i = 0; i < 3; i++) l.add(Fx.model(self.getLocation().add(0, 1.2, 0), 0, 1, 202, List.of(
                new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 0, 0.36, 0.36, 0.36), new Fx.Part(Material.YELLOW_CONCRETE, 0, 0, 0, 0.18, 0.18, 0.18))));
        Kit.repeat(0, 1, 200, t -> {
            boolean on = id == orbitId && Kit.alive(self) && Kit.hasChampion(self) && !fr.lolmc.champion.kit.Stealth.is(self);
            for (int i = 0; i < 3; i++) {
                if (!on || i >= bolts) { l.get(i).remove(); continue; }
                double a = 2 * Math.PI * i / 3 + 0.18 * t;
                l.get(i).move(self.getLocation().add(Math.cos(a), 1.2 + 0.2 * Math.sin(0.2 * t + i), Math.sin(a)));
            }
        });
    }

    /** Plus d'étincelles ! : dégâts bonus si un sort vient d'être lancé, puis consommé. */
    private double takeSparkle() {
        if (System.currentTimeMillis() >= sparkleUntil) return 0;
        sparkleUntil = 0;
        return byLvl(16, 130) + 0.20 * getStats().getFinalAP();
    }

    @Override public void onAbilityCast(Player self, int slot) { sparkleUntil = System.currentTimeMillis() + 5000; }
    @Override public void onDeath(Player self, Player killer) { bolts = 0; sparkleUntil = 0; watched.clear(); }

    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (Kit.rank(self, 2) < 1 || !Kit.isMinion(victim) || Math.random() >= 0.10) return;
        Spell[] all = {Spell.IGNITE, Spell.HEAL, Spell.BARRIER, Spell.EXHAUST, Spell.GHOST, Spell.CLEANSE};
        drop(victim.getLocation(), Math.random() < 0.15 ? FLASH : all[(int) (Math.random() * all.length)].name(), 400);
    }

    @Override public void onTick(Player self) {
        if (Kit.rank(self, 2) < 1) return;
        long now = System.currentTimeMillis();
        watchSpells(self);
        shards.removeIf(x -> !x.display().isValid());
        for (Shard x : new ArrayList<>(shards)) {
            if (!x.display().getWorld().equals(self.getWorld()) || x.display().getLocation().distance(self.getLocation()) > 1.6) continue;
            shards.remove(x);
            x.display().remove();
            stolen = x.spell();
            stolenUntil = now + 60000;
            Kit.msg(self, "✨ Sort volé : " + spellName(stolen), NamedTextColor.LIGHT_PURPLE);
            Kit.sound(self, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.5f);
        }
        if (bolts > 0 && now < boltsUntil) fireBolt(self);
    }

    /** Les étincelles partent une par une vers l'ennemi attaqué, sinon le plus proche. */
    private void fireBolt(Player self) {
        LivingEntity best = null;
        double bestD = 5.9;
        var aa = LolPlugin.getInstance().getAutoAttackManager();
        for (var e : Kit.enemies(self, self.getLocation(), 5.9)) {
            if (!self.canSee(e) || Kit.isAsleep(e)) continue;
            double d = aa.isLockedOn(self, e) ? 0 : e.getLocation().distance(self.getLocation());
            if (d < bestD) { bestD = d; best = e; }
        }
        if (best == null) return;
        bolts--;
        LivingEntity t = best;
        double dmg = Kit.at(Kit.rank(self, 2), 15, 25, 35, 45, 55) + 0.10 * getStats().getFinalAP() + takeSparkle();
        Kit.homing(self, t, 16, Material.PURPLE_STAINED_GLASS, () -> Kit.magic(self, t, dmg));
    }

    /** Repère les sorts d'invocateur lancés par les ennemis proches (éclat au sol) et par Zoe elle-même. */
    private void watchSpells(Player self) {
        for (Player p : Kit.allEnemies(self))
            for (String used : justUsed(p))
                if (p.getLocation().distance(self.getLocation()) <= 30) drop(p.getLocation(), used, 800);
        if (!justUsed(self).isEmpty()) energize(self);
    }
    private List<String> justUsed(Player p) {
        List<String> l = new ArrayList<>();
        var ssm = LolPlugin.getInstance().getSummonerSpellManager();
        Spell[] spells = ssm.getSpells(p);
        if (spells != null) for (Spell x : spells) if (x != null && changed(p, x.name(), ssm.isOnCooldown(p, x))) l.add(x.name());
        if (ssm.hasFlash(p) && changed(p, FLASH, LolPlugin.getInstance().getFlashManager().isOnCooldown(p))) l.add(FLASH);
        return l;
    }
    private boolean changed(Player p, String spell, boolean cooling) {
        Boolean before = watched.put(p.getUniqueId() + ":" + spell, cooling);
        return cooling && Boolean.FALSE.equals(before);
    }
    private void drop(Location at, String spell, int life) {
        BlockDisplay d = Kit.display(at, Material.AMETHYST_CLUSTER, 0.8f, 0.8f);
        d.setGlowing(true);
        shards.add(new Shard(spell, d));
        Kit.later(life, d::remove);
    }
    private static String spellName(String spell) { return spell.equals(FLASH) ? "Saut éclair" : Spell.valueOf(spell).displayName; }

    /** Vitesse et 3 étincelles après Voleuse de sorts ou un sort d'invocateur. */
    private void energize(Player self) {
        int rank = Kit.rank(self, 2);
        Kit.speed(self, Kit.at(rank, 0.30, 0.40, 0.50, 0.60, 0.70), (int) Kit.at(rank, 40, 45, 50, 55, 60));
        bolts = 3;
        boltsUntil = System.currentTimeMillis() + 10000;
        orbitBolts(self);
        Fx.rise(self, Material.PURPLE_STAINED_GLASS, 8);
    }

    class AA extends BasicAttackAbility {
        AA() { super("zoe", Material.PINK_STAINED_GLASS, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            double bonus = takeSparkle();
            if (bonus <= 0) return;
            Kit.magic(c, t, bonus);
            Kit.impact(t, Material.YELLOW_STAINED_GLASS);
            Fx.cut(t, Material.MAGENTA_STAINED_GLASS, 2);
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        private Star star;
        Q() {
            super("q_zoe", "Astro-pong !", Material.NETHER_STAR, AbilitySlot.Q,
                    new double[]{8.5, 8, 7.5, 7, 6.5}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(8, 1);
        }
        private double dmg(ChampionStats s) { return byLvl(2, 50) + Kit.at(getLevel(), 50, 80, 110, 140, 170) + 0.60 * s.getFinalAP(); }

        /** Étoile : avance, attend 1 s au bout, puis repart une fois vers le point choisi. */
        private final class Star {
            final Player c; final double dmg; final Fx.Model model; int age = 0;
            Location pos; Vector dir; double left = 8, speed = 12, boosted = 0; int wait = 20; boolean over;
            BukkitTask task;
            Star(Player c, double dmg) {
                this.c = c; this.dmg = dmg;
                pos = c.getLocation().add(0, 1.1, 0);
                dir = Kit.facing(c);
                Material y = Material.YELLOW_CONCRETE;
                model = Fx.model(pos, 0, 0.8, 210, List.of(new Fx.Part(Material.SHROOMLIGHT, 0, 0, 0, 0.45, 0.45, 0.45), new Fx.Part(y, 0, 0, 0, 1.2, 0.18, 0.18),
                        new Fx.Part(y, 0, 0, 0, 0.18, 1.2, 0.18), new Fx.Part(y, 0, 0, 0, 0.18, 0.18, 1.2), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 0, 0.75, 0.75, 0.75)));
                task = Kit.repeat(5, 1, 200, i -> { tick(); if (i == 199) end(); });
            }
            void redirect(Location to) {
                Vector v = to.clone().add(0, 1.1, 0).toVector().subtract(pos.toVector());
                left = Math.max(0.5, v.length());
                dir = v.lengthSquared() < 1e-6 ? Kit.facing(c) : v.normalize();
                speed = 25; wait = 0;
            }
            void tick() {
                if (over) return;
                if (!c.isOnline() || !Kit.hasChampion(c)) { end(); return; }
                model.pose(18 * ++age, 0, speed > 12 ? 1.4 : 0.8, 1); // plus grosse une fois renvoyée
                if (left <= 0) { if (wait-- <= 0) end(); else touch(); return; }
                double move = Math.min(speed / 20, left);
                while (move > 1e-6 && !over) {
                    double st = Math.min(0.5, move);
                    Location next = pos.clone().add(dir.clone().multiply(st));
                    if (next.getBlock().getType().isSolid() || Yasuo.blocksProjectile(c, pos, next)) { end(); return; }
                    pos = next; move -= st; left -= st;
                    if (speed > 12) boosted += st;
                    touch();
                }
                if (!over) model.move(pos);
            }
            void touch() {
                boolean hit = false;
                for (var e : Kit.enemies(c, pos, 2))
                    if (e.getLocation().add(0, 1, 0).distance(pos) <= 1.1) { hit = true; break; }
                if (!hit) return;
                double total = dmg * (1 + 1.5 * Math.min(1, boosted / 16)); // +150 % au plus, selon le trajet
                for (var e : Kit.enemies(c, pos, 2.3))
                    if (Kit.flatDistance(e.getLocation(), pos) <= 1.8 + 0.5) Kit.magic(c, e, total);
                Fx.explode(pos.clone().subtract(0, 1, 0), 1.8, Material.YELLOW_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS);
                pos.getWorld().playSound(pos, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1f, 1.4f);
                end();
            }
            void end() { over = true; task.cancel(); model.remove(); }
        }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (star == null || star.over || System.currentTimeMillis() - start < 250) { cancelCast(); return; }
                Location to = Kit.ground(c, 8);
                star.redirect(to);
                Kit.ring(to, 1.8, Material.YELLOW_STAINED_GLASS, 14);
                recast.close();
                deferCooldown();
                finish(c, s);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_SHOOT, 0.8f, 1.6f);
                return;
            }
            start = System.currentTimeMillis();
            star = new Star(c, dmg(s));
            deferCooldown(); overrideCost(0);
            recast.open(40, () -> finish(c, s));
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f, 1.6f);
        }
        private void finish(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Étoile : %.0f dégâts magiques. Relance : la redirige vers le point visé ; plus elle parcourt de chemin, plus elle fait mal (jusqu'à %.0f).", dmg(s), 2.5 * dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_zoe", "Voleuse de sorts", Material.AMETHYST_CLUSTER, AbilitySlot.W,
                    new double[]{0.25, 0.25, 0.25, 0.25, 0.25}, 6.5, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (stolen == null || System.currentTimeMillis() > stolenUntil) {
                stolen = null; cancelCast(); Kit.msg(c, "Aucun éclat de sort", NamedTextColor.GRAY); return;
            }
            if (!mimic(c, stolen)) { cancelCast(); return; }
            stolen = null;
            energize(c);
            Kit.burst(c.getLocation(), Material.PURPLE_STAINED_GLASS, 1);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 0.8f, 1.5f);
        }
        /** Effet du sort volé ; faux s'il lui faut une cible absente. */
        private boolean mimic(Player c, String spell) {
            if (spell.equals(FLASH)) { Kit.blink(c, 4); return true; }
            var ssm = LolPlugin.getInstance().getSummonerSpellManager();
            Spell x = Spell.valueOf(spell);
            switch (x) {
                case IGNITE, EXHAUST -> {
                    Player e = Kit.aimedChampion(c, 6.5);
                    if (e == null) { Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return false; }
                    if (x == Spell.IGNITE) {
                        Kit.grievousWounds(e, 100);
                        Kit.dot(c, e, byLvl(70, 475), 5, 20, DmgType.TRUE);
                    } else { Kit.slow(e, 0.40, 60); ssm.exhaust(e, 3000); }
                }
                case HEAL -> {
                    Player ally = Kit.aimedAlly(c, 8.5);
                    for (Player p : ally == null ? List.of(c) : List.of(c, ally)) { Kit.heal(c, p, byLvl(80, 318)); Kit.speedDecaying(p, 0.30, 20); }
                }
                case BARRIER -> Kit.shield(c, c, byLvl(100, 460), 50);
                case GHOST -> Kit.speed(c, byLvl(0.24, 0.48), 200);
                case CLEANSE -> {
                    ChampionStats st = getStats();
                    Kit.cleanse(c);
                    Kit.buff(60, () -> st.addTenacity(0.75), () -> st.addTenacity(-0.75));
                }
                case SMITE -> {
                    LivingEntity e = Kit.aimed(c, 6);
                    if (e == null || Kit.isChampion(e)) { Kit.msg(c, "Aucun monstre ni sbire visé", NamedTextColor.GRAY); return false; }
                    Kit.pure(c, e, 600);
                }
                case TELEPORT -> {
                    if (ssm.isOnCooldown(c, x) || !ssm.cast(c, x, null)) return false;
                    ssm.resetCooldown(c, x); // le sort volé ne consomme pas celui de Zoe
                }
            }
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ramasse les éclats laissés par les sorts d'invocateur ennemis (et 10%% des sbires tués) puis lance le sort volé. Accélère de %.0f%% et tire 3 étincelles : %.0f dégâts magiques chacune.",
                    100 * Kit.at(getLevel(), 0.30, 0.40, 0.50, 0.60, 0.70), Kit.at(getLevel(), 15, 25, 35, 45, 55) + 0.10 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_zoe", "Bulle soporifique", Material.PINK_WOOL, AbilitySlot.E,
                    new double[]{18, 17, 16, 15, 14}, 8, 0, DamageType.MAGICAL);
            resourceCost = 80;
            previewLine(8, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (Kit.alive(c)) launch(c, s, c.getEyeLocation(), c.getEyeLocation().getDirection(), dmg, true);
            });
            Kit.sound(c, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 1f, 1.3f);
        }
        private void launch(Player c, ChampionStats s, Location from, Vector dir, double dmg, boolean canPierce) {
            boolean[] over = {false};
            fly(bubble(from, 30), from, dir, 8, 18.5, 1, 14, over);
            Kit.shotFrom(c, from, dir, 8, 0.5, 18.5, false, null, null, e -> hit(c, s, e, dmg), (l, end) -> {
                over[0] = true;
                if (!l.isEmpty() || !Kit.hasChampion(c)) return;
                Vector flat = Kit.flat(dir);
                // Un mur traversé une seule fois : la bulle repart de l'autre côté avec toute sa portée
                if (canPierce && solid(end.clone().add(flat.clone().multiply(0.7))) && solid(end.clone().add(flat.clone().multiply(0.7)).add(0, 1, 0)))
                    for (double x = 1; x <= 8; x += 0.5) {
                        Location out = end.clone().add(flat.clone().multiply(x));
                        if (!solid(out)) { launch(c, s, out, flat, dmg, false); return; }
                    }
                Location floor = end.clone();
                for (int i = 0; i < 4 && !solid(floor.clone().subtract(0, 1, 0)); i++) floor.subtract(0, 1, 0);
                floor.setY(floor.getBlockY());
                if (Kit.free(floor.clone().add(flat.clone().multiply(0.5)))) floor.add(flat.clone().multiply(0.5));
                settle(c, s, end, floor, dmg);
            });
        }
        /** En bout de course, la bulle rebondit 1 s puis devient un piège de 5 s. */
        private void settle(Player c, ChampionStats s, Location from, Location floor, double dmg) {
            Fx.Model b = bubble(from, 122);
            Vector path = floor.clone().add(0, 0.5, 0).toVector().subtract(from.toVector());
            Kit.repeat(0, 1, 20, i -> {
                double k = (i + 1) / 20.0;
                b.move(from.clone().add(path.clone().multiply(k)).add(0, 0.9 * Math.abs(Math.sin(2 * Math.PI * k)), 0));
            });
            List<Fx.Part> tiles = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                double z = -1.25 + 0.5 * i;
                tiles.add(new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0.05, z, 2 * Math.sqrt(2.25 - z * z), 0.04, 0.5));
            }
            Fx.Model[] zone = {null};
            Kit.Trap trap = Kit.trap(c, floor, 1.5, 20, 120, Material.MAGENTA_STAINED_GLASS, false, e -> hit(c, s, e, dmg));
            Kit.repeat(20, 2, 51, i -> { // la bulle respire tant que le piège est armé
                if (!trap.active()) { b.remove(); if (zone[0] != null) zone[0].remove(); return; }
                if (zone[0] == null) zone[0] = Fx.model(floor, 0, 1, 102, tiles);
                if (i % 5 == 0) b.pose(9 * i, 0, i % 10 == 0 ? 1.7 : 1.4, 10);
            });
        }
        private Fx.Model bubble(Location at, int life) {
            return Fx.model(at, 0, 1, life, List.of(new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, 0, 0.8, 0.8, 0.8), new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, 0, 0.75, 0.75, 0.75, 0.78),
                    new Fx.Part(Material.MAGENTA_CONCRETE, 0, 0, 0, 0.28, 0.28, 0.28), new Fx.Part(Material.WHITE_CONCRETE, 0.25, 0.25, 0.25, 0.14, 0.14, 0.14)));
        }
        private boolean solid(Location l) { return l.getBlock().getType().isSolid(); }
        private void hit(Player c, ChampionStats s, LivingEntity e, double dmg) {
            Kit.magic(c, e, dmg);
            if (Kit.isChampion(e)) reduceCooldown(c, getCurrentCooldown(s) * Kit.at(getLevel(), 0.16, 0.195, 0.23, 0.265, 0.30));
            Kit.slow(e, Kit.at(getLevel(), 0.10, 0.15, 0.20, 0.25, 0.30), 28);
            Fx.explode(e.getLocation(), 1.2, Material.PINK_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS);
            if (Kit.alive(e)) Fx.itemOn(e, Material.PINK_PETALS, 2.7, 0.7, 28); // somnolence
            Kit.later(28, () -> { if (Kit.alive(e) && Kit.hasChampion(c)) asleep(c, e, dmg); });
        }
        /** Sommeil de 2,25 s ; le coup qui réveille la cible est doublé en dégâts bruts, plafonné. */
        private void asleep(Player c, LivingEntity e, double cap) {
            Kit.sleep(e, 45);
            if (!Kit.isAsleep(e)) return;
            List<Display> dream = Fx.ringOn(e, 0.8, Material.PINK_CONCRETE, 47); // endormie : lit et cercle, jusqu'au réveil
            dream.addAll(Fx.itemOn(e, Material.PINK_BED, 2.7, 0.8, 47));
            ChampionStats ts = e instanceof Player p && Kit.hasChampion(p) ? Kit.stats(p) : null;
            double mr = ts == null ? 0 : ts.getFinalMagicResist() * 0.30;
            if (ts != null) ts.addBonusMR(-mr);
            double[] before = {Kit.hp(e)};
            boolean[] done = {false};
            Kit.repeat(1, 1, 47, i -> {
                if (done[0]) return;
                boolean awake = !Kit.alive(e) || !Kit.isAsleep(e);
                if (!awake && i < 46) { before[0] = Kit.hp(e); return; }
                done[0] = true;
                Fx.clear(dream);
                if (ts != null) ts.addBonusMR(mr);
                double lost = Kit.alive(e) ? before[0] - Kit.hp(e) : 0;
                if (lost > 0.5 && Kit.hasChampion(c)) { Kit.pure(c, e, Math.min(cap, lost)); Kit.impact(e, Material.PINK_STAINED_GLASS); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bulle : %.0f dégâts magiques, puis la cible s'endort 2,25 s (-30%% de RM). Le coup qui la réveille est doublé en dégâts bruts (max %.0f). Sans cible, la bulle reste au sol 5 s.", dmg(s), dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zoe", "Bond dimensionnel", Material.ENDER_PEARL, AbilitySlot.R,
                    new double[]{11, 8, 5}, 5.75, 0, DamageType.MAGICAL);
            resourceCost = 40;
            previewCircle(5.75, 0.6);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location origin = c.getLocation().clone();
            Location dest = Kit.ground(c, 5.75);
            portal(origin, 31);
            portal(dest, 31);
            Kit.later(8, () -> { // lancement 0,25 s, puis 0,15 s avant la téléportation
                if (!Kit.alive(c) || !Kit.blinkTo(c, dest)) return;
                Kit.slow(c, 0.99, 20); // sur place jusqu'au retour, mais elle peut attaquer et lancer ses sorts
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
                Kit.later(20, () -> {
                    if (!Kit.alive(c) || !Kit.hasChampion(c) || !origin.getWorld().equals(c.getWorld())) return;
                    Kit.blinkTo(c, origin);
                    LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                    Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f);
                });
            });
        }
        /** Portail dressé, ouvert pendant {@code ticks}. */
        private void portal(Location at, int ticks) {
            Material rim = Material.PURPLE_CONCRETE, star = Material.YELLOW_CONCRETE;
            double yaw = at.getYaw();
            Fx.Model m = Fx.model(at, yaw, 0.05, ticks + 1, List.of(new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 1.2, -0.6, 1.3, 2.0, 0.06),
                    new Fx.Part(rim, 0.85, 1.2, -0.6, 0.18, 1.5, 0.18), new Fx.Part(rim, -0.85, 1.2, -0.6, 0.18, 1.5, 0.18), new Fx.Part(rim, 0, 2.35, -0.6, 1.0, 0.18, 0.18), new Fx.Part(rim, 0, 0.1, -0.6, 1.0, 0.18, 0.18),
                    new Fx.Part(rim, 0.65, 2.1, -0.6, 0.4, 0.4, 0.16), new Fx.Part(rim, -0.65, 2.1, -0.6, 0.4, 0.4, 0.16), new Fx.Part(rim, 0.65, 0.3, -0.6, 0.4, 0.4, 0.16), new Fx.Part(rim, -0.65, 0.3, -0.6, 0.4, 0.4, 0.16),
                    new Fx.Part(star, 0.35, 1.6, -0.55, 0.16, 0.16, 0.1), new Fx.Part(star, -0.3, 0.9, -0.55, 0.16, 0.16, 0.1)));
            Kit.later(1, () -> m.pose(yaw, 0, 1, 5));
            Kit.later(ticks - 5, () -> m.pose(yaw, 0, 0.02, 5));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Se téléporte au point visé pendant 1 s, sans pouvoir marcher, puis revient à son point de départ. Elle peut attaquer et lancer ses sorts.";
        }
    }
}
