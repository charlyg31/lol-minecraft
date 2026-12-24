package fr.lolmc.stats;

/**
 * Stats d'un champion avec le modèle de dégâts LoL officiel.
 *
 * Ordre de calcul de la pénétration (comme dans LoL) :
 *   1. Réduction d'armure plate (Black Cleaver) — déjà appliquée via addBonusArmor négatif
 *   2. Réduction d'armure en % (effets de réduction)
 *   3. Pénétration d'armure en % (Lord Dominik's, Last Whisper)
 *   4. Pénétration plate / Létalité (Youmuu's, etc.)
 * Puis formule de réduction :
 *   - armure >= 0 : dmg * 100 / (100 + armure_effective)
 *   - armure < 0  : dmg * (2 - 100 / (100 - armure_effective))
 */
public final class ChampionStats {

    // ── Stats de base (niveau 1) ──
    private final double baseMaxHP, baseAttackDamage, baseAbilityPower;
    private final double baseArmor, baseMagicResist, baseAttackSpeed;
    private final double baseCritChance, baseCritDamage, baseMovementSpeed, baseRange, baseHPRegen;

    // ── Pénétration ──
    private double baseLethality;        // pénétration armure plate
    private double bonusLethality;
    private double bonusArmorPenPercent; // pénétration armure en % (0.0..1.0)
    private double baseFlatMagicPen;     // pénétration magique plate (Sorcerer's Shoes = 18)
    private double bonusFlatMagicPen;
    private double bonusMagicPenPercent; // pénétration magique en % (0.0..1.0)

    // ── Réductions défensives (reçues) ──
    private double flatDamageReduction;     // Doran's Shield -8
    private double percentDamageReduction;  // réduction % générale
    private double aaPercentReduction;      // Plated Steelcaps -12% des AA
    private double tenacity;                // 0.0..1.0 réduction durée CC

    // ── Grievous Wounds (antiheal) ──
    private double grievousWoundsReduction = 0; // 0.0 = normal, 0.40 = GW40, 0.60 = GW60
    private long grievousWoundsExpire = 0;       // timestamp d'expiration
    private double serpentVenomReduction = 0;
    private long serpentVenomExpire = 0;

    // ── Bonus objets ──
    private double bonusMaxHP, bonusAttackDamage, bonusAbilityPower;
    private double bonusArmor, bonusMagicResist, bonusAttackSpeed;
    private double bonusCritChance, bonusCritDamage, bonusMovementSpeed, bonusRange, bonusHPRegen;
    private double bonusLifeSteal, bonusOmnivamp, bonusAbilityHaste;

    // ── Multiplicateurs ──
    private double multAttackDamage = 1.0, multAbilityPower = 1.0;
    private double multMovementSpeed = 1.0, multAttackSpeed = 1.0, multMaxHP = 1.0;

    // ── Stats de croissance (growth) par niveau (façon LoL) ──
    private double growthHP = 0, growthAD = 0, growthArmor = 0, growthMR = 0;
    private double growthAttackSpeed = 0, growthHPRegen = 0;
    private int championLevel = 1; // niveau actuel (mis à jour par le LevelSystem)

    // ── HP & bouclier ──
    private double currentHP;

    public ChampionStats(double maxHP, double ad, double ap, double armor, double mr,
                         double attackSpeed, double crit, double moveSpeed, double range, double hpRegen) {
        this.baseMaxHP = maxHP; this.baseAttackDamage = ad; this.baseAbilityPower = ap;
        this.baseArmor = armor; this.baseMagicResist = mr; this.baseAttackSpeed = attackSpeed;
        this.baseCritChance = crit; this.baseCritDamage = 2.0; // 200 % depuis le patch 26.01 (175 % avant)
        this.baseMovementSpeed = moveSpeed; this.baseRange = range; this.baseHPRegen = hpRegen;
        this.currentHP = getFinalMaxHP();
    }

