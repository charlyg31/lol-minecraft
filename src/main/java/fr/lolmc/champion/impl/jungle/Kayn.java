package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Kayn et ses deux formes (Rhaast, Assassin de l'ombre), valeurs du wiki LoL. */
public final class Kayn extends BaseChampion {

    private enum Form { KAYN, RHAAST, SHADOW }
    private static final double BAR = 500;

    private Form form = Form.KAYN;
    // Passif Faux des Darkin : orbes gagnées sur les champions (rouge : mêlée, bleu : distance)
    private double red = 0, blue = 0;
    private int redOrbs = 0, blueOrbs = 0, sneakTicks = 0, ticks = 0;
    private long startedAt = 0, firstFullAt = 0;
    private final Map<UUID, Long> lastOrb = new HashMap<>();
    // Assassin : dégâts magiques bonus pendant 3 s à l'entrée en combat
    private long lastChampFight = 0, burstUntil = 0;
    private boolean burstReady = true;
    // Passe-muraille
    private long phaseUntil = 0;
    private double phaseMS = 1;
    // Intrusion obscure
    private final Map<UUID, Long> trespassMarks = new HashMap<>();
    private Player host;

    // Faux géante : manche vers l'avant (longueur 7), lame qui retombe au bout ; mains d'ombre sur l'hôte
    private static List<Part> scythe(Material blade) {
        return List.of(new Part(Material.BLACK_CONCRETE, 0, 0.4, 2.9, 0.2, 0.2, 5.8), new Part(Material.NETHERITE_BLOCK, 0, 0.4, 5.9, 0.4, 0.5, 0.5),
                new Part(blade, 0, 0.45, 6.5, 0.12, 0.75, 1.0, 0.3), new Part(blade, 0, 0.1, 6.75, 0.1, 0.8, 0.5, 0.7),
                new Part(blade, 0, 0.7, 5.3, 0.12, 0.45, 1.0, -0.2), new Part(Material.SHROOMLIGHT, 0, 0.45, 5.95, 0.44, 0.18, 0.18));
    }
    private static List<Part> hands(Material m) {
        return List.of(new Part(Material.BLACK_CONCRETE, 0.7, 1.0, 0, 0.16, 1.5, 0.3, 0.3), new Part(Material.BLACK_CONCRETE, -0.7, 1.0, 0, 0.16, 1.5, 0.3, -0.3),
                new Part(Material.BLACK_CONCRETE, 0, 1.0, 0.7, 0.3, 1.5, 0.16, -0.3), new Part(Material.BLACK_CONCRETE, 0, 1.0, -0.7, 0.3, 1.5, 0.16, 0.3),
                new Part(m, 0, 0.9, 0, 1.2, 1.8, 1.2), new Part(m, 0, 2.5, 0, 0.5, 0.5, 0.5, 0.78));
    }
    private Material color() {
        return form == Form.RHAAST ? Material.RED_STAINED_GLASS : form == Form.SHADOW ? Material.BLUE_STAINED_GLASS : Material.PURPLE_STAINED_GLASS;
    }
    /** Modèle accroché à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; disparaît si elle meurt ou devient invisible. */
    private static Fx.Model attach(LivingEntity e, double height, double scale, double spin, int ticks, List<Part> parts) {
        Fx.Model m = Fx.model(e.getLocation().add(0, height, 0), e.getLocation().getYaw(), scale, ticks + 1, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(e) || e instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            Location at = e.getLocation().add(0, height, 0);
            m.move(at);
            if (spin != 0) m.pose(spin * (i + 1), 0, scale, 1);
            else if (i % 2 == 0) m.pose(at.getYaw(), 0, scale, 2);
        });
        return m;
    }
    /** Bande au sol de la longueur et de la largeur exactes du sort, pendant {@code ticks}. */
    private static void strip(Location from, Vector dir, double length, double width, Material fill, Material edge, int ticks) {
        double yaw = from.clone().setDirection(dir).getYaw(), w = width / 2;
        Fx.Model m = Fx.model(from, yaw, 0.05, ticks, List.of(
                new Part(fill, 0, 0.06, length / 2, width, 0.03, length),
                new Part(edge, w, 0.1, length / 2, 0.1, 0.1, length), new Part(edge, -w, 0.1, length / 2, 0.1, 0.1, length)));
        Kit.later(1, () -> m.pose(yaw, 0, 1, 4));
    }

    public Kayn() {
        super("kayn", "Kayn", ChampionRole.JUNGLE,
                new ChampionStats(655, 68, 0, 38, 32, 0.669, 0, 340, 1.75, 8));
        getStats().setGrowthStats(103, 3.3, 4.5, 2.05, 0.027, 0.75);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 410, 50, 11.5, 0.95);
    }

    // ── Passif et transformation ──

    private void orb(Player self, boolean melee, double points) {
        if (form != Form.KAYN) return;
        double min = startedAt == 0 ? 0 : (System.currentTimeMillis() - startedAt) / 60000.0;
        double v = points * (3 + 7.39 * Math.min(1, min / 20));
        if (melee) { red = Math.min(BAR, red + v); redOrbs++; } else { blue = Math.min(BAR, blue + v); blueOrbs++; }
        if (firstFullAt == 0 && (red >= BAR || blue >= BAR)) firstFullAt = System.currentTimeMillis();
    }
    private boolean available(Form f) {
        if (firstFullAt == 0) return false;
        if (f == Form.RHAAST ? red >= BAR : blue >= BAR) return true;
        int orbs = f == Form.RHAAST ? redOrbs : blueOrbs;
        return System.currentTimeMillis() - firstFullAt >= 240_000L - 5000L * orbs; // l'autre forme, plus tard
    }

    @Override public void onTick(Player self) {
        if (startedAt == 0) startedAt = System.currentTimeMillis();
        if (form != Form.KAYN || firstFullAt == 0) return;
        if (ticks++ % 40 == 0) Kit.msg(self, "Transformation prête : accroupi hors combat, regarde "
                + (available(Form.RHAAST) ? "le sol (Rhaast)" : "") + (available(Form.RHAAST) && available(Form.SHADOW) ? " ou " : "")
                + (available(Form.SHADOW) ? "le ciel (Assassin de l'ombre)" : ""), NamedTextColor.LIGHT_PURPLE);
        float pitch = self.getLocation().getPitch();
        Form want = pitch > 60 ? Form.RHAAST : pitch < -60 ? Form.SHADOW : Form.KAYN;
        if (!self.isSneaking() || getHPSystem().isInCombat() || want == Form.KAYN || !available(want)) { sneakTicks = 0; return; }
        if (++sneakTicks >= 5) transform(self, want);
    }

    private void transform(Player self, Form f) {
        form = f;
        Kit.untargetable(self, 120);
        Kit.stun(self, 120);
        Material m = f == Form.RHAAST ? Material.RED_STAINED_GLASS : Material.BLUE_STAINED_GLASS;
        Fx.tornado(self.getLocation(), 1.6, 3.6, m, 116);
        attach(self, 0, 1, 9, 118, hands(m));
        Kit.sound(self, Sound.ENTITY_WITHER_SPAWN, 0.7f, f == Form.RHAAST ? 0.8f : 1.5f);
        Kit.later(120, () -> {
            if (!Kit.alive(self)) return;
            Fx.explode(self.getLocation(), 3, m, Material.BLACK_CONCRETE);
            Fx.pillar(self.getLocation(), 1.6, 6, m, 18);
            getHPSystem().setCurrentHP(getHPSystem().getMaxHP());
            getResourceSystem().fill();
            Kit.msg(self, f == Form.RHAAST ? "Rhaast a pris le contrôle !" : "Kayn maîtrise l'ombre !", NamedTextColor.LIGHT_PURPLE);
            for (int i = 1; i <= 4; i++) refreshSlot(self, i);
        });
    }

    private void champFight(Player self) {
        long now = System.currentTimeMillis();
        if (form == Form.SHADOW && (burstReady || now - lastChampFight > 8000)) { burstUntil = now + 3000; burstReady = false; }
        lastChampFight = now;
        phaseUntil = Math.min(phaseUntil, now + 1500); // Passe-muraille écourté en combat
    }

    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        if (!(t instanceof Player p) || !Kit.isChampion(p)) return;
        long now = System.currentTimeMillis();
        trespassMarks.put(p.getUniqueId(), now + 3150);
        if (now - lastOrb.getOrDefault(p.getUniqueId(), 0L) >= 1000) {
            lastOrb.put(p.getUniqueId(), now);
            boolean melee = Kit.champ(p).getAutoAttackRange() <= 4;
            orb(self, melee, melee ? 2 : 3);
        }
        champFight(self);
        if (form == Form.SHADOW && now < burstUntil) Kit.magic(self, p, dealt * Kit.byLevel(self, 0.20, 0.40));
        if (form == Form.RHAAST && ability) {
            double bonusHp = Math.max(0, getHPSystem().getMaxHP() - 655 - getStats().growthAt(103));
            Kit.heal(self, self, dealt * (0.25 + 0.005 * bonusHp / 100));
        }
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker != null) champFight(self);
    }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        boolean melee = !Kit.hasChampion(victim) || Kit.champ(victim).getAutoAttackRange() <= 4;
        orb(self, melee, melee ? 6 : 7);
    }
    @Override public void onDeath(Player self, Player killer) { phaseUntil = 0; sneakTicks = 0; }

    /** Pendant l'intrusion, seule la sortie est possible. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (host != null && slot != 4) return;
        super.tryUseAbility(c, slot, target);
    }

    // ── Sorts ──

    class AA extends BasicAttackAbility {
        AA() { super("kayn", Material.NETHERITE_HOE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { phaseUntil = 0; }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kayn", "Moisson cruelle", Material.IRON_HOE, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 3.5, 0, DamageType.PHYSICAL);
            resourceCost = 40;
            previewLine(3.5, 2.5);
        }
        private double base(ChampionStats s) { return Kit.at(getLevel(), 75, 105, 135, 165, 195) + 0.85 * s.getBonusAD(); }
        private void hit(Player c, ChampionStats s, LivingEntity e) {
            double d;
            if (form == Form.RHAAST) {
                d = 0.65 * s.getFinalAD() + (0.06 + 0.035 * s.getBonusAD() / 100) * Kit.maxHp(e);
                if (Kit.isMonster(e)) d = Math.min(d, Kit.at(getLevel(), 200, 250, 300, 350, 400));
            } else d = base(s);
            if (!Kit.isChampion(e)) d += 40;
            Kit.phys(c, e, d);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Fx.trail(c, color(), 7);
            Kit.dashThrough(c, Kit.facing(c), 3.5, 12, 0.75, e -> { hit(c, s, e); Fx.cut(e, color(), 1); return false; }, () -> {
                for (var e : Kit.enemies(c, c.getLocation(), 2.75)) hit(c, s, e);
                Fx.slash(c, 2.75, 360, color());
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            if (form == Form.RHAAST) return String.format("Ruée puis coup de faux : chacun inflige %.0f + %.1f%% des PV max en dégâts physiques.",
                    0.65 * s.getFinalAD(), 6 + 3.5 * s.getBonusAD() / 100);
            return String.format("Ruée puis coup de faux : chacun inflige %.0f dégâts physiques (+40 aux sbires et monstres).", base(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kayn", "Entaille sombre", Material.STONE_HOE, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 7, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(7, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 85, 130, 175, 220, 265) + 1.10 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), len = form == Form.SHADOW ? 9 : 7;
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            if (form != Form.SHADOW) Kit.slow(c, 0.99, 11); // l'ombre de l'Assassin frappe à sa place
            strip(from, dir, len, 1.8, Material.GRAY_STAINED_GLASS, color(), 12);
            // La faux se lève puis s'abat sur toute la ligne, au tick de l'impact
            double yaw = from.clone().setDirection(dir).getYaw();
            Fx.Model scythe = Fx.model(from, yaw, len / 7, 19, scythe(color()));
            scythe.pose(yaw, -85, len / 7, 1);
            Kit.later(7, () -> scythe.pose(yaw, 0, len / 7, 4));
            Kit.later(11, () -> {
                if (!Kit.alive(c) || form != Form.SHADOW && !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) { scythe.remove(); return; }
                for (var e : Kit.inLine(c, from, dir, len, 0.9)) {
                    Kit.phys(c, e, dmg);
                    if (form == Form.RHAAST) Kit.knockup(e, 20);
                    Kit.slowDecaying(e, 0.90, 30);
                }
                Fx.crack(from, dir, len, color(), 8);
                Fx.wave(from.clone().add(dir.clone().multiply(len - 1)), 1.4, color(), 8);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Entaille en ligne : %.0f dégâts physiques et ralentissement de 90%% dégressif (1,5 s).%s", dmg(s),
                    form == Form.RHAAST ? " Projette en l'air 1 s." : form == Form.SHADOW ? " L'ombre frappe plus loin, sans immobiliser Kayn." : "");
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kayn", "Passe-muraille", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{21, 19, 17, 15, 13}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 90;
        }
        @Override public double getCurrentCooldown(ChampionStats s) {
            return form == Form.SHADOW ? 10 * (s == null ? 1 : s.getCooldownMultiplier()) : super.getCurrentCooldown(s);
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 90, 100, 110, 120, 130) + 0.45 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            double heal = heal(s);
            int dur = now - lastChampFight < 3000 ? 30 : (int) Kit.at(getLevel(), 140, 150, 160, 170, 180);
            speed(1.40);
            phaseUntil = now + dur * 50L;
            boolean[] state = {false, false}; // terrain déjà traversé, terminé
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.repeat(1, 1, dur + 1, i -> {
                if (state[1]) return;
                if (i >= dur || System.currentTimeMillis() >= phaseUntil || !Kit.alive(c) || Kit.immobilized(c)) {
                    state[1] = true; phaseUntil = 0; speed(1);
                    return;
                }
                if (form == Form.SHADOW) cc.clearSlows(c.getUniqueId());
                if (i % 10 == 0) Fx.trail(c, color(), 10);
                if (i % 4 != 0 || !crossWall(c)) return;
                if (form == Form.SHADOW) speed(1.70);
                if (!state[0]) { state[0] = true; Kit.heal(c, c, heal); }
            });
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 0.6f);
        }
        private void speed(double m) { getStats().multiplyMS(m / phaseMS); phaseMS = m; }
        /** Traverse le mur juste devant (8 blocs d'épaisseur au plus), s'il y a du sol derrière. */
        private boolean crossWall(Player c) {
            Vector dir = Kit.facing(c);
            Location from = c.getLocation();
            if (!Kit.wallAhead(from, dir, 1)) return false;
            boolean inside = false;
            for (double d = 0.5; d <= 9; d += 0.5) {
                Location l = from.clone().add(dir.clone().multiply(d));
                if (!Kit.free(l)) { inside = true; continue; }
                if (!inside) continue;
                for (int y = 1; y <= 4; y++)
                    if (l.clone().subtract(0, y, 0).getBlock().getType().isSolid()) {
                        Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 1.2f);
                        Fx.sphere(from.clone().add(0, 1, 0), 0.9, color(), 10);
                        return Kit.blinkTo(c, l);
                    }
            }
            return false;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vitesse +40%% et traverse les murs en marchant dessus pendant %.1f s (1,5 s en combat contre un champion). Le premier mur traversé rend %.0f PV.",
                    Kit.at(getLevel(), 7, 7.5, 8, 8.5, 9), heal(s));
        }
    }

    class R extends BaseAbility {
        private long enteredAt;
        private BukkitTask task;
        private Fx.Model grip; // ombre accrochée à l'hôte
        R() {
            super("r_kayn", "Intrusion obscure", Material.WITHER_SKELETON_SKULL, AbilitySlot.R,
                    new double[]{120, 100, 80}, 5.5, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 1.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (host != null) {
                if (System.currentTimeMillis() - enteredAt < 750) { cancelCast(); return; }
                leave(c, s);
                return;
            }
            Player target = Kit.aimedChampion(c, (form == Form.SHADOW ? 7.5 : 5.5) + 0.65);
            if (target == null || trespassMarks.getOrDefault(target.getUniqueId(), 0L) < System.currentTimeMillis()) {
                cancelCast(); Kit.msg(c, "Vise un champion blessé récemment", NamedTextColor.GRAY); return;
            }
            host = target; enteredAt = System.currentTimeMillis();
            deferCooldown(); overrideCost(0);
            Kit.sound(c, Sound.ENTITY_VEX_CHARGE, 1f, 0.6f);
            Location start = c.getLocation();
            Fx.trail(c, color(), 5);
            Fx.link(c, target, Material.BLACK_STAINED_GLASS, 0.15, 5);
            // Ruée de 0,25 s, puis au plus 2,5 s dans l'hôte
            task = Kit.repeat(0, 1, 56, i -> {
                if (host == null) return;
                if (!Kit.alive(c)) { host = null; if (grip != null) grip.remove(); clearCostOverride(); triggerCooldown(c, s); return; }
                if (i >= 55 || !Kit.alive(host) || !host.getWorld().equals(c.getWorld())) {
                    leave(c, s); triggerCooldown(c, s); refreshSlot(c, 4); return;
                }
                Kit.untargetable(c, 3);
                if (i == 5) grip = attach(host, 0, 1, 12, 52, hands(color()));
                if (i >= 5) Stealth.set(c, 3, 0, false);
                if (i % 5 == 0) { Kit.disarm(c, 6); Kit.reveal(c, host, 10); }
                Location at = host.getLocation();
                if (i < 5) at = start.clone().add(at.toVector().subtract(start.toVector()).multiply((i + 1) / 5.0));
                at.setYaw(c.getLocation().getYaw()); at.setPitch(c.getLocation().getPitch());
                c.teleport(at);
            });
        }
        private void leave(Player c, ChampionStats s) {
            Player h = host;
            host = null;
            if (task != null) { task.cancel(); task = null; }
            clearCostOverride();
            if (grip != null) { grip.remove(); grip = null; }
            if (Kit.alive(h) && h.getWorld().equals(c.getWorld())) {
                if (form == Form.RHAAST) {
                    double pct = 0.15 + 0.10 * s.getBonusAD() / 100;
                    Kit.phys(c, h, pct * Kit.maxHp(h));
                    Kit.heal(c, c, 0.75 * pct * Kit.maxHp(h));
                } else Kit.phys(c, h, dmg(s));
                Fx.explode(h.getLocation(), 2, color(), Material.BLACK_CONCRETE);
                Fx.slash(h.getLocation().add(0, 1, 0), Kit.facing(c), 2.5, 360, color());
                Fx.cut(h, Material.BLACK_CONCRETE, 3);
            }
            if (form == Form.SHADOW) burstReady = true;
            Fx.trail(c, color(), 7);
            Kit.dashForward(c, form == Form.SHADOW ? 5 : 3, 15, null);
            Kit.sound(c, Sound.ENTITY_VEX_DEATH, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            String d = form == Form.RHAAST ? String.format("%.0f%% des PV max de la cible en dégâts physiques et soigne Rhaast", 15 + 10 * s.getBonusAD() / 100)
                    : String.format("%.0f dégâts physiques", dmg(s));
            return "S'infiltre dans un champion blessé récemment (2,75 s au plus, intouchable). Relance : sort vers l'avant et inflige " + d + ".";
        }
    }
}
