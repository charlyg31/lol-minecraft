package fr.lolmc.listener;
import fr.lolmc.util.Compat;
import fr.lolmc.game.GameStructure;

import fr.lolmc.LolPlugin;
import fr.lolmc.util.WorldContext;

import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.item.HotbarManager;
import fr.lolmc.item.PassiveManager;
import fr.lolmc.manager.ChampionManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import fr.lolmc.team.TeamManager.Team;

public class AbilityListener implements Listener {

    private final ChampionManager manager;
    /** Anneaux de portée ("range"/"aoe") par joueur, chacun une liste de segments. */
    private final java.util.Map<java.util.UUID, java.util.Map<String, java.util.List<org.bukkit.entity.BlockDisplay>>> rangeDisplays
            = new java.util.concurrent.ConcurrentHashMap<>();

    public AbilityListener(ChampionManager manager) {
        this.manager = manager;
        // Affichage portée toutes les 2 ticks (uniquement page 1, slots sorts)
        new BukkitRunnable() {
            @Override public void run() {
                for (Player p : WorldContext.getGamePlayers()) {
                    if (!manager.hasChampion(p)) continue;
                    if (LolPlugin.getInstance().getHotbarManager().getPage(p) != 1) {
                        clearRangeDisplays(p);
                        continue;
                    }
                    var ability = manager.getChampion(p).getHeldAbility(p);
                    if (ability == null) { clearRangeDisplays(p); continue; }
                    updateRangeDisplay(p, ability);
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 0L, 2L);

        // Tâche d'affichage des cooldowns sur les items de sort (chaque 5 ticks)
        new BukkitRunnable() {
            @Override public void run() {
                for (Player p : WorldContext.getGamePlayers()) {
                    if (!manager.hasChampion(p)) continue;
                    if (LolPlugin.getInstance().getHotbarManager().getPage(p) != 1) continue;
                    updateCooldownDisplay(p, manager.getChampion(p));
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 0L, 5L);
    }

    /**
     * Met à jour (ou crée) les 2 anneaux de portée d'un joueur : un pour la
     * portée du sort (blanc), un pour la zone d'effet visée (orange), si le
     * sort en a une. Visible uniquement par le joueur lui-même.
     */
    private void updateRangeDisplay(Player player, fr.lolmc.ability.base.BaseAbility ability) {
        var rings = rangeDisplays.computeIfAbsent(player.getUniqueId(), _ -> {
            var m = new java.util.HashMap<String, java.util.List<org.bukkit.entity.BlockDisplay>>();
            m.put("range", fr.lolmc.util.VisualEffectUtil.createPrivateRing(
                    player, player.getLocation(), org.bukkit.Material.WHITE_STAINED_GLASS, 16, 0.15f));
            m.put("aoe", fr.lolmc.util.VisualEffectUtil.createPrivateRing(
                    player, player.getLocation(), org.bukkit.Material.ORANGE_STAINED_GLASS, 16, 0.15f));
            return m;
        });

        fr.lolmc.util.VisualEffectUtil.repositionRing(rings.get("range"), player.getEyeLocation(), ability.getRange());

        double aoe = ability.getAoeRadius();
        if (aoe > 0) {
            var target = ability.getAoeTargetFor(player);
            fr.lolmc.util.VisualEffectUtil.repositionRing(rings.get("aoe"), target, aoe);
        } else {
            for (var d : rings.get("aoe")) d.teleport(player.getLocation().add(0, -256, 0));
        }
    }

    /** Retire les anneaux de portée d'un joueur (changement de page/slot sans sort). */
    private void clearRangeDisplays(Player player) {
        var rings = rangeDisplays.remove(player.getUniqueId());
        if (rings == null) return;
        for (var list : rings.values())
            for (var d : list) if (d != null && !d.isDead()) d.remove();
    }

    /**
     * Affiche le cooldown restant sur les items de sort (slots 1-4).
     * Le nombre = secondes restantes (via la quantité de l'item).
     */
    // Mémorise le dernier nombre de secondes affiché par slot, pour ne rafraîchir
    // l'item QUE lorsque la valeur change (évite le clignotement).
    private final java.util.Map<java.util.UUID, int[]> cdShown = new java.util.HashMap<>();

    private void updateCooldownDisplay(Player player, BaseChampion champ) {
        int[] shown = cdShown.computeIfAbsent(player.getUniqueId(), _ -> new int[]{-1, -1, -1, -1, -1});
        for (int slot = 1; slot <= 4; slot++) {
            var ability = champ.getAbility(slot);
            if (ability == null) continue;
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || !HotbarManager.isLolItem(item)) continue;

            double remaining = ability.getRemainingCooldown(player);
            int secs = remaining > 0 ? (int) Math.ceil(remaining) : 0;

            // Ne rien faire si l'affichage est déjà à jour (anti-clignotement)
            if (shown[slot] == secs) continue;
            fr.lolmc.util.DebugLogger.log("CooldownDisplay", "slot=" + slot
                + " sort=" + ability.getName() + " remaining=" + String.format("%.1f", remaining)
                + "s -> affiche " + secs + "s (item type=" + HotbarManager.getType(item) + ")");
            shown[slot] = secs;

            if (secs > 0) {
                // Quantité = secondes restantes (chiffre rouge visible sur l'item)
                item.setAmount(Math.clamp(secs, 1, 64));
                var meta = item.getItemMeta();
                if (meta != null) {
                    meta.displayName(net.kyori.adventure.text.Component.text(
                        "⏳ " + ability.getName() + " (" + secs + "s)",
                        net.kyori.adventure.text.format.NamedTextColor.RED)
                        .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                    item.setItemMeta(meta);
                }
            } else {
                // Prêt : quantité 1, nom rétabli par le refresh normal
                item.setAmount(1);
                champ.refreshSlot(player, slot);
            }
        }
    }

    private HotbarManager hotbar() { return LolPlugin.getInstance().getHotbarManager(); }

    // Anti-rebond : évite le double déclenchement clic gauche (animation + attaque entité)
    // Active les messages de diagnostic en jeu (à désactiver en prod)
    public static boolean DEBUG = false;
    private final java.util.Map<java.util.UUID, Long> lastCastTime = new java.util.HashMap<>();
    private boolean canCast(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastCastTime.get(p.getUniqueId());
        if (last != null && (now - last) < 200) return false;
        lastCastTime.put(p.getUniqueId(), now);
        return true;
    }

    // Anti-rebond dédié au clic droit (verrou séparé de canCast : un joueur peut enchaîner
    // clic gauche puis clic droit légitimement en moins de 200ms, les deux gestes ne
    // doivent pas se bloquer l'un l'autre).
    private final java.util.Map<java.util.UUID, Long> lastRightClickTime = new java.util.HashMap<>();
    private boolean canRightClick(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastRightClickTime.get(p.getUniqueId());
        if (last != null && (now - last) < 100) return false;
        lastRightClickTime.put(p.getUniqueId(), now);
        return true;
    }

    // ══════════════════════════════════════════════════════════════
    // SYSTÈME D'INPUT LoL
    //   • CLIC GAUCHE  (air ou ennemi) → lance le sort du slot tenu (1-4)
    //                                     slot 0 = auto-attaque
    //   • CLIC DROIT   sur un sort (1-4) → améliore le sort
    //   • CLIC DROIT   sur Flash/actif/recall/page → action de l'item
    // ══════════════════════════════════════════════════════════════

    // ── CLIC DROIT sur un joueur (rien : on cible au clic gauche) ──
    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Player caster = e.getPlayer();
        if (!manager.hasChampion(caster)) return;

        // Clic droit sur un ArmorStand tagué "lol_ward" → tentative de destruction
        if (e.getRightClicked() instanceof org.bukkit.entity.ArmorStand as
                && as.getScoreboardTags().contains("lol_ward")) {
            e.setCancelled(true);
            LolPlugin.getInstance().getWardManager().destroyWardByEntity(as.getUniqueId(), caster);
            return;
        }

        // Autres clics droits sur entité : annuler l'interaction vanilla.
        e.setCancelled(true);
    }

    // ── Oracle Lens / Farsight : révèle les wards ennemies proches ──
    // Appelé depuis handleSlotAction quand l'item consommable est oracle_lens/farsight.
    public void revealNearbyWards(Player player) {
        int count = LolPlugin.getInstance().getWardManager()
                .revealEnemyWards(player, player.getLocation(), 10.0, 10_000L);
        player.sendActionBar(net.kyori.adventure.text.Component.text(
                count > 0 ? "🔍 " + count + " ward(s) ennemie(s) révélée(s)! Clic droit pour détruire."
                          : "🔍 Aucune ward ennemie dans le rayon.",
                net.kyori.adventure.text.format.NamedTextColor.YELLOW));
        player.getWorld().playSound(player.getLocation(), org.bukkit.Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
    }

    // ── CLIC GAUCHE FIABLE via PlayerArmSwingEvent ──
    // LEFT_CLICK_AIR n'est pas toujours envoyé par le client ; l'animation
    // de balancement du bras (arm swing) l'est à chaque clic gauche.
    // (PlayerAnimationEvent est déprécié depuis Paper 26.3 au profit de PlayerArmSwingEvent)
    @EventHandler
    public void onArmSwing(io.papermc.paper.event.player.PlayerArmSwingEvent e) {
        Player caster = e.getPlayer();
        // Log AVANT le filtre hasChampion : confirme que l'event se déclenche
        fr.lolmc.util.DebugLogger.log("ArmSwing-RAW", caster.getName()
            + " a déclenché PlayerArmSwingEvent (hasChampion="
            + manager.hasChampion(caster) + ")");
        if (!manager.hasChampion(caster)) return;
        if (!WorldContext.isInGameWorld(caster)) return;

        // Ignorer la main secondaire (Paper envoie les deux mains pour un seul
        // clic → double déclenchement des sorts)
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;

        fr.lolmc.util.DebugLogger.log("ArmSwing", caster.getName()
            + " animation=" + e.getAnimationType());

        int slot = caster.getInventory().getHeldItemSlot();
        ItemStack held = caster.getInventory().getItem(slot);
        String t = HotbarManager.getType(held);
        fr.lolmc.util.DebugLogger.log("ArmSwing", "slot=" + slot + " type=" + t
            + " item=" + (held != null ? held.getType() : "null"));
        if (!"ability".equals(t)) return;
        if (!canCast(caster)) return; // anti-double-déclenchement

        // ── Contrôle de Tibbers (Annie) : clic gauche avec le R en main = envoyer Tibbers ──
        var tibbersEnt = fr.lolmc.champion.impl.mid.Annie.getActiveTibbers(caster);
        if (tibbersEnt instanceof org.bukkit.entity.PolarBear tib
                && "r_annie".equals(HotbarManager.getId(held))) {
            fr.lolmc.champion.kit.SkinFx.as(caster, () -> fr.lolmc.champion.impl.mid.Annie.onTibbersControl(caster, tib));
            return;
        }

        onLeftClickCast(caster, slot, held, null);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        // Anti-rebond : un vrai bug Paper/Spigot documenté (SPIGOT-6122) déclenche
        // PlayerInteractEvent DEUX FOIS pour la main principale quand le joueur tient un
        // objet et clique droit sur un bloc (une seule fois pour RIGHT_CLICK_AIR). Sans
        // ce filtre, une action qui bascule un état (changement de page, amélioration de
        // sort) s'annule elle-même au second appel — le joueur ne voit alors aucun effet,
        // alors que l'état a bien changé deux fois d'affilée.
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        if (!canRightClick(e.getPlayer())) return;

        // Œil du Héraut : clic droit → invoquer le Héraut
        var item = e.getItem();
        if (item != null && item.hasItemMeta() && item.getItemMeta()
                .getPersistentDataContainer().has(
                    new org.bukkit.NamespacedKey(LolPlugin.getInstance(), "herald_eye"),
                    org.bukkit.persistence.PersistentDataType.BYTE)
                && (e.getAction() == Action.RIGHT_CLICK_AIR
                 || e.getAction() == Action.RIGHT_CLICK_BLOCK)) {
            e.setCancelled(true);
            var jm2 = fr.lolmc.instance.InstanceHelper.jungleManager(e.getPlayer());
            if (jm2 != null && jm2.summonHerald(e.getPlayer())) {
                item.setAmount(item.getAmount() - 1); // consommer l'Œil
            }
            return;
        }

        Player caster = e.getPlayer();
        if (!manager.hasChampion(caster)) return;
        if (!WorldContext.isInGameWorld(caster)) return;

        Action a = e.getAction();
        int slot = caster.getInventory().getHeldItemSlot();
        ItemStack held = caster.getInventory().getItem(slot);
        fr.lolmc.util.DebugLogger.log("Interact", caster.getName() + " action=" + a
            + " slot=" + slot + " type=" + HotbarManager.getType(held)
            + " isLol=" + HotbarManager.isLolItem(held));
        if (!HotbarManager.isLolItem(held)) return;

        // (Le clic gauche est géré par onArmSwing, plus fiable.)
        // ── CLIC DROIT → améliorer le sort ou activer un item ──
        if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            e.setCancelled(true);
            String type = HotbarManager.getType(held);

            // Clic droit sur un sort (slot 1-4) = améliorer
            if ("ability".equals(type) && slot >= 1 && slot <= 4) {
                tryLevelUpAbility(caster, slot);
                return;
            }
            // Recall
            boolean isRecall = HotbarManager.isRecallItem(held);
            fr.lolmc.util.DebugLogger.log("Interact", "  -> isRecallItem=" + isRecall + " slot=" + slot);
            if (isRecall) {
                fr.lolmc.instance.InstanceHelper.baseManager(caster).startRecall(caster);
                return;
            }
            // Flash / actif / consommable / bouton page
            handleSlotAction(caster, slot, held, null);
        }
    }

    /** Gère le clic gauche : auto-attaque (slot 0) ou lancement de sort (1-4). */
    private void onLeftClickCast(Player caster, int slot, ItemStack held, Player target) {
        String type = HotbarManager.getType(held);
        if (!"ability".equals(type)) return;
        fr.lolmc.util.DebugLogger.log("LeftClickCast", "slot=" + slot + " caster=" + caster.getName());

        if (slot == 0) {
            var aam = LolPlugin.getInstance().getAutoAttackManager();

            // Un clic ne fait QUE verrouiller une cible ennemie visible (même hors de portée).
            // Les auto-attaques partent ensuite toutes seules, uniquement quand la cible
            // verrouillée est dans la portée d'attaque (voir AutoAttackManager.startAutoFire).

            // Structure ennemie sous le viseur (emprise réelle de la schématique)
            GameStructure aimedStructure = getAimedEnemyStructure(caster);

            // 1. Champion ennemi visé
            Player aimed = (target != null && isLockableEnemy(caster, target))
                    ? target : getTargetedEnemyPlayer(caster);
            if (aimed != null && (aimedStructure == null || fr.lolmc.game.StructureTargeting.crosshairOn(caster, aimed))) {
                aam.toggleLock(caster, aimed);
                return;
            }

            // 2. Sbire ennemi / monstre de jungle visé. Le cône de recherche est large (45°) :
            //    si le viseur est posé sur une structure, seul un sbire réellement sous le viseur
            //    passe devant elle (sinon les sbires autour de la tourelle « volaient » le clic).
            org.bukkit.entity.LivingEntity entity = getTargetedEntity(caster);
            if (entity != null && (aimedStructure == null || fr.lolmc.game.StructureTargeting.crosshairOn(caster, entity))) {
                aam.toggleLock(caster, entity);
                return;
            }

            // 3. Plante de la jungle visée : une attaque la détruit
            if (LolPlugin.getInstance().getPlantManager().tryAttack(caster)) { aam.clearLock(caster); return; }

            // 4. Structure ennemie visée : verrouillage, l'auto-fire attaque dès qu'elle est à portée
            if (aimedStructure != null) {
                var mm = fr.lolmc.instance.InstanceHelper.mapManager(caster);
                if (mm != null && mm.isInvulnerable(aimedStructure)) {
                    aam.clearLock(caster);
                    caster.sendActionBar(net.kyori.adventure.text.Component.text(
                        "🛡 Structure protégée : détruis d'abord celle qui la précède !",
                        net.kyori.adventure.text.format.NamedTextColor.RED));
                    return;
                }
                aam.toggleStructureLock(caster, aimedStructure);
                return;
            }

            // 5. Rien de verrouillable : annule le lock (comme le Stop de LoL), aucune attaque
            aam.clearLock(caster);

        } else if (slot >= 1 && slot <= 4) {
            Player aimed = target != null ? target : getTargetedPlayer(caster);
            manager.getChampion(caster).tryUseAbility(caster, slot, aimed);
        }
    }

    /**
     * Cherche une entité non-joueur visée (sbire, monstre) dans la portée AA.
     */
    private org.bukkit.entity.LivingEntity getTargetedEntity(Player caster) {
        if (!manager.hasChampion(caster)) return null;
        double range = 30.0; // visée à distance façon LoL : le déplacement/hystérésis (AutoAttackManager.startAutoFire)
                              // gère déjà l'attente jusqu'à ce que la vraie portée d'attaque soit atteinte
        var eye = caster.getEyeLocation();
        var dir = eye.getDirection();
        org.bukkit.entity.LivingEntity closest = null;
        double closestDist = Double.MAX_VALUE;

        for (var entity : caster.getWorld().getNearbyEntities(
                caster.getLocation(), range, range, range)) {
            if (!(entity instanceof org.bukkit.entity.LivingEntity le)) continue;
            if (entity instanceof Player) continue; // les joueurs sont gérés par getTargetedPlayer
            if (entity.equals(caster)) continue;
            if (!isLockableEnemy(caster, le)) continue; // jamais un allié, un PNJ ou une cible cachée
            double dist = entity.getLocation().distance(caster.getLocation());
            if (dist > range) continue;
            // Angle vers l'entité
            var toTarget = entity.getLocation().add(0,1,0).toVector()
                    .subtract(eye.toVector()).normalize();
            if (dir.dot(toTarget) < 0.7) continue;
            if (dist < closestDist) { closestDist = dist; closest = le; }
        }
        return closest;
    }

    /**
     * Structure ennemie sous le viseur (jusqu'à 30 blocs), d'après l'emprise réelle de sa
     * schématique. Avant, la portée se mesurait jusqu'au four d'ancrage (souvent au milieu ou
     * dans un coin de la tourelle) : les champions de mêlée ne pouvaient jamais l'atteindre.
     */
    private GameStructure getAimedEnemyStructure(Player caster) {
        var tm = LolPlugin.getInstance().getTeamManager();
        var mm = fr.lolmc.instance.InstanceHelper.mapManager(caster);
        var team = tm.getTeam(caster);
        return fr.lolmc.game.StructureTargeting.aimed(caster, mm, s -> s.getTeam() != team);
    }

    /** Cible verrouillable : ennemi (champion, sbire adverse, monstre) et visible par le joueur. */
    private boolean isLockableEnemy(Player caster, org.bukkit.entity.LivingEntity le) {
        return fr.lolmc.util.TargetingUtil.isEnemy(caster, le) && caster.canSee(le);
    }

    /** Champion ennemi visible le plus proche du viseur (portée de lock : 30 blocs). */
    private Player getTargetedEnemyPlayer(Player caster) {
        var eye = caster.getEyeLocation();
        var dir = eye.getDirection();
        Player closest = null;
        double closestDist = Double.MAX_VALUE;
        for (Player other : caster.getWorld().getPlayers()) {
            if (!isLockableEnemy(caster, other)) continue;
            var toTarget = other.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
            double dist = toTarget.length();
            if (dist > 30) continue;
            if (toTarget.normalize().dot(dir) > 0.96 && dist < closestDist) {
                closest = other;
                closestDist = dist;
            }
        }
        return closest;
    }

    private Player getTargetedPlayer(Player caster) {
        var eye = caster.getEyeLocation();
        var dir = eye.getDirection();
        Player closest = null;
        double closestDist = Double.MAX_VALUE;
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (other.getGameMode() == org.bukkit.GameMode.SPECTATOR || !caster.canSee(other)) continue; // mort ou caché
            // Angle vers le milieu du corps (avant : vers les pieds, donc jamais détecté de près)
            var toTarget = other.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
            double dist = toTarget.length();
            if (dist > 30) continue;
            // Angle entre le regard et la cible
            double dot = toTarget.normalize().dot(dir);
            if (dot > 0.96 && dist < closestDist) { // ~16° de tolérance
                closest = other;
                closestDist = dist;
            }
        }
        return closest;
    }

    /**
     * Améliore un sort et notifie le joueur.
     */
    private void tryLevelUpAbility(Player caster, int slot) {
        BaseChampion champ = manager.getChampion(caster);
        if (champ.levelUpAbility(caster, slot)) {
            int rank = champ.getLevelSystem().getAbilityRank(slot);
            String name = champ.getAbility(slot).getName();
            caster.sendActionBar(net.kyori.adventure.text.Component.text(
                "✨ " + name + " amélioré au rang " + rank + "!",
                net.kyori.adventure.text.format.NamedTextColor.GREEN));
            caster.playSound(caster.getLocation(),
                org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.5f);
            // Rafraîchir le clignotement
            updateAbilityGlow(caster, champ);
        } else {
            caster.sendActionBar(net.kyori.adventure.text.Component.text(
                "❌ Impossible d'améliorer (pas de point ou rang max / niveau requis)",
                net.kyori.adventure.text.format.NamedTextColor.RED));
        }
    }

    /**
     * Fait clignoter les sorts améliorables (ajoute l'enchantement glow).
     */
    public void updateAbilityGlow(Player player, BaseChampion champ) {
        if (hotbar().getPage(player) != 1) return;
        for (int slot = 1; slot <= 4; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null) continue;
            boolean canUp = champ.getLevelSystem().canLevelUp(slot);
            var meta = item.getItemMeta();
            if (meta == null) continue;
            var glow = Compat.glowEnchant();
            if (canUp) {
                if (glow != null) meta.addEnchant(glow, 1, true);
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
            } else {
                if (glow != null) meta.removeEnchant(glow);
            }
            item.setItemMeta(meta);
        }
    }

    /**
     * Route l'action selon le type PDC de l'item tenu.
     */
    private void handleSlotAction(Player caster, int slot, ItemStack held, Player target) {
        String type = HotbarManager.getType(held);
        if (type == null) return;
        BaseChampion champ = manager.getChampion(caster);

        switch (type) {
            case "ability" -> {
                // slot 0 = AA (géré par clic gauche), 1-4 = sorts
                if (slot >= 1 && slot <= 4) {
                    champ.tryUseAbility(caster, slot, target);
                }
            }
            case "flash" -> LolPlugin.getInstance().getFlashManager().useFlash(caster);
            case "summoner" -> {
                var ssm = LolPlugin.getInstance().getSummonerSpellManager();
                String spellId = HotbarManager.getId(held);
                if (ssm != null && spellId != null) {
                    var spell = fr.lolmc.game.SummonerSpellManager.Spell.valueOf(spellId);
                    // Embrasement / Épuisement : champion ennemi sous le viseur
                    Player spellTarget = target;
                    if (spellTarget == null && fr.lolmc.util.TargetingUtil.getTargetedEnemy(caster, 8.0)
                            instanceof Player aimed) spellTarget = aimed;
                    if (spellTarget != null && !LolPlugin.getInstance().getTeamManager().areEnemies(caster, spellTarget))
                        spellTarget = null;
                    ssm.cast(caster, spell, spellTarget);
                    hotbar().renderPage(caster, champ);
                }
            }
            case "item" -> {
                String itemId = HotbarManager.getId(held);
                PassiveManager pm = LolPlugin.getInstance().getPassiveManager();
                if (pm != null && itemId != null) pm.activateItem(caster, itemId);
            }
            case "consumable" -> {
                String consId = HotbarManager.getId(held);
                if (LolPlugin.getInstance().getShopListener().useConsumablePublic(caster, consId)) {
                    hotbar().removeConsumable(caster, consId);
                }
                hotbar().renderPage(caster, champ);
            }
            case "recall" -> fr.lolmc.instance.InstanceHelper.baseManager(caster).startRecall(caster);
            case "page" -> hotbar().switchPage(caster, champ);
        }
    }

    // ── Dégâts des sbires sur les joueurs ──
    @EventHandler
    public void onMinionAttackPlayer(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        if (!(e.getDamager() instanceof org.bukkit.entity.LivingEntity damagerLe)) return;
        if (!fr.lolmc.game.MinionManager.isMinion(damagerLe)) return;
        e.setCancelled(true);
        var tm = LolPlugin.getInstance().getTeamManager();
        Team minionTeam =
            fr.lolmc.game.MinionManager.getMinionTeam(damagerLe);
        Team victimTeam = tm.getTeam(victim);
        if (minionTeam == null || minionTeam == victimTeam) return;
        // Mage et canon : seuls leurs tirs blessent (au contact, ils frappaient en plus de tirer)
        if (fr.lolmc.game.MinionManager.isRangedMinion(damagerLe)) return;
        // Dégâts LoL du sbire (AD figée à son apparition, wiki) : 60 % contre les champions, une
        // frappe vanilla par seconde → × vitesse d'attaque. Avant : 69 à 190 bruts, 6 à 10× trop.
        // DamageUtil : armure, boucliers, Zhonya, mort (avant : PV retirés directement).
        if (manager.hasChampion(victim)) {
            double rawDmg = fr.lolmc.util.MobCombat.getAD(damagerLe)
                    * fr.lolmc.util.MobCombat.getAttackSpeed(damagerLe)
                    * fr.lolmc.game.MinionManager.championDamageMultiplier();
            fr.lolmc.util.DamageUtil.damage(null, victim, rawDmg, false, fr.lolmc.util.DamageUtil.Type.PHYSICAL);
        }
    }

    /**
     * Attaque de Tibbers : dégâts magiques LoL (30/45/60 +10 % AP, 0.625 attaque/s) attribués à
     * Annie, sur champions, sbires et monstres. Avant, ses coups sur les champions étaient annulés
     * (dégâts vanilla) : Tibbers ne blessait aucun joueur.
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.LOW)
    public void onTibbersAttack(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof org.bukkit.entity.PolarBear bear)) return;
        Player annie = fr.lolmc.champion.impl.mid.Annie.getTibbersOwner(bear);
        if (annie == null) return;
        e.setCancelled(true);
        if (!(e.getEntity() instanceof org.bukkit.entity.LivingEntity victim)) return;
        if (!fr.lolmc.util.TargetingUtil.isEnemy(annie, victim)) return;
        // Une frappe vanilla par seconde : × la vitesse d'attaque de Tibbers (enragée ou non)
        double dmg = fr.lolmc.champion.impl.mid.Annie.getTibbersAttackDamage(bear)
                * fr.lolmc.champion.impl.mid.Annie.consumeTibbersAttackSpeed(bear);
        // Attaques de Tibbers : dégâts de l'ultime d'Annie, à cible unique (Arcaniste axiomatique)
        fr.lolmc.rune.RuneManager.beginUltimateSource(true);
        try { fr.lolmc.util.DamageUtil.damageEntity(annie, victim, dmg, false, fr.lolmc.util.DamageUtil.Type.MAGICAL); }
        finally { fr.lolmc.rune.RuneManager.endUltimateSource(); }
    }

    /**
     * Coups vanilla des monstres de jungle (contact des slimes, frappes des golems…) : annulés.
     * Leurs attaques LoL (aggro, cadence, portée, projectiles) sont gérées par MonsterAbilities ;
     * avant, Gromp et le Rouge blessaient au simple contact, sans avoir été attaqués.
     */
    @EventHandler
    public void onJungleMonsterAttackPlayer(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof org.bukkit.entity.LivingEntity damager
                && fr.lolmc.game.JungleManager.isJungleMonster(damager)) e.setCancelled(true);
    }

