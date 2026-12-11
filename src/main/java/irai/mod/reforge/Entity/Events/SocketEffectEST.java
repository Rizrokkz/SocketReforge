package irai.mod.reforge.Entity.Events;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Locale;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDrop;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.entities.NPCEntity;

import irai.mod.DynamicFloatingDamageFormatter.DamageNumberMeta;
import irai.mod.reforge.Config.SFXConfig;
import irai.mod.reforge.Common.ArmorAffinityResistanceUtils;
import irai.mod.reforge.Common.EnemyElementalShieldUtils;
import irai.mod.reforge.Common.EquipmentDurabilityPenaltyUtils;
import irai.mod.reforge.Common.ElementalAffinityUtils;
import irai.mod.reforge.Common.DamageCauseElementUtils;
import irai.mod.reforge.Common.PlayerInventoryUtils;
import irai.mod.reforge.Common.NpcCompat;
import irai.mod.reforge.Common.WeaponElementalDamageUtils;
import irai.mod.reforge.Interactions.ReforgeEquip;
import irai.mod.reforge.Lore.LoreStatusTracker;
import irai.mod.reforge.Lore.LoreDamageUtils;
import irai.mod.reforge.Lore.LoreProcHandler;
import irai.mod.reforge.Lore.LoreSocketManager;
import irai.mod.reforge.Lore.LoreVisuals;
import irai.mod.reforge.Lore.SoulReaperTracker;
import irai.mod.reforge.Socket.Essence;
import irai.mod.reforge.Socket.EssenceEffect;
import irai.mod.reforge.Socket.ResonanceSystem;
import irai.mod.reforge.Socket.RuneDeltaDebug;
import irai.mod.reforge.Socket.SocketData;
import irai.mod.reforge.Socket.SocketManager;
import irai.mod.reforge.Util.DamageNumberFormatter;

/**
 * Entity Stat Type (EST) that applies socket effects to damage calculations.
 * Integrates with the existing damage system to apply essence bonuses.
 */
@SuppressWarnings("removal")
public class SocketEffectEST extends DamageEventSystem {
    private static final boolean DEBUG_DAMAGE_LOG = Boolean.parseBoolean(
            System.getProperty("socketreforge.debug.damage", "false"));
    private static final Map<UUID, Long> FROZEN_UNTIL = new ConcurrentHashMap<>();
    private static final double FREEZE_DAMAGE_PENALTY = 0.30d;
    private static final double ICE_SLOW_DAMAGE_PENALTY_CAP = 50.0d;
    private static final double FIRE_BURN_REFLECT_RATIO = 0.05d;
    private static final float FIRE_BURN_MIN_DAMAGE = 1.0f;
    private static final double BLUR_EVASION_PERCENT = 50.0d;
    private static final Map<String, Long> RESONANCE_COOLDOWNS = new ConcurrentHashMap<>();
    private static final String RUNE_DELTA_COOLDOWN_UNTIL = "SocketReforge_RuneDeltaCooldownUntil";
    private static final float RESONANCE_CHEAT_DEATH_BUFFER_HP = 1.0f;
    private static final String[] BURN_EFFECT_IDS = {
            "EntityEffect_Burning", "EntityEffect_Burn", "Effect_Burn", "Burning", "Burn"
    };
    private static final String[] FREEZE_EFFECT_IDS = {
            "EntityEffect_Frozen", "EntityEffect_Freeze", "Effect_Freeze", "Frozen", "Freeze"
    };
    private static final String[] SHOCK_EFFECT_IDS = {
            "EntityEffect_Shocked", "EntityEffect_Shock", "Effect_Shock", "Shocked", "Shock"
    };
    private static final String[] REGEN_EFFECT_IDS = {
            "EntityEffect_Regeneration", "Effect_Regeneration", "Regeneration"
    };
    private static final String[] SHIELD_EFFECT_IDS = {
            "EntityEffect_Invulnerable", "EntityEffect_Shielded", "Effect_Shielded", "Shielded", "Invulnerable"
    };
    private static final String MULTISHOT_PROC_SFX_ID = "SFX_Weapon_Bench_Craft";
    private static final String PLUNDER_SUCCESS_SFX_ID = "SFX_Mace_T1_Block_Impact";
    private static final boolean PLUNDER_DEBUG_LOG = false;
    private static final boolean STORM_QUIVER_DEBUG_LOG = true;
    private SFXConfig sfxConfig = new SFXConfig();
    private static final EnumSet<ResonanceSystem.ResonanceType> WEAPON_RESONANCE_HANDLERS = EnumSet.of(
            ResonanceSystem.ResonanceType.BURN_ON_CRIT,
            ResonanceSystem.ResonanceType.CHAIN_SLOW,
            ResonanceSystem.ResonanceType.EXECUTE,
            ResonanceSystem.ResonanceType.ARMOR_SHRED,
            ResonanceSystem.ResonanceType.THUNDER_STRIKE,
            ResonanceSystem.ResonanceType.MULTISHOT_BARRAGE,
            ResonanceSystem.ResonanceType.CROSSBOW_AUTO_RELOAD,
            ResonanceSystem.ResonanceType.PLUNDERING_BLADE,
            ResonanceSystem.ResonanceType.HEAL_SURGE,
            ResonanceSystem.ResonanceType.PRISMATIC_FORCE,
            ResonanceSystem.ResonanceType.SHIELD_SUNDER,
            ResonanceSystem.ResonanceType.RUNE_DELTA
    );
    private static final EnumSet<ResonanceSystem.ResonanceType> ARMOR_RESONANCE_HANDLERS = EnumSet.of(
            ResonanceSystem.ResonanceType.FROST_NOVA_ON_HIT,
            ResonanceSystem.ResonanceType.THORNS_SHOCK,
            ResonanceSystem.ResonanceType.CHEAT_DEATH,
            ResonanceSystem.ResonanceType.HEAL_SURGE,
            ResonanceSystem.ResonanceType.SHOCK_DODGE,
            ResonanceSystem.ResonanceType.AURA_BURN
    );