    /**
     * Définit les stats de croissance par niveau (façon LoL).
     * Ces valeurs sont les coefficients 'g' de la formule officielle.
     */
    public void setGrowthStats(double hp, double ad, double armor, double mr,
                               double attackSpeed, double hpRegen) {
        this.growthHP = hp; this.growthAD = ad; this.growthArmor = armor;
        this.growthMR = mr; this.growthAttackSpeed = attackSpeed; this.growthHPRegen = hpRegen;
    }

    /** Met à jour le niveau du champion (recalcule les stats de croissance). */
    public void setChampionLevel(int level) {
        this.championLevel = Math.max(1, Math.min(18, level));
    }

    public int getChampionLevel() { return championLevel; }

    /**
     * Formule de croissance officielle LoL :
     *   bonus de croissance = g × (n−1) × (0.7025 + 0.0175 × (n−1))
     * où g = stat de croissance, n = niveau.
     */
    private double growthBonus(double g) {
        if (championLevel <= 1 || g == 0) return 0;
        double n = championLevel;
        return g * (n - 1) * (0.7025 + 0.0175 * (n - 1));
    }

    // ══════════════════════════════════════════════
    // GETTERS FINAUX
    // ══════════════════════════════════════════════

    public double getFinalMaxHP()        { return (baseMaxHP + growthBonus(growthHP) + bonusMaxHP) * multMaxHP; }
    public double getFinalAD()           { return (baseAttackDamage + growthBonus(growthAD) + bonusAttackDamage) * multAttackDamage; }
    public double getFinalAP()           { return (baseAbilityPower + bonusAbilityPower) * multAbilityPower; }
    public double getFinalArmor()        { return (baseArmor + growthBonus(growthArmor) + bonusArmor) * armorMrMult; }
    public double getFinalMagicResist()  {
        double base = (baseMagicResist + growthBonus(growthMR) + bonusMagicResist) * armorMrMult;
        return base * (1.0 - getVileDecayReduction());
    }

    // Vile Decay (Bloodletter's Curse) : chaque stack expire indépendamment 6s après avoir été posé.
    private final java.util.List<Long> vileDecayStackExpiries = new java.util.ArrayList<>();
    private static final int VILE_DECAY_MAX_STACKS = 6;

    /** Ajoute un stack de Vile Decay (posé par un attaquant), plafonné à 6 stacks. */
    public void applyVileDecayStack(long durationMs) {
        long now = System.currentTimeMillis();
        vileDecayStackExpiries.removeIf(t -> t <= now);
        if (vileDecayStackExpiries.size() < VILE_DECAY_MAX_STACKS) {
            vileDecayStackExpiries.add(now + durationMs);
        }
    }

    /** Réduction relative de MR actuellement infligée par Vile Decay (0.05 par stack, max 0.30). */
    public double getVileDecayReduction() {
        long now = System.currentTimeMillis();
        vileDecayStackExpiries.removeIf(t -> t <= now);
        return vileDecayStackExpiries.size() * 0.05;
    }

    public int getVileDecayStackCount() {
        vileDecayStackExpiries.removeIf(t -> t <= System.currentTimeMillis());
        return vileDecayStackExpiries.size();
    }

    // Zeke's Convergence : +30% dégâts pendant 6s quand un allié proche pose un CC.
    private long zekeBuffExpire = 0;
    public void applyZekeBuff(long durationMs) { zekeBuffExpire = System.currentTimeMillis() + durationMs; }
    public boolean hasZekeBuff() { return System.currentTimeMillis() < zekeBuffExpire; }
    public double getZekeDamageMultiplier() { return hasZekeBuff() ? 1.30 : 1.0; }

    private double healShieldPower = 0.0;
    public double getHealShieldPower() { return healShieldPower; }
    public void addHealShieldPower(double v) { healShieldPower = Math.max(0, healShieldPower + v); }

