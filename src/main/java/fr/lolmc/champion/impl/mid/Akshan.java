package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Akshan, valeurs du wiki LoL. */
public final class Akshan extends BaseChampion {

    private final Stacks dirty = new Stacks(3, 5000); // Fourberie
    private long shieldReadyAt = 0;

    // Cavalier seul : champions ennemis qui ont tué un allié (les « crapules »)
    private static final class Scoundrel { long until; final Set<UUID> victims = new HashSet<>(); }
    private final Map<UUID, Scoundrel> scoundrels = new HashMap<>();
    private final Set<UUID> deadAllies = new HashSet<>();
    private boolean hidden = false;

    public Akshan() {
        super("akshan", "Akshan", ChampionRole.MID,
                new ChampionStats(610, 52, 0, 26, 33, 0.638, 0, 330, 5, 3.75));
        getStats().setGrowthStats(107, 3, 4.7, 1.1, 0.04, 0.65);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 350, 40, 8.2, 0.7);
    }

    // ── Passif : au 3e coup, dégâts magiques et bouclier ──
    private void dirtyHit(Player c, LivingEntity t) {
        if (!Kit.alive(t) || dirty.add(t) < 3) return;
        dirty.consume(t);
        int[] steps = {6, 11, 16};
        Kit.magic(c, t, Kit.byStep(c, steps, 15, 40, 80, 150) + 0.60 * getStats().getFinalAP());
        Kit.impact(t, Material.ORANGE_STAINED_GLASS);
        long now = System.currentTimeMillis();
        if (!Kit.isChampion(t) || now < shieldReadyAt) return;
        shieldReadyAt = now + (long) (1000 * Kit.byStep(c, steps, 16, 12, 8, 4));
        Kit.shield(c, c, Kit.byLevel(c, 40, 280) + 0.35 * getStats().getBonusAD(), 40);
    }

    // ── Crapules et camouflage ──
    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (Kit.rank(c, 2) > 0) trackDeaths(c, now);
        if (!hidden) return;
        if (!Stealth.is(c)) { // fini ou rompu par une action : la recharge part maintenant
            endHidden();
            getAbility(2).triggerCooldown(c, getStats());
            return;
        }
        if (nearCover(c)) Stealth.camouflage(c, 40, 8);
        Vector look = Kit.facing(c);
        for (var en : scoundrels.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null || now > en.getValue().until || !Kit.alive(p) || !p.getWorld().equals(c.getWorld())
                    || p.getLocation().distance(c.getLocation()) > 50) continue;
            Kit.reveal(c, p, 10); // piste de la crapule
            if (look.dot(Kit.toward(c.getLocation(), p.getLocation())) < 0.5) continue;
            Kit.speed(c, Kit.at(Kit.rank(c, 2), 80, 90, 100, 110, 120) / 330, 5);
            var mana = getResourceSystem();
            mana.addCurrent((mana.getMax() - mana.getCurrent()) * 0.12 / 4);
            break;
        }
    }
    private void endHidden() { hidden = false; ((W) getAbility(2)).free(); }
    private void trackDeaths(Player c, long now) {
        scoundrels.values().removeIf(s -> s.until < now);
        var teams = LolPlugin.getInstance().getTeamManager();
        for (Player a : c.getWorld().getPlayers()) {
            if (a.equals(c) || !Kit.hasChampion(a) || !teams.areAllies(c, a)) continue;
            if (a.getGameMode() != GameMode.SPECTATOR) { deadAllies.remove(a.getUniqueId()); continue; }
            if (!deadAllies.add(a.getUniqueId())) continue;
            // Mort à l'instant : le tueur est dans la frise de la partie
            var events = InstanceHelper.gameManager(c).getEvents();
            for (int i = events.size() - 1; i >= 0; i--) {
                var ev = events.get(i);
                if (!ev.type().equals("KILL") || !ev.target().equals(a.getName())) continue;
                Player killer = ev.actor().isEmpty() ? null : Bukkit.getPlayerExact(ev.actor());
                if (killer != null) {
                    Scoundrel s = scoundrels.computeIfAbsent(killer.getUniqueId(), _ -> new Scoundrel());
                    s.until = now + 60_000;
                    s.victims.add(a.getUniqueId());
                    Kit.msg(c, "🎯 " + killer.getName() + " est une crapule (60 s)", NamedTextColor.GOLD);
                }
                break;
            }
        }
    }
    private boolean nearCover(Player c) {
        if (LolPlugin.getInstance().getBushManager().isInBush(c)) return true;
        for (int i = 0; i < 8; i++)
            if (Kit.wallAhead(c.getLocation(), new Vector(Math.cos(i * Math.PI / 4), 0, Math.sin(i * Math.PI / 4)), 2.5)) return true;
        return false;
    }

    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        ((E) getAbility(3)).onTakedown(c);
        Scoundrel s = scoundrels.remove(victim.getUniqueId());
        if (s == null || s.until < System.currentTimeMillis()) return;
        LolPlugin.getInstance().getGoldManager().addGold(c.getUniqueId(), 100);
        Kit.msg(c, "⚖ Crapule punie : +100 or, alliés ressuscités !", NamedTextColor.GOLD);
        Kit.later(20, () -> {
            for (UUID id : s.victims) {
                Player ally = Bukkit.getPlayer(id);
                if (ally == null || !Kit.hasChampion(ally)) continue;
                var game = InstanceHelper.gameManager(ally);
                if (!game.isRunning() || !game.isDead(ally)) continue;
                game.cleanup(id);    // annule le décompte…
                game.onRejoin(ally); // …et fait réapparaître tout de suite
            }
        });
    }
    @Override public void onDeath(Player c, Player killer) {
        if (hidden) { endHidden(); Stealth.end(c); getAbility(2).triggerCooldown(c, getStats()); }
    }

    class AA extends BasicAttackAbility {
        AA() { super("akshan", Material.CROSSBOW, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            dirtyHit(c, t);
            int delay = (int) Math.round(7 / (1 + s.getBonusAttackSpeedRatio()));
            Kit.later(delay, () -> {
                if (!Kit.alive(c) || !Kit.isEnemy(c, t)) return;
                if (c.isSneaking()) { // accroupi : second tir annulé contre de la vitesse
                    Kit.speedDecaying(c, Kit.byLevel(c, 20, 75) * (1 + s.getBonusAttackSpeedRatio()) / 330, 20);
                    return;
                }
                Kit.homing(c, t, 20, Material.ARROW, () -> {
                    Kit.phys(c, t, s.getFinalAD() * (Kit.isMinion(t) ? 1 : 0.5));
                    dirtyHit(c, t);
                });
            });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_akshan", "Vengerang", Material.GOLDEN_HOE, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 8.5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(8.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 75, 105, 135, 165) + 0.70 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), other = Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.2f);
            leg(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 8.5, dmg, other, new HashSet<>(), 5);
        }
        private void strike(Player c, LivingEntity e, double dmg, double other) {
            Kit.phys(c, e, Kit.isChampion(e) ? dmg : dmg * other);
            Kit.reveal(c, e, 20);
            dirtyHit(c, e);
            if (Kit.isChampion(e)) Kit.speedDecaying(c, 0.20 + 0.05 * getStats().getFinalAP() / 100, 20);
        }
        /** Aller : chaque ennemi touché prolonge le vol de 5 blocs ; puis le boomerang revient. */
        private void leg(Player c, Location from, Vector dir, double range, double dmg, double other, Set<UUID> hit, int left) {
            Location[] last = {null};
            Kit.shotFrom(c, from, dir, range, 0.6, 15, true, Material.GOLDEN_HOE, e -> !hit.contains(e.getUniqueId()), e -> {
                hit.add(e.getUniqueId());
                last[0] = e.getLocation();
                strike(c, e, dmg, other);
            }, (all, end) -> {
                if (!Kit.alive(c) || !c.getWorld().equals(end.getWorld())) return;
                double more = last[0] == null ? 0 : 5 - Kit.flatDistance(last[0], end); // 5 blocs après le dernier touché
                boolean wall = from.distance(end) < range - 0.3;
                if (more > 0.5 && !wall && left > 0) { leg(c, end, dir, more, dmg, other, hit, left - 1); return; }
                Vector back = c.getEyeLocation().toVector().subtract(end.toVector());
                if (back.lengthSquared() < 0.5) return;
                Kit.shotFrom(c, end, back, back.length(), 0.6, 24, true, Material.GOLDEN_HOE, null, e -> strike(c, e, dmg, other), null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boomerang : %.0f dégâts physiques à l'aller et au retour (%.0f%% aux sbires et monstres). Chaque ennemi touché allonge sa course ; toucher un champion accélère Akshan.",
                    dmg(s), Kit.at(getLevel(), 40, 50, 60, 70, 80));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_akshan", "Cavalier seul", Material.LEATHER_CHESTPLATE, AbilitySlot.W,
                    new double[]{18, 14, 10, 6, 2}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 30, 20, 10, 0};
        }
        private boolean starting = false;
        void free() { clearCostOverride(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (hidden) { endHidden(); Stealth.end(c); return; } // relance : sort du camouflage, recharge
            if (starting) { cancelCast(); return; }
            deferCooldown();
            overrideCost(0);
            starting = true;
            Kit.later(10, () -> {
                starting = false;
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { free(); triggerCooldown(c, s); return; }
                hidden = true;
                Stealth.camouflage(c, 40, 8);
                Kit.msg(c, "🌫 Camouflé : reste près d'un mur ou dans un buisson", NamedTextColor.GRAY);
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.7f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : un champion ennemi qui tue un allié devient une crapule (60 s) ; l'éliminer rapporte 100 or et ressuscite ses victimes. Actif : camouflage de 2 s, prolongé près d'un mur ou dans un buisson, et +%.0f de vitesse vers les crapules.",
                    Kit.at(getLevel(), 80, 90, 100, 110, 120));
        }
    }

    class E extends BaseAbility {
        private Location anchor;       // point d'accroche ; null : grappin pas lancé
        private boolean swinging = false;
        private BukkitTask task;
        E() {
            super("e_akshan", "Envolée héroïque", Material.LEAD, AbilitySlot.E,
                    new double[]{18, 16.5, 15, 13.5, 12}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 70;
            previewLine(8, 0.8);
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 12, 21, 30, 39, 48) + 0.25 * s.getFinalAD()) * (1 + 0.30 * s.getBonusAttackSpeedRatio());
        }
        void onTakedown(Player c) { if (isOnCooldown(c)) reduceCooldown(c, Math.max(0, getRemainingCooldown(c) - 0.5)); }
        private void stop() {
            if (task != null) { task.cancel(); task = null; }
            anchor = null; swinging = false;
            clearCostOverride();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (swinging) { // 3e temps : saut avec un dernier tir ; la recharge part ici
                stop();
                shoot(c, s);
                Kit.dashForward(c, 4.5, 12, null);
                return;
            }
            if (anchor != null) { deferCooldown(); swing(c, s); return; }
            var hit = c.getWorld().rayTraceBlocks(c.getEyeLocation(), c.getEyeLocation().getDirection(), 8.5);
            if (hit == null || hit.getHitBlock() == null || !hit.getHitBlock().getType().isSolid()) {
                cancelCast(); Kit.msg(c, "Vise un mur ou un obstacle", NamedTextColor.GRAY); return;
            }
            deferCooldown();
            overrideCost(0);
            anchor = hit.getHitPosition().toLocation(c.getWorld());
            Vector line = anchor.toVector().subtract(c.getEyeLocation().toVector());
            if (line.lengthSquared() > 0.1) Kit.beam(c.getEyeLocation(), line, line.length(), Material.GOLD_BLOCK, 10);
            Kit.sound(c, Sound.ITEM_CROSSBOW_SHOOT, 1f, 0.7f);
            Kit.msg(c, "🪝 Accroché : relance pour te balancer", NamedTextColor.GOLD);
            task = Kit.later(43, () -> { stop(); triggerCooldown(c, s); });
        }
        /** 2e temps : tourne autour du point d'accroche en tirant, vers le côté regardé. */
        private void swing(Player c, ChampionStats s) {
            if (task != null) task.cancel();
            swinging = true;
            Location pivot = anchor;
            Vector arm = c.getLocation().toVector().subtract(pivot.toVector()).setY(0);
            double radius = Math.max(1.5, arm.length());
            double side = Kit.facing(c).dot(new Vector(-arm.getZ(), 0, arm.getX())) >= 0 ? 1 : -1;
            double[] angle = {Math.atan2(arm.getZ(), arm.getX())};
            task = Kit.repeat(0, 1, 60, i -> {
                angle[0] += side * 0.6 / radius; // 12 blocs/s
                Location next = c.getLocation();
                next.setX(pivot.getX() + Math.cos(angle[0]) * radius);
                next.setZ(pivot.getZ() + Math.sin(angle[0]) * radius);
                if (!Kit.free(next)) next.add(0, 1, 0);
                boolean stop = i == 59 || !Kit.alive(c) || !Kit.hasChampion(c) || Kit.immobilized(c) || !Kit.free(next)
                        || !c.getWorld().equals(pivot.getWorld()) || !Kit.enemyChampions(c, c.getLocation(), 1.2).isEmpty();
                if (stop) { stop(); triggerCooldown(c, s); return; }
                c.teleport(next);
                c.setFallDistance(0);
                if (i % 5 == 0) shoot(c, s);
            });
        }
        private void shoot(Player c, ChampionStats s) {
            LivingEntity best = null; double bestScore = Double.MAX_VALUE;
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 5.65)) {
                if (!c.canSee(e)) continue;
                double score = e.getLocation().distance(c.getLocation()) - 100 * dirty.get(e); // cible entamée d'abord
                if (score < bestScore) { bestScore = score; best = e; }
            }
            if (best == null) return;
            LivingEntity target = best;
            double dmg = dmg(s);
            Kit.homing(c, target, 30, Material.ARROW, () -> { Kit.phys(c, target, dmg); dirtyHit(c, target); });
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 0.6f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois temps : grappin sur un mur, balancement autour (un tir toutes les 0,25 s, %.0f dégâts physiques), puis saut vers l'avant avec un dernier tir. Une élimination rend le sort presque aussitôt.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private BukkitTask charge;
        private Player target;
        private int bullets;
        R() {
            super("r_akshan", "Bien mérité !", Material.SPECTRAL_ARROW, AbilitySlot.R,
                    new double[]{100, 85, 70}, 25, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 25, 35, 45) + 0.15 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge != null) { charge.cancel(); fire(c, s); return; } // relance : la recharge part ici
            target = Kit.aimedChampion(c, 25);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            deferCooldown();
            overrideCost(0);
            int max = (int) Kit.at(getLevel(), 5, 6, 7);
            bullets = 0;
            long start = System.currentTimeMillis();
            Kit.msg(target, "🎯 Akshan te vise !", NamedTextColor.RED);
            charge = Kit.channel(c, 51, 2, false, i -> {
                int stored = Math.min(max, 1 + (int) ((System.currentTimeMillis() - start) / (2500.0 / (max - 1))));
                if (stored > bullets) {
                    bullets = stored;
                    Kit.msg(c, "🔫 " + bullets + "/" + max + " balles (relance pour tirer)", NamedTextColor.GOLD);
                    Kit.sound(c, Sound.ITEM_CROSSBOW_LOADING_END, 0.7f, 1.2f);
                }
                if (!Kit.alive(target) || !c.getWorld().equals(target.getWorld())) return;
                Vector aim = target.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector());
                if (i % 3 == 0 && aim.lengthSquared() > 0.1) Kit.beam(c.getEyeLocation(), aim, 3, Material.RED_STAINED_GLASS, 6);
                Kit.reveal(c, target, 10);
            }, done -> {
                if (done) { fire(c, s); triggerCooldown(c, s); return; }
                charge = null;
                clearCostOverride();
                triggerCooldown(c, s);
                reduceCooldown(c, getRemainingCooldown(c) - 5); // interrompu : 5 s de recharge
            });
        }
        private void fire(Player c, ChampionStats s) {
            charge = null;
            clearCostOverride();
            Player victim = target;
            double min = min(s);
            Kit.repeat(0, 4, bullets, i -> {
                if (!Kit.alive(c) || !Kit.alive(victim) || !Kit.hasChampion(c) || !c.getWorld().equals(victim.getWorld())) return;
                Vector dir = victim.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector());
                // Le premier ennemi sur la trajectoire prend la balle
                Kit.shotFrom(c, c.getEyeLocation(), dir, 30, 0.6, 32, false, Material.SPECTRAL_ARROW, null, e -> {
                    if (Kit.isMinion(e)) { Kit.pure(c, e, Kit.hp(e) * 2 + 1); return; } // un sbire est exécuté
                    Kit.phys(c, e, min * (1 + 2 * Math.min(1, (1 - Kit.hpRatio(e)) / 0.67)));
                    dirtyHit(c, e);
                }, null);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Verrouille un champion et charge jusqu'à %.0f balles en 2,5 s ; relance pour tirer : %.0f dégâts physiques par balle, jusqu'à %.0f selon les PV manquants. Le premier ennemi touché arrête la balle.",
                    Kit.at(getLevel(), 5, 6, 7), min(s), min(s) * 3);
        }
    }
}