    // ── Clic gauche sur entité → AA (slot 0) ──
    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player caster)) return;
        if (!manager.hasChampion(caster)) return;
        // Coup fatal du système LoL (VirtualHP.kill) : il doit tuer pour attribuer la mort
        if (e.getEntity() instanceof org.bukkit.entity.LivingEntity dying
                && fr.lolmc.util.VirtualHP.isDying(dying)) return;

        // ANTI-SPAM ÉPÉE : un joueur-champion ne fait JAMAIS de dégât de mêlée vanilla.
        // Tous les dégâts passent par le système LoL (AA cadencée ou sorts).
        // On annule donc systématiquement le dégât vanilla ici.
        e.setCancelled(true);

        var entity = e.getEntity();
        var tm = LolPlugin.getInstance().getTeamManager();
        Team myTeam = tm.getTeam(caster);

        // ── Cible = SBIRE ou MONSTRE de jungle ──
        if (entity instanceof org.bukkit.entity.LivingEntity le
                && (fr.lolmc.game.MinionManager.isMinion(le)
                    || fr.lolmc.game.JungleManager.isJungleMonster(le))) {
            // Bloquer les dégâts sur ses PROPRES sbires
            if (fr.lolmc.game.MinionManager.isMinion(le)) {
                Team minionTeam = fr.lolmc.game.MinionManager.getMinionTeam(le);
                if (minionTeam != null && minionTeam == myTeam) {
                    return;
                }
            }
            // AA LoL uniquement si on tient le slot 0 (l'auto-attaque), avec cadence respectée
            int slotM = caster.getInventory().getHeldItemSlot();
            ItemStack heldM = caster.getInventory().getItem(slotM);
            if ("ability".equals(HotbarManager.getType(heldM)) && slotM == 0) {
                // Le coup ne fait que verrouiller : l'AA part seulement quand la cible est à portée
                if (caster.canSee(le)) LolPlugin.getInstance().getAutoAttackManager().toggleLock(caster, le);
            }
            return;
        }

        // ── Cible = JOUEUR ──
        if (!(entity instanceof Player target)) return;
        // Bloquer les dégâts sur les alliés (déjà annulé vanilla en début de méthode)
        Team targetTeam = tm.getTeam(target);
        if (targetTeam != null && targetTeam == myTeam) {
            return;
        }

        int slot = caster.getInventory().getHeldItemSlot();
        ItemStack held = caster.getInventory().getItem(slot);
        if (!"ability".equals(HotbarManager.getType(held))) return;

        if (slot == 0) {
            var aam2 = LolPlugin.getInstance().getAutoAttackManager();
            if (caster.canSee(target)) aam2.toggleLock(caster, target); // verrouille seulement, pas d'AA directe
        } else if (slot >= 1 && slot <= 4) {
            // Le débounce est déjà appliqué en amont (onArmSwing / onLeftClick)
            manager.getChampion(caster).tryUseAbility(caster, slot, target);
        }
    }

    // ── Refresh tooltip au changement de slot (sorts uniquement) ──
    @EventHandler
    public void onSlotChange(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        if (!manager.hasChampion(p)) return;
        if (hotbar().getPage(p) != 1) return;
        int s = e.getNewSlot();
        if (s >= 1 && s <= 4) manager.getChampion(p).refreshSlot(p, s);
    }

    /** Œil du Héraut au sol : seule l'équipe qui a tué le Héraut peut le ramasser. */
    @EventHandler
    public void onHeraldEyePickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        String team = e.getItem().getPersistentDataContainer().get(
                new org.bukkit.NamespacedKey(LolPlugin.getInstance(), fr.lolmc.game.JungleManager.HERALD_EYE_TEAM),
                org.bukkit.persistence.PersistentDataType.STRING);
        if (team == null) return;
        if (!(e.getEntity() instanceof Player p) || !manager.hasChampion(p)) { e.setCancelled(true); return; }
        var t = LolPlugin.getInstance().getTeamManager().getTeam(p);
        if (t == null || !t.name().equals(team)) e.setCancelled(true);
    }

    // ── Bloquer toute manipulation de la hotbar LoL ──
    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!manager.hasChampion(p)) return;
        // Bloquer si l'item cliqué OU le curseur est un item LoL
        ItemStack clicked = e.getCurrentItem();
        ItemStack cursor = e.getCursor();
        if (HotbarManager.isLolItem(clicked) || HotbarManager.isLolItem(cursor)) {
            e.setCancelled(true);
        }
        // Bloquer les slots hotbar 0-8 systématiquement
        if (e.getSlot() >= 0 && e.getSlot() <= 8 && e.getClickedInventory() == p.getInventory()) {
            e.setCancelled(true);
        }
        // Slot main secondaire : raw slot 40 (vue inventaire standard) OU 45 (vue craft
        // ouverte avec E) selon le contexte. On bloque par le type de slot, plus fiable
        // que le numéro brut, pour empêcher tout dépôt/retrait en offhand pendant la partie.
        boolean offhandSlot = e.getRawSlot() == 40 || e.getRawSlot() == 45
                || e.getSlotType() == org.bukkit.event.inventory.InventoryType.SlotType.QUICKBAR;
        // Le slot offhand est rapporté par Paper avec un SlotType dédié dans la vue craft.
        if (e.getClickedInventory() instanceof org.bukkit.inventory.PlayerInventory
                && e.getSlot() == 40) {
            offhandSlot = true;
        }
        if (offhandSlot && WorldContext.isInGameWorld(p)) {
            e.setCancelled(true);
        }
        // Toute action d'échange offhand (touche F / clic offhand) est bloquée en jeu,
        // qu'un item LoL soit impliqué ou non : c'est ce qui cassait l'agencement.
        if (e.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND
                && WorldContext.isInGameWorld(p)) {
            e.setCancelled(true);
        }
        // Shift-clic : déplace un item vers un autre inventaire/slot → casse la barre si LoL
        var ct = e.getClick();
        if (ct.isShiftClick() && (HotbarManager.isLolItem(clicked) || HotbarManager.isLolItem(cursor))) {
            e.setCancelled(true);
        }
        // Double-clic (ramasse tous les items identiques) sur un item LoL
        if (ct == org.bukkit.event.inventory.ClickType.DOUBLE_CLICK && HotbarManager.isLolItem(cursor)) {
            e.setCancelled(true);
        }
        // Échange par touche numérique (1-9) vers/depuis un slot hotbar
        if (ct == org.bukkit.event.inventory.ClickType.NUMBER_KEY) {
            int hb = e.getHotbarButton();
            if (hb >= 0 && hb <= 8) {
                ItemStack hbItem = p.getInventory().getItem(hb);
                if (HotbarManager.isLolItem(hbItem) || HotbarManager.isLolItem(clicked)) {
                    e.setCancelled(true);
                }
            }
        }
    }

    // ── Bloquer le glisser-déposer (drag) d'items LoL ──
    @EventHandler
    public void onInventoryDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!manager.hasChampion(p)) return;
        // Si on glisse un item LoL, ou si l'un des slots ciblés touche la hotbar/offhand
        if (HotbarManager.isLolItem(e.getOldCursor())) { e.setCancelled(true); return; }
        for (int raw : e.getRawSlots()) {
            if (raw == 40 || raw == 45 || (raw >= 0 && raw <= 8)) {
                if (WorldContext.isInGameWorld(p)) { e.setCancelled(true); return; }
            }
        }
    }

    // ── Empêcher l'échange main principale ↔ main secondaire (touche F) ──
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (!manager.hasChampion(p)) return;
        // Tout item LoL (ou n'importe quel item de la hotbar gérée) ne doit jamais
        // basculer en main secondaire : ça déplace les sorts/items et casse la barre.
        if (HotbarManager.isLolItem(e.getMainHandItem())
                || HotbarManager.isLolItem(e.getOffHandItem())) {
            e.setCancelled(true);
            return;
        }
        // Par sécurité en partie : bloquer tout swap offhand dans le monde de jeu.
        if (WorldContext.isInGameWorld(p)) {
            e.setCancelled(true);
        }
    }

    // ── Empêcher de dropper les items LoL ──
    // Un simple e.setCancelled(true) ne suffit pas : un vrai bug Paper documenté
    // (PaperMC/Paper#7726) supprime silencieusement l'objet, au lieu de le restaurer,
    // s'il ne peut pas se recombiner avec une pile identique dans l'inventaire — c'est
    // le cas de tous nos objets, qui ont chacun un ItemMeta unique (nom/lore/CD). On
    // retire donc nous-mêmes l'entité créée, et on reconstruit la hotbar depuis la
    // vraie source de vérité du plugin plutôt que de compter sur la restauration
    // automatique de Bukkit.
    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (!manager.hasChampion(e.getPlayer())) return;
        if (!HotbarManager.isLolItem(e.getItemDrop().getItemStack())) return;
        e.setCancelled(true);
        e.getItemDrop().remove();
        Player p = e.getPlayer();
        hotbar().renderPage(p, manager.getChampion(p));
    }

    // ── Nettoyage mémoire à la déconnexion ──
    @EventHandler
    public void onJoinBridge(PlayerJoinEvent e) {
        var bridge = LolPlugin.getInstance().getBridgeManager();
        if (bridge != null && bridge.isEnabled()) {
            bridge.onPlayerJoin(e.getPlayer());
            bridge.openPendingStore(e.getPlayer());
        }
        // La restauration de l'état en cas de reconnexion est faite par HealthListener.onJoin
    }

    /** Arrêt du serveur : le signaler au proxy avant que les joueurs soient expulsés. */
    @EventHandler
    public void onServerStop(org.bukkit.event.server.PluginDisableEvent e) {
        if (!e.getPlugin().equals(LolPlugin.getInstance()) || !org.bukkit.Bukkit.isStopping()) return;
        var bridge = LolPlugin.getInstance().getBridgeManager();
        if (bridge != null) bridge.notifyServerStop();
    }

    /**
     * Démarre la prévisualisation quand le joueur tient un sort (slot 1-4).
     * Arrête quand il change de slot.
     */
    @EventHandler
    public void onItemHeld(PlayerItemHeldEvent e) {
        Player player = e.getPlayer();
        if (!manager.hasChampion(player)) return;
        if (!WorldContext.isInGameWorld(player)) return;
        var preview = LolPlugin.getInstance().getAbilityPreview();
        if (preview == null) return;
        int newSlot = e.getNewSlot();
        // Toujours arrêter la preview de l'ancien slot
        preview.stop(player);
        // Démarrer si c'est un slot de sort (1-4)
        if (newSlot >= 1 && newSlot <= 4) {
            preview.start(player, newSlot);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        // Si le joueur est en pleine partie : on GARDE son état (champion, équipe, objets)
        // pour qu'il puisse revenir. On ne fait qu'un nettoyage léger des caches transitoires.
        var gm = fr.lolmc.instance.InstanceHelper.gameManager(p);
        if (gm.isRunning() && gm.isParticipant(p.getUniqueId())) {
            lightCleanup(p);
        } else {
            cleanupPlayer(p);
        }
    }

    /** Nettoyage léger (déconnexion en cours de partie) : garde champion/équipe/objets. */
    private void lightCleanup(Player p) {
        LolPlugin.getInstance().getFlashManager().cleanup(p.getUniqueId());
        // (les wards du joueur restent en place pendant sa déconnexion, comme dans LoL)
        LolPlugin.getInstance().getBushManager().cleanup(p.getUniqueId());
    }

    /** On ne peut pas prendre la torche d'une ward (ArmorStand). */
    @EventHandler
    public void onWardManipulate(org.bukkit.event.player.PlayerArmorStandManipulateEvent e) {
        if (e.getRightClicked().getScoreboardTags().contains("lol_ward")) e.setCancelled(true);
    }

    private void cleanupPlayer(Player p) {
        manager.removeChampion(p);
        fr.lolmc.util.ChampionStateReset.resetPlayer(p.getUniqueId());
        var pm = LolPlugin.getInstance().getPassiveManager();
        if (pm != null) pm.cleanup(p.getUniqueId());
        LolPlugin.getInstance().getCCManager().clear(p.getUniqueId());
        LolPlugin.getInstance().getHotbarManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getShopListener().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getFlashManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getWardManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getTeamManager().removePlayer(p.getUniqueId());
        LolPlugin.getInstance().getPartyManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getMatchmakingManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getBushManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getRoleQueueManager().cleanup(p.getUniqueId());
        LolPlugin.getInstance().getRuneManager().cleanup(p.getUniqueId());
        fr.lolmc.game.JungleBuffs.cleanup(p.getUniqueId());
        var consumables = LolPlugin.getInstance().getConsumableManager();
        if (consumables != null) consumables.cleanup(p.getUniqueId());
    }

    // ══════════════════════════════════════════════════════════════
    // BLOCAGE DES COMPORTEMENTS VANILLA DES ITEMS LoL
    //   Empêche : téléportation Ender Pearl, canne à pêche, tir d'arc,
    //   consommation, pose de blocs — tant que le joueur a un champion.
    // ══════════════════════════════════════════════════════════════

    /** Bloque la téléportation par Ender Pearl (utilisée comme icône Flash/Recall). */
    @EventHandler
    public void onPearlTeleport(PlayerTeleportEvent e) {
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && manager.hasChampion(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    /** Bloque le lancement de projectiles vanilla (perles, cannes à pêche, arcs) pour les champions. */
    @EventHandler
    public void onProjectile(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && manager.hasChampion(p)) {
            e.setCancelled(true);
        }
    }

    /** Bloque la pose de blocs (certains items LoL sont des blocs). */
    @EventHandler
    public void onBlockPlace(BlockPlaceEvent e) {
        if (manager.hasChampion(e.getPlayer())) {
            ItemStack held = e.getItemInHand();
            if (HotbarManager.isLolItem(held)) e.setCancelled(true);
        }
    }

    /** Bloque la consommation vanilla d'items LoL (potions, etc. gérées par le plugin). */
    @EventHandler
    public void onConsume(PlayerItemConsumeEvent e) {
        if (manager.hasChampion(e.getPlayer())
                && HotbarManager.isLolItem(e.getItem())) {
            e.setCancelled(true);
        }
    }

}