    // LoL : vitesse = base × (1 + croissance % + bonus %) (avant : croissance et bonus ajoutés en
    // valeur absolue, donc +25 % d'objet donnaient +0.25 attaque/s au lieu de +25 % de la base)
    /** Vitesse d'attaque bonus (croissance + objets/effets), en fraction : 0.25 = +25 %. */
    public double getBonusAttackSpeedRatio() { return growthBonus(growthAttackSpeed) + bonusAttackSpeed; }
    public double getFinalAttackSpeed()  { return Math.min(baseAttackSpeed * (1 + growthBonus(growthAttackSpeed) + bonusAttackSpeed) * multAttackSpeed, 2.5); }
    public double getFinalCritChance()   { return Math.min(getUncappedCritChance(), 1.0); }
    /** Chances de critique sans le plafond de 100 % (Yasuo convertit l'excédent en AD). */
    public double getUncappedCritChance() { return baseCritChance + bonusCritChance * critChanceMultiplier; }

    /** Multiplicateur des chances de critique des objets (Yasuo : x2, Voie du Vagabond). */
    private double critChanceMultiplier = 1.0;
    public void setCritChanceMultiplier(double m) { critChanceMultiplier = m; }
    public double getFinalCritDamage()   { return (baseCritDamage + bonusCritDamage) * critDamageScale; }
    /** Bonus de dégâts critiques des objets (Lame d'infini…), hors base de 200 %. */
    public double getBonusCritDamage()   { return bonusCritDamage; }
    /** Échelle propre au champion (Yasuo : 95 %). */
    private double critDamageScale = 1.0;
    public void setCritDamageScale(double v) { critDamageScale = v; }
    public double getFinalMovementSpeed(){
        // Célérité : les bonus de vitesse (fixes et en %) sont plus efficaces ; pas les ralentissements
        double mult = multMovementSpeed > 1 ? 1 + (multMovementSpeed - 1) * msBonusEfficiency : multMovementSpeed;
        return (baseMovementSpeed + bonusMovementSpeed * msBonusEfficiency) * mult;
    }
    /** Efficacité des bonus de vitesse de déplacement (1.07 avec Célérité). */
    private double msBonusEfficiency = 1.0;
    public double getMsBonusEfficiency() { return msBonusEfficiency; }
    public void addMsBonusEfficiency(double v) { msBonusEfficiency += v; }
    public double getFinalRange()        { return baseRange + bonusRange; }
    public double getFinalHPRegen()      { return baseHPRegen + growthBonus(growthHPRegen) + bonusHPRegen; }
    /** Part de la régénération de PV due au niveau (croissance LoL). */
    public double getHPRegenGrowth()     { return growthBonus(growthHPRegen); }
    /** Croissance LoL d'une stat quelconque au niveau actuel (même formule que les stats). */
    public double growthAt(double g)     { return growthBonus(g); }
    public double getFinalLethality()    { return baseLethality + bonusLethality; }
    public double getFinalLifeSteal()    { return Math.min(bonusLifeSteal, 1.0); }
    public double getFinalOmnivamp()     { return Math.min(bonusOmnivamp, 1.0); }
    public double getFinalAbilityHaste() { return bonusAbilityHaste; }
    public double getFinalTenacity()     { return Math.min(tenacity, 0.95); }

    // Réduit spécifiquement la durée des ralentissements (Boots of Swiftness), distinct
    // de la ténacité qui réduit tous les contrôles de foule.
    private double slowResist = 0.0;
    public void addSlowResist(double v) { slowResist = Math.min(slowResist + v, 0.95); }
    public double getFinalSlowResist() { return slowResist; }

    // Pénétration
    public double getArmorPenPercent()   { return Math.min(bonusArmorPenPercent, 1.0); }
    public double getFlatMagicPen()      { return baseFlatMagicPen + bonusFlatMagicPen; }
    public double getMagicPenPercent()   { return Math.min(bonusMagicPenPercent, 1.0); }
    // Compat : ancienne API getFinalMagicPen() = pénétration magique en %
    public double getFinalMagicPen()     { return getMagicPenPercent(); }

    // ══════════════════════════════════════════════
    // CALCUL DES DÉGÂTS — modèle LoL officiel
    // ══════════════════════════════════════════════

