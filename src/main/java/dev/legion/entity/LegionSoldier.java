package dev.legion.entity;

import dev.legion.Roster;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * One Legion soldier. Melee soldiers with role-based positioning (LegionTactics): ring, flank, retreat, regroup, anti-RIFT rush. Archer/crystal/anchor duties position correctly but still carry swords (no ranged or explosive equipment yet). Tier does not change stats yet
 * (full netherite and a netherite sword; 20 health, no attribute tricks). The commander flag is synced so the client picks the skin.
 */
public final class LegionSoldier extends Monster {
    private static final EntityDataAccessor<Boolean> COMMANDER = SynchedEntityData.defineId(LegionSoldier.class, EntityDataSerializers.BOOLEAN);
    private int soldierId, squadId;
    private Roster.Tier tier = Roster.Tier.RECRUIT;
    private Roster.SoldierClass soldierClass = Roster.SoldierClass.INFANTRY;

    public LegionSoldier(EntityType<? extends Monster> type, Level level) { super(type, level); }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 20.0).add(Attributes.MOVEMENT_SPEED, 0.23)
                .add(Attributes.ATTACK_DAMAGE, 3.0).add(Attributes.FOLLOW_RANGE, 48.0);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COMMANDER, false);
    }

    public boolean isCommander() { return entityData.get(COMMANDER); }
    public int soldierId() { return soldierId; }
    public int squadId() { return squadId; }
    public Roster.Tier tier() { return tier; }
    public Roster.SoldierClass soldierClass() { return soldierClass; }

    /**
     * Apply a roster entry. Every soldier wears full netherite and wields a netherite sword.
     * Tier no longer changes damage: the sword already hits for the vanilla netherite value, so base attack stays at 1.0 like RIFT.
     * Soldiers stay weaker than RIFT through behaviour only (no combos, no totems, no special items, 20 health).
     */
    public void assign(Roster.Soldier s) {
        soldierId = s.id(); squadId = s.squad(); tier = s.tier(); soldierClass = s.cls();
        entityData.set(COMMANDER, s.commander());
        var dmg = getAttribute(Attributes.ATTACK_DAMAGE);
        if (dmg != null) dmg.setBaseValue(1.0);
        // Commanders carry a plain, UNENCHANTED mace; everyone else a netherite sword.
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(s.commander() ? Items.MACE : Items.NETHERITE_SWORD));
        setItemSlot(EquipmentSlot.HEAD, armor(Items.NETHERITE_HELMET, s.commander()));
        setItemSlot(EquipmentSlot.CHEST, armor(Items.NETHERITE_CHESTPLATE, s.commander()));
        setItemSlot(EquipmentSlot.LEGS, armor(Items.NETHERITE_LEGGINGS, s.commander()));
        setItemSlot(EquipmentSlot.FEET, armor(Items.NETHERITE_BOOTS, s.commander()));
        // A big army must not rain netherite: nothing the soldiers wear drops on death (setDropChance signature unverified on 26.2).
        for (EquipmentSlot slot : EquipmentSlot.values()) setDropChance(slot, 0.0F);
        setCustomName(net.minecraft.network.chat.Component.literal((s.commander() ? "Commander " : "Soldier ") + s.id()));
        setPersistenceRequired();
    }

    /** Commanders wear white (quartz) Flow trim on every piece. Cosmetic only: trims change no stats. */
    private ItemStack armor(net.minecraft.world.item.Item item, boolean trimmed) {
        ItemStack st = new ItemStack(item);
        if (trimmed) {
            var ra = level().registryAccess();
            var pattern = ra.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN).getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.FLOW);
            var material = ra.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL).getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.QUARTZ);
            st.set(net.minecraft.core.component.DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(material, pattern));
        }
        return st;
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new LegionTacticsGoal(this));
        // A mace has a 1.67 s cooldown for a player (33 ticks), so the commander may not swing it faster than that.
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, true) {
            @Override protected int getAttackInterval() { return isCommander() ? 34 : super.getAttackInterval(); }
        });
        goalSelector.addGoal(8, new LookAtPlayerGoal(this, net.minecraft.world.entity.player.Player.class, 8.0F));
        // RIFT is found by registry id so this mod never imports RIFT classes (predicate constructor signature unverified).
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, LivingEntity.class, 10, true, false,
                (target, level) -> isRift(target)));
    }

    public static boolean isRift(LivingEntity e) {
        return "rift:rift".equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
    }

    // ---- Commander mace attack: wind charge at his feet for height, then fall onto the target (logic in LegionMace) ----
    private final dev.legion.LegionMace mace = new dev.legion.LegionMace(6);
    public boolean maceActive() { return mace.active(); }

    @Override public void aiStep() {
        super.aiStep();
        if (!level().isClientSide() && isCommander()) maceTick();
    }

    private void maceTick() {
        LivingEntity t = getTarget();
        boolean has = t != null && t.isAlive();
        double flat = has ? Math.hypot(t.getX() - getX(), t.getZ() - getZ()) : 0.0;
        var in = new dev.legion.LegionMace.In(has, onGround(), flat, getDeltaMovement().y, 0.0, has && hasLineOfSight(t), getHealth() / Math.max(1.0F, getMaxHealth()));
        switch (mace.step(in)) {
            case THROW_CHARGE -> throwWindChargeAtFeet();
            case STEER_TO_TARGET -> { if (has) getMoveControl().setWantedPosition(t.getX(), t.getY(), t.getZ(), 1.0); }
            default -> {}
        }
    }

    private void throwWindChargeAtFeet() {
        var charge = net.minecraft.world.entity.EntityTypes.WIND_CHARGE.create(level(), net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (charge == null) return;
        charge.setOwner(this);
        charge.setPos(getX(), getY() + 0.3, getZ());
        charge.shoot(0.0, -1.0, 0.0, 1.5F, 0.0F);
        level().addFreshEntity(charge);
        swing(net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    @Override public boolean removeWhenFarAway(double distance) { return false; }
}
