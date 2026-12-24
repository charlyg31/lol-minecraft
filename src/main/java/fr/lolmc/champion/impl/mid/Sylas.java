package fr.lolmc.champion.impl.mid;

import java.util.List;
import java.util.ArrayList;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** Sylas, valeurs du wiki LoL. */
public final class Sylas extends BaseChampion {

    // Passif Volée de pétricite : cumuls donnés par les sorts, un par attaque
    private static final double PASSIVE_AS = 1.25;
    private int volleys = 0;
    private long volleysUntil = 0;
    private boolean volleyAS = false;

    // R Détournement : champion « emprunté », dont l'instance garde l'état de l'ultime volé
    private BaseChampion source;
    private BaseAbility stolen;
    private long stolenUntil = 0;       // fin de la conservation (90 s)
    private long pendingUntil = 0;      // ultime en plusieurs temps : en cours jusque-là au plus
    private long sourceTickUntil = 0;   // l'instance empruntée continue de vivre après le lancer
    private BaseChampion lastSource;
    private final Map<UUID, Long> stolenFrom = new HashMap<>();
    private BaseAbility[] ownForm;      // sorts de Sylas remplacés par une transformation volée
    private long formUntil = 0;

    public Sylas() {
        super("sylas", "Sylas", ChampionRole.MID,
                new ChampionStats(600, 61, 0, 29, 32, 0.645, 0, 340, 1.75, 9));
        getStats().setGrowthStats(122, 3, 5.2, 2.55, 0.035, 0.9);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 400, 70, 8, 0.8);
    }

    private double bonusHp() { return Math.max(0, hpSystem.getMaxHP() - (stats.getFinalMaxHP() - stats.getBonusHP())); }

    /** Chaîne de pétricite : maillons croisés de z = {@code from} à {@code to}, terminés par une menotte. */
    private static List<Part> chain(double from, double to) {
        List<Part> l = new ArrayList<>();
        int i = 0;
        for (double z = from; z < to - 0.3; z += 0.6, i++)
            l.add(i % 2 == 0 ? new Part(Material.POLISHED_DEEPSLATE, 0, 0, z + 0.3, 0.36, 0.1, 0.62) : new Part(Material.IRON_BLOCK, 0, 0, z + 0.3, 0.1, 0.36, 0.62));
        l.add(new Part(Material.IRON_BLOCK, 0, 0, to, 0.5, 0.5, 0.4));
        l.add(new Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, to, 0.65, 0.65, 0.2));
        return l;
    }
    private static double yaw(Vector dir) { return Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }

    @Override public void onAbilityCast(Player self, int slot) {
        volleys = Math.min(3, volleys + 1);
        volleysUntil = System.currentTimeMillis() + 4000;
        if (!volleyAS) { volleyAS = true; getStats().addBonusAttackSpeed(PASSIVE_AS); }
        EmpoweredAttack.arm(self, 4000, this::volley);
    }

    /** Attaque renforcée : dégâts magiques à la cible et aux ennemis proches. */
    private boolean volley(Player c, LivingEntity t, double normal) {
        ChampionStats s = Kit.stats(c);
        double crit = s.getFinalAD() > 0 ? Math.max(1, normal / s.getFinalAD()) : 1;
        double main = 1.30 * s.getFinalAD() * crit + 0.30 * s.getFinalAP();
        double side = 0.40 * s.getFinalAD() + 0.20 * s.getFinalAP();
        Kit.magic(c, t, Kit.isMonster(t) ? 1.15 * main : main);
        for (var e : Kit.enemies(c, c.getLocation(), 3.65)) {
            if (e.equals(t)) continue;
            if (Kit.isMinion(e) && Kit.hp(e) - side < 25) Kit.pure(c, e, Kit.hp(e) + 25);
            else Kit.magic(c, e, Kit.isMonster(e) ? 1.15 * side : side);
        }
        Fx.slash(c, 3.65, 345, Material.POLISHED_DEEPSLATE); // les chaînes tournoient tout autour
        Fx.cut(t, Material.LIGHT_BLUE_STAINED_GLASS, 2);
        Kit.sound(c, Sound.BLOCK_CHAIN_BREAK, 1f, 0.8f);
        if (--volleys <= 0) { endVolleys(); return true; }
        // Cumul suivant : armé quand la prochaine attaque est de toute façon prête
        long left = volleysUntil - System.currentTimeMillis();
        Kit.later((int) Math.max(1, Math.floor(20 / s.getFinalAttackSpeed()) - 1), () -> {
            if (volleys > 0 && Kit.alive(c) && System.currentTimeMillis() < volleysUntil && !EmpoweredAttack.isArmed(c.getUniqueId()))
                EmpoweredAttack.arm(c, Math.max(50, left), this::volley);
        });
        return true;
    }
    private void endVolleys() { volleys = 0; if (volleyAS) { volleyAS = false; getStats().addBonusAttackSpeed(-PASSIVE_AS); } }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (volleyAS && now >= volleysUntil) endVolleys();
        if (stolen != null) {
            if (pendingUntil > 0 ? stolen.isOnCooldown(self) || now >= pendingUntil : now >= stolenUntil) ((R) getAbility(4)).finish(self);
        }
        if (lastSource != null) {
            if (now >= sourceTickUntil) lastSource = null;
            else try { lastSource.onTick(self); } catch (RuntimeException e) { lastSource = null; }
        }
        if (ownForm != null && now >= formUntil) endForm(self);
    }
    @Override public void onDeath(Player self, Player killer) {
        endVolleys();
        if (lastSource != null) try { lastSource.onDeath(self, killer); } catch (RuntimeException ignored) { }
        lastSource = null;
        endForm(self);
        if (stolen != null && pendingUntil > 0) ((R) getAbility(4)).finish(self);
    }

    /** Transformation volée (Nidalee, Elise, Jayce…) : ses sorts remplacent A, Z et E un moment. */
    private void takeForm(Player c, BaseChampion from) {
        if (ownForm == null) ownForm = new BaseAbility[]{getAbility(1), getAbility(2), getAbility(3)};
        for (int i = 1; i <= 3; i++) if (from.getAbility(i) != null) setAbility(i, from.getAbility(i));
        formUntil = System.currentTimeMillis() + 15_000;
    }
    private void endForm(Player c) {
        if (ownForm == null) return;
        for (int i = 1; i <= 3; i++) setAbility(i, ownForm[i - 1]);
        ownForm = null;
        refreshAll(c);
    }
    private void refreshAll(Player c) { for (int i = 1; i <= 4; i++) refreshSlot(c, i); }

    class AA extends BasicAttackAbility {
        AA() { super("sylas", Material.IRON_CHAIN, 3.05, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_sylas", "Croix du forçat", Material.IRON_BARS, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 7.75, 1.9, DamageType.MAGICAL);
            resourceCost = 55;
            previewCircle(7.75, 1.9);
        }
        private double lash(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.40 * s.getFinalAP(); }
        private double boom(ChampionStats s) { return Kit.at(getLevel(), 60, 115, 170, 225, 280) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double lash = lash(s), boom = boom(s), slow = Kit.at(getLevel(), 0.15, 0.20, 0.25, 0.30, 0.35);
            Location at = Kit.ground(c, 7.75), from = c.getLocation();
            Vector side = Kit.toward(from, at).rotateAroundY(Math.PI / 2).multiply(1.5);
            Kit.slow(c, 0.95, 8);
            // Les deux chaînes se déploient pendant le lancer et restent tendues jusqu'à l'explosion
            for (int sign = -1; sign <= 1; sign += 2) {
                Location start = from.clone().add(side.clone().multiply(sign)).add(0, 0.4, 0);
                double a = yaw(Kit.toward(start, at));
                var m = Fx.model(start, a, 0.05, 20, chain(0, Kit.flatDistance(start, at) + 1));
                Kit.later(3, () -> m.pose(a, 0, 1, 5));
            }
            Kit.ring(at, 1.9, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Set<UUID> hit = new HashSet<>();
                for (int sign = -1; sign <= 1; sign += 2) { // deux chaînes qui se croisent au point visé
                    Location start = from.clone().add(side.clone().multiply(sign));
                    double len = Kit.flatDistance(start, at) + 1;
                    for (var e : Kit.inLine(c, start, Kit.toward(start, at), len, 0.4)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        Kit.magic(c, e, lash);
                        Kit.slow(e, slow, 30);
                        Kit.impact(e, Material.POLISHED_DEEPSLATE);
                    }
                }
                Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.6f);
                Kit.blast(c, at, 1.9, 12, Material.LIGHT_BLUE_STAINED_GLASS, l -> { // 0,6 s plus tard
                    Fx.sphere(at.clone().add(0, 0.8, 0), 1.3, Material.MAGENTA_STAINED_GLASS, 9);
                    at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
                    for (var e : l) Kit.magic(c, e, Kit.isMinion(e) ? 0.40 * boom : boom);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Chaînes croisées : %.0f dégâts magiques et ralentissement, puis explosion au croisement : %.0f dégâts magiques (40%% aux sbires).", lash(s), boom(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_sylas", "Régicide", Material.REDSTONE, AbilitySlot.W,
                    new double[]{12, 10.5, 9, 7.5, 6}, 4.65, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 110, 145, 180, 215) + 0.60 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 20, 40, 60, 80, 100) + 0.30 * s.getFinalAP() + 0.05 * bonusHp(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 4.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), heal = heal(s);
            Fx.trail(c, Material.RED_STAINED_GLASS, 7);
            Kit.dashTo(c, e, 16, () -> {
                boolean champion = Kit.isChampion(e);
                double missing = 1 - Kit.hpRatio(c);
                Kit.magic(c, e, dmg);
                Fx.cut(e, Material.REDSTONE_BLOCK, 3);
                Fx.wave(e.getLocation(), 1.2, Material.RED_STAINED_GLASS, 7);
                if (champion) { // jusqu'au double selon les PV manquants
                    Kit.heal(c, c, heal * (1 + missing));
                    Fx.link(e, c, Material.REDSTONE_BLOCK, 0.15, 10);
                    Fx.rise(c, Material.REDSTONE_BLOCK, missing > 0.5 ? 14 : 8);
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se jette sur la cible : %.0f dégâts magiques. Contre un champion, soigne de %.0f à %.0f selon les PV manquants.", dmg(s), heal(s), 2 * heal(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private long readyAt = 0;
        E() {
            super("e_sylas", "Évasion / Enlèvement", Material.LEAD, AbilitySlot.E,
                    new double[]{13, 12, 11, 10, 9}, 9.5, 0, DamageType.MAGICAL);
            resourceCost = 65;
            previewLine(9.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!recast.active()) { // Évasion
                Kit.dashForward(c, 4, 14.5, null);
                Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 0.8f, 0.8f);
                readyAt = System.currentTimeMillis() + 200;
                deferCooldown(); overrideCost(0);
                recast.open(70, () -> { clearCostOverride(); triggerCooldown(c, s); });
                return;
            }
            if (System.currentTimeMillis() < readyAt) { cancelCast(); return; }
            recast.close(); clearCostOverride(); // Enlèvement
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.7f);
                Location from = c.getEyeLocation().subtract(0, 0.4, 0);
                Vector dir = from.getDirection();
                Fx.Model[] chains = new Fx.Model[2]; // deux chaînes jumelles, larges comme le sort
                for (int k = 0; k < 2; k++) {
                    chains[k] = Fx.model(from, from.getYaw(), 1, 14, chain(-3, 0));
                    chains[k].pose(from.getYaw(), from.getPitch(), 1, 1);
                }
                Vector gap = new Vector(-dir.getZ(), 0, dir.getX()).multiply(0.35);
                Kit.repeat(0, 1, 11, i -> { for (int k = 0; k < 2; k++) chains[k].move(from.clone().add(dir.clone().multiply(0.9 * (i + 1))).add(gap.clone().multiply(k == 0 ? 1 : -1))); });
                Kit.shotFrom(c, from, dir, 9.5, 0.6, 18, false, null, null, e -> {
                    Fx.link(c, e, Material.IRON_BLOCK, 0.16, 12);
                    Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 11);
                    Kit.impact(e, Material.IRON_BLOCK);
                    Kit.magic(c, e, dmg);
                    Kit.stun(e, 10);
                    Kit.reveal(c, e, 20);
                    Kit.dashTo(c, e, 18, () -> {
                        if (!Kit.alive(e)) return;
                        Kit.knockup(e, 10);
                        Fx.explode(e.getLocation(), 1.3, Material.LIGHT_BLUE_STAINED_GLASS, Material.POLISHED_DEEPSLATE);
                    });
                }, (hits, at) -> { for (var m : chains) m.remove(); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée. Relancer dans les 3,5 s : lance ses chaînes, %.0f dégâts magiques, étourdit 0,5 s, puis se tire vers la cible et la projette 0,5 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean flying = false;
        R() {
            super("r_sylas", "Détournement", Material.ENDER_EYE, AbilitySlot.R,
                    new double[]{80, 55, 30}, 10.15, 0, DamageType.MAGICAL);
            resourceCost = 75;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (stolen != null) { castStolen(c, s, t); return; }
            if (flying) { cancelCast(); return; }
            Player e = Kit.aimedChampion(c, 10.15);
            String why = e == null ? "Aucun champion visé" : Kit.champ(e) instanceof Sylas ? "Cet ultime ne se vole pas"
                    : System.currentTimeMillis() < stolenFrom.getOrDefault(e.getUniqueId(), 0L) ? "Ultime déjà volé récemment" : null;
            if (why != null) { cancelCast(); Kit.msg(c, why, NamedTextColor.GRAY); return; }
            deferCooldown(); overrideCost(0);
            flying = true;
            Kit.reveal(c, e, 17);
            Fx.ringOn(e, 1, Material.PURPLE_STAINED_GLASS, 17);
            Kit.homing(c, e, 22, Material.IRON_CHAIN, () -> steal(c, e));
            Kit.later(40, () -> { // chaînes perdues (cible morte, mur de vent…)
                if (!flying) return;
                flying = false; clearCostOverride(); triggerCooldown(c, s);
            });
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.5f);
        }
        private void steal(Player c, Player e) {
            if (!flying || !Kit.hasChampion(e) || !Kit.hasChampion(c)) return;
            BaseChampion copy = LolPlugin.getInstance().getChampionManager().newInstance(Kit.champ(e).getId());
            if (copy == null || copy.getAbility(4) == null) return;
            flying = false;
            source = copy;
            stolen = copy.getAbility(4);
            stolen.setLevel(getLevel());
            stolenUntil = System.currentTimeMillis() + 90_000;
            pendingUntil = 0;
            stolenFrom.put(e.getUniqueId(), System.currentTimeMillis() + (long) (2000 * stolen.getCurrentCooldown(null)));
            Kit.msg(c, "⛓ Ultime volé : " + stolen.getName(), NamedTextColor.LIGHT_PURPLE);
            // L'essence de l'ultime est arrachée puis ramenée le long des chaînes
            Fx.link(c, e, Material.IRON_BLOCK, 0.14, 16);
            Fx.link(c, e, Material.PURPLE_STAINED_GLASS, 0.4, 16);
            Fx.explode(e.getLocation(), 1.5, Material.PURPLE_STAINED_GLASS, Material.AMETHYST_BLOCK);
            Kit.repeat(0, 1, 14, new java.util.function.IntConsumer() {
                final Fx.Model orb = Fx.model(e.getLocation().add(0, 1, 0), 0, 1, 16, List.of(new Part(Material.AMETHYST_BLOCK, 0, 0, 0, 0.45, 0.45, 0.45),
                        new Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 0, 0.8, 0.8, 0.8), new Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 1.1, 0.3, 1.1)));
                final Location start = e.getLocation().add(0, 1, 0);
                @Override public void accept(int i) {
                    if (!Kit.alive(c) || !c.getWorld().equals(start.getWorld())) { orb.remove(); return; }
                    orb.move(start.clone().add(c.getLocation().add(0, 1, 0).toVector().subtract(start.toVector()).multiply((i + 1) / 14.0)));
                    if (i % 2 == 0) orb.pose(i * 25, 0, 1, 2);
                    if (i == 13) { orb.remove(); Fx.rise(c, Material.AMETHYST_BLOCK, 12); }
                }
            });
            refreshSlot(c, 4);
        }
        private void castStolen(Player c, ChampionStats s, Player t) {
            BaseAbility ult = stolen;
            BaseChampion from = source;
            sync(from, s);
            BaseAbility[] before = from.getAbilities().clone();
            // Rapports d'AD convertis en AP : 0,4 AP par 1 % d'AD bonus, le temps du lancer
            double ad = Math.max(0, 0.40 * s.getFinalAP() - s.getBonusAD());
            ult.setLevel(getLevel());
            ult.consumeCancelled(); ult.consumeDeferred();
            s.addBonusAD(ad);
            try { ult.cast(c, s, t); }
            catch (RuntimeException e) {
                LolPlugin.getInstance().getLogger().log(Level.WARNING, "Ultime volé inutilisable : " + ult.getId(), e);
                finishState();
                return;
            } finally { s.addBonusAD(-ad); }
            boolean cancelled = ult.consumeCancelled(), deferred = ult.consumeDeferred();
            if (cancelled) { cancelCast(); return; }
            lastSource = from;
            sourceTickUntil = System.currentTimeMillis() + 30_000;
            boolean form = false;
            for (int i = 1; i <= 3; i++) form |= before[i] != from.getAbility(i);
            if (form) takeForm(c, from);
            Kit.later(1, () -> { if (Kit.hasChampion(c)) refreshAll(c); });
            if (deferred && !form && !ult.isOnCooldown(c)) { // ultime en plusieurs temps : il reste relançable
                if (pendingUntil == 0) pendingUntil = System.currentTimeMillis() + 30_000;
                deferCooldown();
                return;
            }
            finishState(); // la recharge de Détournement part ici
        }
        /** Donne à l'instance empruntée le niveau et les statistiques de Sylas. */
        private void sync(BaseChampion from, ChampionStats s) {
            int level = Sylas.this.getLevelSystem().getLevel();
            from.getLevelSystem().setLevel(level);
            from.getLevelSystem().setAbilityRanks(Sylas.this.getLevelSystem().getAbilityRanks());
            from.onLevelChanged(level);
            ChampionStats f = from.getStats();
            f.addBonusAD(s.getFinalAD() - f.getFinalAD());
            f.addBonusAP(s.getFinalAP() - f.getFinalAP());
            f.addBonusHP(hpSystem.getMaxHP() - f.getFinalMaxHP());
        }
        private void finishState() { stolen = null; source = null; pendingUntil = 0; clearCostOverride(); }
        /** Fin de la conservation ou de l'ultime en plusieurs temps. */
        void finish(Player c) {
            finishState();
            triggerCooldown(c, getStats());
            refreshSlot(c, 4);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            if (stolen != null) return "Volé : " + stolen.getName() + ". " + stolen.getDynamicDescription(s);
            return "Vole l'ultime d'un champion ennemi, à lancer gratuitement dans les 90 s. Le même champion ne peut pas être volé de nouveau avant un long moment.";
        }
    }
}