    /**
     * Armure effective après pénétration, dans l'ordre LoL :
     * (armure) → ×(1 - pén%) → - pén_plate, borné à un minimum de 0 côté pénétration
     * (la pénétration ne peut pas rendre l'armure négative ; seules les réductions le peuvent)
     */
    private double effectiveArmor(double targetArmor) {
        double armor = targetArmor;
        if (armor > 0) {
            armor *= (1.0 - getArmorPenPercent());     // pén %
            armor -= getFinalLethality();              // pén plate
            if (armor < 0) armor = 0;                  // la pén seule ne passe pas sous 0
        }
        return armor; // peut être <0 si l'armure de base était négative (réductions)
    }

    private double effectiveMR(double targetMR) {
        double mr = targetMR;
        if (mr > 0) {
            mr *= (1.0 - getMagicPenPercent());
            mr -= getFlatMagicPen();
            if (mr < 0) mr = 0;
        }
        return mr;
    }

    /** Multiplicateur de réduction selon la résistance (gère le négatif). */
    private double resistMultiplier(double resist) {
        if (resist >= 0) return 100.0 / (100.0 + resist);
        return 2.0 - 100.0 / (100.0 - resist); // formule LoL pour résistance négative
    }

    /** Dégâts physiques contre une armure donnée (sbire/monstre), pénétration comprise. */
    public double calcPhysicalDamageVs(double rawDamage, double armor) {
        return rawDamage * resistMultiplier(effectiveArmor(armor));
    }

    /** Dégâts magiques contre une résistance magique donnée (sbire/monstre), pénétration comprise. */
    public double calcMagicalDamageVs(double rawDamage, double mr) {
        return rawDamage * resistMultiplier(effectiveMR(mr));
    }

    public double calcPhysicalDamage(double rawDamage, ChampionStats target) {
        if (target == null) return rawDamage;
        double armor = effectiveArmor(target.getFinalArmor());
        return rawDamage * resistMultiplier(armor);
    }

    public double calcMagicalDamage(double rawDamage, ChampionStats target) {
        if (target == null) return rawDamage;
        double mr = effectiveMR(target.getFinalMagicResist());
        return rawDamage * resistMultiplier(mr);
    }

    public double calcTrueDamage(double rawDamage) {
        return rawDamage;
    }

    public double calcAutoAttackDamage(ChampionStats target) {
        double ad = getFinalAD();
        if (Math.random() < getFinalCritChance()) ad *= getFinalCritDamage();
        return calcPhysicalDamage(ad, target);
    }

    /**
     * Applique les réductions défensives reçues (plate puis %), côté CIBLE.
     * Appelé par HPSystem/DamageUtil après le calcul de résistance.
     * @param isAutoAttack true pour appliquer aussi aaPercentReduction (Plated Steelcaps)
     */
    public double applyDamageReductions(double incomingDamage, boolean isAutoAttack) {
        double dmg = incomingDamage;
        if (isAutoAttack) dmg *= (1.0 - Math.min(aaPercentReduction, 1.0));
        dmg *= (1.0 - Math.min(percentDamageReduction, 1.0));
        dmg -= flatDamageReduction;
        return Math.max(0, dmg);
    }

    public double getCooldownMultiplier() {
        return 100.0 / (100.0 + getFinalAbilityHaste());
    }

    /** Multiplicateur d'armure et de RM (Vigueur montagneuse : +5 % par effet). */
    private double armorMrMult = 1.0;
    public void multiplyArmorMR(double m) { armorMrMult *= m; }

    /** Réduction fixe des dégâts PHYSIQUES reçus (Caprice d'Amumu), plafonnée à 50 % de chaque coup. */
    private double flatPhysicalReduction;
    public void addFlatPhysicalReduction(double v) { flatPhysicalReduction += v; }
    public double reducePhysical(double dmg) {
        return dmg - Math.min(flatPhysicalReduction, dmg * 0.5);
    }

    /** Accélération propre à l'ultime (rune Chasseur ultime), cumulée avec l'accélération de compétence. */
    private double ultimateHaste;
    public void addUltimateHaste(double v) { ultimateHaste += v; }
    public double getUltimateCooldownMultiplier() {
        return 100.0 / (100.0 + getFinalAbilityHaste() + ultimateHaste);
    }

