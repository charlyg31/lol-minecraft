package fr.lolmc.listener;

import fr.lolmc.game.JungleManager;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Gère les mécaniques PASSIVES des monstres déclenchées quand on les frappe.
 * Notamment : le buff Rouge brûle et ralentit l'attaquant.
 */
public class MonsterPassiveListener implements Listener {

    /**
     * Sbire contre sbire : (AD + un % des PV actuels de la cible : mêlée 2 %, caster 3,5 %, canon 5 %,
     * wiki) × vitesse d'attaque (une frappe vanilla par seconde), réduits par son armure. Avant, c'étaient
     * les dégâts vanilla du Husk (3 PV) : une vague mettait plus de 2 minutes à en tuer une autre.
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.NORMAL, ignoreCancelled = true)
    public void onMinionHitsMinion(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof LivingEntity d) || !fr.lolmc.game.MinionManager.isMinion(d)) return;
        if (!(e.getEntity() instanceof LivingEntity t) || !fr.lolmc.game.MinionManager.isMinion(t)) return;
        if (fr.lolmc.util.VirtualHP.isDying(t)) return;
        e.setCancelled(true);
        if (fr.lolmc.game.MinionManager.getMinionTeam(d) == fr.lolmc.game.MinionManager.getMinionTeam(t)) return;
        if (fr.lolmc.game.MinionManager.isRangedMinion(d)) return; // mage et canon : leurs tirs seulement
        // Les deux parts sont par attaque : × vitesse d'attaque (avant, le % des PV actuels l'ignorait)
        double dmg = (fr.lolmc.util.MobCombat.getAD(d)
                + fr.lolmc.game.MinionManager.getOnHitPct(d) * fr.lolmc.util.VirtualHP.getCurrent(t))
                * fr.lolmc.util.MobCombat.getAttackSpeed(d);
        fr.lolmc.util.MobCombat.damage(null, t, dmg, fr.lolmc.util.DamageUtil.Type.PHYSICAL);
    }

    /**
     * Convertit les dégâts vanilla en dégâts virtuels pour les entités
     * à HP virtuels (Baron 8500, Elder 5000, canon 1257...).
     * Laisse passer le coup fatal (isDying) pour EntityDeathEvent.
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVirtualHpDamage(org.bukkit.event.entity.EntityDamageEvent e) {
        if (!(e.getEntity() instanceof LivingEntity le)) return;
        if (!fr.lolmc.util.VirtualHP.has(le)) return;
        if (fr.lolmc.util.VirtualHP.isDying(le)) return; // coup fatal → vanilla
        e.setCancelled(true);
        Player src = null;
        if (e instanceof EntityDamageByEntityEvent be) {
            if (be.getDamager() instanceof Player p) src = p;
            else if (be.getDamager() instanceof org.bukkit.entity.Projectile proj
                    && proj.getShooter() instanceof Player p2) src = p2;
        }
        fr.lolmc.util.VirtualHP.damage(le, e.getDamage(), src);
    }

    // Pas de riposte passive quand on frappe un monstre : en LoL les buffs ne punissent
    // pas d'être frappés (la brûlure du Rouge vient de sa capacité redSmash).

    /** Quand un monstre de jungle ou un sbire FRAPPE : déclenche son animation d'attaque. */
    @EventHandler
    public void onMonsterAttack(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof LivingEntity dmg
                && (JungleManager.isJungleMonster(dmg) || fr.lolmc.game.MinionManager.isMinion(dmg))) {
            fr.lolmc.util.MobAnimator.triggerAttack(dmg.getUniqueId());
        }
    }

    /**
     * Le Gromp est un slime : à sa mort, Minecraft le divisait en petits slimes qui héritaient de
     * son nom « Gromp » mais d'aucun marqueur du plugin. Ces orphelins restaient dans le monde
     * pour toujours (ni récompense, ni nettoyage à /lola stop) et finissaient dans le template.
     */
    @EventHandler(ignoreCancelled = true)
    public void onJungleSlimeSplit(org.bukkit.event.entity.SlimeSplitEvent e) {
        if (JungleManager.isJungleMonster(e.getEntity())) e.setCancelled(true);
    }
}