    static {
        validateResonanceCoverage();
    }

    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getFilterDamageGroup();
    }

    public void setSfxConfig(SFXConfig sfxConfig) {
        if (sfxConfig != null) {
            this.sfxConfig = sfxConfig;
        }
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, EquipmentRefineEST.class));
    }

    @Override
    public void handle(int index,
                       ArchetypeChunk<EntityStore> chunk,
                       Store<EntityStore> store,
                       CommandBuffer<EntityStore> commandBuffer,
                       Damage damage) {
        try {
            if (damage != null && Boolean.TRUE.equals(damage.getIfPresentMetaObject(
                    EnemyElementalShieldUtils.META_NATIVE_SHIELD_FEEDBACK_EVENT))) {
                return;
            }
            if (damage != null && Boolean.TRUE.equals(damage.getIfPresentMetaObject(
                    EquipmentRefineEST.META_ATTACK_SPEED_MULTIHIT_EXTRA))) {
                return;
            }
            if (LoreDamageUtils.isStatusDamage(damage)) {
                applyNativeElementalStatusResistance(store, chunk.getReferenceTo(index), damage);
                return;
            }
            boolean elementalComponent = Boolean.TRUE.equals(
                    damage.getIfPresentMetaObject(EquipmentRefineEST.META_SOCKET_ELEMENTAL_COMPONENT));
            if (Boolean.TRUE.equals(damage.getIfPresentMetaObject(LoreDamageUtils.META_LORE_DAMAGE))) {
                return;
            }
            float amountBeforeFilter = damage.getAmount();
            float beforeDefenderSocketDamage = damage.getAmount();
            // Get target (entity receiving damage)
            Ref<EntityStore> targetRef = chunk.getReferenceTo(index);

            // Get damage source
            Damage.Source source = damage.getSource();
            if (!(source instanceof Damage.EntitySource entitySource)) {
                return;
            }

            Ref<EntityStore> attackerRef = entitySource.getRef();
            if (!elementalComponent) {
                LoreProcHandler.enforceSignatureEnergyLock(store, attackerRef);
                LoreDamageUtils.traceSignatureEnergy(store, attackerRef, targetRef, "SocketEffectEST.before");
            }
            Player attackerPlayer = null;
            ItemStack attackerWeapon = null;
            PlayerInventoryUtils.HeldItemContext attackerWeaponContext = null;
            ResonanceSystem.ResonanceType attackerResonanceType = ResonanceSystem.ResonanceType.NONE;

            // Apply attacker socket bonuses (damage increase)
            Player attacker = store.getComponent(attackerRef, Player.getComponentType());
            attackerPlayer = attacker;
            if (attacker != null) {
                if (!elementalComponent) {
                    applyFreezePenaltyIfPresent(attacker, damage);
                    attackerWeaponContext = PlayerInventoryUtils.findFirstInHotbarContext(
                            attacker, ReforgeEquip::isWeapon);
                    ItemStack weapon = attackerWeaponContext == null ? null : attackerWeaponContext.getItemStack();
                    if (weapon != null && ReforgeEquip.isWeapon(weapon)) {
                        attackerWeapon = weapon;
                        attackerResonanceType = resolveResonanceType(weapon);
                        // NOTE: attacker damage (refine + sockets) is applied in EquipmentRefineEST
                        // to avoid multi-system write races on Damage amount.
                    }
                }
            }

            // Apply defender socket bonuses (damage reduction from armor sockets)
            Player defenderPlayer = store.getComponent(targetRef, Player.getComponentType());
            if (defenderPlayer != null) {
                boolean blurActive = LoreStatusTracker.isBlurActive(defenderPlayer.getUuid());
                if (blurActive && ThreadLocalRandom.current().nextDouble(100.0) < BLUR_EVASION_PERCENT) {
                    damage.setAmount(0f);
                    return;
                }

                List<ItemStack> armorPieces = getAllEquippedArmor(defenderPlayer);
                if (!armorPieces.isEmpty()) {
                    SocketStatSystem.DefensiveBonuses defensiveBonuses = SocketStatSystem.getDefensiveBonuses(defenderPlayer);

                    // Evasion is a full dodge chance from armor sockets.
                    double evasionChance = Math.max(0.0, Math.min(100.0, defensiveBonuses.evasionPercent()));
                    if (evasionChance > 0 && ThreadLocalRandom.current().nextDouble(100.0) < evasionChance) {
                        applyShockDodgeOnEvasion(store, defenderPlayer, attacker, attackerRef, armorPieces, damage.getAmount());
                        damage.setAmount(0f);
                        return;
                    }

                    double blockChance = Math.max(0.0, Math.min(100.0, defensiveBonuses.blockChancePercent()));
                    if (blockChance > 0.0 && ThreadLocalRandom.current().nextDouble(100.0) < blockChance) {
                        damage.putMetaObject(Damage.BLOCKED, Boolean.TRUE);
                        damage.setAmount(0f);
                        return;
                    }

                    double defenseMultiplier = 1.0 + (defensiveBonuses.defensePercent() / 100.0);
                    double flatReduction = calculateSocketFlatDefense(defenderPlayer, armorPieces);
                    double slowPercent = 0.0;
                    // ICE armor slow is enemy-only: it should penalize the attacker, never the defender.
                    if (attacker != null && !isSamePlayer(attacker, defenderPlayer)) {
                        slowPercent = SocketArmorBonusHelper.getScaledPercentBonus(defenderPlayer, EssenceEffect.StatType.MOVEMENT_SPEED);
                        slowPercent = Math.max(0.0, Math.min(ICE_SLOW_DAMAGE_PENALTY_CAP, slowPercent));
                    }
                    Map<Essence.Type, Double> incomingWeaponElementDamage = WeaponElementalDamageUtils.decodeElementDamage(
                            damage.getIfPresentMetaObject(EquipmentRefineEST.META_WEAPON_ELEMENTAL_DAMAGE));
                    boolean hasIncomingWeaponElementDamage = hasAnyIncomingElementDamage(incomingWeaponElementDamage);
                    boolean elementalAffinityHandled = Boolean.TRUE.equals(
                            damage.getIfPresentMetaObject(EquipmentRefineEST.META_SOCKET_ELEMENTAL_AFFINITY_HANDLED));
                    Essence.Type incomingAffinityType = hasIncomingWeaponElementDamage || elementalAffinityHandled
                            ? null
                            : ElementalAffinityUtils.resolveTargetAffinity(store, attackerRef);
                    if (incomingAffinityType != null) {
                        markAffinityDamageKind(damage, incomingAffinityType);
                    }
                    double affinityDefensePercent = hasIncomingWeaponElementDamage
                            ? 0.0d
                            : ArmorAffinityResistanceUtils.calculateResistancePercent(
                                    defenderPlayer,
                                    armorPieces,
                                    incomingAffinityType);
                    double affinityDefenseMultiplier = Math.max(0.0, 1.0 - (affinityDefensePercent / 100.0));

                    if (defenseMultiplier != 1.0
                            || flatReduction != 0
                            || affinityDefenseMultiplier != 1.0
                            || hasIncomingWeaponElementDamage
                            || slowPercent > 0.0) {
                        float damageAmount = damage.getAmount();

                        // Ice armor slow: model as reduced attacker hit potency.
                        if (slowPercent > 0.0) {
                            damageAmount = (float) (damageAmount * Math.max(0.0, 1.0 - (slowPercent / 100.0)));
                        }

                        float reducedDamage = (float) Math.max(0, (damageAmount / defenseMultiplier) - flatReduction);
                        
                        if (hasIncomingWeaponElementDamage) {
                            double genericScale = damageAmount <= 0.0001f ? 0.0d : reducedDamage / damageAmount;
                            double elementalReduction = calculateIncomingWeaponElementalReduction(
                                    defenderPlayer,
                                    armorPieces,
                                    incomingWeaponElementDamage,
                                    genericScale);
                            reducedDamage = (float) Math.max(0.0d, reducedDamage - elementalReduction);
                        } else {
                            reducedDamage = (float) (reducedDamage * affinityDefenseMultiplier);
                        }

                        damage.setAmount(reducedDamage);

                        if (DEBUG_DAMAGE_LOG && (affinityDefensePercent > 0.0d || hasIncomingWeaponElementDamage)) {
                            System.out.println("[SocketReforge][ARMOR_AFFINITY] defender=" + defenderPlayer.getUuid()
                                    + " incoming=" + incomingAffinityType
                                    + " weaponElements=" + incomingWeaponElementDamage
                                    + " resistPercent=" + affinityDefensePercent
                                    + " multiplier=" + affinityDefenseMultiplier
                                    + " final=" + reducedDamage);
                        }
                    }

                    // Apply Fire Burn effect on hit if Fire Essence is Max Tier
                    if (!elementalComponent) {
                        applyFireBurnOnHit(store, defenderPlayer, attackerRef, damage.getAmount());

                        applyArmorResonanceOnHit(
                                store, defenderPlayer, targetRef, attacker, attackerRef, armorPieces, damage);
                    }
                }

                if (!elementalComponent && blurActive && attackerRef != null
                        && !attackerRef.equals(targetRef) && beforeDefenderSocketDamage > 0f) {
                    applyDirectHealthLoss(store, attackerRef, beforeDefenderSocketDamage);
                }
            }

            if (attacker != null && targetRef != null && attackerWeapon != null) {
                boolean affinityHandled = Boolean.TRUE.equals(
                        damage.getIfPresentMetaObject(EquipmentRefineEST.META_SOCKET_ELEMENTAL_AFFINITY_HANDLED));
                if (source instanceof Damage.ProjectileSource && !affinityHandled
                        && beforeDefenderSocketDamage > 0.0001f) {
                    WeaponElementalDamageUtils.AffinityDamage projectileAffinity =
                            WeaponElementalDamageUtils.calculateAffinityDamage(
                                    attackerWeapon, beforeDefenderSocketDamage, store, targetRef);
                    if (projectileAffinity.type() != null) {
                        damage.putMetaObject(EquipmentRefineEST.META_SOCKET_ELEMENTAL_AFFINITY_HANDLED, Boolean.TRUE);
                        WeaponElementalDamageUtils.applyNativeAffinityDamage(
                                commandBuffer, targetRef, damage, projectileAffinity);
                    }
                }
                float beforeWeaponResonanceDamage = damage.getAmount();
                if (!elementalComponent) {
                    applyWeaponResonanceOnHit(
                            store,
                            commandBuffer,
                            attacker,
                            attackerRef,
                            defenderPlayer,
                            targetRef,
                            attackerWeapon,
                            attackerWeaponContext,
                            attackerResonanceType,
                            damage
                    );
                    applyElementalAffinityToAddedDamage(
                            store, commandBuffer, targetRef, attackerWeapon, damage, beforeWeaponResonanceDamage);
                }
            }

            // Log final per-hit damage after socket processing for easier balancing/debugging.
            if (attackerPlayer != null && !elementalComponent) {
                applyWeaponLifeSteal(store, attackerRef, attackerWeapon, damage.getAmount());

                EquipmentRefineEST.tryScheduleAttackSpeedMultiHit(
                        store, attackerRef, targetRef, attackerPlayer, attackerWeapon, damage);

                if (DEBUG_DAMAGE_LOG) {
                    System.out.println("[SocketReforge][DEF_DMG] attacker=" + attackerPlayer.getUuid()
                            + " beforeDefenderSocket=" + beforeDefenderSocketDamage
                            + " final=" + damage.getAmount());
                }
            }
            if (attacker != null && damage.getAmount() > 0f
                    && store.getComponent(targetRef, NPCEntity.getComponentType()) != null) {
                LoreProcHandler.commandSummonedWolvesToAttack(store, attackerRef, targetRef);
            }
            LoreDamageUtils.traceSignatureEnergy(store, attackerRef, targetRef, "SocketEffectEST.after");
            DamageStackDelayEST.logDamageStage("socket:filter-total", damage,
                    amountBeforeFilter, damage.getAmount(),
                    "resonance=" + attackerResonanceType + ",weapon="
                            + (attackerWeapon == null ? "none" : attackerWeapon.getItemId()));
        } catch (Throwable t) {
            System.err.println("[SocketReforge] SocketEffectEST handle error: " + t.getMessage());
            t.printStackTrace();
        }
    }

    private ResonanceSystem.ResonanceType parseResonanceType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ResonanceSystem.ResonanceType.NONE;
        }
        try {
            return ResonanceSystem.ResonanceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return ResonanceSystem.ResonanceType.NONE;
        }
    }

    /**
     * Resolves resonance from live socket layout first, then falls back to stored metadata.
     * This keeps ECS behavior resilient when legacy items are missing resonance metadata.
     */
    private ResonanceSystem.ResonanceType resolveResonanceType(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return ResonanceSystem.ResonanceType.NONE;
        }
        try {
            SocketData socketData = SocketManager.getSocketData(item);
            if (socketData != null) {
                ResonanceSystem.ResonanceResult result = SocketManager.evaluateAllowedResonance(item, socketData);
                if (result != null && result.active() && result.type() != null) {
                    return result.type();
                }
            }
        } catch (Throwable ignored) {
            // Fall through to metadata-based resolution.
        }
        return parseResonanceType(SocketManager.getResonanceType(item));
    }

    private void applyWeaponResonanceOnHit(Store<EntityStore> store,
                                           CommandBuffer<EntityStore> commandBuffer,
                                           Player attacker,
                                           Ref<EntityStore> attackerRef,
                                           Player defenderPlayer,
                                           Ref<EntityStore> defenderRef,
                                           ItemStack weapon,
                                           PlayerInventoryUtils.HeldItemContext weaponContext,
                                           ResonanceSystem.ResonanceType resonanceType,
                                           Damage damage) {
        if (store == null || attacker == null || attackerRef == null || defenderRef == null || weapon == null || damage == null) {
            return;
        }
        if (resonanceType == null || resonanceType == ResonanceSystem.ResonanceType.NONE) {
            return;
        }
        if (defenderPlayer != null && isSamePlayer(attacker, defenderPlayer)) {
            return;
        }

        float dealt = Math.max(0f, damage.getAmount());
        if (dealt <= 0f) {
            return;
        }
        float bonusBase = DamageStackDelayEST.getBonusBaseDamage(damage, dealt);

        switch (resonanceType) {
            case BURN_ON_CRIT -> {
                if (ThreadLocalRandom.current().nextDouble() < 0.22
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_burn")) {
                    markResonanceCooldown(attacker.getUuid(), "w_burn", 700L);
                    damage.setAmount((float) (damage.getAmount() + Math.max(1.0f, bonusBase * 0.08f)));
                    tryApplyVisualEffect(store, defenderRef, BURN_EFFECT_IDS);
                }
            }
            case CHAIN_SLOW -> {
                if (ThreadLocalRandom.current().nextDouble() < 0.25
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_chain_slow")) {
                    markResonanceCooldown(attacker.getUuid(), "w_chain_slow", 2000L);
                    if (defenderPlayer != null) {
                        markFrozen(defenderPlayer, 1500L);
                    }
                    tryApplyVisualEffect(store, defenderRef, FREEZE_EFFECT_IDS);
                }
            }
            case EXECUTE -> {
                float healthRatio = getHealthRatio(store, defenderRef);
                if (healthRatio > 0f && healthRatio <= 0.25f) {
                    damage.setAmount((float) (damage.getAmount() + bonusBase * 0.20f));
                    tryApplyVisualEffect(store, defenderRef, BURN_EFFECT_IDS);
                }
            }
            case ARMOR_SHRED -> {
                if (ThreadLocalRandom.current().nextDouble() < 0.30
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_shred")) {
                    markResonanceCooldown(attacker.getUuid(), "w_shred", 900L);
                    damage.setAmount((float) (damage.getAmount() + bonusBase * 0.10f));
                    tryApplyVisualEffect(store, defenderRef, SHOCK_EFFECT_IDS);
                }
            }
            case THUNDER_STRIKE -> {
                if (ThreadLocalRandom.current().nextDouble() < 0.20
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_thunder")) {
                    markResonanceCooldown(attacker.getUuid(), "w_thunder", 1200L);
                    damage.setAmount((float) (damage.getAmount() + Math.max(1.0f, bonusBase * 0.10f)));
                    tryApplyVisualEffect(store, defenderRef, SHOCK_EFFECT_IDS);
                }
            }
            case MULTISHOT_BARRAGE -> {
                if (!isProjectileDamage(damage)
                        || !isBowWeapon(weapon)
                        || !hasAtLeastFiveSockets(weapon)) {
                    break;
                }
                if (ThreadLocalRandom.current().nextDouble() < 0.20
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_multishot")) {
                    markResonanceCooldown(attacker.getUuid(), "w_multishot", 1600L);
                    if (sfxConfig != null) {
                        sfxConfig.playSound(attacker, MULTISHOT_PROC_SFX_ID);
                    }
                    int queued = queueStormQuiverExtraDamageHits(commandBuffer, attackerRef, defenderRef, damage, 2);
                    logStormQuiver("Proc: queued extra damage hits=" + queued
                            + " perHit=" + dealt
                            + " weapon=" + weapon.getItemId());
                    tryApplyVisualEffect(store, defenderRef, SHOCK_EFFECT_IDS);
                }
            }
            case CROSSBOW_AUTO_RELOAD -> {
                if (!isProjectileDamage(damage)
                        || !isAmmoReloadWeapon(weapon)
                        || !hasAtLeastFiveSockets(weapon)) {
                    break;
                }
                if (ThreadLocalRandom.current().nextDouble() < 0.35
                        && !isResonanceOnCooldown(attacker.getUuid(), "w_crossbow_reload")) {
                    markResonanceCooldown(attacker.getUuid(), "w_crossbow_reload", 450L);
                    if (refundOneAmmo(attacker)) {
                        tryApplyVisualEffect(store, attackerRef, REGEN_EFFECT_IDS);
                    }
                }
            }
            case PLUNDERING_BLADE -> {
                if (!isDaggerWeapon(weapon) || !hasAtLeastFiveSockets(weapon)) {
                    logPlunder("Skipped: weapon is not a valid 5-socket dagger. itemId="
                            + (weapon == null ? "null" : weapon.getItemId()));
                    break;
                }
                double plunderRoll = ThreadLocalRandom.current().nextDouble();
                boolean plunderCooldown = isResonanceOnCooldown(attacker.getUuid(), "w_plunder");
                logPlunder("Attempt: attacker=" + attacker.getUuid()
                        + ", roll=" + String.format(Locale.ROOT, "%.4f", plunderRoll)
                        + ", threshold=0.1500"
                        + ", cooldown=" + plunderCooldown);
                if (plunderRoll < 0.15 && !plunderCooldown) {
                    if (tryPlunderNpcLoot(store, defenderRef, attacker)) {
                        markResonanceCooldown(attacker.getUuid(), "w_plunder", 2500L);
                        logPlunder("Success: attacker=" + attacker.getUuid() + " cooldown=2500ms applied.");
                        if (sfxConfig != null) {
                            sfxConfig.playSound(attacker, PLUNDER_SUCCESS_SFX_ID);
                        }
                        tryApplyVisualEffect(store, attackerRef, REGEN_EFFECT_IDS);
                    } else {
                        logPlunder("Failed: loot steal attempt did not yield an item.");
                    }
                } else if (plunderCooldown) {
                    logPlunder("Blocked: resonance cooldown active.");
                } else {
                    logPlunder("Missed: proc roll did not pass.");
                }
            }
            case RUNE_DELTA -> {
                tryRuneDeltaProc(store, commandBuffer, attacker, attackerRef, defenderPlayer,
                        defenderRef, weapon, weaponContext, dealt, false);
            }
            case HEAL_SURGE -> {
                if (!isResonanceOnCooldown(attacker.getUuid(), "w_heal")) {
                    markResonanceCooldown(attacker.getUuid(), "w_heal", 1800L);
                    float heal = Math.max(1.0f, dealt * 0.10f);
                    applyDirectHeal(store, attackerRef, heal);
                    tryApplyVisualEffect(store, attackerRef, REGEN_EFFECT_IDS);
                }
            }
            default -> {
                // Other resonance types are armor-centric or passive.
            }
        }
    }

    /** Applies Rune Delta to a scripted ability strike that bypasses the damage-event handler. */
    public static void tryApplyRuneDeltaOnAbilityHit(Store<EntityStore> store,
                                                     Ref<EntityStore> attackerRef,
                                                     Ref<EntityStore> targetRef,
                                                     ItemStack weapon,
                                                     PlayerInventoryUtils.HeldItemContext weaponContext) {
        if (store == null || store.isShutdown() || attackerRef == null || !attackerRef.isValid()
                || targetRef == null || !targetRef.isValid() || weapon == null || weapon.isEmpty()
                || !LoreSocketManager.isRuneDeltaActive(weapon)) {
            return;
        }
        Player attacker = store.getComponent(attackerRef, Player.getComponentType());
        if (attacker == null || attacker.getUuid() == null) {
            return;
        }
        Player defenderPlayer = store.getComponent(targetRef, Player.getComponentType());
        if (defenderPlayer != null && isSamePlayer(attacker, defenderPlayer)) {
            return;
        }
        tryRuneDeltaProc(store, null, attacker, attackerRef, defenderPlayer, targetRef,
                weapon, weaponContext, 1f, true);
    }

    private static void tryRuneDeltaProc(Store<EntityStore> store,
                                         CommandBuffer<EntityStore> commandBuffer,
                                         Player attacker,
                                         Ref<EntityStore> attackerRef,
                                         Player defenderPlayer,
                                         Ref<EntityStore> defenderRef,
                                         ItemStack weapon,
                                         PlayerInventoryUtils.HeldItemContext weaponContext,
                                         float dealt,
                                         boolean scriptedAbilityHit) {
        if (store == null || attacker == null || attacker.getUuid() == null || attackerRef == null
                || defenderRef == null || weapon == null || weapon.isEmpty() || dealt <= 0f) {
            return;
        }
        double procRoll = ThreadLocalRandom.current().nextDouble();
        boolean onCooldown = isRuneDeltaCooldownActive(weapon)
                || isResonanceOnCooldown(attacker.getUuid(), "w_rune_delta");
        RuneDeltaDebug.logKv(attacker, "proc.roll",
                "weapon", weapon.getItemId(),
                "damage", scriptedAbilityHit ? "scripted-ability-hit" : dealt,
                "roll", procRoll,
                "threshold", 0.12d,
                "cooldown", onCooldown);
        if (procRoll >= 0.12d) {
            RuneDeltaDebug.logKv(attacker, "proc.skip", "reason", "roll");
            return;
        }
        if (onCooldown) {
            RuneDeltaDebug.logKv(attacker, "proc.skip", "reason", "cooldown");
            return;
        }
        List<LoreSocketManager.SocketedRunestone> runestones = LoreSocketManager.getSocketedRunestones(weapon);
        if (runestones.isEmpty()) {
            RuneDeltaDebug.logKv(attacker, "proc.skip", "reason", "noSocketedRunestones");
            return;
        }
        LoreSocketManager.SocketedRunestone runestone = runestones.get(
                ThreadLocalRandom.current().nextInt(runestones.size()));
        long runeCooldownMillis = LoreProcHandler.getSocketedAbilityCooldownMillis(runestone.itemId());
        if (SoulReaperTracker.RUNE_ITEM_ID.equalsIgnoreCase(runestone.itemId())
                && runeCooldownMillis <= 0L) {
            runeCooldownMillis = 8_000L;
        }
        RuneDeltaDebug.logKv(attacker, "proc.select",
                "rune", runestone.itemId(),
                "damageFeeds", runestone.damageFeeds(),
                "manaFeeds", runestone.manaFeeds(),
                "ability2CooldownMs", runeCooldownMillis,
                "available", runestones.stream().map(LoreSocketManager.SocketedRunestone::itemId)
                        .collect(java.util.stream.Collectors.joining(",")));
        boolean started = LoreProcHandler.tryRunSocketedAbility(
                store, commandBuffer, attackerRef, defenderRef, runestone.itemId(),
                runestone.damageFeeds(), runestone.manaFeeds());
        if (!started) {
            RuneDeltaDebug.logKv(attacker, "proc.failed", "reason", "abilityStartRejected");
            return;
        }
        if (SoulReaperTracker.RUNE_ITEM_ID.equalsIgnoreCase(runestone.itemId())) {
            SoulReaperTracker.clear(attacker.getUuid());
        }
        boolean cooldownStored = storeRuneDeltaCooldown(weaponContext, runeCooldownMillis);
        // Keep the proc throttled even if the weapon metadata update is not visible
        // to the next hit immediately.
        markResonanceCooldown(attacker.getUuid(), "w_rune_delta", runeCooldownMillis);
        LoreVisuals.tryApplyVisualEffect(store, attackerRef, SHOCK_EFFECT_IDS);
        RuneDeltaDebug.logKv(attacker, "proc.success",
                "cooldownMs", runeCooldownMillis,
                "weaponCooldownStored", cooldownStored);
    }

    private void applyArmorResonanceOnHit(Store<EntityStore> store,
                                          Player defender,
                                          Ref<EntityStore> defenderRef,
                                          Player attacker,
                                          Ref<EntityStore> attackerRef,
                                          List<ItemStack> armorPieces,
                                          Damage damage) {
        if (store == null || defender == null || defenderRef == null || armorPieces == null || armorPieces.isEmpty() || damage == null) {
            return;
        }

        boolean hasFrostNova = hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.FROST_NOVA_ON_HIT);
        boolean hasThornsShock = hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.THORNS_SHOCK);
        boolean hasCheatDeath = hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.CHEAT_DEATH);
        boolean hasHealSurge = hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.HEAL_SURGE);
        boolean hasAuraBurn = hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.AURA_BURN);

        if (hasCheatDeath && applyCheatDeath(store, defenderRef, defender, damage)) {
            tryApplyVisualEffect(store, defenderRef, SHIELD_EFFECT_IDS);
        }

        if (hasHealSurge && !isResonanceOnCooldown(defender.getUuid(), "a_heal")) {
            markResonanceCooldown(defender.getUuid(), "a_heal", 5000L);
            float heal = Math.max(1.0f, damage.getAmount() * 0.05f);
            applyDirectHeal(store, defenderRef, heal);
            tryApplyVisualEffect(store, defenderRef, REGEN_EFFECT_IDS);
        }

        if (attacker == null || attackerRef == null || isSamePlayer(attacker, defender)) {
            return;
        }

        float incoming = Math.max(0f, damage.getAmount());
        if (incoming <= 0f) {
            return;
        }

        if (hasFrostNova && ThreadLocalRandom.current().nextDouble() < 0.25
                && !isResonanceOnCooldown(defender.getUuid(), "a_frost_nova")) {
            markResonanceCooldown(defender.getUuid(), "a_frost_nova", 4000L);
            markFrozen(attacker, 1500L);
            tryApplyVisualEffect(store, attackerRef, FREEZE_EFFECT_IDS);
        }

        if (hasThornsShock) {
            float reflect = Math.max(1.0f, incoming * 0.06f);
            applyDirectHealthLoss(store, attackerRef, reflect);
            tryApplyVisualEffect(store, attackerRef, SHOCK_EFFECT_IDS);
        }

        if (hasAuraBurn && ThreadLocalRandom.current().nextDouble() < 0.20
                && !isResonanceOnCooldown(defender.getUuid(), "a_burn")) {
            markResonanceCooldown(defender.getUuid(), "a_burn", 900L);
            float burn = Math.max(1.0f, incoming * 0.05f);
            applyDirectHealthLoss(store, attackerRef, burn);
            tryApplyVisualEffect(store, attackerRef, BURN_EFFECT_IDS);
        }

    }

    private void applyShockDodgeOnEvasion(Store<EntityStore> store,
                                          Player defender,
                                          Player attacker,
                                          Ref<EntityStore> attackerRef,
                                          List<ItemStack> armorPieces,
                                          float incomingDamage) {
        if (store == null || defender == null || attacker == null || attackerRef == null || armorPieces == null || armorPieces.isEmpty()) {
            return;
        }
        if (isSamePlayer(attacker, defender)) {
            return;
        }
        if (!hasArmorResonance(armorPieces, ResonanceSystem.ResonanceType.SHOCK_DODGE)) {
            return;
        }
        if (isResonanceOnCooldown(defender.getUuid(), "a_shock_dodge")) {
            return;
        }
        if (ThreadLocalRandom.current().nextDouble() >= 0.20d) {
            return;
        }

        markResonanceCooldown(defender.getUuid(), "a_shock_dodge", 3500L);
        float base = Math.max(1.0f, incomingDamage);
        float shock = Math.max(1.0f, base * 0.04f);
        applyDirectHealthLoss(store, attackerRef, shock);
        tryApplyVisualEffect(store, attackerRef, SHOCK_EFFECT_IDS);
    }

    private static void validateResonanceCoverage() {
        EnumSet<ResonanceSystem.ResonanceType> covered = EnumSet.noneOf(ResonanceSystem.ResonanceType.class);
        covered.addAll(WEAPON_RESONANCE_HANDLERS);
        covered.addAll(ARMOR_RESONANCE_HANDLERS);

        EnumSet<ResonanceSystem.ResonanceType> missing = EnumSet.allOf(ResonanceSystem.ResonanceType.class);
        missing.remove(ResonanceSystem.ResonanceType.NONE);
        missing.removeAll(covered);

        if (!missing.isEmpty()) {
            System.err.println("[SocketReforge] Missing ECS resonance handlers for: " + missing);
        }
    }

    private boolean hasArmorResonance(List<ItemStack> armorPieces, ResonanceSystem.ResonanceType expected) {
        if (armorPieces == null || armorPieces.isEmpty() || expected == null) {
            return false;
        }
        for (ItemStack armor : armorPieces) {
            ResonanceSystem.ResonanceType found = resolveResonanceType(armor);
            if (found == expected) {
                return true;
            }
        }
        return false;
    }

    private boolean applyCheatDeath(Store<EntityStore> store,
                                    Ref<EntityStore> defenderRef,
                                    Player defender,
                                    Damage damage) {
        if (store == null || defenderRef == null || defender == null || damage == null) {
            return false;
        }
        float incoming = damage.getAmount();
        if (incoming <= 0f) {
            return false;
        }
        if (isResonanceOnCooldown(defender.getUuid(), "a_cheat_death")) {
            return false;
        }

        EntityStatMap statMap = store.getComponent(defenderRef, EntityStatMap.getComponentType());
        if (statMap == null) {
            return false;
        }
        int healthStatIndex = getHealthStatIndex(statMap);
        if (healthStatIndex < 0) {
            return false;
        }

        EntityStatValue health = statMap.get(healthStatIndex);
        if (health == null) {
            return false;
        }
        float currentHealth = health.get();
        if (currentHealth <= 0f || incoming < currentHealth) {
            return false;
        }

        float remaining = Math.max(0f, currentHealth - RESONANCE_CHEAT_DEATH_BUFFER_HP);
        markResonanceCooldown(defender.getUuid(), "a_cheat_death", 60000L);
        damage.setAmount(Math.max(0f, remaining));
        return true;
    }

    private static boolean isResonanceOnCooldown(UUID uuid, String key) {
        if (uuid == null || key == null || key.isBlank()) {
            return false;
        }
        String mapKey = uuid + ":" + key;
        long now = System.currentTimeMillis();
        Long until = RESONANCE_COOLDOWNS.get(mapKey);
        return until != null && until > now;
    }

    private static boolean isRuneDeltaCooldownActive(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return false;
        }
        Long until = weapon.getFromMetadataOrNull(RUNE_DELTA_COOLDOWN_UNTIL, Codec.LONG);
        return until != null && until > System.currentTimeMillis();
    }

    private static boolean storeRuneDeltaCooldown(PlayerInventoryUtils.HeldItemContext weaponContext,
                                                  long cooldownMillis) {
        if (weaponContext == null || !weaponContext.isValid()
                || weaponContext.getContainer() == null || weaponContext.getSlot() < 0) {
            return false;
        }
        try {
            ItemStack current = weaponContext.getContainer().getItemStack(weaponContext.getSlot());
            if (current == null || current.isEmpty()) {
                return false;
            }
            ItemStack updated = current.withMetadata(
                    RUNE_DELTA_COOLDOWN_UNTIL,
                    Codec.LONG,
                    System.currentTimeMillis() + cooldownMillis);
            weaponContext.getContainer().setItemStackForSlot(weaponContext.getSlot(), updated);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void markResonanceCooldown(UUID uuid, String key, long cooldownMillis) {
        if (uuid == null || key == null || key.isBlank() || cooldownMillis <= 0L) {
            return;
        }
        String mapKey = uuid + ":" + key;
        RESONANCE_COOLDOWNS.put(mapKey, System.currentTimeMillis() + cooldownMillis);
    }

    private void markFrozen(Player player, long durationMillis) {
        if (player == null || durationMillis <= 0L) {
            return;
        }
        UUID uuid = player.getUuid();
        if (uuid == null) {
            return;
        }
        long until = System.currentTimeMillis() + durationMillis;
        FROZEN_UNTIL.merge(uuid, until, Math::max);
    }

    private float getHealthRatio(Store<EntityStore> store, Ref<EntityStore> entityRef) {
        if (store == null || entityRef == null) {
            return 0f;
        }
        EntityStatMap statMap = store.getComponent(entityRef, EntityStatMap.getComponentType());
        if (statMap == null) {
            return 0f;
        }
        int healthStatIndex = getHealthStatIndex(statMap);
        if (healthStatIndex < 0) {
            return 0f;
        }
        EntityStatValue health = statMap.get(healthStatIndex);
        if (health == null || health.getMax() <= 0f) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, health.get() / health.getMax()));
    }

    private void applyDirectHeal(Store<EntityStore> store, Ref<EntityStore> targetRef, float amount) {
        if (store == null || targetRef == null || amount <= 0f) {
            return;
        }
        EntityStatMap statMap = store.getComponent(targetRef, EntityStatMap.getComponentType());
        if (statMap == null) {
            return;
        }
        int healthStatIndex = getHealthStatIndex(statMap);
        if (healthStatIndex < 0) {
            return;
        }
        EntityStatValue health = statMap.get(healthStatIndex);
        if (health == null || health.getMax() <= 0f) {
            return;
        }
        float missing = health.getMax() - health.get();
        if (missing <= 0f) {
            return;
        }
        statMap.addStatValue(healthStatIndex, Math.min(missing, amount));
    }

    private void tryApplyVisualEffect(Store<EntityStore> store, Ref<EntityStore> targetRef, String... effectIds) {
        if (store == null || targetRef == null || effectIds == null || effectIds.length == 0) {
            return;
        }
        try {
            EntityEffect effect = resolveEntityEffect(effectIds);
            if (effect == null) {
                return;
            }
            EffectControllerComponent controller =
                    store.ensureAndGetComponent(targetRef, EffectControllerComponent.getComponentType());
            if (controller == null) {
                return;
            }
            controller.addEffect(targetRef, effect, store);
        } catch (Throwable ignored) {
            // Visual effects are optional; fail silently.
        }
    }

    private EntityEffect resolveEntityEffect(String... effectIds) {
        if (effectIds == null || effectIds.length == 0) {
            return null;
        }
        try {
            var assetMap = EntityEffect.getAssetMap();
            if (assetMap == null) {
                return null;
            }
            for (String effectId : effectIds) {
                if (effectId == null || effectId.isBlank()) {
                    continue;
                }
                int index = assetMap.getIndex(effectId);
                if (index < 0) {
                    continue;
                }
                EntityEffect effect = assetMap.getAsset(index);
                if (effect != null) {
                    return effect;
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    /**
     * Applies Burn effect to attacker if defender has Max Tier Fire Essence.
     */
    private void applyFireBurnOnHit(Store<EntityStore> store,
                                    Player defender,
                                    Ref<EntityStore> attackerRef,
                                    float finalIncomingDamage) {
        if (store == null || defender == null || attackerRef == null || finalIncomingDamage <= 0f) {
            return;
        }

        // Check if defender has armor with Fire Essence Tier 5
        List<ItemStack> armorPieces = getAllEquippedArmor(defender);
        boolean hasFireTierFive = false;
        for (ItemStack armor : armorPieces) {
            SocketData socketData = SocketManager.getSocketData(armor);
            if (socketData != null && socketData.getMaxSockets() > 0) {
                Map<Essence.Type, Integer> tierMap = SocketManager.calculateConsecutiveTiers(socketData);
                Integer fireTier = tierMap.get(Essence.Type.FIRE);
                if (fireTier != null && fireTier >= 5) {
                    hasFireTierFive = true;
                    break;
                }
            }
        }
        if (!hasFireTierFive) {
            return;
        }

        float burnDamage = Math.max(FIRE_BURN_MIN_DAMAGE, (float) (finalIncomingDamage * FIRE_BURN_REFLECT_RATIO));
        applyDirectHealthLoss(store, attackerRef, burnDamage);
    }

    private void applyFreezePenaltyIfPresent(Player attacker, Damage damage) {
        if (attacker == null || damage == null) {
            return;
        }
        UUID attackerUuid = attacker.getUuid();
        if (attackerUuid == null) {
            return;
        }

        Long until = FROZEN_UNTIL.get(attackerUuid);
        if (until == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= until) {
            FROZEN_UNTIL.remove(attackerUuid);
            return;
        }

        float penalized = (float) (damage.getAmount() * (1.0 - FREEZE_DAMAGE_PENALTY));
        damage.setAmount(Math.max(0f, penalized));
    }

    private void markAffinityDamageKind(Damage damage, Essence.Type type) {
        if (damage == null || type == null) {
            return;
        }
        DamageNumberFormatter.DamageKind kind = switch (type) {
            case FIRE -> DamageNumberFormatter.DamageKind.BURN;
            case ICE -> DamageNumberFormatter.DamageKind.ICE;
            case LIGHTNING -> DamageNumberFormatter.DamageKind.SHOCK;
            case WATER -> DamageNumberFormatter.DamageKind.WATER;
            case VOID -> DamageNumberFormatter.DamageKind.VOID;
            case LIFE -> DamageNumberFormatter.DamageKind.LIFE;
        };
        DamageNumberMeta.markKind(damage, kind);
    }

    private void applyElementalAffinityToAddedDamage(Store<EntityStore> store,
                                                     CommandBuffer<EntityStore> commandBuffer,
                                                     Ref<EntityStore> targetRef,
                                                     ItemStack weapon,
                                                     Damage damage,
                                                     float beforeDamage) {
        if (store == null || targetRef == null || weapon == null || damage == null) {
            return;
        }
        float addedDamage = damage.getAmount() - beforeDamage;
        if (addedDamage <= 0.0001f) {
            return;
        }
        WeaponElementalDamageUtils.AffinityDamage affinityDamage =
                WeaponElementalDamageUtils.calculateAffinityDamage(weapon, addedDamage, store, targetRef);
        if (affinityDamage.type() != null) {
            damage.putMetaObject(EquipmentRefineEST.META_SOCKET_ELEMENTAL_AFFINITY_HANDLED, Boolean.TRUE);
            WeaponElementalDamageUtils.applyNativeAffinityDamage(
                    commandBuffer, targetRef, damage, affinityDamage);
        }
    }

    private void applyDirectHealthLoss(Store<EntityStore> store, Ref<EntityStore> targetRef, float rawDamage) {
        if (store == null || targetRef == null || rawDamage <= 0f) {
            return;
        }
        EntityStatMap statMap = store.getComponent(targetRef, EntityStatMap.getComponentType());
        if (statMap == null) {
            return;
        }
        int healthStatIndex = getHealthStatIndex(statMap);
        if (healthStatIndex < 0) {
            return;
        }
        EntityStatValue health = statMap.get(healthStatIndex);
        if (health == null || health.get() <= 0f) {
            return;
        }
        float maxSpendable = Math.max(0f, health.get() - 0.1f);
        float applied = Math.min(rawDamage, maxSpendable);
        if (applied <= 0f) {
            return;
        }
        statMap.addStatValue(healthStatIndex, -applied);
    }

    private int queueStormQuiverExtraDamageHits(CommandBuffer<EntityStore> commandBuffer,
                                                Ref<EntityStore> attackerRef,
                                                Ref<EntityStore> defenderRef,
                                                Damage originalDamage,
                                                int extraHitCount) {
        if (commandBuffer == null || defenderRef == null || originalDamage == null || extraHitCount <= 0) {
            return 0;
        }
        float perHitDamage = Math.max(0.1f, originalDamage.getAmount());
        Damage.Source source = attackerRef == null
                ? originalDamage.getSource()
                : new Damage.EntitySource(attackerRef);
        DamageCause cause = originalDamage.getCause() == null ? DamageCause.PROJECTILE : originalDamage.getCause();

        int queued = 0;
        for (int i = 0; i < extraHitCount; i++) {
            Damage extraDamage = new Damage(source, cause, perHitDamage);
            commandBuffer.invoke(defenderRef, extraDamage);
            queued++;
        }
        return queued;
    }

    private static boolean isSamePlayer(Player a, Player b) {
        if (a == null || b == null) {
            return false;
        }
        UUID ua = a.getUuid();
        UUID ub = b.getUuid();
        return ua != null && ua.equals(ub);
    }

    /**
     * Calculates the total defense multiplier from socketed armor essences using tier-based calculation.
     */
    private double calculateSocketDefenseBonus(List<ItemStack> armorPieces) {
        double totalPercent = 0.0;

        for (ItemStack armor : armorPieces) {
            double[] bonuses = SocketManager.getStoredStatBonus(armor, EssenceEffect.StatType.DEFENSE);
            totalPercent += bonuses[1];
        }

        return 1.0 + (totalPercent / 100.0);
    }

    /**
     * Calculates the total flat defense reduction from socketed armor essences using tier-based calculation.
     */
    private double calculateSocketFlatDefense(Player player, List<ItemStack> armorPieces) {
        double totalReduction = 0;

        for (ItemStack armor : armorPieces) {
            double[] bonuses = SocketManager.getStoredStatBonus(armor, EssenceEffect.StatType.DEFENSE);
            totalReduction += EquipmentDurabilityPenaltyUtils.scaleBonus(
                    bonuses[0],
                    player,
                    armor,
                    EquipmentDurabilityPenaltyUtils.BrokenKind.ARMOR);
        }

        return totalReduction;
    }

    private boolean hasAnyIncomingElementDamage(Map<Essence.Type, Double> incomingElementDamage) {
        if (incomingElementDamage == null || incomingElementDamage.isEmpty()) {
            return false;
        }
        for (double value : incomingElementDamage.values()) {
            if (value > 0.0001d) {
                return true;
            }
        }
        return false;
    }

    private double calculateIncomingWeaponElementalReduction(
            Player defender,
            List<ItemStack> armorPieces,
            Map<Essence.Type, Double> incomingElementDamage,
            double genericScale) {
        if (armorPieces == null || armorPieces.isEmpty()
                || incomingElementDamage == null || incomingElementDamage.isEmpty()
                || genericScale <= 0.0001d) {
            return 0.0d;
        }

        double totalReduction = 0.0d;
        for (Essence.Type incomingType : Essence.Type.values()) {
            double elementDamage = incomingElementDamage.getOrDefault(incomingType, 0.0d);
            if (elementDamage <= 0.0001d) {
                continue;
            }
            double resistancePercent = ArmorAffinityResistanceUtils.calculateResistancePercent(
                    defender,
                    armorPieces,
                    incomingType);
            if (resistancePercent <= 0.0001d) {
                continue;
            }
            totalReduction += elementDamage * genericScale * (resistancePercent / 100.0d);
        }
        return Math.max(0.0d, totalReduction);
    }

    /** Applies the appropriate elemental defense to native typed status ticks such as burning. */
    private void applyNativeElementalStatusResistance(Store<EntityStore> store,
                                                      Ref<EntityStore> targetRef,
                                                      Damage damage) {
        if (store == null || targetRef == null || damage == null || damage.getAmount() <= 0.0f) {
            return;
        }
        if (!DamageCauseElementUtils.isFireDamageCause(damage.getCause())) {
            return;
        }

        Player defender = store.getComponent(targetRef, Player.getComponentType());
        if (defender != null) {
            List<ItemStack> armorPieces = getAllEquippedArmor(defender);
            double resistancePercent = ArmorAffinityResistanceUtils.calculateResistancePercent(
                    defender, armorPieces, Essence.Type.FIRE);
            if (resistancePercent > 0.0d) {
                damage.setAmount((float) (damage.getAmount() * (1.0d - resistancePercent / 100.0d)));
            }
            return;
        }

        if (NPCEntity.getComponentType() != null
                && store.getComponent(targetRef, NPCEntity.getComponentType()) != null) {
            double affinityMultiplier = ElementalAffinityUtils.effectivenessMultiplier(
                    Essence.Type.FIRE, store, targetRef);
            if (Math.abs(affinityMultiplier - 1.0d) > 0.0001d) {
                damage.setAmount((float) (damage.getAmount() * affinityMultiplier));
            }
        }
    }

    /**
     * Applies Health bonus from Life Essence to the player.
     */
    private void applyHealthBonus(Player player) {
        List<ItemStack> armorPieces = getAllEquippedArmor(player);
        double healthBonus = 0;

        for (ItemStack armor : armorPieces) {
            SocketData socketData = SocketManager.getSocketData(armor);
            if (socketData != null && socketData.getMaxSockets() > 0) {
                // Calculate Health bonus (flat)
                // We assume it's a flat bonus based on EssenceEffect.StatType.HEALTH
                double[] bonuses = SocketManager.calculateTieredBonus(socketData, EssenceEffect.StatType.HEALTH, false);
                healthBonus += bonuses[0]; // Flat bonus
            }
        }

        if (healthBonus > 0) {
            // Apply health bonus (Heal player)
            // Assuming player has getHealth() and setHealth() or similar
            // For now, we'll log it
            System.out.println("[SocketReforge] Applying " + healthBonus + " HP.");
            // player.setHealth(player.getHealth() + (float)healthBonus);
        }
    }

    /**
     * Weapon Lifesteal:
     * Heals attacker by final dealt damage * lifesteal%.
     */
    private void applyWeaponLifeSteal(
            Store<EntityStore> store,
            Ref<EntityStore> attackerRef,
            ItemStack weapon,
            float finalDamageDealt) {
        if (store == null || attackerRef == null || weapon == null || weapon.isEmpty()) {
            return;
        }
        if (finalDamageDealt <= 0f) {
            return;
        }
        if (!ReforgeEquip.isWeapon(weapon)) {
            return;
        }

        double lifeStealPercent = getLifeStealPercent(weapon);
        if (lifeStealPercent <= 0.0d) {
            return;
        }

        EntityStatMap statMap = store.getComponent(attackerRef, EntityStatMap.getComponentType());
        if (statMap == null) {
            return;
        }

        int healthStatIndex = getHealthStatIndex(statMap);
        if (healthStatIndex < 0) {
            return;
        }

        EntityStatValue health = statMap.get(healthStatIndex);
        if (health == null || health.getMax() <= 0f) {
            return;
        }

        float missing = health.getMax() - health.get();
        if (missing <= 0f) {
            return;
        }

        float heal = (float) (finalDamageDealt * (lifeStealPercent / 100.0d));
        if (heal <= 0f) {
            return;
        }
        heal = Math.min(heal, missing);
        statMap.addStatValue(healthStatIndex, heal);
    }

    private double getLifeStealPercent(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return 0.0d;
        }
        SocketData socketData = SocketManager.getSocketData(weapon);
        if (socketData == null || socketData.getMaxSockets() == 0) {
            return 0.0d;
        }

        // Prefer persisted values; fall back to tier calculation for older items.
        double[] bonuses = SocketManager.getStoredStatBonus(weapon, EssenceEffect.StatType.LIFE_STEAL);
        if (bonuses[0] == 0.0d && bonuses[1] == 0.0d) {
            bonuses = SocketManager.calculateTieredBonus(socketData, EssenceEffect.StatType.LIFE_STEAL, true);
        }
        return Math.max(0.0d, bonuses[1]);
    }

    private int getHealthStatIndex(EntityStatMap statMap) {
        int byDefault = DefaultEntityStatTypes.getHealth();
        if (byDefault >= 0) {
            EntityStatValue value = statMap.get(byDefault);
            if (value != null) return value.getIndex();
        }
        String[] aliases = {"health", "Health", "HP", "hp"};
        for (String alias : aliases) {
            EntityStatValue value = statMap.get(alias);
            if (value != null) return value.getIndex();
        }
        return -1;
    }

    private boolean isProjectileDamage(Damage damage) {
        if (damage == null) {
            return false;
        }
        try {
            Damage.Source source = damage.getSource();
            if (source instanceof Damage.ProjectileSource) {
                return true;
            }
        } catch (Throwable ignored) {
            // Fall through to cause-ID based detection.
        }
        try {
            var cause = damage.getCause();
            if (cause == null) {
                return false;
            }
            String causeId = cause.getId();
            if (causeId == null || causeId.isBlank()) {
                return false;
            }
            String lower = causeId.toLowerCase(Locale.ROOT);
            return lower.contains("projectile")
                    || containsClockworkAmmoHint(lower);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean hasAtLeastFiveSockets(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return false;
        }
        SocketData socketData = SocketManager.getSocketData(weapon);
        if (socketData == null) {
            return false;
        }
        return socketData.getMaxSockets() >= 5 && socketData.getCurrentSocketCount() >= 5;
    }

    private boolean isBowWeapon(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return false;
        }
        String itemId = weapon.getItemId();
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String lower = itemId.toLowerCase(Locale.ROOT);
        return lower.contains("bow") && !lower.contains("crossbow");
    }

    private boolean isAmmoReloadWeapon(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return false;
        }
        String itemId = weapon.getItemId();
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String lower = itemId.toLowerCase(Locale.ROOT);
        return lower.contains("crossbow")
                || lower.contains("gun")
                || lower.contains("rifle")
                || lower.contains("pistol")
                || lower.contains("blunderbuss")
                || lower.contains("firearm");
    }

    private boolean isDaggerWeapon(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) {
            return false;
        }
        String itemId = weapon.getItemId();
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String lower = itemId.toLowerCase(Locale.ROOT);
        return lower.contains("dagger") || lower.contains("knife");
    }

    private boolean tryPlunderNpcLoot(Store<EntityStore> store, Ref<EntityStore> defenderRef, Player attacker) {
        if (store == null || defenderRef == null || attacker == null) {
            logPlunder("Abort: invalid context (store/defenderRef/attacker null).");
            return false;
        }

        NPCEntity npc = store.getComponent(defenderRef, NPCEntity.getComponentType());
        if (npc == null) {
            logPlunder("Abort: target is not an NPCEntity. targetRef=" + defenderRef);
            return false;
        }
        var role = NpcCompat.role(store, defenderRef);
        if (role == null) {
            logPlunder("Abort: NPC has no role. targetRef=" + defenderRef);
            return false;
        }

        String dropListId = role.getDropListId();
        if (dropListId == null || dropListId.isBlank()) {
            logPlunder("Abort: NPC role has no dropListId. targetRef=" + defenderRef);
            return false;
        }
        ItemDropList dropList = resolveItemDropList(dropListId);
        if (dropList == null || dropList.getContainer() == null) {
            logPlunder("Abort: drop list not found or has no container. dropListId=" + dropListId);
            return false;
        }

        // Loot tables can legitimately roll no drops; retry a few times so this resonance
        // feels reliable when it procs.
        List<ItemDrop> rolledDrops = new ArrayList<>();
        for (int attempt = 0; attempt < 3 && rolledDrops.isEmpty(); attempt++) {
            dropList.getContainer().populateDrops(rolledDrops, ThreadLocalRandom.current()::nextDouble, dropListId);
        }
        if (rolledDrops.isEmpty()) {
            logPlunder("Abort: drop list rolled empty after retries. dropListId=" + dropListId);
            return false;
        }

        ItemDrop stolenDrop = rolledDrops.get(ThreadLocalRandom.current().nextInt(rolledDrops.size()));
        if (stolenDrop == null || stolenDrop.getItemId() == null || stolenDrop.getItemId().isBlank()) {
            logPlunder("Abort: rolled drop was invalid. dropListId=" + dropListId);
            return false;
        }

        int quantity = Math.max(1, stolenDrop.getRandomQuantity(ThreadLocalRandom.current()));
        ItemStack stolenItem;
        try {
            stolenItem = new ItemStack(stolenDrop.getItemId(), quantity, stolenDrop.getMetadata());
        } catch (Throwable ignored) {
            stolenItem = new ItemStack(stolenDrop.getItemId(), quantity);
        }

        boolean added = addItemToPlayerInventory(attacker, stolenItem);
        logPlunder("Loot roll: itemId=" + stolenDrop.getItemId()
                + ", qty=" + quantity
                + ", addedToInventory=" + added);
        return added;
    }

    private ItemDropList resolveItemDropList(String dropListId) {
        if (dropListId == null || dropListId.isBlank()) {
            return null;
        }
        try {
            var assetMap = ItemDropList.getAssetMap();
            if (assetMap == null) {
                return null;
            }
            return assetMap.getAsset(dropListId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean addItemToPlayerInventory(Player player, ItemStack item) {
        if (player == null || player.getInventory() == null || item == null || item.isEmpty()) {
            return false;
        }
        ItemContainer hotbar = player.getInventory().getHotbar();
        if (hotbar != null && hotbar.canAddItemStack(item)) {
            hotbar.addItemStack(item);
            return true;
        }
        ItemContainer storage = player.getInventory().getStorage();
        if (storage != null && storage.canAddItemStack(item)) {
            storage.addItemStack(item);
            return true;
        }
        return false;
    }

    private boolean refundOneAmmo(Player player) {
        if (player == null || player.getInventory() == null) {
            return false;
        }
        ItemContainer hotbar = player.getInventory().getHotbar();
        ItemContainer storage = player.getInventory().getStorage();

        if (incrementFirstAmmoStack(hotbar)) {
            return true;
        }
        if (incrementFirstAmmoStack(storage)) {
            return true;
        }

        ItemStack fallbackArrow = new ItemStack("Weapon_Arrow_Crude", 1);
        if (hotbar != null && hotbar.canAddItemStack(fallbackArrow)) {
            hotbar.addItemStack(fallbackArrow);
            return true;
        }
        if (storage != null && storage.canAddItemStack(fallbackArrow)) {
            storage.addItemStack(fallbackArrow);
            return true;
        }
        return false;
    }

    private boolean incrementFirstAmmoStack(ItemContainer container) {
        if (container == null) {
            return false;
        }
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            if (!isRefundableAmmo(stack)) {
                continue;
            }
            container.setItemStackForSlot(slot, stack.withQuantity(stack.getQuantity() + 1));
            return true;
        }
        return false;
    }

    private boolean isRefundableAmmo(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (ReforgeEquip.isWeapon(stack)) {
            return false;
        }
        String itemId = stack.getItemId();
        if (itemId == null || itemId.isBlank()) {
            return false;
        }
        String lower = itemId.toLowerCase(Locale.ROOT);
        return containsClockworkAmmoHint(lower);
    }

    private boolean containsClockworkAmmoHint(String lowerItemId) {
        if (lowerItemId == null || lowerItemId.isBlank()) {
            return false;
        }
        String[] hints = SocketManager.getConfig() == null
                ? new String[0]
                : SocketManager.getConfig().getClockworkAmmoItemHints();
        for (String hint : hints) {
            String normalized = hint == null ? "" : hint.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isBlank() && lowerItemId.contains(normalized)) {
                return true;
            }
        }
        return false;
    }

    private void logPlunder(String message) {
        if (!PLUNDER_DEBUG_LOG || message == null || message.isBlank()) {
            return;
        }
        System.out.println("[SocketReforge][PLUNDER] " + message);
    }

    private void logStormQuiver(String message) {
        if (!STORM_QUIVER_DEBUG_LOG || message == null || message.isBlank()) {
            return;
        }
        System.out.println("[SocketReforge][STORM] " + message);
    }

    /**
     * Looks in the player's hotbar for the currently held weapon.
     */
    private ItemStack findWeaponInHotbar(Player player) {
        return PlayerInventoryUtils.findFirstInHotbar(player, ReforgeEquip::isWeapon);
    }

    /**
     * Gets all equipped armor pieces from the player.
     */
    private List<ItemStack> getAllEquippedArmor(Player player) {
        return PlayerInventoryUtils.getEquippedArmor(player, ReforgeEquip::isArmor);
    }
}