    public void applyVamp(double damageDealt, boolean isAbility) {
        double heal = 0;
        if (!isAbility) heal = damageDealt * getFinalLifeSteal();
        heal += damageDealt * getFinalOmnivamp();
        currentHP = Math.min(currentHP + heal, getFinalMaxHP());
    }

    // ══════════════════════════════════════════════
    // BOUCLIERS (vrai système, se consument)
    // ══════════════════════════════════════════════

    /** Appelé à chaque nouveau bouclier reçu (rune Coup de bouclier), ou null. */
    private java.util.function.DoubleConsumer shieldListener;
    public void setShieldListener(java.util.function.DoubleConsumer l) { shieldListener = l; }

    /**
     * Chaque bouclier garde son propre reste : quand il expire, seul ce qu'il en reste est retiré.
     * Avant, tout était dans un seul total : un bouclier déjà brisé qui expirait effaçait
     * d'autant le bouclier reçu entre-temps (Barrière, bouclier d'un allié…).
     */
    private static final class ShieldPart {
        final double granted; double left;
        ShieldPart(double granted, double left) { this.granted = granted; this.left = left; }
    }
    private final java.util.List<ShieldPart> shields = new java.util.ArrayList<>();
    private final java.util.List<ShieldPart> magicShields = new java.util.ArrayList<>();

    private static double total(java.util.List<ShieldPart> parts) {
        double sum = 0;
        for (var p : parts) sum += p.left;
        return sum;
    }

    /** Consomme jusqu'à {@code amount}, le bouclier le plus ancien d'abord ; renvoie la part absorbée. */
    private static double drain(java.util.List<ShieldPart> parts, double amount) {
        double remaining = amount;
        for (var p : parts) {
            double used = Math.min(p.left, remaining);
            p.left -= used; remaining -= used;
            if (remaining <= 0) break;
        }
        return amount - remaining;
    }

    /** Retire un bouclier expiré : celui qui a été accordé avec ce montant, sinon ce montant du total. */
    private static void expire(java.util.List<ShieldPart> parts, double amount) {
        for (var it = parts.iterator(); it.hasNext(); ) {
            if (Math.abs(it.next().granted - amount) < 1e-6) { it.remove(); return; }
        }
        drain(parts, amount);
    }

    /** Ajoute un bouclier (montant positif) ou retire un bouclier expiré (même montant, négatif). */
    public void addShield(double amount)       {
        if (amount < 0) { expire(shields, -amount); return; }
        if (amount == 0) return;
        double granted = amount;
        if (hasSerpentVenom()) amount *= (1 - serpentVenomReduction);
        if (shieldListener != null) shieldListener.accept(amount);
        shields.add(new ShieldPart(granted, amount));
    }
    public void addMagicShield(double amount)   {
        if (amount < 0) expire(magicShields, -amount);
        else if (amount > 0) magicShields.add(new ShieldPart(amount, amount));
    }

    // Bouclier anti-sort temporaire (Sivir E) : bloque le prochain sort subi
    private long spellShieldUntil = 0;
    public void grantSpellShield(long durationMs) { spellShieldUntil = System.currentTimeMillis() + durationMs; }
    /** Consomme le bouclier anti-sort s'il est actif. */
    public boolean consumeSpellShield() {
        if (System.currentTimeMillis() >= spellShieldUntil) return false;
        spellShieldUntil = 0;
        return true;
    }
    public double getShield()                   { return total(shields) + total(magicShields); }
    public double getMagicShield()              { return total(magicShields); }

    /**
     * Absorbe des dégâts avec les boucliers. Retourne les dégâts restants à infliger aux HP.
     * @param isMagic true si dégâts magiques (le bouclier anti-magie s'applique en priorité)
     */
    public double absorbWithShield(double damage, boolean isMagic) {
        double remaining = damage;
        if (isMagic) remaining -= drain(magicShields, remaining);
        if (remaining > 0) remaining -= drain(shields, remaining);
        return remaining;
    }

    /** Vide les boucliers en gardant leur trace : leur expiration n'entamera pas un bouclier reçu depuis. */
    public void clearShields() { clear(shields); clear(magicShields); }
    private static void clear(java.util.List<ShieldPart> parts) {
        for (var p : parts) p.left = 0;
        while (parts.size() > 40) parts.removeFirst();
    }

