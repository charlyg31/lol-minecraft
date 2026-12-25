package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.SkinFx;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Twisted Fate, valeurs du wiki LoL. */
public final class TwistedFate extends BaseChampion {

    private int deck = 0;          // Paquet : attaques accumulées
    private double asApplied = 0;  // vitesse d'attaque passive de Paquet

    private static final Material[] CARDS = {Material.BLUE_STAINED_GLASS_PANE, Material.RED_STAINED_GLASS_PANE, Material.YELLOW_STAINED_GLASS_PANE};
    private List<Display> overhead = new ArrayList<>(); // carte au-dessus de la tête
    private long deckShownAt = 0;

    /** Portail de Destinée : six cartes debout en cercle. */
    private static final List<Part> GATE = gate();
    private static List<Part> gate() {
        Material[] m = {Material.BLUE_CONCRETE, Material.RED_CONCRETE, Material.GOLD_BLOCK};
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * i / 3, x = Math.cos(a) * 1.4, z = Math.sin(a) * 1.4;
            l.add(new Part(m[i % 3], x, 1.1, z, 0.5, 0.9, 0.5));
            l.add(new Part(Material.PURPLE_STAINED_GLASS, x, 1.1, z, 0.62, 1.05, 0.38));
        }
        return l;
    }

    public TwistedFate() {
        super("twistedfate", "Twisted Fate", ChampionRole.MID,
                new ChampionStats(604, 52, 0, 24, 30, 0.625, 0, 330, 5.25, 5.5));
        getStats().setGrowthStats(108, 2.5, 4.35, 1.3, 0.025, 0.6);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 333, 39, 8, 0.8);
    }

    @Override public void onTick(Player self) {
        ((W) getAbility(2)).show(self);
        if (deck == 3 && System.currentTimeMillis() - deckShownAt >= 950 && Kit.alive(self) && !Stealth.is(self)) { // carte chargée
            deckShownAt = System.currentTimeMillis();
            Fx.orbit(self, Material.PURPLE_STAINED_GLASS_PANE, 2, 0.9, 20);
        }
    }
    @Override public void onDeath(Player self, Player killer) { Fx.clear(overhead); }
    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(3);
        double want = r == 0 ? 0 : Kit.at(r, 0.15, 0.25, 0.35, 0.45, 0.55);
        getStats().addBonusAttackSpeed(want - asApplied);
        asApplied = want;
    }
    /** Dé pipé : 1 à 6 pièces d'or par unité tuée, plutôt vers le haut. */
    @Override public void onUnitKill(Player self, LivingEntity victim) { roll(self); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill) roll(self); }
    private void roll(Player self) {
        int gold = die();
        if (Math.random() < getStats().getFinalCritChance()) gold += die();
        LolPlugin.getInstance().getGoldManager().addGold(self.getUniqueId(), gold);
        Kit.msg(self, "🎲 +" + gold + " or", NamedTextColor.GOLD);
    }
    private static int die() { return 1 + (int) (6 * Math.pow(Math.random(), 0.75)); }

    class AA extends BasicAttackAbility {
        AA() { super("twistedfate", Material.PAPER, 6.55, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (Kit.rank(c, 3) == 0) return;
            if (deck < 3) { deck++; return; }
            deck = 0;
            Kit.magic(c, t, ((E) getAbility(3)).dmg(s));
            SkinFx.proc(c, 3, t);
            SkinFx.flourish(c, 3);
            Fx.cut(t, Material.PURPLE_STAINED_GLASS, 3);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_twistedfate", "Atouts", Material.MAP, AbilitySlot.Q,
                    new double[]{6, 5.75, 5.5, 5.25, 5}, 14.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewLine(14.5, 0.8);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 105, 150, 195, 240) + 0.50 * s.getBonusAD() + 0.85 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Set<UUID> hit = new HashSet<>(); // chaque ennemi n'est touché qu'une fois
                for (int a = -28; a <= 28; a += 28)
                    Kit.shotFrom(c, c.getEyeLocation(), dir.clone().rotateAroundY(Math.toRadians(a)), 14.5, 0.4, 10, true,
                            CARDS[(a + 28) / 28], e -> !hit.contains(e.getUniqueId()), e -> {
                                hit.add(e.getUniqueId());
                                Kit.magic(c, e, dmg);
                                Fx.cut(e, Material.WHITE_CONCRETE, 1);
                            }, null);
                Kit.sound(c, Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois cartes en éventail : %.0f dégâts magiques aux ennemis traversés.", dmg(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long startedAt = 0;
        private int shown = -1; // carte affichée
        W() {
            super("w_twistedfate", "Bonne pioche", Material.FILLED_MAP, AbilitySlot.W,
                    new double[]{6, 6, 6, 6, 6}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        /** 0 = bleue, 1 = rouge, 2 = dorée ; change toutes les 0,5 s. */
        private int card() { return (int) ((System.currentTimeMillis() - startedAt) / 500 % 3); }
        void show(Player c) {
            if (!recast.active()) return;
            if (card() != shown || overhead.isEmpty() || !overhead.getFirst().isValid()) {
                Fx.clear(overhead);
                if (Kit.alive(c) && !Stealth.is(c)) overhead = Fx.itemOn(c, CARDS[shown = card()], 2.9, 0.8, 16);
            }
            switch (card()) {
                case 0 -> Kit.msg(c, "🟦 Carte bleue", NamedTextColor.BLUE);
                case 1 -> Kit.msg(c, "🟥 Carte rouge", NamedTextColor.RED);
                default -> Kit.msg(c, "🟨 Carte dorée", NamedTextColor.GOLD);
            }
        }
        private double dmg(ChampionStats s, int card) {
            double base = switch (card) {
                case 0 -> Kit.at(getLevel(), 40, 60, 80, 100, 120) + s.getFinalAP();
                case 1 -> Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.70 * s.getFinalAP();
                default -> Kit.at(getLevel(), 15, 22.5, 30, 37.5, 45) + 0.50 * s.getFinalAP();
            };
            double crit = card == 0 ? 0.575 : card == 1 ? 0.35 : 0.25;
            return (base + s.getFinalAD()) * (1 + crit * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!recast.active()) {
                startedAt = System.currentTimeMillis() - 500L * (int) (Math.random() * 3); // première carte au hasard
                deferCooldown(); overrideCost(0);
                recast.open(120, () -> { Fx.clear(overhead); clearCostOverride(); triggerCooldown(c, s); });
                Kit.sound(c, Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
                show(c);
                return;
            }
            int card = card();
            show(c);
            recast.close(); clearCostOverride();
            Fx.clear(overhead);
            overhead = Fx.itemOn(c, CARDS[card], 2.9, 1.2, 120); // carte choisie, plus grande
            EmpoweredAttack.arm(c, 6000, (a, e, normal) -> { Fx.clear(overhead); hit(a, s, e, card); return true; });
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f + card * 0.3f);
        }
        private void hit(Player c, ChampionStats s, LivingEntity t, int card) {
            double dmg = dmg(s, card);
            if (card == 0) {
                Kit.magic(c, t, dmg);
                Kit.resource(c, Kit.at(getLevel(), 70, 90, 110, 130, 150));
                Fx.sphere(t.getLocation().add(0, 1, 0), 1, Material.BLUE_STAINED_GLASS, 10);
                Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            } else if (card == 1) {
                double slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
                Location at = t.getLocation();
                for (LivingEntity e : Kit.enemies(c, at, 3.25)) { Kit.magic(c, e, dmg); Kit.slow(e, slow, 50); }
                Fx.explode(at, 3.25, Material.RED_STAINED_GLASS, Material.RED_CONCRETE);
            } else {
                Kit.magic(c, t, dmg);
                int stun = (int) Kit.at(getLevel(), 20, 25, 30, 35, 40);
                Kit.stun(t, stun);
                Fx.scatter(t.getLocation().add(0, 0.6, 0), 1.4, Material.GOLD_BLOCK, 10);
                if (Kit.alive(t)) Fx.ringOn(t, 0.9, Material.GOLD_BLOCK, stun); // étourdi
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait défiler trois cartes ; relancer choisit celle de la prochaine attaque. Bleue : %.0f dégâts et %.0f mana. Rouge : %.0f en zone et ralentit. Dorée : %.0f et étourdit %.2f s.",
                    dmg(s, 0), Kit.at(getLevel(), 70, 90, 110, 130, 150), dmg(s, 1), dmg(s, 2), Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_twistedfate", "Paquet", Material.BOOK, AbilitySlot.E,
                    new double[]{0}, 0, 0, DamageType.MAGICAL);
        }
        double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 65, 90, 115, 140, 165) + 0.20 * s.getBonusAD() + 0.40 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Paquet est passif (" + deck + "/3)", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +%.0f%% de vitesse d'attaque ; une attaque sur quatre inflige %.0f dégâts magiques bonus.",
                    Kit.at(getLevel(), 15, 25, 35, 45, 55), dmg(s));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long openedAt = 0;
        R() {
            super("r_twistedfate", "Destinée", Material.ENDER_EYE, AbilitySlot.R,
                    new double[]{170, 140, 110}, 55, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!recast.active()) {
                int ticks = (int) Kit.at(getLevel(), 120, 160, 200);
                for (Player p : Kit.allEnemies(c)) {
                    Kit.reveal(c, p, ticks);
                    Fx.itemOn(p, Material.ENDER_EYE, 2.9, 0.9, ticks);
                    Kit.msg(p, "👁 Destinée : tu es révélé !", NamedTextColor.LIGHT_PURPLE);
                }
                openedAt = System.currentTimeMillis();
                deferCooldown(); overrideCost(0);
                recast.open(ticks, () -> { clearCostOverride(); triggerCooldown(c, s); });
                Kit.sound(c, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1f, 0.6f);
                Kit.msg(c, "👁 Vise un endroit et relance pour t'y téléporter", NamedTextColor.LIGHT_PURPLE);
                return;
            }
            if (System.currentTimeMillis() - openedAt < 500
                    || LolPlugin.getInstance().getCCManager().isRooted(c.getUniqueId())) { cancelCast(); return; }
            Location dest = destination(c);
            recast.close(); clearCostOverride();
            // Mêmes cartes au départ et à l'arrivée : les ennemis voient où il va surgir
            BlockDisplay mark = Kit.display(dest, Material.PURPLE_CONCRETE, 0.6f, 0.05f);
            List<Display> ring = Fx.ringOn(mark, 1.5, Material.PURPLE_STAINED_GLASS, 31);
            Fx.Model here = Fx.model(c.getLocation(), 0, 1, 33, GATE), there = Fx.model(dest, 0, 1, 33, GATE);
            Kit.later(33, mark::remove);
            Kit.disarm(c, 30);
            Kit.channel(c, 30, 2, true, i -> { here.pose(i * (8 + i), 0, 1, 2); there.pose(-i * (8 + i), 0, 1, 2); }, done -> {
                here.remove(); there.remove(); Fx.clear(ring); mark.remove();
                if (done && c.getWorld().equals(dest.getWorld())) {
                    Kit.blinkTo(c, dest);
                    Fx.pillar(c.getLocation(), 1.2, 6, Material.PURPLE_STAINED_GLASS, 14);
                    Fx.wave(c.getLocation(), 1.8, Material.GOLD_BLOCK, 10);
                    Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.6f);
                }
            });
        }
        /** Trois blocs devant le champion ennemi visé (même derrière un mur), sinon le point au sol visé. */
        private Location destination(Player c) {
            Player p = Kit.aimedChampion(c, 55);
            if (p == null) return Kit.ground(c, 55);
            Location at = p.getLocation(), near = at.clone().add(Kit.toward(at, c.getLocation()).multiply(3));
            return Kit.free(near) ? near : at;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Révèle tous les champions ennemis pendant %.0f s. Relance : téléportation jusqu'à 55 blocs après 1,5 s (vise un point ou un ennemi révélé).", Kit.at(getLevel(), 6, 8, 10));
        }
    }
}
