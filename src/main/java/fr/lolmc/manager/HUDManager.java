package fr.lolmc.manager;
import fr.lolmc.util.Compat;

import fr.lolmc.LolPlugin;
import fr.lolmc.util.WorldContext;

import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.stats.HPSystem;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

public class HUDManager {

    private final ChampionManager championManager;

    public HUDManager(ChampionManager championManager) {
        this.championManager = championManager;
        startTasks();
    }

    private void startTasks() {
        // ── Affichage ActionBar + sync HP Minecraft — toutes les 2 ticks ──
        new BukkitRunnable() {
            @Override public void run() {
                for (Player p : WorldContext.getGamePlayers()) {
                    if (!WorldContext.isInGameWorld(p)) continue;
                    if (!championManager.hasChampion(p)) continue;
                    BaseChampion champ = championManager.getChampion(p);
                    updateHUD(p, champ);
                    // Filet de sécurité : toute source de dégâts qui met le HPSystem à 0 sans
                    // passer par DamageUtil (feu, passifs, runes...) doit quand même tuer le joueur.
                    if (champ.getHPSystem().isDead() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR
                            && !fr.lolmc.champion.kit.Kit.survives(p, null)) {
                        triggerDeath(p, null);
                    }
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 0L, 2L);

        // ── Regen HP + Ressource — toutes les 100 ticks (5s) ──
        new BukkitRunnable() {
            @Override public void run() {
                for (Player p : WorldContext.getGamePlayers()) {
                    if (!WorldContext.isInGameWorld(p)) continue;
                    if (!championManager.hasChampion(p)) continue;
                    if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue; // mort : pas de regen
                    BaseChampion champ = championManager.getChampion(p);
                    HPSystem hp = champ.getHPSystem();
                    ResourceSystem res = champ.getResourceSystem();

                    hp.tickRegen();
                    res.tickRegen();
                    syncMinecraftHP(p, hp);
                    // Ticks passifs dependants du champion
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 100L, 100L);

        // ── Flow Yasuo : +flow si le joueur bouge — toutes les 4 ticks ──
        new BukkitRunnable() {
            @Override public void run() {
                for (Player p : WorldContext.getGamePlayers()) {
                    if (!WorldContext.isInGameWorld(p)) continue;
                    if (!championManager.hasChampion(p)) continue;
                    BaseChampion champ = championManager.getChampion(p);
                    ResourceSystem res = champ.getResourceSystem();
                    if (res.getType() == ResourceSystem.ResourceType.FLOW) {
                        // Si le joueur se déplace
                        if (p.getVelocity().lengthSquared() > 0.01) {
                            res.addFlow(0.5); // +0.5 flow par 4 ticks de mouvement
                        }
                    }
                    if (res.getType() == ResourceSystem.ResourceType.ENERGY) {
                        // Énergie: regen rapide (50/5s = 2/tick environ)
                        res.setCurrent(Math.min(res.getMax(), res.getCurrent() + 0.4));
                    }
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 0L, 4L);
    }

    // ── Mise à jour de l'affichage ────────────────────────────────

    public void updateHUD(Player player, BaseChampion champ) {
        HPSystem hp = champ.getHPSystem();
        ResourceSystem res = champ.getResourceSystem();

        // ── 1. Sync HP vers Minecraft ──
        syncMinecraftHP(player, hp);

        // ── 2. Barre EXP = ressource ──
        updateExpBar(player, res);

        // ── 3. ActionBar = HP + Ressource ──
        updateActionBar(player, champ, hp, res);

        // ── 4. Nourriture désactivée (toujours à 20) ──
        player.setFoodLevel(20);
        player.setSaturation(20f);

        // ── 5. Vitesse de mouvement LoL → Minecraft ──
        applyMovementSpeed(player, champ.getStats());

        // (la cadence d'AA est gérée par AutoAttackManager, pas par le cooldown du slot)

        // ── 6. Nametag barre de vie pour les autres joueurs ──
        updatePlayerHealthBar(player, champ);
    }

    /**
     * Convertit la vitesse de mouvement LoL en vitesse Minecraft.
     * LoL: vitesse base ~325-360, max ~500+
     * Minecraft walkSpeed: 0.2 = normal (100%%), range 0.0..1.0
     * Mapping: LoL 330 = MC 0.2, LoL 500 = MC 0.35
     */
    private void applyMovementSpeed(Player player, fr.lolmc.stats.ChampionStats stats) {
        double lolMS = stats.getFinalMovementSpeed();
        // Formule: mc_speed = (lolMS / 330.0) * 0.2
        float mcSpeed = (float) Math.clamp((lolMS / 330.0) * 0.2, 0.05, 1.0);
        if (Math.abs(player.getWalkSpeed() - mcSpeed) > 0.001f) {
            player.setWalkSpeed(mcSpeed);
        }
    }

    private void syncMinecraftHP(Player player, HPSystem hp) {
        // Mettre maxHealth à 40 (fixe)
        var attr = player.getAttribute(Compat.maxHealth());
        if (attr != null && attr.getValue() != 40.0) {
            attr.setBaseValue(40.0);
        }
        // Calculer HP Minecraft proportionnel
        double mcHP = hp.toMinecraftHealth();
        if (Math.abs(player.getHealth() - mcHP) > 0.1) {
            player.setHealth(Math.clamp(mcHP, 0.1, 40.0));
        }
    }

    private void updateExpBar(Player player, ResourceSystem res) {
        // Barre EXP = niveau du champion (pas la ressource)
        // La ressource est affichée dans l'ActionBar uniquement
        // On n'utilise plus setLevel/setExp pour la ressource car
        // ça interfère avec l'affichage visuel de la barre en jeu
        // → niveau du champion géré dans LevelSystem directement
    }

    private void updateActionBar(Player player, BaseChampion champ,
                                  HPSystem hp, ResourceSystem res) {
        // ── HP bar en texte ──
        int hpCur = (int) hp.getCurrentHP();
        int hpMax = (int) hp.getMaxHP();

        // Construire une mini barre de vie (20 segments)
        int filled = Math.round(hp.getHPRatio() * 20);
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < 20; i++) bar.append(i < filled ? "❤" : "♡");

        // Couleur de la barre selon HP
        NamedTextColor hpColor;
        float ratio = hp.getHPRatio();
        if (ratio > 0.5f)      hpColor = NamedTextColor.GREEN;
        else if (ratio > 0.25f) hpColor = NamedTextColor.YELLOW;
        else                    hpColor = NamedTextColor.RED;

        // ── Ressource ──
        Component resourceComp;
        if (res.hasResource()) {
            int resCur = (int) res.getCurrent();
            int resMax = (int) res.getMax();
            String symbol = res.getSymbol();
            // Mini barre de ressource (10 segments)
            int resFilled = Math.round(res.getRatio() * 10);
            String resBar = "█".repeat(resFilled) + "░".repeat(10 - resFilled);
            resourceComp = Component.text(
                String.format("  %s [%s] %d/%d", symbol, resBar, resCur, resMax),
                res.getColor()
            ).decoration(TextDecoration.ITALIC, false);
        } else {
            resourceComp = Component.empty();
        }

        // ── Niveau du champion + indicateur de point de compétence ──
        int champLevel = champ.getLevelSystem().getLevel();
        boolean hasPoint = champ.getLevelSystem().hasSkillPoint();
        Component levelComp = Component.text(
            String.format("⭐%d ", champLevel),
            NamedTextColor.AQUA
        ).decoration(TextDecoration.ITALIC, false);
        if (hasPoint) {
            levelComp = levelComp.append(Component.text("[+] ", NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false));
        }

        Component actionBar = levelComp.append(Component.text(
            String.format("❤ %d/%d  %s", hpCur, hpMax, bar),
            hpColor
        ).decoration(TextDecoration.ITALIC, false))
         .append(resourceComp);

        // ── Or + CS + temps de partie, sur cette même barre (évite le clignotement d'un 2e système concurrent) ──
        var gm = fr.lolmc.instance.InstanceHelper.gameManager(player);
        var goldMgr = LolPlugin.getInstance().getGoldManager();
        if (gm != null && gm.isGameRunning() && goldMgr != null) {
            long secs = gm.getElapsedSeconds();
            int gold = goldMgr.getGold(player.getUniqueId());
            var msb = LolPlugin.getInstance().getMatchScoreboard();
            var mstats = msb != null ? msb.getStats().get(player.getUniqueId()) : null;
            int cs = mstats != null ? mstats.cs : 0;
            actionBar = actionBar.append(Component.text(
                String.format("  ⏱%02d:%02d  CS%d  💰%d", secs / 60, secs % 60, cs, gold),
                NamedTextColor.GOLD
            ).decoration(TextDecoration.ITALIC, false));
        }

        player.sendActionBar(actionBar);
    }

    // ── Méthodes publiques utilisées par les sorts ────────────────

    /**
     * Inflige des dégâts LoL au joueur cible.
     * Met à jour HPSystem + HP Minecraft.
     */
    public void dealDamage(Player victim, double amount, ChampionManager mgr) {
        if (!mgr.hasChampion(victim)) return;
        BaseChampion champ = mgr.getChampion(victim);
        HPSystem hp = champ.getHPSystem();
        hp.takeDamage(amount);
        syncMinecraftHP(victim, hp);
        if (hp.isDead()) onDeath(victim);
    }

    /**
     * Soigne le joueur.
     */
    public void healPlayer(Player player, double amount) {
        if (!championManager.hasChampion(player)) return;
        HPSystem hp = championManager.getChampion(player).getHPSystem();
        hp.heal(amount);
        syncMinecraftHP(player, hp);
    }

    /**
     * Mort d'un champion (PV LoL à 0). Le joueur ne meurt pas au sens Minecraft : on traite
     * directement récompenses/annonces (EntityDeathListener) puis le respawn.
     *
     * @param killer tueur connu, ou null : le dernier champion ennemi l'ayant blessé dans les
     *               10 s obtient alors le kill (mort achevée par un sbire, une tourelle…)
     */
    public void triggerDeath(Player victim, Player killer) {
        // Éviter de déclencher deux fois si déjà en spectateur
        if (victim.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        var plugin = LolPlugin.getInstance();
        if (killer == null) {
            var last = fr.lolmc.instance.InstanceHelper.rewardManager(victim).getLastAttacker(victim.getUniqueId());
            Player p = last != null ? plugin.getServer().getPlayer(last) : null;
            var tm = plugin.getTeamManager();
            if (p != null && p.isOnline() && !p.equals(victim) && championManager.hasChampion(p)
                    && tm.getTeam(p) != tm.getTeam(victim)) killer = p;
        }
        // Crêtes de braises / d'intuition : transférées au champion qui tue le porteur (wiki)
        fr.lolmc.game.JungleBuffs.transferOnKill(victim, killer);
        var deaths = plugin.getEntityDeathListener();
        if (deaths != null) deaths.handleChampionDeath(victim, killer);
        // Respawn : timer de la partie (table LoL + BossBar), sinon timer simple (hors partie)
        var gm = fr.lolmc.instance.InstanceHelper.gameManager(victim);
        if (gm.isRunning()) gm.onPlayerDeath(victim);
        if (victim.getGameMode() != org.bukkit.GameMode.SPECTATOR) onDeath(victim);
    }

    private void onDeath(Player player) {
        var plugin = LolPlugin.getInstance();
        var cm = plugin.getChampionManager();

        // Timer de respawn (LoL : ~8s niveau 1 → 50s niveau 18)
        int level = cm.hasChampion(player) ? cm.getChampion(player).getLevelSystem().getLevel() : 1;
        int respawnSeconds = Math.min(8 + (level - 1) * 2, 50);

        // Passer en mode spectateur
        player.setGameMode(org.bukkit.GameMode.SPECTATOR);
        player.showTitle(net.kyori.adventure.title.Title.title(
            Component.text("☠ Tu es mort", NamedTextColor.DARK_RED),
            Component.text("Respawn dans " + respawnSeconds + "s", NamedTextColor.GRAY),
            net.kyori.adventure.title.Title.Times.times(
                java.time.Duration.ofMillis(500), java.time.Duration.ofSeconds(3), java.time.Duration.ofSeconds(1))));

        // Countdown visible
        new BukkitRunnable() {
            int remaining = respawnSeconds;
            @Override public void run() {
                if (!player.isOnline()) { cancel(); return; }
                if (remaining <= 0) {
                    respawnPlayer(player);
                    cancel();
                    return;
                }
                player.sendActionBar(Component.text(
                    "☠ Respawn dans " + remaining + "s",
                    NamedTextColor.RED));
                remaining--;
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    private void respawnPlayer(Player player) {
        var plugin = LolPlugin.getInstance();
        var tm = plugin.getTeamManager();
        var mm = fr.lolmc.instance.InstanceHelper.mapManager(player);
        var cm = plugin.getChampionManager();

        // Revenir en survie
        player.setGameMode(org.bukkit.GameMode.ADVENTURE);

        // Téléporter à la base de l'équipe
        var team = tm.getTeam(player);
        if (team != null && mm != null) {
            var spawn = mm.getBaseSpawn(team);
            if (spawn != null) player.teleport(spawn);
        }

        // Remettre HP à max
        if (cm.hasChampion(player)) {
            var champ = cm.getChampion(player);
            champ.getHPSystem().setCurrentHP(champ.getHPSystem().getMaxHP());
            champ.getResourceSystem().fill();
            updateHUD(player, champ);
        }

        player.showTitle(net.kyori.adventure.title.Title.title(
            Component.text("✔ Respawn", NamedTextColor.GREEN),
            Component.empty(),
            net.kyori.adventure.title.Title.Times.times(
                java.time.Duration.ofMillis(250), java.time.Duration.ofSeconds(1), java.time.Duration.ofMillis(500))));
    }

    /**
     * Initialise le HUD pour un joueur qui vient de choisir un champion.
     */
    public void initPlayer(Player player, BaseChampion champ) {
        // HP max Minecraft = 40
        var attr = player.getAttribute(Compat.maxHealth());
        if (attr != null) attr.setBaseValue(40.0);
        player.setHealth(40.0);

        // HP LoL = max
        champ.getHPSystem().setCurrentHP(champ.getHPSystem().getMaxHP());

        // Ressource = max
        champ.getResourceSystem().fill();

        // Nourriture désactivée
        player.setFoodLevel(20);
        player.setSaturation(20f);

        // Désactiver regen Minecraft naturelle (gérée par nous)

        // Première update
        updateHUD(player, champ);
    }


    private void updatePlayerHealthBar(Player player,
            BaseChampion champ) {
        double cur = champ.getHPSystem().getCurrentHP();
        double max = champ.getHPSystem().getMaxHP();
        String label = champ.getId().substring(0,1).toUpperCase()
                     + champ.getId().substring(1);
        // Mettre à jour le nametag du joueur pour les autres
        fr.lolmc.util.HealthBar.apply(player, cur, max, label);
    }
}