    public void reduceShield(double percent) {
        for (var p : shields) p.left = Math.max(0, p.left * (1 - percent));
    }

    // ══════════════════════════════════════════════
    // AJOUT BONUS (objets)
    // ══════════════════════════════════════════════

    public void addBonusHP(double v)           { bonusMaxHP += v; }
    public void addBonusAD(double v)           { bonusAttackDamage += v; }
    public void addBonusAP(double v)           { bonusAbilityPower += v; }
    public void addBonusArmor(double v)        { bonusArmor += v; }
    public void addBonusMR(double v)           { bonusMagicResist += v; }
    public void addBonusAttackSpeed(double v)  { bonusAttackSpeed += v; }
    public void addBonusCritChance(double v)   { bonusCritChance += v; }
    public void addBonusCritDamage(double v)   { bonusCritDamage += v; }
    public void addBonusMoveSpeed(double v)    { bonusMovementSpeed += v; }
    public void addBonusRange(double v)        { bonusRange += v; }
    public void addBonusHPRegen(double v)      { bonusHPRegen += v; }
    public void addBonusLethality(double v)    { bonusLethality += v; }
    public void addBonusLifeSteal(double v)    { bonusLifeSteal += v; }
    public void addBonusOmnivamp(double v)     { bonusOmnivamp += v; }
    public void addBonusAbilityHaste(double v) { bonusAbilityHaste += v; }

    // Pénétration — nouvelles méthodes
    public void addBonusArmorPenPercent(double v) { bonusArmorPenPercent += v; }
    public void addBonusFlatMagicPen(double v)    { bonusFlatMagicPen += v; }
    public void addBonusMagicPenPercent(double v) { bonusMagicPenPercent += v; }
    // Compat : ancienne API addBonusMagicPen(v) = pénétration magique en %
    public void addBonusMagicPen(double v)        { bonusMagicPenPercent += v; }

    // Réductions défensives
    public void addFlatDamageReduction(double v)   { flatDamageReduction += v; }
    public void addPercentDamageReduction(double v){ percentDamageReduction += v; }
    public void addAAPercentReduction(double v)    { aaPercentReduction += v; }
    public void addTenacity(double v)              { tenacity += v; }

    public void multiplyAD(double m) { multAttackDamage *= m; }
    public void multiplyAP(double m) { multAbilityPower *= m; }
    public void multiplyMS(double m) { multMovementSpeed *= m; }
    public void multiplyAS(double m) { multAttackSpeed *= m; }
    public void multiplyHP(double m) { multMaxHP *= m; }

    // ══════════════════════════════════════════════
    // HP
    // ══════════════════════════════════════════════

    public double getCurrentHP()        { return currentHP; }
    public void setCurrentHP(double hp)  { currentHP = Math.max(0, Math.min(hp, getFinalMaxHP())); }
    public void takeDamage(double dmg)   { currentHP = Math.max(0, currentHP - dmg); }
    public boolean isDead()              { return currentHP <= 0; }

    public void resetBonuses() {
        bonusMaxHP=bonusAttackDamage=bonusAbilityPower=bonusArmor=0;
        bonusMagicResist=bonusAttackSpeed=bonusCritChance=bonusCritDamage=0;
        bonusMovementSpeed=bonusRange=bonusHPRegen=bonusLethality=0;
        bonusLifeSteal=bonusOmnivamp=bonusAbilityHaste=ultimateHaste=0;
        bonusArmorPenPercent=bonusFlatMagicPen=bonusMagicPenPercent=0;
        flatDamageReduction=percentDamageReduction=aaPercentReduction=tenacity=0;
        multAttackDamage=multAbilityPower=multMovementSpeed=multAttackSpeed=multMaxHP=1.0;
        grievousWoundsReduction = 0; grievousWoundsExpire = 0; healAmpBonus = 0; runeHealAmp = 0; lowHealthHealAmp = 0; msBonusEfficiency = 1.0; slowResist = 0;
    }

    // Getters de base (affichage + passifs)
    public double getBaseAD()  { return baseAttackDamage; }
    public double getBaseAP()  { return baseAbilityPower; }
    public double getBonusHP() { return bonusMaxHP; }
    public double getBonusArmor() { return bonusArmor; }
    public double getBonusMagicResistValue() { return bonusMagicResist; }
    public double getBonusAD() { return bonusAttackDamage; }

    // Rune Minion Dematerializer : bonus de dégâts permanent contre les sbires (0 à 0.12)
    private double minionDamageBonus = 0.0;
    public void setMinionDamageBonus(double v) { minionDamageBonus = v; }
    public double getMinionDamageBonus() { return minionDamageBonus; }
    public double getBonusAP() { return bonusAbilityPower; }

    // ── Grievous Wounds ──────────────────────────────────────────
    /** Applique les Blessures Graves (GW) pendant durée ms. 0.40 = GW40, 0.60 = GW60. */
    public void applyGrievousWounds(double reduction, long durationMs) {
        if (reduction > grievousWoundsReduction) grievousWoundsReduction = reduction;
        long expire = System.currentTimeMillis() + durationMs;
        if (expire > grievousWoundsExpire) grievousWoundsExpire = expire;
    }

    // Amplification de soin/bouclier reçu (Spirit Visage +30%, Forbidden Idol +10%, etc.).
    // Additif entre objets, comme en LoL.
    private double healAmpBonus = 0.0;
    public void setHealAmpBonus(double v) { healAmpBonus = v; }

    // Rune Revitalize : +5% soin/bouclier, statique (contrairement à healAmpBonus, jamais recalculé).
    private double runeHealAmp = 0.0;
    public void addRuneHealAmp(double v) { runeHealAmp += v; }
    // Rune Revitalisation : soins plus puissants sous 40 % des PV
    private double lowHealthHealAmp = 0.0;
    public void addLowHealthHealAmp(double v) { lowHealthHealAmp += v; }

    /** Retourne le multiplicateur de soin/bouclier effectif (blessures graves ET amplification cumulées). */
    public double getHealMultiplier() { return getHealMultiplier(false); }

    /** Multiplicateur de soin ; {@code lowHealth} : la cible a moins de 40 % de ses PV (Revitalisation). */
    public double getHealMultiplier(boolean lowHealth) {
        if (grievousWoundsExpire > 0 && System.currentTimeMillis() > grievousWoundsExpire) {
            grievousWoundsReduction = 0; grievousWoundsExpire = 0;
        }
        return (1.0 - grievousWoundsReduction) * (1.0 + healAmpBonus + runeHealAmp + (lowHealth ? lowHealthHealAmp : 0));
    }

    public boolean hasGrievousWounds() {
        return grievousWoundsExpire > 0 && System.currentTimeMillis() <= grievousWoundsExpire;
    }

    public void applySerpentVenom(double percent, long durationMs) {
        if (percent > serpentVenomReduction) serpentVenomReduction = percent;
        long expire = System.currentTimeMillis() + durationMs;
        if (expire > serpentVenomExpire) serpentVenomExpire = expire;
    }

    public boolean hasSerpentVenom() {
        if (serpentVenomExpire > 0 && System.currentTimeMillis() > serpentVenomExpire) {
            serpentVenomReduction = 0; serpentVenomExpire = 0;
        }
        return serpentVenomExpire > 0 && System.currentTimeMillis() <= serpentVenomExpire;
    }

    private boolean eonShieldReady = false;
    private boolean bansheeShieldReady = false;

    public void setEonShieldReady(boolean ready)     { eonShieldReady = ready; }
    public boolean isEonShieldReady()                { return eonShieldReady; }
    public boolean consumeEonShield() {
        if (!eonShieldReady) return false;
        eonShieldReady = false;
        return true;
    }

    public void setBansheeShieldReady(boolean ready) { bansheeShieldReady = ready; }
    public boolean isBansheeShieldReady()            { return bansheeShieldReady; }
    public boolean consumeBansheeShield() {
        if (!bansheeShieldReady) return false;
        bansheeShieldReady = false;
        return true;
    }
}
