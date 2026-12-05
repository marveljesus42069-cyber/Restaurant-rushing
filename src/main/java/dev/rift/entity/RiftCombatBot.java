package dev.rift.entity;

import dev.rift.ai.RiftAerial;
import dev.rift.ai.RiftStrategyLab;
import dev.rift.ai.RiftTournament;
import dev.rift.ai.RiftWeaponAuthority;
import dev.rift.ai.RiftWeaponAuthority.Weapon;

import net.minecraft.core.UUIDUtil;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Standalone RIFT-inspired combat bot. It deliberately does not inherit companion survival logic. */
public final class RiftCombatBot extends PathfinderMob {
    // Shared for the lifetime of the server process, so RIFT can recognize a
    // returning opponent even after changing targets or being recreated.
    private static final java.util.concurrent.ConcurrentHashMap<UUID, OpponentProfile> OPPONENT_MEMORY =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final class OpponentProfile {
        int leftStrafes;
        int rightStrafes;
        int sprintStarts;
        int sprintStops;
        int weaponSwitches;
        int maceSightings;
        int crystalThreats;
        int totemPops;
        int totemHeldTicks;
        float lastHealth = 20.0F;
        int armorChanges;
        int lastArmor = -1;
        String lastWeapon = "";
        boolean wasSprinting;
        double lastX;
        double lastZ;
        boolean hasPosition;
    }

    private UUID ownerUuid;
    private String style = "auto";
    private RiftTournament.Genome strategyGenome;
    private RiftTournament.Genome activeGenome = RiftStrategyLab.best("auto");
    private UUID strategyTargetUuid;
    private float strategyLastEnemyHealth;
    private float strategyLastOwnHealth = 20.0F;
    private double strategyDamageDealt;
    private double strategyDamageTaken;
    private int strategyTicks;
    private int shieldBlockTicks;
    private int healCooldown;
    private int goldenAppleCharges = 2;
    /** Spare totems RIFT carries (-Drift.totems, default 4). Finite: every offhand totem comes out of this. */
    private int totemReserve = dev.rift.ai.RiftSupplies.DEFAULT_TOTEMS;
    private boolean healing;
    private ItemStack chestplateBeforeFlight = ItemStack.EMPTY;
    private int comboCooldown;
    private int comboStage;
    private int jumpResetCooldown;
    private int anchorCooldown;
    private long lastMeleeTick = -1000;   // game tick of the last real melee hit (attack-cooldown gate)
    private int crystalComboCooldown;
    private int crystalDetonateDelay;
    private UUID activeCrystalUuid;
    private int equipmentRefreshCooldown;
    private boolean helmetRefreshed;
    private boolean chestplateRefreshed;
    private boolean leggingsRefreshed;
    private boolean bootsRefreshed;
    private boolean weaponRefreshed;
    private boolean shieldRefreshed;
    private boolean emergencyTotemPrepared;
    private final RiftSurvival survival = new RiftSurvival(this);
    private boolean emergencyTotemSpent;
    private boolean shieldTemporarilyEquipped;
    private int capturedPearlCharges = dev.rift.ai.RiftSupplies.DEFAULT_PEARLS;      // pearl stock: starting kit plus caught ones
    private final RiftWeaponAuthority weapons = new RiftWeaponAuthority();
    private final dev.rift.ai.RiftSupplies supplies = new dev.rift.ai.RiftSupplies();
    private final dev.rift.ai.RiftSwitchGovernor switchGov = new dev.rift.ai.RiftSwitchGovernor();
    private Weapon appliedWeapon;
    // ---- AUTO brain (RiftBrain). Gates are ON by default (pass -Drift.brain=false to restore the old run-everything AUTO). Scoring is unit-tested but not yet validated in game. ----
    private static final boolean BRAIN_GATES = Boolean.parseBoolean(System.getProperty("rift.brain", "true"));
    private final dev.rift.ai.RiftBrain brain = new dev.rift.ai.RiftBrain();
    private String autoPick = "sword";
    private double brainSegDealt, brainSegTaken, enemyBlockEma, enemyAirEma;
    private String brainSegMode = "sword";
    // ---- axe outcome tracking (RiftAxePlay.classify from before/after world observations) ----
    private dev.rift.ai.RiftAxePlay.Outcome lastAxeOutcome = dev.rift.ai.RiftAxePlay.Outcome.NO_EFFECT;
    private long lastAxeOutcomeTick = -1000;
    private final int[] axeOutcomeCounts = new int[dev.rift.ai.RiftAxePlay.Outcome.values().length];
    public int getAxeOutcomeCount(dev.rift.ai.RiftAxePlay.Outcome o) { return axeOutcomeCounts[o.ordinal()]; }
    public String getAutoPick() { return autoPick; }
    private ItemStack kitBow, kitCrossbow, kitFlint;
    private final RiftAerial aerial = new RiftAerial();
    private UUID thrownPearlUuid;
    private Vec3 pearlThrowFrom;
    private int pearlWatchTicks;
    private Vec3 ambushPoint;
    private int ambushTicks;
    private int pearlCatchCooldown;
    private UUID trackedPearl;
    private boolean pearlWasOffensive;
    private int pearlCooldown;
    private int pearlComboTicks;
    private float pearlComboDirection = 1.0F;
    private int anchorStage;
    private int anchorDelay;
    private net.minecraft.core.BlockPos firstAnchor = null;
    private net.minecraft.core.BlockPos secondAnchor = null;
    private net.minecraft.core.BlockPos thirdAnchor = null;
    private net.minecraft.core.BlockPos fourthAnchor = null;
    private int crystalSlamTicks;
    private UUID crystalSlamTarget;
    private int cartCooldown;
    private int cartStage;
    private int cartDelay;
    private UUID cartTargetUuid;
    private net.minecraft.core.BlockPos cartPlacement;
    private net.minecraft.core.BlockPos cartFirePlacement;
    private boolean nextInstaCart = true;
    private int windChargeCooldown;
    private RiftTournament.Genome labGenome;
    private UUID labOpponent;
    private int totemLockTicks;   // while > 0 the offhand stays a totem; no shield swaps
    // Persistent kit stacks so weapon changes keep durability.
    private ItemStack kitSword, kitAxe, kitMace;
    private int axeMaceTicks;
    private long stunSlamUntil;
    // The most recently observed opponent profile is mirrored into this bot's
    // entity save data, allowing learning to survive world saves/restarts.
    private UUID rememberedOpponentUuid;
    private OpponentProfile rememberedOpponentProfile;

    public RiftCombatBot(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPathfindingMalus(PathType.LAVA, 24.0F);
        setPersistenceRequired();
        setCustomName(net.minecraft.network.chat.Component.literal("RIFT"));
        setCustomNameVisible(true);
        setItemSlot(EquipmentSlot.MAINHAND, createSharpnessKnockbackSword());
        setItemSlot(EquipmentSlot.HEAD, protectFour(new ItemStack(Items.NETHERITE_HELMET)));
        setItemSlot(EquipmentSlot.CHEST, protectFour(new ItemStack(Items.NETHERITE_CHESTPLATE)));
        setItemSlot(EquipmentSlot.LEGS, protectFour(new ItemStack(Items.NETHERITE_LEGGINGS)));
        setItemSlot(EquipmentSlot.FEET, protectFour(new ItemStack(Items.NETHERITE_BOOTS)));
        setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        stripThornsFromArmor();
    }


    private ItemStack createSharpnessKnockbackSword() {
        ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
        var enchantments = level().registryAccess().lookupOrThrow(
                net.minecraft.core.registries.Registries.ENCHANTMENT);
        sword.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 5);
        sword.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK), 1);
        sword.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 3);
        sword.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.MENDING), 1);
        return sword;
    }

    private boolean isNearlyBroken(ItemStack stack) {
        return stack.isDamageableItem() && stack.getMaxDamage() > 0
                && stack.getMaxDamage() - stack.getDamageValue()
                <= Math.max(8, stack.getMaxDamage() / 10);
    }

    /**
     * Limited durability maintenance: RIFT can replace each core piece once
     * when it is close to breaking. Replacements preserve his intended kit,
     * but the one-time flags prevent endless free equipment regeneration.
     */
    private void maintainEquipment() {
        if (tickCount % 20 == 0) stripThornsFromArmor();
        if (equipmentRefreshCooldown > 0) {
            equipmentRefreshCooldown--;
            return;
        }
        ItemStack head = getItemBySlot(EquipmentSlot.HEAD);
        if (!helmetRefreshed && head.is(Items.NETHERITE_HELMET) && isNearlyBroken(head)) {
            setItemSlot(EquipmentSlot.HEAD, protectFour(new ItemStack(Items.NETHERITE_HELMET)));
            helmetRefreshed = true;
            equipmentRefreshCooldown = 40;
            return;
        }
        ItemStack chest = getItemBySlot(EquipmentSlot.CHEST);
        if (!chestplateRefreshed && chest.is(Items.NETHERITE_CHESTPLATE) && isNearlyBroken(chest)) {
            setItemSlot(EquipmentSlot.CHEST, protectFour(new ItemStack(Items.NETHERITE_CHESTPLATE)));
            chestplateRefreshed = true;
            equipmentRefreshCooldown = 40;
            return;
        }
        ItemStack legs = getItemBySlot(EquipmentSlot.LEGS);
        if (!leggingsRefreshed && legs.is(Items.NETHERITE_LEGGINGS) && isNearlyBroken(legs)) {
            setItemSlot(EquipmentSlot.LEGS, protectFour(new ItemStack(Items.NETHERITE_LEGGINGS)));
            leggingsRefreshed = true;
            equipmentRefreshCooldown = 40;
            return;
        }
        ItemStack feet = getItemBySlot(EquipmentSlot.FEET);
        if (!bootsRefreshed && feet.is(Items.NETHERITE_BOOTS) && isNearlyBroken(feet)) {
            setItemSlot(EquipmentSlot.FEET, protectFour(new ItemStack(Items.NETHERITE_BOOTS)));
            bootsRefreshed = true;
            equipmentRefreshCooldown = 40;
            return;
        }
        ItemStack weapon = getMainHandItem();
        if (!weaponRefreshed && isNearlyBroken(weapon) && appliedWeapon != null) {
            boolean replaced = true;
            if (weapon.is(Items.NETHERITE_SWORD)) kitSword = createSharpnessKnockbackSword();
            else if (weapon.is(Items.MACE)) kitMace = createBreachMace();
            else if (weapon.is(Items.NETHERITE_AXE)) kitAxe = new ItemStack(Items.NETHERITE_AXE);
            else replaced = false;
            if (replaced) {
                appliedWeapon = null;          // force the authority to re-equip from the fresh kit
                applyWeaponAuthority();
                weaponRefreshed = true;
                equipmentRefreshCooldown = 40;
                return;
            }
        }
        ItemStack shield = getOffhandItem();
        if (!shieldRefreshed && shield.is(Items.SHIELD) && isNearlyBroken(shield)) {
            setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            shieldRefreshed = true;
            equipmentRefreshCooldown = 40;
        }
    }

    /**
     * RIFT carries a totem by default in survival/adventure-style fights.
     * Creative/spectator owners do not get an artificial totem loadout.
     * A shield is temporarily equipped only for a predicted block window.
     */
    private boolean totemLoadoutEnabled() {
        if (ownerUuid != null && level() instanceof net.minecraft.server.level.ServerLevel server) {
            Player owner = server.getServer().getPlayerList().getPlayer(ownerUuid);
            if (owner != null && (owner.isCreative() || owner.isSpectator())) return false;
        }
        return true;
    }

    /**
     * Instant totem reaction: runs on the same tick the damage lands, before
     * vanilla decides whether RIFT dies. If the raw incoming damage (an upper
     * bound, since armor only reduces it) could be lethal, the totem is already
     * in the offhand. This only fixes reaction time; damage is untouched.
     */
    @Override public boolean hurtServer(net.minecraft.server.level.ServerLevel serverLevel,
                                       net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (totemLoadoutEnabled() && amount >= getHealth() - 0.5F
                && !getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            equipTotemFromReserve();
            emergencyTotemPrepared = true;
            shieldTemporarilyEquipped = false;
        }
        long popT0 = System.nanoTime();
        boolean hadTotemBefore = getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        boolean spareBefore = totemReserve > 0;
        boolean result = super.hurtServer(serverLevel, source, amount);
        // A pop consumes the totem. Re-equip on the same tick, before any second hit
        // (e.g. a mace follow-up) can land, so the next lethal hit is covered too.
        if (isAlive() && totemLoadoutEnabled() && !getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            if (isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND) stopUsingItem();
            boolean replaced = equipTotemFromReserve();
            if (replaced) dev.rift.ai.RiftDiagnostics.LATENCY.record(dev.rift.ai.RiftLatency.Cat.TOTEM_REPLACE, System.nanoTime() - popT0, 0);
            emergencyTotemPrepared = true;
            shieldTemporarilyEquipped = false;
            totemLockTicks = Math.max(totemLockTicks, 40);
            if (hadTotemBefore) survival.onPop(level().getGameTime(), popT0, replaced, spareBefore);
        }
        return result;
    }

    /**
     * Threat detector, every tick: a mace holder above RIFT or falling toward him,
     * or a live End Crystal nearby, locks a totem into the offhand before the hit
     * lands. While locked, no shield swap happens.
     */
    private void tickThreatDetector() {
        if (level().isClientSide() || !totemLoadoutEnabled()) return;
        if (totemLockTicks > 0) totemLockTicks--;
        boolean threat = false;
        // Cheap tests first: the line-of-sight raycast used to run for EVERY living entity nearby every tick (a big Legion fight = hundreds of raycasts).
        // Velocity is observed every tick for each mace holder so the falling check does not lose a tick to a fresh tracker.
        for (var e : level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                getBoundingBox().inflate(9.0, 16.0, 9.0), x -> x != this && x.isAlive() && x.getMainHandItem().is(Items.MACE))) {
            double evy = motionOf(e).y;
            boolean above = e.getY() > getY() + 2.0;
            boolean falling = !e.onGround() && evy < -0.3;
            if ((above || falling) && hasLineOfSight(e)) { threat = true; break; }
        }
        if (!threat)
            for (EndCrystal c : level().getEntitiesOfClass(EndCrystal.class, getBoundingBox().inflate(10.0)))
                if ((activeCrystalUuid == null || !c.getUUID().equals(activeCrystalUuid)) && hasLineOfSight(c)) { threat = true; break; }
        if (threat) {
            totemLockTicks = Math.max(totemLockTicks, 30);
            if (!getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                if (isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND) stopUsingItem();
                equipTotemFromReserve();
                emergencyTotemPrepared = true;
                shieldTemporarilyEquipped = false;
            }
        }
    }

    /** Diagnostic: log exactly why RIFT died (totem state, last hit) to latest.log. */
    @Override public void die(net.minecraft.world.damagesource.DamageSource source) {
        survival.onDeath(getOffhandItem().is(Items.TOTEM_OF_UNDYING), totemReserve > 0);
        org.slf4j.LoggerFactory.getLogger("RIFT").info(
                "RIFT died: source={} health={} offhand={} mainhand={} lastHurt={} style={}",
                source.getMsgId(), getHealth(), getOffhandItem(), getMainHandItem(),
                getLastHurtByMob(), style);
        super.die(source);
    }

    private void manageEmergencyTotem() {
        // Keep the shield equipped during ordinary exchanges. Only make one
        // emergency swap to a totem at genuinely critical health, then restore
        // the shield after RIFT has recovered. This avoids wasting attack time
        // cycling the offhand every time a swing is predicted.
        if (totemLockTicks > 0 && totemLoadoutEnabled()) return;   // detector owns the offhand
        if ("crystal".equals(style)) {
            if (!getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !isUsingItem())
                equipTotemFromReserve();
            shieldTemporarilyEquipped = false;
            emergencyTotemPrepared = true;
            return;
        }
        if (!totemLoadoutEnabled()) {
            if (!isUsingItem() && !getOffhandItem().is(Items.SHIELD))
                setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            shieldTemporarilyEquipped = false;
            emergencyTotemPrepared = false;
            return;
        }
        // AUTO TOTEM: a totem is always in the offhand while the reserve has one. It is never swapped out for a shield at high
        // health (that gap is exactly when a surprise mace/crystal/anchor hit kills). The reserve is finite; a pop is spent for good.
        if (!getOffhandItem().is(Items.TOTEM_OF_UNDYING) && totemReserve > 0) {
            if (isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND) stopUsingItem();
            equipTotemFromReserve();
            emergencyTotemPrepared = true;
            shieldTemporarilyEquipped = false;
        } else if (!getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !isUsingItem()
                && !getOffhandItem().is(Items.SHIELD)) {
            setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));   // reserve empty: fall back to the shield
            emergencyTotemPrepared = false;
        }
    }

    /**
     * Finite totem supply. A totem only reaches the offhand if one is really left in RIFT's reserve; nothing is
     * conjured. A popped totem is consumed by vanilla, so it is gone for good.
     */
    private boolean equipTotemFromReserve() {
        if (getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return true;
        if (totemReserve <= 0) return false;
        totemReserve--;
        setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        return true;
    }
    public int getTotemReserve() { return totemReserve; }

    // ---- hooks for RiftSurvival (server thread only) ----
    boolean survivalActive() { return totemLoadoutEnabled(); }
    int survivalReserve() { return totemReserve; }
    boolean survivalRestoreTotem() {
        if (!totemLoadoutEnabled()) return false;
        if (isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND) stopUsingItem();
        boolean ok = equipTotemFromReserve();
        if (ok) { emergencyTotemPrepared = true; shieldTemporarilyEquipped = false; totemLockTicks = Math.max(totemLockTicks, 30); }
        return ok;
    }
    boolean survivalIsOwnCrystal(EndCrystal c) { return activeCrystalUuid != null && c.getUUID().equals(activeCrystalUuid); }
    boolean survivalIsOwnCart(net.minecraft.world.entity.Entity e) { return lastPlacedCart != null && e.getUUID().equals(lastPlacedCart.getUUID()); }
    boolean survivalIsOwnAnchor(net.minecraft.core.BlockPos pos) {
        if (quad != null) for (var slot : quad.slots()) if (slot.x == pos.getX() && slot.y == pos.getY() && slot.z == pos.getZ()) return true;
        return false;
    }
    double survivalExposure(Vec3 blastCentre) { return seenPercent(blastCentre, getX(), getY(), getZ()); }
    /** Ticks until the held weapon's vanilla cooldown reaches the 90% gate (0 = ready now). */
    int survivalTicksToAttackReady() {
        ItemStack h = getMainHandItem();
        String kind = h.is(Items.MACE) ? "mace" : h.is(Items.NETHERITE_AXE) ? "axe" : h.is(Items.NETHERITE_SWORD) ? "sword" : "fist";
        double need = Math.ceil(dev.rift.ai.RiftFairness.cooldownTicks(dev.rift.ai.RiftFairness.attackSpeedOf(kind)) * 0.9);
        return (int) Math.max(0, need - (level().getGameTime() - lastMeleeTick));
    }
    public double getLatencyScoreTotal() { return survival.scoreTotal(); }
    public RiftSurvival survival() { return survival; }

    /** Unload, death-removal or server stop: stop the sub-tick worker thread. */
    @Override public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        survival.close();
        super.remove(reason);
    }

    private boolean hasPlayerItem(net.minecraft.world.entity.LivingEntity entity,
                                  net.minecraft.world.item.Item item) {
        if (!(entity instanceof Player player)) return false;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).is(item)) return true;
        }
        return false;
    }

    private boolean hasGroundSupport(Vec3 horizontalDirection) {
        if (horizontalDirection.lengthSqr() < 0.001) return true;
        Vec3 direction = new Vec3(horizontalDirection.x, 0.0, horizontalDirection.z).normalize();
        net.minecraft.core.BlockPos ahead = net.minecraft.core.BlockPos.containing(
                getX() + direction.x * 1.35, getY(), getZ() + direction.z * 1.35);
        return level().getBlockState(ahead.below()).isSolid()
                || level().getBlockState(ahead.below(2)).isSolid();
    }

    private boolean hasNearlyBrokenArmor(net.minecraft.world.entity.LivingEntity entity) {
        for (EquipmentSlot slot : new EquipmentSlot[] {
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack armor = entity.getItemBySlot(slot);
            if (armor.isDamageableItem() && armor.getMaxDamage() > 0) {
                int remaining = armor.getMaxDamage() - armor.getDamageValue();
                if (remaining <= Math.max(12, armor.getMaxDamage() / 8)) return true;
            }
        }
        return false;
    }

    private ItemStack createBreachMace() {
        ItemStack mace = new ItemStack(Items.MACE);
        var enchantments = level().registryAccess().lookupOrThrow(
                net.minecraft.core.registries.Registries.ENCHANTMENT);
        mace.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.BREACH), 4);
        mace.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.WIND_BURST), 3);
        return mace;
    }

    private ItemStack kitStack(net.minecraft.world.item.Item type) {
        if (type == Items.MACE) { if (kitMace == null) kitMace = createBreachMace(); return kitMace; }
        if (type == Items.NETHERITE_AXE) { if (kitAxe == null) kitAxe = new ItemStack(Items.NETHERITE_AXE); return kitAxe; }
        if (kitSword == null) kitSword = createSharpnessKnockbackSword();
        return kitSword;
    }

    // ---- the single weapon authority ----
    // Style, counter-picks, combos and healing never touch the main hand directly.
    // They request a weapon (priority + hold ticks) and applyWeaponAuthority() is
    // the only code that changes what RIFT holds during play.

    private ItemStack weaponStack(Weapon weapon) {
        return switch (weapon) {
            case SWORD -> kitStack(Items.NETHERITE_SWORD);
            case AXE -> kitStack(Items.NETHERITE_AXE);
            case MACE -> kitStack(Items.MACE);
            case BOW -> { if (kitBow == null) kitBow = createFlameBow(); yield kitBow; }
            case CROSSBOW -> { if (kitCrossbow == null) kitCrossbow = new ItemStack(Items.CROSSBOW); yield kitCrossbow; }
            case FLINT_AND_STEEL -> { if (kitFlint == null) kitFlint = new ItemStack(Items.FLINT_AND_STEEL); yield kitFlint; }
            case GOLDEN_APPLE -> new ItemStack(Items.GOLDEN_APPLE);
            case COBWEB -> { if (cobwebStack == null) cobwebStack = new ItemStack(Items.COBWEB); yield cobwebStack; }
            case OBSIDIAN -> { if (kitObsidian == null) kitObsidian = new ItemStack(Items.OBSIDIAN); yield kitObsidian; }
            case END_CRYSTAL -> { if (kitCrystal == null) kitCrystal = new ItemStack(Items.END_CRYSTAL); yield kitCrystal; }
        };
    }

    private void requestWeapon(Weapon weapon, int priority, int holdTicks) {
        if (level().isClientSide()) return;
        if (weapons.request(weapon, priority, holdTicks, tickCount)) applyWeaponAuthority();
    }

    private void setBaseWeapon(Weapon weapon) {
        weapons.setBase(weapon);
        applyWeaponAuthority();
    }

    private void applyWeaponAuthority() {
        if (level().isClientSide()) return;
        Weapon want = weapons.resolve(tickCount);
        // An item that is mid-draw / mid-load is protected from non-survival switches (capped so a stuck draw cannot pin the hand).
        if (isUsingItem() && getTicksUsingItem() < 80
                && (appliedWeapon == Weapon.BOW || appliedWeapon == Weapon.CROSSBOW))
            switchGov.lock(appliedWeapon, RiftWeaponAuthority.COMBO, 3, tickCount);
        ItemStack stack = weaponStack(want);
        if (want != appliedWeapon || !getMainHandItem().is(stack.getItem())) {
            if (appliedWeapon != null && want != appliedWeapon) {
                var verdict = switchGov.check(appliedWeapon, want, Math.max(0, weapons.activePriority(tickCount)), tickCount);
                if (verdict == dev.rift.ai.RiftSwitchGovernor.Verdict.LOCKED
                        || verdict == dev.rift.ai.RiftSwitchGovernor.Verdict.RATE_LIMITED) return;   // retried next tick
            }
            setItemSlot(EquipmentSlot.MAINHAND, stack);
            switchGov.commit(appliedWeapon, want, tickCount);
            appliedWeapon = want;
        }
    }

    private boolean holdingMeleeKit() {
        return appliedWeapon == Weapon.SWORD || appliedWeapon == Weapon.AXE || appliedWeapon == Weapon.MACE;
    }

    // Attribute / breach / stun-slam swaps are decided by RiftSwapPlanner inside doHurtTarget.

    /** Finish the stun slam once the shield is down. */
    private void tickSwapCombo() {
        if (level().isClientSide()) return;
        if (axeMaceTicks > 0) {
            axeMaceTicks--;
            var t = getTarget();
            if (t != null && t.isAlive() && !t.isBlocking() && distanceToSqr(t) < 9.0
                    && !onGround() && getDeltaMovement().y < -0.1
                    && level() instanceof net.minecraft.server.level.ServerLevel sl) {
                requestWeapon(Weapon.MACE, RiftWeaponAuthority.COMBO, 6);
                axeMaceTicks = 0;
                performAnimatedComboHit(sl, t);
            }
        }
    }

    private ItemStack createFlameBow() {
        ItemStack bow = new ItemStack(Items.BOW);
        var enchantments = level().registryAccess().lookupOrThrow(
                net.minecraft.core.registries.Registries.ENCHANTMENT);
        bow.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.FLAME), 1);
        bow.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.POWER), 5);
        bow.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 3);
        return bow;
    }

    private ItemStack protectFour(ItemStack armor) {
        var enchantments = level().registryAccess().lookupOrThrow(
                net.minecraft.core.registries.Registries.ENCHANTMENT);
        armor.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.PROTECTION), 4);
        armor.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 3);
        armor.enchant(enchantments.getOrThrow(
                net.minecraft.world.item.enchantment.Enchantments.MENDING), 1);
        return armor;
    }

    /** True if the stack carries Thorns at any level. */
    private boolean hasThorns(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var enchantments = level().registryAccess().lookupOrThrow(
                net.minecraft.core.registries.Registries.ENCHANTMENT);
        return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.THORNS),
                stack) > 0;
    }

    private ItemStack freshArmor(EquipmentSlot slot) {
        return protectFour(new ItemStack(switch (slot) {
            case HEAD -> Items.NETHERITE_HELMET;
            case CHEST -> Items.NETHERITE_CHESTPLATE;
            case LEGS -> Items.NETHERITE_LEGGINGS;
            default -> Items.NETHERITE_BOOTS;
        }));
    }

    /**
     * Absolute rule: RIFT never wears Thorns. Any piece that has it (from any
     * source) is rebuilt from scratch as Protection IV / Unbreaking III / Mending.
     * Durability of the rebuilt piece is preserved so this is not a free repair.
     */
    private void stripThornsFromArmor() {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack worn = getItemBySlot(slot);
            if (!hasThorns(worn)) continue;
            ItemStack rebuilt = freshArmor(slot);
            if (rebuilt.isDamageableItem() && worn.getMaxDamage() == rebuilt.getMaxDamage())
                rebuilt.setDamageValue(worn.getDamageValue());
            setItemSlot(slot, rebuilt);
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.10)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 96.0);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new AdaptiveFightGoal());
        targetSelector.addGoal(0, new HurtByTargetGoal(this));
        // This is an enemy bot: actively hunt nearby players, including its summoner.
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Monster.class, true));
    }

    public void setOwnerUuid(UUID id) { ownerUuid = id; }
    public UUID getOwnerUuid() { return ownerUuid; }

    public void setStyle(String requested) {
        finishStrategyTrial(false);
        style = requested == null ? "auto" : requested.toLowerCase(java.util.Locale.ROOT);
        if ("spear".equals(style)) style = "auto";   // the spear game mode was removed; old saves fall back to AUTO
        strategyTargetUuid = null;
        strategyGenome = null;
        activeGenome = RiftStrategyLab.best(style);
        weapons.clear();
        aerial.reset();
        weapons.setBase(switch (style) {
            case "axe" -> Weapon.AXE;
            case "mace" -> Weapon.MACE;
            case "cart" -> Weapon.CROSSBOW;
            default -> Weapon.SWORD;
        });
        appliedWeapon = null;
        applyWeaponAuthority();
    }

    public String getStyle() { return style; }

    // ---- lab (bot-vs-bot self-play) ----
    public void enterLab(String labStyle, RiftTournament.Genome genome, UUID opponent) {
        setStyle(labStyle);
        labGenome = genome;
        strategyGenome = genome;
        activeGenome = genome;
        labOpponent = opponent;
        setOwnerUuid(null);
        totemLockTicks = 0;
        totemReserve = dev.rift.ai.RiftSupplies.DEFAULT_TOTEMS;   // identical supply for every lab fighter
        glowstoneReserve = dev.rift.ai.RiftSupplies.DEFAULT_GLOWSTONE;
        capturedPearlCharges = dev.rift.ai.RiftSupplies.DEFAULT_PEARLS;
        supplies.reset();
        crystalCombo.abort(); crystalCombo.refill(dev.rift.ai.RiftSupplies.DEFAULT_OBSIDIAN, dev.rift.ai.RiftSupplies.DEFAULT_CRYSTALS);
        quad = null;
    }
    public RiftTournament.Genome getLabGenome() { return labGenome; }
    public double getLabDamageDealt() { return strategyDamageDealt; }
    public double getLabDamageTaken() { return strategyDamageTaken; }
    public int getLabTicks() { return strategyTicks; }

    private void tickLabTarget() {
        if (labOpponent == null || !(level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        var other = sl.getEntity(labOpponent);
        if (other instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()) {
            if (getTarget() != living) setTarget(living);
        }
    }

    /** A fixed mode runs only itself. AUTO runs every system unless -Drift.brain=true, then only the brain's pick (or a system mid-sequence). */
    private boolean autoAllows(String mode, boolean inProgress) {
        if (mode.equals(style)) return true;
        if (!"auto".equals(style)) return false;
        return !BRAIN_GATES || inProgress || mode.equals(autoPick);
    }

    /** Builds the situation from what the world reports and lets RiftBrain update the AUTO pick (every 5 ticks). */
    private void tickBrain() {
        if (!"auto".equals(style)) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        enemyBlockEma += ((enemy.isBlocking() ? 1.0 : 0.0) - enemyBlockEma) * 0.05;
        enemyAirEma += ((enemy.onGround() ? 0.0 : 1.0) - enemyAirEma) * 0.05;
        if (tickCount % 5 != 0) return;
        var s = new dev.rift.ai.RiftTactics.Situation();
        s.selfHealth = getHealth(); s.selfAbsorption = getAbsorptionAmount();
        s.enemyHealth = enemy.getHealth() + enemy.getAbsorptionAmount();
        s.distance = Math.sqrt(distanceToSqr(enemy));
        s.enemyBlocking = enemy.isBlocking();
        s.enemyHasShield = enemy.getMainHandItem().is(Items.SHIELD) || enemy.getOffhandItem().is(Items.SHIELD);
        s.enemyAirborne = !enemy.onGround(); s.enemyOnGround = enemy.onGround();
        s.elevationAdvantage = getY() - enemy.getY();
        s.haveSword = true; s.haveAxe = true; s.haveMace = true; s.haveElytra = true;
        s.haveWindCharge = supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE);
        s.haveCrystals = crystalCombo.crystals() > 0; s.haveObsidian = true;
        s.haveAnchors = glowstoneReserve > 0; s.haveGlowstone = glowstoneReserve > 0;
        s.haveFlameBow = true; s.haveTntMinecart = supplies.has(dev.rift.ai.RiftSupplies.Item.TNT_MINECART); s.haveRails = true;
        s.inNether = level().dimension() == net.minecraft.world.level.Level.NETHER;
        s.clearSky = level().canSeeSky(blockPosition());
        s.lineOfSight = hasLineOfSight(enemy);
        s.selfHasTotemOffhand = getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        s.currentSpecialist = autoPick;
        var observed = new dev.rift.ai.RiftBrain.Observed(
                s.enemyHasShield, enemyBlockEma > 0.25, enemyAirEma > 0.3,
                enemy.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) || enemy.isFallFlying(),
                enemy.getMainHandItem().is(Items.END_CRYSTAL) || enemy.getMainHandItem().is(Items.OBSIDIAN),
                enemy.getMainHandItem().is(Items.TNT_MINECART) || enemy.getMainHandItem().is(Items.BOW),
                enemy.getMainHandItem().is(Items.MACE),
                enemy.getMainHandItem().is(net.minecraft.tags.ItemTags.AXES),
                enemy.getMainHandItem().is(net.minecraft.tags.ItemTags.SWORDS));
        String pick = brain.update(level().getGameTime(), s, null, dev.rift.ai.RiftBrain.classify(observed));
        if (!pick.equals(autoPick)) { flushBrainSegment(false, false); autoPick = pick; brainSegMode = pick; }
    }

    /** Reports the finished segment of one specialist to the brain as measured performance (mechanic counters not tracked: 0/0). */
    private void flushBrainSegment(boolean won, boolean lost) {
        if (brainSegDealt + brainSegTaken > 0)
            brain.record(new dev.rift.ai.RiftBrain.FightReport(brainSegMode, brainSegDealt, brainSegTaken, won, lost, 0, 0));
        brainSegDealt = 0; brainSegTaken = 0;
    }

    /** Shield cooldown of a victim as the world reports it; 100 stands for "on cooldown" (only players have item cooldowns). */
    private static int shieldCooldownOf(net.minecraft.world.entity.LivingEntity e) {
        if (e instanceof net.minecraft.world.entity.player.Player p)
            return p.getCooldowns().isOnCooldown(Items.SHIELD.getDefaultInstance()) ? 100 : 0;
        return 0;
    }

    private void updateStrategyTrial(net.minecraft.world.entity.LivingEntity enemy) {
        if (enemy == null) {
            finishStrategyTrial(false);
            return;
        }
        if (!enemy.isAlive()) {
            finishStrategyTrial(true);
            return;
        }
        if (strategyTargetUuid == null || !strategyTargetUuid.equals(enemy.getUUID())) {
            finishStrategyTrial(false);
            brain.resetOpponent(); brainSegDealt = 0; brainSegTaken = 0; enemyBlockEma = 0; enemyAirEma = 0;
            strategyTargetUuid = enemy.getUUID();
            strategyGenome = labGenome != null ? labGenome : RiftStrategyLab.beginEncounter(style);
            strategyLastEnemyHealth = enemy.getHealth();
            strategyLastOwnHealth = getHealth();
            strategyDamageDealt = 0.0;
            strategyDamageTaken = 0.0;
            strategyTicks = 0;
        } else {
            double dDealt = Math.max(0.0F, strategyLastEnemyHealth - enemy.getHealth());
            double dTaken = Math.max(0.0F, strategyLastOwnHealth - getHealth());
            strategyDamageDealt += dDealt; strategyDamageTaken += dTaken;
            brainSegDealt += dDealt; brainSegTaken += dTaken;
            strategyLastEnemyHealth = enemy.getHealth();
            strategyLastOwnHealth = getHealth();
            strategyTicks++;
        }
        // Lab matches use the candidate under test exactly as generated (AUTO included), so
        // a champion or specialist blend can never override what is being evaluated.
        activeGenome = (labGenome == null && "auto".equals(style))
                ? RiftStrategyLab.fusedFor(enemy, distanceToSqr(enemy), strategyGenome)
                : strategyGenome;
    }

    private void finishStrategyTrial(boolean won) {
        if (strategyTargetUuid == null || strategyGenome == null) return;
        flushBrainSegment(won, !won && !isAlive());
        if (labGenome != null) return;   // the lab runner records lab fights itself
        RiftStrategyLab.record(style, strategyGenome.id(), strategyDamageDealt,
                strategyDamageTaken, strategyTicks, won);
        strategyTargetUuid = null;
        strategyGenome = null;
        strategyTicks = 0;
    }

    /**
     * Attribute swap: RIFT switches between a slightly faster pursuit profile
     * and his normal close-combat profile. Base attack damage is always reset
     * to the requested vanilla value of 1.0.
     */
    private void updateCombatAttributes() {
        var movement = getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null) return;
        var enemy = getTarget();
        boolean pursuitMode = enemy != null && enemy.isAlive()
                && isSprinting() && !isInWater() && !isInLava()
                && distanceToSqr(enemy) > 25.0 && distanceToSqr(enemy) < 225.0;
        movement.setBaseValue(0.10);
        var attackDamage = getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackDamage != null) attackDamage.setBaseValue(1.0);
    }

    @Override public boolean doHurtTarget(net.minecraft.server.level.ServerLevel serverLevel,
                                         net.minecraft.world.entity.Entity target) {
        // Vanilla-fairness gate: every melee hit must have real reach, line of sight and a recovered attack cooldown.
        // A mob normally deals full damage with no cooldown, so without this RIFT could out-swing a player.
        long now = level().getGameTime();
        ItemStack held = getMainHandItem();
        boolean fallingNow = !onGround() && getDeltaMovement().y < -0.35;
        if (target instanceof net.minecraft.world.entity.LivingEntity pv && holdingMeleeKit()
                && weapons.activePriority(tickCount) < RiftWeaponAuthority.SURVIVAL) {
            // One decision for attribute swap, breach swap, and stun slam (RiftSwapPlanner). It only picks an item
            // whose reach and cooldown really allow a hit right now; null means nothing may swing this tick.
            net.minecraft.world.phys.AABB pb = pv.getBoundingBox();
            Vec3 pe = getEyePosition();
            double pr = Math.sqrt(Math.pow(pe.x - Math.max(pb.minX, Math.min(pe.x, pb.maxX)), 2)
                    + Math.pow(pe.y - Math.max(pb.minY, Math.min(pe.y, pb.maxY)), 2)
                    + Math.pow(pe.z - Math.max(pb.minZ, Math.min(pe.z, pb.maxZ)), 2));
            var choice = dev.rift.ai.RiftSwapPlanner.choose(new dev.rift.ai.RiftSwapPlanner.Situation(
                    pv.isBlocking(), fallDistance, fallingNow, pr, pv.getArmorValue(),
                    pv.getAttributeValue(Attributes.ARMOR_TOUGHNESS), pv.getHealth() + pv.getAbsorptionAmount(),
                    now - lastMeleeTick, now <= stunSlamUntil, true, true));
            if (choice == null) return false;
            Weapon w = switch (choice.pick()) {
                case SWORD -> Weapon.SWORD; case AXE -> Weapon.AXE; case MACE -> Weapon.MACE; };
            if (w != appliedWeapon) requestWeapon(w, RiftWeaponAuthority.COMBO, 3);
            held = getMainHandItem();
        }
        String kind = held.is(Items.MACE) ? "mace"
                : held.is(Items.NETHERITE_AXE) ? "axe" : held.is(Items.NETHERITE_SWORD) ? "sword" : "fist";
        net.minecraft.world.phys.AABB box = target.getBoundingBox();
        Vec3 eye = getEyePosition();
        double reach = Math.sqrt(Math.pow(eye.x - Math.max(box.minX, Math.min(eye.x, box.maxX)), 2)
                + Math.pow(eye.y - Math.max(box.minY, Math.min(eye.y, box.maxY)), 2)
                + Math.pow(eye.z - Math.max(box.minZ, Math.min(eye.z, box.maxZ)), 2));
        double strength = dev.rift.ai.RiftFairness.strength(now - lastMeleeTick, dev.rift.ai.RiftFairness.attackSpeedOf(kind));
        // Stun slam: right after an axe hit broke a shield, a real mace smash (falling) may land on the shared recovering cooldown.
        double minStrength = target instanceof EndCrystal ? 0.0 : "mace".equals(kind) && (now <= stunSlamUntil || dev.rift.ai.RiftSwapPlanner.SMASH_IGNORES_COOLDOWN) && fallingNow && fallDistance > 1.5 ? 0.0 : 0.9;
        if (!dev.rift.ai.RiftFairness.attackAllowed(reach, hasLineOfSight(target), strength, minStrength, true, 3.0))
            return false;
        lastMeleeTick = now;
        boolean victimWasBlocking = target instanceof net.minecraft.world.entity.LivingEntity bv && bv.isBlocking();
        dev.rift.ai.RiftAxePlay.Obs axeBefore = target instanceof net.minecraft.world.entity.LivingEntity ab
                ? new dev.rift.ai.RiftAxePlay.Obs(ab.isBlocking(), ab.getHealth() + ab.getAbsorptionAmount(), shieldCooldownOf(ab)) : null;
        // No extra effects: a mace smash is resolved entirely by vanilla (fall distance, Density, Breach, Wind Burst).
        // Vanilla crit rule (RiftCrit.vanillaCrit): falling, not sprinting, charged. Applied as x1.5 on the real attack value for this one hit.
        boolean crit = dev.rift.ai.RiftCrit.vanillaCrit(critState(strength, reach, true));
        var attackAttr = getAttribute(Attributes.ATTACK_DAMAGE);
        double baseBefore = attackAttr == null ? 0.0 : attackAttr.getBaseValue();
        if (crit && attackAttr != null) attackAttr.setBaseValue(baseBefore + (dev.rift.ai.RiftCrit.CRIT_MULTIPLIER - 1.0) * attackAttr.getValue());
        boolean hit = super.doHurtTarget(serverLevel, target);
        if (attackAttr != null) attackAttr.setBaseValue(baseBefore);
        if (hit) { meleeHits++; if (crit) critHits++; survival.noteHit(now); }
        // Never assume the shield was disabled: the window opens only if the victim is really no longer blocking after the hit.
        boolean shieldDown = false;
        if (hit && "axe".equals(kind) && axeBefore != null && target instanceof net.minecraft.world.entity.LivingEntity ax) {
            var outcome = dev.rift.ai.RiftAxePlay.classify(axeBefore,
                    new dev.rift.ai.RiftAxePlay.Obs(ax.isBlocking(), ax.getHealth() + ax.getAbsorptionAmount(), shieldCooldownOf(ax)), true);
            lastAxeOutcome = outcome; lastAxeOutcomeTick = now; axeOutcomeCounts[outcome.ordinal()]++;
            // Disabled shield (cooldown observed), or - for victims without item cooldowns - a victim that was blocking and no longer is.
            shieldDown = outcome == dev.rift.ai.RiftAxePlay.Outcome.SHIELD_DISABLED || (victimWasBlocking && !ax.isBlocking() && outcome != dev.rift.ai.RiftAxePlay.Outcome.HIT_SHIELD);
        }
        if (hit && "axe".equals(kind) && victimWasBlocking) survival.noteShieldPunish(shieldDown, now);
        if (shieldDown) {
            stunSlamUntil = now + dev.rift.ai.RiftSwapPlanner.STUN_SLAM_WINDOW;
            if (fallingNow) axeMaceTicks = dev.rift.ai.RiftSwapPlanner.STUN_SLAM_WINDOW;
        }
        if (hit && "mace".equals(kind)) stunSlamUntil = 0;
        return hit;
    }

    /** Trigger the visible first-person-style arm swing for scripted combo hits.
     * Vanilla MeleeAttackGoal already swings for ordinary attacks; this helper
     * is used only by scripted combo hits that call damage directly.
     */
    private boolean performAnimatedComboHit(net.minecraft.server.level.ServerLevel serverLevel,
                                             net.minecraft.world.entity.Entity target) {
        swing(InteractionHand.MAIN_HAND);
        return doHurtTarget(serverLevel, target);
    }

    @Override public void tick() {
        long t0 = System.nanoTime();
        try { tickInner(); }
        finally { dev.rift.ai.RiftDiagnostics.LATENCY.record(dev.rift.ai.RiftLatency.Cat.DECISION, System.nanoTime() - t0, 1); }
    }

    private void tickInner() {
        super.tick();
        if (level().isClientSide()) return;
        if (!isAlive()) { finishStrategyTrial(false); return; }
        updateCombatAttributes();
        if (healCooldown > 0) healCooldown--;
        maintainEquipment();
        manageEmergencyTotem();
        survival.tick();
        if (tickCount % 2 == 0) dodgeIncomingProjectile();
        tickAerial();
        tickWindChargeLaunch();
        tickWindCancel();
        tickEmergencyFlight();
        tickSwapCombo();
        tickThreatDetector();
        tickLabTarget();
        if (comboCooldown > 0) comboCooldown--;
        if (jumpResetCooldown > 0) jumpResetCooldown--;
        if (anchorCooldown > 0) anchorCooldown--;
        if (crystalComboCooldown > 0) crystalComboCooldown--;
        if (pearlCooldown > 0) pearlCooldown--;
        tickPearlCatch();
        usePearl();
        tickPearlCombo();
        // A selected mode is exclusive: only auto enables every advanced combat system.
        tickBrain();
        traceFlight();
        tickWebEscape();
        if (autoAllows("crystal", quad != null)) tickDoubleAnchor();
        if (autoAllows("cart", cartStage != 0)) tickCartCombo();
        if (autoAllows("cart", cobweb.placing())) tickCobweb();
        if (!"cart".equals(style)) tickCrit();
        if (autoAllows("crystal", crystalCombo.active())) {
            tickCrystalCombo();
        }
        // Break off combat and seek water if environmental damage catches the bot.
        if ((isOnFire() || isInLava()) && tickCount % 10 == 0) {
            setTarget(null);
            setSprinting(true);
            var water = findNearbyWater();
            if (water != null) getNavigation().moveTo(water.getX() + 0.5, water.getY(), water.getZ() + 0.5, 1.0);
        }
        // Finish the golden-apple animation, then restore the weapon that was equipped.
        if (healing && !isUsingItem()) {
            weapons.release(Weapon.GOLDEN_APPLE);
            applyWeaponAuthority();
            healing = false;
        }
        // Two emergency golden apples per life: preserve the current weapon and eat
        // only when seriously hurt and actively engaged.
        if (!healing && goldenAppleCharges > 0 && healCooldown == 0
                && getTarget() != null && getHealth() <= getMaxHealth() * 0.45F
                && !isUsingItem()) {
            requestWeapon(Weapon.GOLDEN_APPLE, RiftWeaponAuthority.SURVIVAL, 60);
            goldenAppleCharges--;
            healCooldown = 600;
            healing = true;
            startUsingItem(InteractionHand.MAIN_HAND);
        }
        applyWeaponAuthority();
        // Prioritize threats that are actively attacking the bot's owner.
        if (tickCount % 8 == 0 && ownerUuid != null && level() instanceof net.minecraft.server.level.ServerLevel server) {
            Player owner = server.getServer().getPlayerList().getPlayer(ownerUuid);
            if (owner != null && owner.level() == level()) {
                Monster threat = level().getEntitiesOfClass(Monster.class, getBoundingBox().inflate(24.0),
                        mob -> mob.isAlive() && mob.getTarget() == owner)
                        .stream().min(java.util.Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
                if (threat != null) setTarget(threat);
            }
        }
        if (getTarget() != null) motionOf(getTarget());   // keep the velocity estimate fresh every tick
        // Crowd fights: finish the weakest close attacker first (visible info only). Never switch while a combo is mid-sequence.
        if (tickCount % 6 == 0 && quad == null && getTarget() instanceof Monster) {
            var foes = new java.util.ArrayList<dev.rift.ai.RiftCrowd.Foe>();
            java.util.Map<Integer, net.minecraft.world.entity.LivingEntity> byId = new java.util.HashMap<>();
            for (Monster m : level().getEntitiesOfClass(Monster.class, getBoundingBox().inflate(8.0), mob -> mob.isAlive())) {
                foes.add(new dev.rift.ai.RiftCrowd.Foe(m.getId(), Math.sqrt(distanceToSqr(m)), m.getHealth() / Math.max(1.0F, m.getMaxHealth()), m.getTarget() == this));
                byId.put(m.getId(), m);
            }
            if (foes.size() > 1) {
                int pick = dev.rift.ai.RiftCrowd.pick(foes, getTarget().getId());
                var chosen = byId.get(pick);
                if (chosen != null && chosen != getTarget()) setTarget(chosen);
            }
        }
    }

    /**
     * Mace opener: throw a real Wind Charge at RIFT's own feet. The vanilla burst
     * supplies the launch velocity; nothing here sets RIFT's position or motion.
     * Only runs for mace-style fights, on the ground, with room above, and with
     * the enemy close enough that the fall lands near them.
     */
    private final dev.rift.ai.RiftWindLaunch windLaunch = new dev.rift.ai.RiftWindLaunch();
    private double prevVyForLaunch;
    public dev.rift.ai.RiftWindLaunch windLaunchStats() { return windLaunch; }

    private void tickWindChargeLaunch() {
        if (windChargeCooldown > 0) windChargeCooldown--;
        windLaunch.tickCooldown();
        if (level().isClientSide()) return;
        double vy = getDeltaMovement().y, pv = prevVyForLaunch;
        prevVyForLaunch = vy;
        var enemy = getTarget();
        if (windLaunch.active()) {
            if (enemy == null || !enemy.isAlive() || aerial.active() || isInWater() || isInLava()) { windLaunch.abort(); return; }
        } else {
            if (windChargeCooldown > 0 || aerial.active() || !windLaunch.ready()
                    || !supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE)) return;
            if (!autoAllows("mace", false)) return;
            if (enemy == null || !enemy.isAlive() || !onGround() || isInWater() || isInLava()) return;
            double flat = Math.sqrt((enemy.getX() - getX()) * (enemy.getX() - getX())
                    + (enemy.getZ() - getZ()) * (enemy.getZ() - getZ()));
            if (flat < 2.5 || flat > 7.0 || Math.abs(enemy.getY() - getY()) > 2.0) return;
            for (int i = 1; i <= 12; i++)
                if (!level().getBlockState(blockPosition().above(i)).isAir()) return;   // room for a ~11 block launch
            if (!getMainHandItem().is(Items.MACE)) return;
            windLaunch.begin(getY());
        }
        // Real jump, then a real Wind Charge thrown down at the feet near the top of the jump; the burst is confirmed from
        // the velocity the world reports, and the true launch height is measured (windLaunchStats()).
        switch (windLaunch.tick(new dev.rift.ai.RiftWindLaunch.Report(onGround(), getY(), vy, pv))) {
            case JUMP -> getJumpControl().jump();
            case THROW -> { if (!throwWindChargeAtFeet()) windLaunch.abort(); }
            default -> { }
        }
    }

    /**
     * Elytra-mace, run by the RiftAerial planner (tested outside the game).
     * Wind charge up with a sprint push toward the enemy, deploy a real Elytra at the
     * top, glide over him, drop the Elytra (a mace smash does not count while gliding),
     * then free-fall onto him with the Breach mace. Every effect is a real mechanic:
     * a real wind charge, the real fall-flying state, real fall distance. Only the
     * horizontal air steering is a velocity nudge, like the other combos here.
     */
    private void tickAerial() {
        if (level().isClientSide()) return;
        var enemy = getTarget();
        boolean styleOk = autoAllows("mace", aerial.active() || windLaunch.active() || isFallFlying());
        if (!styleOk || enemy == null || !enemy.isAlive() || isInWater() || isInLava()
                || isPassenger() || healing) {
            if (aerial.phase() != RiftAerial.Phase.IDLE) {
                setSharedFlag(7, false);
                restoreChestplate();
                aerial.reset();
            }
            if (onGround()) restoreChestplate();
            return;
        }
        boolean headroom = true;
        for (int i = 1; i <= 12 && headroom; i++)
            if (!level().getBlockState(blockPosition().above(i)).isAir()) headroom = false;
        Vec3 v = getDeltaMovement(), ev = motionOf(enemy);
        var out = aerial.step(new RiftAerial.Input(getX(), getY(), getZ(), v.x, v.y, v.z,
                enemy.getX(), enemy.getY(), enemy.getZ(), ev.x, ev.y, ev.z,
                onGround(), enemy.isBlocking(), fallDistance, headroom, windChargeCooldown <= 0 && supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE)));

        if (out.throwWindCharge) {
            if (!throwWindChargeAtFeet()) { aerial.abort(60); return; }
            if (out.launchForward) {
                Vec3 flat = new Vec3(enemy.getX() - getX(), 0.0, enemy.getZ() - getZ());
                if (flat.lengthSqr() > 0.01) {
                    setSprinting(true);   // real sprint input toward the target; no velocity write
                    setZza(1.0F);
                }
            }
        }
        if (out.deployElytra) {
            ItemStack chest = getItemBySlot(EquipmentSlot.CHEST);
            if (!chest.is(Items.ELYTRA)) {
                if (chestplateBeforeFlight.isEmpty()) chestplateBeforeFlight = chest.copy();
                setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
            }
            if (!onGround()) setSharedFlag(7, true);      // real fall-flying: vanilla glide physics
        }
        if (out.retractElytra) {
            setSharedFlag(7, false);
            restoreChestplate();
        }
        if (aerial.active()) {
            float yaw = (float) out.yaw, pitch = (float) out.pitch;
            setYRot(yaw);
            setYHeadRot(yaw);
            setXRot(pitch);
            getNavigation().stop();
            if (out.steer && !isFallFlying()) {
                // Real movement input (vanilla air control), not a velocity write.
                setSpeed(0.35F);
                setZza(1.0F);
            }
        }
        // Rocket: only while really gliding, slow, and still far above/away from the target; one real rocket at a time, finite supply.
        if (isFallFlying() && rocketCooldown <= 0 && supplies.has(dev.rift.ai.RiftSupplies.Item.FIREWORK_ROCKET)
                && getDeltaMovement().horizontalDistanceSqr() < 0.36 && distanceToSqr(enemy) > 100.0) useRocket();
        if (rocketCooldown > 0) rocketCooldown--;
        if (out.wantMace) requestWeapon(Weapon.MACE, RiftWeaponAuthority.COMBO, 8);
        if (out.attack && distanceToSqr(enemy) <= 12.25
                && level() instanceof net.minecraft.server.level.ServerLevel server) {
            aerial.confirmSmash(performAnimatedComboHit(server, enemy));   // only a hit the server accepted counts
        }
        aerial.setChainSafe(supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE) && headroom
                && (getOffhandItem().is(Items.TOTEM_OF_UNDYING) || totemReserve > 0), getHealth() + getAbsorptionAmount());
        if (aerial.phase() == RiftAerial.Phase.IDLE && onGround()) restoreChestplate();
    }

    // ---- Wind Charge cancel: real charge thrown at a diving mace holder, judged only from the velocity the world reports ----
    private final dev.rift.ai.RiftWindCancel windCancel = new dev.rift.ai.RiftWindCancel();
    private int sinceCancelThrow = 1000, cancelVerify;
    private net.minecraft.world.entity.LivingEntity cancelVictim;
    private Vec3 cancelBefore = Vec3.ZERO;
    public dev.rift.ai.RiftWindCancel windCancelStats() { return windCancel; }

    private void tickWindCancel() {
        if (level().isClientSide()) return;
        sinceCancelThrow++;
        if (cancelVictim != null && --cancelVerify <= 0) {
            Vec3 now = motionOf(cancelVictim);   // measured: a real player's getDeltaMovement() is unreliable on the server
            windCancel.judge(new double[]{cancelBefore.x, cancelBefore.y, cancelBefore.z}, new double[]{now.x, now.y, now.z});
            cancelVictim = null;
        }
        if (cancelVictim != null || !autoAllows("mace", false) || aerial.active() || windLaunch.active()) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        Vec3 ev = motionOf(enemy);
        var d = windCancel.decide(new dev.rift.ai.RiftWindCancel.View(
                supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE), sinceCancelThrow, enemy.getMainHandItem().is(Items.MACE),
                enemy.getX(), enemy.getY(), enemy.getZ(), ev.x, ev.y, ev.z, getX(), getY(), getZ()));
        if (!d.throwNow()) return;
        var charge = net.minecraft.world.entity.EntityTypes.WIND_CHARGE.create(level(), net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (charge == null) return;
        Vec3 dir = new Vec3(d.ax() - getX(), d.ay() - getEyeY(), d.az() - getZ());
        if (dir.lengthSqr() < 0.01) return;
        dir = dir.normalize();
        charge.setOwner(this);
        charge.setPos(getX(), getEyeY() - 0.2, getZ());
        charge.shoot(dir.x, dir.y, dir.z, 1.5F, 0.0F);
        if (level().addFreshEntity(charge)) {
            supplies.spend(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE);
            swing(InteractionHand.MAIN_HAND);
            sinceCancelThrow = 0; cancelVictim = enemy; cancelBefore = ev; cancelVerify = 4;
        }
    }

    /** Emergency flight recovery: a long fall that would nearly kill us, with nothing else going on -> real glide (it ends the fall). */
    private void tickEmergencyFlight() {
        if (level().isClientSide() || onGround() || isFallFlying() || aerial.active() || isInWater() || isInLava() || fallDistance <= 8.0) return;
        if (dev.rift.ai.RiftCombatMath.fallDamageIfMiss(fallDistance + 4.0) < getHealth() + getAbsorptionAmount() - 2.0) return;
        ItemStack chest = getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.is(Items.ELYTRA)) {
            if (chestplateBeforeFlight.isEmpty()) chestplateBeforeFlight = chest.copy();
            setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
        }
        setSharedFlag(7, true);
    }

    private int rocketCooldown;
    public int rocketsFired;

    /** Real firework rocket attached to RIFT: vanilla's FireworkRocketEntity applies the boost while gliding. UNVERIFIED constructor shape. */
    private void useRocket() {
        ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);
        rocket.set(net.minecraft.core.component.DataComponents.FIREWORKS,
                new net.minecraft.world.item.component.Fireworks(1, java.util.List.of()));
        var e = new net.minecraft.world.entity.projectile.FireworkRocketEntity(level(), rocket, this);
        if (level().addFreshEntity(e)) {
            supplies.spend(dev.rift.ai.RiftSupplies.Item.FIREWORK_ROCKET);
            rocketsFired++; rocketCooldown = 30;
            swing(InteractionHand.MAIN_HAND);
        }
    }

    private void restoreChestplate() {
        if (chestplateBeforeFlight.isEmpty()) return;
        setItemSlot(EquipmentSlot.CHEST, chestplateBeforeFlight);
        chestplateBeforeFlight = ItemStack.EMPTY;
    }

    /** Real Wind Charge entity at RIFT's own feet; the vanilla burst supplies the launch. */
    private boolean throwWindChargeAtFeet() {
        if (!supplies.has(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE)) return false;
        var charge = net.minecraft.world.entity.EntityTypes.WIND_CHARGE.create(level(),
                net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (charge == null) return false;
        charge.setOwner(this);
        charge.setPos(getX(), getY() + 0.3, getZ());
        charge.shoot(0.0, -1.0, 0.0, 1.5F, 0.0F);
        if (!level().addFreshEntity(charge)) return false;
        supplies.spend(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE);
        swing(InteractionHand.MAIN_HAND);
        windChargeCooldown = 160;   // was 80: wind launches were being repeated every few seconds without a follow-up
        return true;
    }

    /**
     * Cart PvP state machine. Alternates the two real cart techniques:
     * Insta Cart fires a burning arrow before placing the rail/cart; Xbow Cart
     * builds fire + rail + TNT minecart first, then shoots through the flame.
     * The minecart is a real TNT minecart entity, so the arrow collision drives
     * the vanilla detonation instead of faking an explosion at the target.
     */
    private void tickCartCombo() {
        if (level().isClientSide()) return;
        if (cartCooldown > 0) cartCooldown--;
        if (cartStage == 10) { tickInstaBow(); return; }
        if (cartStage == 11) { tickInstaWatch(); return; }
        if (cartStage == 20) { tickXbowReal(); return; }
        if (cartStage == 1) {
            if (--cartDelay > 0) return;
            net.minecraft.world.entity.Entity found = cartTargetUuid == null
                    ? null : level().getEntity(cartTargetUuid);
            if (!(found instanceof net.minecraft.world.entity.LivingEntity enemy)
                    || !enemy.isAlive() || cartPlacement == null
                    || enemy.distanceToSqr(Vec3.atCenterOf(cartPlacement)) > 30.25
                    || distanceToSqr(Vec3.atCenterOf(cartPlacement)) < 72.25
                    || !level().getBlockState(cartPlacement).isAir()
                    || !level().getBlockState(cartPlacement.below()).isSolid()) {
                resetCartCombo(60);
                return;
            }
            if (placeTntMinecart(cartPlacement)) resetCartCombo(180);
            else resetCartCombo(60);
            return;
        }
        if (cartStage != 0 || cartCooldown > 0 || isInWater() || isInLava()
                || !onGround()) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        double distance = distanceToSqr(enemy);
        if (distance < 64.0 || distance > 625.0) return;

        // Aim at where the opponent is likely to be when the cart detonates.
        Vec3 predicted = enemy.position().add(motionOf(enemy).scale(activeGenome.predictionTicks()));
        net.minecraft.core.BlockPos railPos = net.minecraft.core.BlockPos.containing(
                predicted.x, enemy.getY(), predicted.z);
        if (!level().getBlockState(railPos).isAir()
                || !level().getBlockState(railPos.below()).isSolid()
                || distanceToSqr(Vec3.atCenterOf(railPos)) < Math.pow(6.0 + activeGenome.explosiveSafety(), 2.0)
                || enemy.distanceToSqr(Vec3.atCenterOf(railPos)) > 30.25) return;

        Vec3 cartCenter = Vec3.atCenterOf(railPos).add(0.0, 0.05, 0.0);
        Vec3 eye = getEyePosition();
        Vec3 aim = cartCenter.subtract(eye);
        if (aim.lengthSqr() < 1.0) return;
        aim = aim.normalize();

        if (nextInstaCart) {
            // Insta Cart, real bow draw: hold the Flame Bow, start the vanilla draw, and only release (cart + arrow) when the
            // draw time has passed. tickInstaBow() runs the draw and the release, tickInstaWatch() confirms the result.
            requestWeapon(Weapon.BOW, RiftWeaponAuthority.COMBO, 12);
            if (!getMainHandItem().is(Items.BOW)) return;          // start only once the bow is really in hand
            lookControl.setLookAt(cartCenter.x, cartCenter.y, cartCenter.z);
            startUsingItem(InteractionHand.MAIN_HAND);              // vanilla draw state (pull animation, use ticks)
            if (!isUsingItem()) return;
            instaRail = railPos;
            cartTargetUuid = enemy.getUUID();
            bowDrawTicks = 0;
            cartStage = 10;
            setSprinting(false);
            getNavigation().stop();
            return;
        }

        // Xbow Cart, real steps (RiftXbowCart state machine): load the crossbow with real use ticks, light the fire
        // block with Flint and Steel, place rail + TNT minecart, switch back, fire through the flame, confirm the blast.
        Vec3 firePoint = eye.add(cartCenter.subtract(eye).scale(0.72));
        net.minecraft.core.BlockPos firePos = net.minecraft.core.BlockPos.containing(
                firePoint.x, railPos.getY() + 1.0, firePoint.z);
        if (!level().getBlockState(firePos).isAir()
                || !level().getBlockState(firePos.below()).isSolid()) return;
        cartPlacement = railPos;
        cartFirePlacement = firePos;
        cartTargetUuid = enemy.getUUID();
        lastPlacedCart = null;
        xbow.start(0, crossbowIsCharged(kitCrossbow));
        cartStage = 20;
        setSprinting(false);
        getNavigation().stop();
    }

    // ---- Crits and jump resets (RiftCrit), measured not assumed ----
    public int meleeHits, critHits, jumpResets, critJumps;
    private int critActionCooldown;

    private OpponentProfile currentOpponent;   // set by the fight goal, read by bot-level code

    private boolean maceDropThreatNow() {
        var e = getTarget();
        return e != null && currentOpponent != null && currentOpponent.maceSightings >= 3
                && e.getMainHandItem().is(Items.MACE) && motionOf(e).y < -0.05;
    }

    private dev.rift.ai.RiftCrit.State critState(double attackCharge, double reach, boolean inReach) {
        String kind = getMainHandItem().is(Items.MACE) ? "mace"
                : getMainHandItem().is(Items.NETHERITE_AXE) ? "axe" : "sword";
        double speed = dev.rift.ai.RiftFairness.attackSpeedOf(kind);
        double since = level().getGameTime() - lastMeleeTick;
        return new dev.rift.ai.RiftCrit.State(onGround(), fallDistance, getDeltaMovement().y, isSprinting(), isInWater(),
                onClimbable(), hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS), isPassenger(), attackCharge,
                dev.rift.ai.RiftCrit.ticksToFullCharge(since, speed), inReach, reach, hurtTime, maceDropThreatNow());
    }

    /** One crit/jump-reset decision per tick while fighting in melee. Attacks still go through the doHurtTarget fairness gate. */
    private void tickCrit() {
        if (level().isClientSide() || !holdingMeleeKit() || isInWater() || isInLava()) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        if (critActionCooldown > 0) { critActionCooldown--; }
        net.minecraft.world.phys.AABB box = enemy.getBoundingBox();
        Vec3 eye = getEyePosition();
        double reach = Math.sqrt(Math.pow(eye.x - Math.max(box.minX, Math.min(eye.x, box.maxX)), 2)
                + Math.pow(eye.y - Math.max(box.minY, Math.min(eye.y, box.maxY)), 2)
                + Math.pow(eye.z - Math.max(box.minZ, Math.min(eye.z, box.maxZ)), 2));
        String kind = getMainHandItem().is(Items.MACE) ? "mace" : "sword";
        double charge = dev.rift.ai.RiftFairness.strength(level().getGameTime() - lastMeleeTick, dev.rift.ai.RiftFairness.attackSpeedOf(kind));
        var decision = dev.rift.ai.RiftCrit.decide(critState(charge, reach, reach <= 3.0 && hasLineOfSight(enemy)));
        switch (decision.action()) {
            case ATTACK -> { if (level() instanceof net.minecraft.server.level.ServerLevel sl && doHurtTarget(sl, enemy)) swing(InteractionHand.MAIN_HAND); }
            case DROP_SPRINT -> setSprinting(false);
            case JUMP -> {
                if (critActionCooldown > 0 || jumpResetCooldown > 0 || !onGround()) break;
                jumpControl.jump();
                if (decision.reason().startsWith("jump reset")) jumpResets++; else critJumps++;
                critActionCooldown = 8;
                jumpResetCooldown = Math.max(jumpResetCooldown, 6);
            }
            default -> {}
        }
    }

    // ---- Cobweb use (RiftCobweb): finite supply, real block-item placement, confirmed from block state ----
    private final dev.rift.ai.RiftCobweb cobweb = new dev.rift.ai.RiftCobweb(Integer.getInteger("rift.cobwebs", 8));
    private net.minecraft.core.BlockPos cobwebPos;
    public int getCobwebSupply() { return cobweb.supply(); }
    // ---- crystal combo: real Obsidian + End Crystal placement, real hit, vanilla explosion ----
    private final dev.rift.ai.RiftCrystalCombo crystalCombo = new dev.rift.ai.RiftCrystalCombo(
            dev.rift.ai.RiftSupplies.DEFAULT_OBSIDIAN, dev.rift.ai.RiftSupplies.DEFAULT_CRYSTALS);
    private net.minecraft.core.BlockPos crystalBase, lastCrystalBase;

    private EndCrystal crystalAt(net.minecraft.core.BlockPos base) {
        var box = new net.minecraft.world.phys.AABB(base.above());
        for (EndCrystal c : level().getEntitiesOfClass(EndCrystal.class, box)) return c;
        return null;
    }

    private boolean isCrystalBase(net.minecraft.world.level.block.state.BlockState st) {
        return st.is(net.minecraft.world.level.block.Blocks.OBSIDIAN) || st.is(net.minecraft.world.level.block.Blocks.BEDROCK);
    }

    private void tickCrystalCombo() {
        if (level().isClientSide()) return;
        crystalCombo.tickCooldown();
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) { if (crystalCombo.active()) { crystalCombo.abort(); weapons.release(Weapon.OBSIDIAN); weapons.release(Weapon.END_CRYSTAL); } return; }
        if (!crystalCombo.active()) {
            if (crystalBase != null) { lastCrystalBase = crystalBase; crystalBase = null; }
            if (!crystalCombo.ready()) return;
            double d2 = distanceToSqr(enemy);
            if (d2 < 4.0 || d2 > 25.0 || isInWater() || isInLava() || !onGround() || healing || aerial.active()
                    || weapons.activePriority(tickCount) >= RiftWeaponAuthority.SURVIVAL
                    || !(getOffhandItem().is(Items.TOTEM_OF_UNDYING) || totemReserve > 0)) return;
            // Best base of many: score every nearby spot with the real vanilla numbers (exposure, distance, armor) and take the best trade.
            net.minecraft.core.BlockPos cand = null; double bestV = 0.0;
            net.minecraft.core.BlockPos eb = enemy.blockPosition();
            // Obsidian survives the blast, so the same base is reused: next crystal = place + hit, one cycle per tick.
            if (lastCrystalBase != null && lastCrystalBase.distManhattan(eb) <= 4
                    && crystalCombo.mayStart(crystalReport(enemy, lastCrystalBase))) cand = lastCrystalBase;
            else if ((tickCount & 1) == 0) for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy >= -1; dy--) {
                net.minecraft.core.BlockPos c2 = eb.offset(dx, dy, dz);
                if (c2.equals(blockPosition()) || c2.equals(eb) || Math.sqrt(c2.distToCenterSqr(getEyePosition())) > 4.5) continue;
                var r2 = crystalReport(enemy, c2);
                if (!crystalCombo.mayStart(r2)) continue;
                double v = dev.rift.ai.RiftCombatMath.tradeValue(r2.dmgToEnemy(), r2.dmgToSelf(), r2.enemyHealth(), r2.selfHealth(),
                        r2.enemyHasTotem(), r2.selfHasTotem());
                if (cand == null || v > bestV) { cand = c2; bestV = v; }
            }
            if (cand == null) { if (tickCount % 100 == 0) dev.rift.ai.RiftTrace.add(level().getGameTime(), String.format("crystal: enemy in range (%.1f) but no base passed the damage/safety check", Math.sqrt(d2))); return; }
            dev.rift.ai.RiftTrace.add(level().getGameTime(), "crystal: starting at " + cand.toShortString());
            crystalBase = cand;
            crystalCombo.begin();
            setSprinting(false);
        }
        if (crystalBase == null) { crystalCombo.abort(); return; }
        for (int step = 0; step < 4 && crystalBase != null && crystalCombo.active(); step++) {
        var report = crystalReport(enemy, crystalBase);
        EndCrystal own = crystalAt(crystalBase);
        if (own != null) activeCrystalUuid = own.getUUID();   // RIFT's own crystal is not a threat to dodge or pop
        var order = crystalCombo.tick(report);
        if (order == dev.rift.ai.RiftCrystalCombo.Order.NONE) break;
        switch (order) {
            case EQUIP_OBSIDIAN -> requestWeapon(Weapon.OBSIDIAN, RiftWeaponAuthority.COMBO, 4);
            case EQUIP_CRYSTAL -> requestWeapon(Weapon.END_CRYSTAL, RiftWeaponAuthority.COMBO, 4);
            case PLACE_OBSIDIAN -> {
                lookControl.setLookAt(crystalBase.getX() + 0.5, crystalBase.getY() + 0.5, crystalBase.getZ() + 0.5);
                swing(InteractionHand.MAIN_HAND);
                // Same placement path a dispenser uses: real BlockItem.place, vanilla placement rules apply.
                var ctx = new net.minecraft.world.item.context.DirectionalPlaceContext(level(), crystalBase,
                        net.minecraft.core.Direction.DOWN, new ItemStack(Items.OBSIDIAN), net.minecraft.core.Direction.UP);
                ((net.minecraft.world.item.BlockItem) Items.OBSIDIAN).place(ctx);
            }
            case PLACE_CRYSTAL -> {
                lookControl.setLookAt(crystalBase.getX() + 0.5, crystalBase.getY() + 1.0, crystalBase.getZ() + 0.5);
                swing(InteractionHand.MAIN_HAND);
                // Real End Crystal item use on the obsidian/bedrock block (vanilla checks the block and free space). UNVERIFIED API call shape.
                var ctx = new net.minecraft.world.item.context.DirectionalPlaceContext(level(), crystalBase,
                        net.minecraft.core.Direction.DOWN, new ItemStack(Items.END_CRYSTAL), net.minecraft.core.Direction.UP);
                Items.END_CRYSTAL.useOn(ctx);
            }
            case HIT_CRYSTAL -> {
                EndCrystal crystal = crystalAt(crystalBase);
                if (crystal != null && level() instanceof net.minecraft.server.level.ServerLevel sl) {
                    lookControl.setLookAt(crystal.getX(), crystal.getY() + 0.5, crystal.getZ());
                    // Real attack: doHurtTarget enforces reach, line of sight and attack cooldown, then vanilla hurts the crystal.
                    if (doHurtTarget(sl, crystal)) swing(InteractionHand.MAIN_HAND);
                }
            }
            case RESTORE_WEAPON -> {
                weapons.release(Weapon.OBSIDIAN); weapons.release(Weapon.END_CRYSTAL);
                appliedWeapon = null; applyWeaponAuthority();
                if (!crystalCombo.active()) { crystalBase = null; activeCrystalUuid = null; }
            }
            default -> {}
        }
        if (order == dev.rift.ai.RiftCrystalCombo.Order.RESTORE_WEAPON) break;   // a HIT falls through: the blast is instant, so the next loop pass confirms it this same tick
        }
    }

    /** World report for the crystal combo. Damage figures are estimates (RiftCombatMath); enemy exposure is approximated by line of sight, self exposure is assumed worst case (1.0). */
    private dev.rift.ai.RiftCrystalCombo.Report crystalReport(net.minecraft.world.entity.LivingEntity enemy, net.minecraft.core.BlockPos base) {
        Vec3 ep = enemy.position().add(motionOf(enemy).x * 3.0, 0.0, motionOf(enemy).z * 3.0);   // where they will be at the blast
        var baseState = level().getBlockState(base);
        boolean solid = isCrystalBase(baseState);
        boolean placeable = baseState.isAir() && !base.equals(blockPosition());
        boolean space = level().getBlockState(base.above()).isAir() && level().getBlockState(base.above(2)).isAir();
        EndCrystal crystal = crystalAt(base);
        Vec3 center = new Vec3(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5);
        int diff = level().getDifficulty().getId();
        double dEnemy = dev.rift.ai.RiftCombatMath.explosionDamage(dev.rift.ai.RiftCombatMath.CRYSTAL_POWER,
                center.distanceTo(ep), seenPercent(center, ep.x, ep.y, ep.z), diff,
                enemy.getArmorValue(), enemy.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS), 8, 0);
        double dSelf = dev.rift.ai.RiftCombatMath.explosionDamage(dev.rift.ai.RiftCombatMath.CRYSTAL_POWER,
                center.distanceTo(position()), seenPercent(center, getX(), getY(), getZ()), diff,
                getArmorValue(), getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS), 16, 0);
        boolean reach = crystal != null && Math.sqrt(crystal.getBoundingBox().distanceToSqr(getEyePosition())) <= 3.0;
        return new dev.rift.ai.RiftCrystalCombo.Report(getMainHandItem().is(Items.OBSIDIAN), getMainHandItem().is(Items.END_CRYSTAL),
                solid, placeable, crystal != null, reach, space, dEnemy, dSelf,
                enemy.getHealth() + enemy.getAbsorptionAmount(), getHealth() + getAbsorptionAmount(),
                enemy.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || enemy.getOffhandItem().is(Items.TOTEM_OF_UNDYING),
                getOffhandItem().is(Items.TOTEM_OF_UNDYING) || totemReserve > 0);
    }

    private static boolean isWeb(net.minecraft.world.level.block.state.BlockState st) { return st.is(net.minecraft.world.level.block.Blocks.COBWEB); }

    private void tickCobweb() {
        if (level().isClientSide()) return;
        cobweb.tickCooldown();
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) { if (cobweb.placing()) cobweb.begin(dev.rift.ai.RiftCobweb.Purpose.NONE); return; }
        net.minecraft.core.BlockPos feet = enemy.blockPosition();
        net.minecraft.core.BlockPos mine = blockPosition();
        double dist = Math.sqrt(distanceToSqr(enemy));
        boolean free = level().getBlockState(feet).isAir() && !feet.equals(mine);
        boolean cartPlanned = cartStage == 20 && xbow.active();
        var report = new dev.rift.ai.RiftCobweb.Report(getMainHandItem().is(Items.COBWEB),
                cobwebPos != null && isWeb(level().getBlockState(cobwebPos)),
                isWeb(level().getBlockState(mine)) || isWeb(level().getBlockState(mine.above())),
                isWeb(level().getBlockState(feet)) || isWeb(level().getBlockState(feet.above())),
                dist, free, cartPlanned, motionOf(enemy).horizontalDistanceSqr() > 0.004);
        if (!cobweb.placing()) {
            var want = cobweb.want(report);
            if (want == dev.rift.ai.RiftCobweb.Purpose.NONE) return;
            if (weapons.activePriority(tickCount) >= RiftWeaponAuthority.SURVIVAL) return;
            cobwebPos = feet; cobweb.begin(want);
        }
        var order = cobweb.tick(report);
        switch (order) {
            case EQUIP_COBWEB -> requestWeapon(Weapon.COBWEB, RiftWeaponAuthority.COMBO, 4);
            case PLACE_AT_TARGET, PLACE_ON_RAIL -> {
                if (cobwebPos == null) break;
                lookControl.setLookAt(cobwebPos.getX() + 0.5, cobwebPos.getY() + 0.3, cobwebPos.getZ() + 0.5);
                swing(InteractionHand.MAIN_HAND);
                // Same placement path a dispenser uses: real BlockItem.place, so vanilla placement rules apply.
                var ctx = new net.minecraft.world.item.context.DirectionalPlaceContext(level(), cobwebPos,
                        net.minecraft.core.Direction.DOWN, new ItemStack(Items.COBWEB), net.minecraft.core.Direction.UP);
                ((net.minecraft.world.item.BlockItem) Items.COBWEB).place(ctx);
            }
            case RESTORE_WEAPON -> { weapons.release(Weapon.COBWEB); appliedWeapon = null; applyWeaponAuthority(); cobwebPos = null; }
            default -> {}
        }
    }
    private ItemStack cobwebStack, kitObsidian, kitCrystal;

    // ---- Xbow Cart: real crossbow loading, real Flint and Steel, confirmed from the world ----
    private int webMiningTicks;
    private final dev.rift.ai.RiftWebBreak.Miner webMiner = new dev.rift.ai.RiftWebBreak.Miner();
    /**
     * Stuck in a cobweb: break it the way a player would. Needs the sword in hand and the cobweb in view, and takes the vanilla
     * mining time (8 ticks with a sword). Skipped for a tick when the enemy is in reach and a hit is ready, so he can still fight.
     */
    private void tickWebEscape() {
        if (level().isClientSide() || cobweb.placing()) { webMiningTicks = 0; return; }
        net.minecraft.core.BlockPos feet = blockPosition();
        net.minecraft.core.BlockPos head = net.minecraft.core.BlockPos.containing(getEyePosition());
        net.minecraft.core.BlockPos web = isWeb(level().getBlockState(feet)) ? feet : isWeb(level().getBlockState(head)) ? head : null;
        if (web == null) { if (webMiningTicks > 0) dev.rift.ai.RiftTrace.add(level().getGameTime(), "WEB: free"); webMiningTicks = 0; webMiner.reset(); return; }
        var enemy = getTarget();
        if (enemy != null && enemy.isAlive() && distanceToSqr(enemy) <= 6.25 && hasLineOfSight(enemy)
                && dev.rift.ai.RiftFairness.strength(level().getGameTime() - lastMeleeTick, dev.rift.ai.RiftFairness.attackSpeedOf("sword")) >= 0.9) return;
        if (webMiningTicks == 0) dev.rift.ai.RiftTrace.add(level().getGameTime(), "WEB: stuck, breaking it with the sword");
        requestWeapon(Weapon.SWORD, RiftWeaponAuthority.COMBO, 6);
        if (!getMainHandItem().is(Items.NETHERITE_SWORD)) return;                   // mining starts once the sword is really in hand
        lookControl.setLookAt(web.getX() + 0.5, web.getY() + 0.5, web.getZ() + 0.5);
        webMiningTicks++;
        if (webMiningTicks % 4 == 1) swing(InteractionHand.MAIN_HAND);
        double perTick = dev.rift.ai.RiftWebBreak.progressPerTick(dev.rift.ai.RiftWebBreak.SWORD_WEB_SPEED, dev.rift.ai.RiftWebBreak.COBWEB_HARDNESS, true, onGround(), isInWater());
        if (webMiner.tick(web.asLong(), perTick)) {
            level().destroyBlock(web, true, this);
            dev.rift.ai.RiftTrace.add(level().getGameTime(), "WEB: broken after " + webMiningTicks + " ticks");
            webMiningTicks = 0;
        }
    }

    /**
     * Vanilla mobs may only turn the head 75 degrees from the body, and the body turns toward where the mob is walking. While he
     * strafes or backs off, his head therefore could not face the enemy (the trace showed him 90-110 degrees off in melee range).
     * A player looks at the enemy whatever direction he moves, so the head limit is widened.
     */
    @Override public int getMaxHeadYRot() { return 150; }

    private String lastTraceState = "";
    private int lookAwayTicks;
    /** Flight recorder: logs every change of what he is doing, and any stretch where he is not facing his enemy. */
    private void traceFlight() {
        if (level().isClientSide()) return;
        var enemy = getTarget();
        String st = "mode=" + autoPick + " wind=" + windLaunch.phase() + " aerial=" + aerial.active() + " cart=" + cartStage
                + " xbow=" + xbow.phase() + " quad=" + (quad != null) + " crystal=" + crystalCombo.active() + " web=" + (webMiningTicks > 0) + " heal=" + healing + " fly=" + isFallFlying();
        long now = level().getGameTime();
        if (!st.equals(lastTraceState)) {
            lastTraceState = st;
            dev.rift.ai.RiftTrace.add(now, "#" + getId() + " " + st + (enemy != null ? String.format(" dist=%.1f hp=%.0f enemyHp=%.0f", Math.sqrt(distanceToSqr(enemy)), getHealth(), enemy.getHealth()) : " (no target)"));
        }
        if (enemy != null && enemy.isAlive() && distanceToSqr(enemy) < 400.0) {
            double want = Math.toDegrees(Math.atan2(-(enemy.getX() - getX()), enemy.getZ() - getZ()));
            // cheap angle test first; the line-of-sight raycast only runs when he really is turned away
            if (dev.rift.ai.RiftTrace.angleOff(getYHeadRot(), want) > 60.0 && hasLineOfSight(enemy)) {
                if (++lookAwayTicks == 20) dev.rift.ai.RiftTrace.add(now, "#" + getId() + " LOOK-AWAY 20 ticks, head " + Math.round(getYHeadRot()) + " body " + Math.round(yBodyRot) + " vs enemy bearing " + Math.round(want) + " in state " + st);
            } else if (lookAwayTicks >= 20) { dev.rift.ai.RiftTrace.add(now, "#" + getId() + " LOOK-AWAY ended after " + lookAwayTicks + " ticks"); lookAwayTicks = 0; }
            else lookAwayTicks = 0;
        }
    }

    private final dev.rift.ai.RiftMotion motion = new dev.rift.ai.RiftMotion();
    /** Measured velocity of another entity (position change per tick). Real players' getDeltaMovement() is unreliable on the server. */
    Vec3 motionOf(net.minecraft.world.entity.Entity e) {
        var v = motion.observe(e.getId(), e.getX(), e.getY(), e.getZ(), level().getGameTime());
        return new Vec3(v.x(), v.y(), v.z());
    }

    private final dev.rift.ai.RiftXbowCart xbow = new dev.rift.ai.RiftXbowCart();
    public int flintRealUses, flintFallbackUses;

    private static boolean crossbowIsCharged(ItemStack stack) {
        if (stack == null) return false;
        var charged = stack.get(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES);
        return charged != null && !charged.isEmpty();
    }

    /** One Flint and Steel use on the block under firePos. Tries the vanilla item path; a failure falls back and is COUNTED. */
    private boolean lightFireWithFlint(net.minecraft.core.BlockPos firePos) {
        ItemStack flint = getMainHandItem();
        if (!flint.is(Items.FLINT_AND_STEEL)) return false;
        net.minecraft.core.BlockPos below = firePos.below();
        swing(InteractionHand.MAIN_HAND);
        try {
            var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(below).add(0.0, 0.5, 0.0),
                    net.minecraft.core.Direction.UP, below, false);
            var ctx = new net.minecraft.world.item.context.UseOnContext(level(), null, InteractionHand.MAIN_HAND, flint, hit);
            var result = flint.useOn(ctx);
            if (result.consumesAction() && level().getBlockState(firePos).is(net.minecraft.world.level.block.Blocks.FIRE)) {
                flintRealUses++;
                return true;
            }
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("RIFT").warn("Flint useOn failed, using fallback: {}", e.toString());
        }
        if (!level().getBlockState(firePos).isAir()) return false;
        if (!level().setBlockAndUpdate(firePos, net.minecraft.world.level.block.Blocks.FIRE.defaultBlockState())) return false;
        flint.hurtAndBreak(1, this, EquipmentSlot.MAINHAND);
        flintFallbackUses++;
        return true;
    }

    private void tickXbowReal() {
        net.minecraft.world.entity.Entity found = cartTargetUuid == null ? null : level().getEntity(cartTargetUuid);
        var enemy = found instanceof net.minecraft.world.entity.LivingEntity le ? le : null;
        ItemStack held = getMainHandItem();
        boolean cartPlaced = lastPlacedCart != null && lastPlacedCart.isAlive() && cartPlacement != null
                && level().getBlockState(cartPlacement).is(net.minecraft.world.level.block.Blocks.RAIL);
        boolean cartGone = lastPlacedCart != null && !lastPlacedCart.isAlive();
        var report = new dev.rift.ai.RiftXbowCart.Report(
                held.is(Items.CROSSBOW), crossbowIsCharged(kitCrossbow), held.is(Items.FLINT_AND_STEEL),
                cartFirePlacement != null && level().getBlockState(cartFirePlacement).is(net.minecraft.world.level.block.Blocks.FIRE),
                cartPlaced, cartGone, enemy != null && enemy.isAlive(),
                enemy != null && cartPlacement != null && enemy.distanceToSqr(Vec3.atCenterOf(cartPlacement)) <= 49.0,
                isUsingItem(), getHealth() + getAbsorptionAmount(), xbowArrowFired);
        var order = xbow.tick(report);
        switch (order) {
            case EQUIP_CROSSBOW -> requestWeapon(Weapon.CROSSBOW, RiftWeaponAuthority.COMBO, 30);
            case EQUIP_FLINT -> { if (isUsingItem()) stopUsingItem(); requestWeapon(Weapon.FLINT_AND_STEEL, RiftWeaponAuthority.COMBO, 20); }
            case USE_CROSSBOW -> {
                requestWeapon(Weapon.CROSSBOW, RiftWeaponAuthority.COMBO, 30);
                if (!getMainHandItem().is(Items.CROSSBOW)) break;
                if (!isUsingItem()) startUsingItem(InteractionHand.MAIN_HAND);      // real hand state + use ticks
                else if (xbow.loadProgress() >= 1.0 && getTicksUsingItem() >= 25) releaseUsingItem();   // vanilla load on release
            }
            case LIGHT_FIRE -> {
                requestWeapon(Weapon.FLINT_AND_STEEL, RiftWeaponAuthority.COMBO, 20);
                if (cartFirePlacement != null && getMainHandItem().is(Items.FLINT_AND_STEEL)) {
                    lookControl.setLookAt(cartFirePlacement.getX() + 0.5, cartFirePlacement.getY() + 0.2, cartFirePlacement.getZ() + 0.5);
                    lightFireWithFlint(cartFirePlacement);
                }
            }
            case PLACE_CART -> { if (cartPlacement != null) placeTntMinecart(cartPlacement); }
            case FIRE_CROSSBOW -> fireXbowThroughFlame();
            case CLEANUP -> {
                if (isUsingItem()) stopUsingItem();
                if (cartFirePlacement != null && level().getBlockState(cartFirePlacement).is(net.minecraft.world.level.block.Blocks.FIRE))
                    level().removeBlock(cartFirePlacement, false);
                if (lastPlacedCart != null && lastPlacedCart.isAlive()) lastPlacedCart.discard();
                if (cartPlacement != null && level().getBlockState(cartPlacement).is(net.minecraft.world.level.block.Blocks.RAIL))
                    level().removeBlock(cartPlacement, false);
                dev.rift.ai.RiftTrace.add(level().getGameTime(), "XBOW CART ended: " + (xbow.phase() == dev.rift.ai.RiftXbowCart.Phase.ABORTED
                        ? "ABORTED in phase " + xbow.abortedIn() + " after " + xbow.abortedAtTick() + " ticks (flint in hand=" + getMainHandItem().is(Items.FLINT_AND_STEEL)
                        + ", crossbow charged=" + crossbowIsCharged(kitCrossbow) + ", fire lit=" + (cartFirePlacement != null && level().getBlockState(cartFirePlacement).is(net.minecraft.world.level.block.Blocks.FIRE)) + ")"
                        : "finished, hits=" + xbow.hits() + " misses=" + xbow.misses()));
                xbowArrowFired = false;
                nextInstaCart = true;
                org.slf4j.LoggerFactory.getLogger("RIFT").info("Xbow Cart finished (hits {}, misses {}, aborts {}, flint real {}, fallback {})",
                        xbow.hits(), xbow.misses(), xbow.aborts(), flintRealUses, flintFallbackUses);
                resetCartCombo(xbow.hits() > 0 ? 200 : 100);
            }
            default -> {}
        }
    }

    private boolean xbowArrowFired;

    private void fireXbowThroughFlame() {
        ItemStack crossbow = getMainHandItem();
        if (!crossbow.is(Items.CROSSBOW) || !crossbowIsCharged(crossbow) || cartPlacement == null) return;
        Vec3 aim = Vec3.atCenterOf(cartPlacement).add(0.0, 0.05, 0.0).subtract(getEyePosition());
        if (aim.lengthSqr() < 1.0) return;
        aim = aim.normalize();
        float yaw = (float)(Math.atan2(aim.z, aim.x) * (180.0 / Math.PI)) - 90.0F;
        float pitch = (float)(-Math.atan2(aim.y, Math.sqrt(aim.x * aim.x + aim.z * aim.z)) * (180.0 / Math.PI));
        setYRot(yaw); setYHeadRot(yaw); setXRot(pitch);
        ((net.minecraft.world.item.CrossbowItem) Items.CROSSBOW).performShooting(
                level(), this, InteractionHand.MAIN_HAND, crossbow, 3.15F, 0.0F, null);   // consumes the charge like vanilla
        swing(InteractionHand.MAIN_HAND);
        xbowArrowFired = !crossbowIsCharged(crossbow);                // fired only if the charge is really gone
    }

    // ---- Insta Cart: real draw, release, confirmation ----
    private int bowDrawTicks, instaWatchTicks;
    private net.minecraft.core.BlockPos instaRail;
    private net.minecraft.world.entity.Entity lastPlacedCart, instaCart;
    public int instaCartHits, instaCartMisses;

    private void abortInsta(int cooldown) {
        if (isUsingItem()) stopUsingItem();
        instaRail = null; instaCart = null;
        resetCartCombo(cooldown);
    }

    /** Draw phase then release. Arrow power follows the vanilla bow curve, so a short draw really is a weaker arrow. */
    private void tickInstaBow() {
        bowDrawTicks++;
        net.minecraft.world.entity.Entity found = cartTargetUuid == null ? null : level().getEntity(cartTargetUuid);
        if (!(found instanceof net.minecraft.world.entity.LivingEntity enemy) || !enemy.isAlive() || instaRail == null
                || !getMainHandItem().is(Items.BOW) || !isUsingItem()
                || enemy.distanceToSqr(Vec3.atCenterOf(instaRail)) > 100.0     // wide while drawing: the rail is re-aimed at release
                || !level().getBlockState(instaRail).isAir()) {
            dev.rift.ai.RiftTrace.add(level().getGameTime(), "#" + getId() + " INSTA CART aborted mid-draw: "
                    + (!(found instanceof net.minecraft.world.entity.LivingEntity) ? "target gone" : "")
                    + (instaRail == null ? " no rail" : "")
                    + (!getMainHandItem().is(Items.BOW) ? " bow no longer in hand (held " + getMainHandItem().getItem() + ")" : "")
                    + (!isUsingItem() ? " draw interrupted" : "")
                    + (instaRail != null && !level().getBlockState(instaRail).isAir() ? " rail spot blocked" : "")
                    + (found instanceof net.minecraft.world.entity.LivingEntity le2 && instaRail != null && le2.distanceToSqr(Vec3.atCenterOf(instaRail)) > 100.0 ? " enemy moved >10 blocks from rail" : "")
                    + " after " + bowDrawTicks + " ticks");
            abortInsta(60);       // setup became invalid mid-draw: do not release
            return;
        }
        Vec3 cartCenter = Vec3.atCenterOf(instaRail).add(0.0, 0.05, 0.0);
        lookControl.setLookAt(enemy, 40.0F, 40.0F);   // keep watching the enemy during the draw; the rail is re-aimed at release
        int want = (int) Math.max(3.0, Math.min(25.0, activeGenome.param("bowReleaseTicks", 20.0F)));
        if (bowDrawTicks < want) return;
        // Re-aim at the moment of release: the enemy has moved during the draw. Lead by the arrow's real flight time using the measured velocity.
        {
            double flight = Math.sqrt(distanceToSqr(Vec3.atCenterOf(instaRail))) / Math.max(1.0, 3.0 * dev.rift.ai.RiftCombatMath.bowPower(bowDrawTicks));
            Vec3 pred = enemy.position().add(motionOf(enemy).scale(flight));
            net.minecraft.core.BlockPos best = null;
            for (net.minecraft.core.BlockPos cand : new net.minecraft.core.BlockPos[]{
                    net.minecraft.core.BlockPos.containing(pred.x, enemy.getY(), pred.z), enemy.blockPosition(), instaRail}) {
                if (level().getBlockState(cand).isAir() && level().getBlockState(cand.below()).isSolid()
                        && distanceToSqr(Vec3.atCenterOf(cand)) >= 36.0 && hasLineOfSight(enemy)) { best = cand; break; }
            }
            if (best == null) { dev.rift.ai.RiftTrace.add(level().getGameTime(), "INSTA CART aborted at release: no valid rail spot near the enemy"); abortInsta(60); return; }
            if (!best.equals(instaRail)) dev.rift.ai.RiftTrace.add(level().getGameTime(), "INSTA CART re-aimed rail to " + best.toShortString() + " (enemy moved)");
            instaRail = best;
            cartCenter = Vec3.atCenterOf(instaRail).add(0.0, 0.05, 0.0);
        }
        float power = (float) dev.rift.ai.RiftCombatMath.bowPower(bowDrawTicks);   // vanilla BowItem power curve
        if (power < 0.35F) { abortInsta(60); return; }                  // too weak to be worth shooting
        if (!placeTntMinecart(instaRail)) { abortInsta(60); return; }
        instaCart = lastPlacedCart;
        Vec3 eye = getEyePosition();
        Vec3 aim = cartCenter.subtract(eye);
        aim = aim.add(0.0, dev.rift.ai.RiftCombatMath.arrowGravityLift(aim.length(), power), 0.0).normalize();   // cancel arrow gravity
        stopUsingItem();
        swing(InteractionHand.MAIN_HAND);
        // Vanilla mob-arrow path: Flame comes from the enchantment on the bow in hand, never from igniteForSeconds.
        var arrow = net.minecraft.world.entity.projectile.ProjectileUtil.getMobArrow(
                this, new ItemStack(Items.ARROW), power, getMainHandItem());
        arrow.setOwner(this);
        arrow.setPos(eye.x, eye.y - 0.12, eye.z);
        arrow.shoot(aim.x, aim.y, aim.z, 3.0F * power, 0.0F);
        if (!level().addFreshEntity(arrow)) {
            if (instaCart != null) instaCart.discard();
            level().removeBlock(instaRail, false);
            abortInsta(60);
            return;
        }
        nextInstaCart = false;
        instaWatchTicks = 0;
        cartStage = 11;
    }

    /** Confirmation: the cart must really be gone (vanilla detonation). A cart still standing after the window is a miss and is cleaned up. */
    private void tickInstaWatch() {
        instaWatchTicks++;
        boolean gone = instaCart == null || !instaCart.isAlive();
        if (gone) {
            instaCartHits++;
            dev.rift.ai.RiftTrace.add(level().getGameTime(), "INSTA CART detonated after " + instaWatchTicks + " ticks");
            org.slf4j.LoggerFactory.getLogger("RIFT").info("Insta Cart detonated after {} ticks (hits {}, misses {})",
                    instaWatchTicks, instaCartHits, instaCartMisses);
            instaCart = null; instaRail = null;
            resetCartCombo(200);
            return;
        }
        if (instaWatchTicks > 40) {
            instaCartMisses++;
            dev.rift.ai.RiftTrace.add(level().getGameTime(), "INSTA CART missed (cart still standing after 40 ticks)");
            org.slf4j.LoggerFactory.getLogger("RIFT").info("Insta Cart missed (hits {}, misses {})", instaCartHits, instaCartMisses);
            instaCart.discard();
            if (instaRail != null && level().getBlockState(instaRail).is(net.minecraft.world.level.block.Blocks.RAIL))
                level().removeBlock(instaRail, false);
            instaCart = null; instaRail = null;
            resetCartCombo(120);
        }
    }

    private boolean placeTntMinecart(net.minecraft.core.BlockPos railPos) {
        if (!supplies.has(dev.rift.ai.RiftSupplies.Item.TNT_MINECART)) return false;
        if (!level().getBlockState(railPos).isAir()
                || !level().getBlockState(railPos.below()).isSolid()) return false;
        if (!level().setBlockAndUpdate(railPos,
                net.minecraft.world.level.block.Blocks.RAIL.defaultBlockState())) return false;
        var cart = net.minecraft.world.entity.EntityTypes.TNT_MINECART.create(level(), net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (cart == null) {
            level().removeBlock(railPos, false);
            return false;
        }
        cart.setPos(railPos.getX() + 0.5, railPos.getY() + 0.1, railPos.getZ() + 0.5);
        if (!level().addFreshEntity(cart)) {
            level().removeBlock(railPos, false);
            return false;
        }
        supplies.spend(dev.rift.ai.RiftSupplies.Item.TNT_MINECART);
        lastPlacedCart = cart;
        return true;
    }

    private void resetCartCombo(int cooldown) {
        cartStage = 0;
        cartDelay = 0;
        cartTargetUuid = null;
        cartPlacement = null;
        cartFirePlacement = null;
        cartCooldown = cooldown;
    }

    /**
     * Four-anchor burst: stage four charged anchors around a grounded target,
     * then detonate them one at a time. Every placement and blast is rechecked
     * against RIFT's safety radius and the target's current position.
     */
    private void tickDoubleAnchor() {
        tickQuadAnchor();
    }

    /** Spare Glowstone (-Drift.glowstone, default 8). Every anchor charge consumes one; nothing is conjured. */
    private int glowstoneReserve = dev.rift.ai.RiftSupplies.DEFAULT_GLOWSTONE;
    private dev.rift.ai.RiftQuadAnchor quad;
    private long quadPlanTick = -1;
    public int getGlowstoneReserve() { return glowstoneReserve; }

    /** Vanilla Explosion.getSeenPercent: grid of points over a player-sized box at (x,y,z); each ray to the blast centre must be clear. */
    private double seenPercent(Vec3 c, double x, double y, double z) {
        double w = 0.6, h = 1.8;
        double dx = 1.0 / (w * 2.0 + 1.0), dy = 1.0 / (h * 2.0 + 1.0);
        double off = (1.0 - Math.floor(1.0 / dx) * dx) / 2.0;
        int seen = 0, total = 0;
        for (double fx = 0.0; fx <= 1.0; fx += dx)
            for (double fy = 0.0; fy <= 1.0; fy += dy)
                for (double fz = 0.0; fz <= 1.0; fz += dx) {
                    Vec3 pt = new Vec3(x - w / 2 + fx * w + off, y + fy * h, z - w / 2 + fz * w + off);
                    var hit = level().clip(new net.minecraft.world.level.ClipContext(pt, c,
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE, this));
                    if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) seen++;
                    total++;
                }
        return total == 0 ? 0.0 : (double) seen / total;
    }

    private dev.rift.ai.RiftQuadAnchor.World quadWorld() {
        return new dev.rift.ai.RiftQuadAnchor.World() {
            @Override public boolean canPlaceAnchor(int x, int y, int z) {
                net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(x, y, z);
                var anchorState = net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR.defaultBlockState();
                return level().getBlockState(pos).isAir() && level().getBlockState(pos.below()).isSolid()
                        && level().isUnobstructed(anchorState, pos, net.minecraft.world.phys.shapes.CollisionContext.empty());
            }
            @Override public double exposure(double[] from, double[] to) {
                return seenPercent(new Vec3(from[0], from[1], from[2]), to[0], to[1], to[2]);
            }
        };
    }

    private net.minecraft.core.BlockPos quadPos(int order) {
        for (var slot : quad.slots()) if (slot.order == order) return new net.minecraft.core.BlockPos(slot.x, slot.y, slot.z);
        return null;
    }

    private void quadCleanupAndReset(int cooldown) {
        if (quad != null) for (var slot : quad.slots())
            if (!slot.detonated) removeAnchor(new net.minecraft.core.BlockPos(slot.x, slot.y, slot.z));
        quad = null; anchorStage = 0; anchorCooldown = cooldown;
    }

    /**
     * Quadruple anchor, driven by RiftQuadAnchor. The controller only plans; this method performs the world actions and
     * reports back what the world REALLY shows (block present, charge read from the block, block gone after the blast).
     * Known limit: placement still uses setBlockAndUpdate (a mob cannot use a BlockItem like a player); the Glowstone charge
     * goes through vanilla RespawnAnchorBlock.charge and costs one real unit from the finite reserve.
     */
    private void tickQuadAnchor() {
        if (level().isClientSide()) return;
        if (level().dimension() == net.minecraft.world.level.Level.NETHER) { if (quad != null) quadCleanupAndReset(220); return; }
        var enemy = getTarget();
        long tick = level().getGameTime();
        var world = quadWorld();

        if (quad == null) {
            if (anchorCooldown > 0 || enemy == null || !enemy.isAlive() || glowstoneReserve < 4
                    || distanceToSqr(enemy) < 6.25 || distanceToSqr(enemy) > 20.25
                    || isInWater() || isInLava() || !onGround()
                    || !(getOffhandItem().is(Items.TOTEM_OF_UNDYING) || totemReserve > 0)) return;
            net.minecraft.core.BlockPos base = enemy.blockPosition();
            java.util.ArrayList<int[]> cand = new java.util.ArrayList<>();
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) + Math.abs(dz) < 2) continue;
                for (int dy = 0; dy >= -1; dy--) cand.add(new int[]{base.getX() + dx, base.getY() + dy, base.getZ() + dz});
                cand.add(new int[]{base.getX() + dx, base.getY() + 1, base.getZ() + dz});
            }
            var q = new dev.rift.ai.RiftQuadAnchor(1, Integer.getInteger("rift.anchorSpacing", 2),
                    Boolean.parseBoolean(System.getProperty("rift.anchorFast", "true")));
            double armor = getArmorValue(), tough = getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS);
            Vec3 tp = enemy.position().add(motionOf(enemy).scale(2.0));
            if (!q.plan(new double[]{getX(), getY(), getZ()}, new double[]{tp.x, tp.y, tp.z}, cand.toArray(new int[0][]), world, (int) armor, 16, tick)) return;
            int diff = level().getDifficulty().getId();
            double[] ev = q.expectedDamage(4, armor, tough, 16, diff);
            double enemyDmg = dev.rift.ai.RiftCombatMath.afterEnchants(dev.rift.ai.RiftCombatMath.afterArmor(ev[0], enemy.getArmorValue(), 8.0), 8);
            double trade = dev.rift.ai.RiftCombatMath.tradeValue(ev[0] > 0 ? enemyDmg : 0, ev[1], enemy.getHealth() + enemy.getAbsorptionAmount(),
                    getHealth() + getAbsorptionAmount(), true, totemReserve > 0);
            if (trade <= 0) { anchorCooldown = 100; return; }       // not worth it: never trade into a loss
            // Expected-value choice between 1..4 anchors (RiftExplosiveChooser), using only what RIFT can see of the enemy.
            var offers = new java.util.ArrayList<dev.rift.ai.RiftExplosiveChooser.Offer>();
            for (int n = 1; n <= 4; n++) {
                double[] evn = q.expectedDamage(n, armor, tough, 16, diff);
                double dn = dev.rift.ai.RiftCombatMath.afterEnchants(dev.rift.ai.RiftCombatMath.afterArmor(evn[0], enemy.getArmorValue(), 8.0), 8);
                offers.add(new dev.rift.ai.RiftExplosiveChooser.Offer(dev.rift.ai.RiftExplosiveChooser.Option.values()[n], dn, evn[1], 2 * n + 6, 0.9, n, glowstoneReserve >= n));
            }
            boolean foeTotem = enemy.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || enemy.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
            var sit = new dev.rift.ai.RiftExplosiveChooser.Situation(enemy.getHealth(), enemy.getAbsorptionAmount(), foeTotem, getHealth(), getAbsorptionAmount(),
                    getOffhandItem().is(Items.TOTEM_OF_UNDYING), totemReserve, false, motionOf(enemy).horizontalDistanceSqr() > 0.04,
                    enemy.getMainHandItem().is(Items.ENDER_PEARL), false, false, false);
            var pick = dev.rift.ai.RiftExplosiveChooser.choose(sit, offers);
            int nPick = dev.rift.ai.RiftExplosiveChooser.anchors(pick.option());
            if (nPick == 0) { anchorCooldown = 100; return; }
            q.maxBlasts = nPick < 4 ? nPick : 0;
            quad = q; anchorStage = 1; quadPlanTick = tick;
            setSprinting(false); getNavigation().stop();
            return;
        }

        var c = new dev.rift.ai.RiftQuadAnchor.Context();
        c.tick = tick; c.health = getHealth(); c.absorption = getAbsorptionAmount();
        c.offhandTotem = getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        c.totems = totemReserve + (c.offhandTotem ? 1 : 0);
        c.glowstone = glowstoneReserve;
        c.self = new double[]{getX(), getY(), getZ()};
        if (enemy != null && enemy.isAlive()) { Vec3 tp = enemy.position(); c.target = new double[]{tp.x, tp.y, tp.z}; }
        else { quadCleanupAndReset(220); return; }
        c.selfArmor = getArmorValue(); c.selfToughness = getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS);
        c.selfEpf = 16; c.difficulty = level().getDifficulty().getId();
        c.lethalThreat = c.health + c.absorption <= 5.0 && c.totems == 0;

        var action = quad.next(c, world);
        switch (action.kind()) {
            case PLACE -> {
                var pos = quadPos(action.slot());
                if (pos != null && world.canPlaceAnchor(pos.getX(), pos.getY(), pos.getZ())) placeAnchorItem(pos);
                quad.onPlaced(action.slot(), pos != null && level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR), tick);
            }
            case CHARGE -> {
                var pos = quadPos(action.slot());
                if (pos != null && glowstoneReserve > 0) {
                    glowstoneReserve--;
                    net.minecraft.world.level.block.RespawnAnchorBlock.charge(this, level(), pos, level().getBlockState(pos));
                    var st = level().getBlockState(pos);
                    int real = st.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR)
                            ? st.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE) : 0;
                    quad.onChargeObserved(action.slot(), real, tick);   // the REAL block state, never an assumption
                }
            }
            case PLACE_CHARGE -> {
                var pos = quadPos(action.slot());
                if (pos != null && world.canPlaceAnchor(pos.getX(), pos.getY(), pos.getZ())) placeAnchorItem(pos);
                boolean there = pos != null && level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR);
                quad.onPlaced(action.slot(), there, tick);
                if (there && glowstoneReserve > 0) {
                    glowstoneReserve--;
                    net.minecraft.world.level.block.RespawnAnchorBlock.charge(this, level(), pos, level().getBlockState(pos));
                    var st = level().getBlockState(pos);
                    quad.onChargeObserved(action.slot(), st.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR)
                            ? st.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE) : 0, tick);
                }
            }
            case DETONATE -> {
                var pos = quadPos(action.slot());
                if (quadPlanTick >= 0) {
                    dev.rift.ai.RiftDiagnostics.LATENCY.record(dev.rift.ai.RiftLatency.Cat.ANCHOR_RESPONSE, 0, (int) (tick - quadPlanTick));
                    survival.noteStage(tick);
                    quadPlanTick = -1;
                }
                detonateAnchor(pos);
                quad.onDetonationObserved(action.slot(), pos != null
                        && !level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR), tick);
            }
            case ABORT -> {
                org.slf4j.LoggerFactory.getLogger("RIFT").info("Quad anchor aborted: {}", action.reason());
                quadCleanupAndReset(220);
            }
            default -> { }
        }
        if (quad != null && quad.state() == dev.rift.ai.RiftQuadAnchor.State.DONE) quadCleanupAndReset(220);
        else if (quad != null && quad.state() == dev.rift.ai.RiftQuadAnchor.State.ABORTED) quadCleanupAndReset(220);
    }

    /** Real Respawn Anchor item placement (same BlockItem.place path as obsidian/cobweb): vanilla placement rules, no direct setBlock. */
    private void placeAnchorItem(net.minecraft.core.BlockPos pos) {
        lookControl.setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        swing(InteractionHand.MAIN_HAND);
        var ctx = new net.minecraft.world.item.context.DirectionalPlaceContext(level(), pos,
                net.minecraft.core.Direction.DOWN, new ItemStack(Items.RESPAWN_ANCHOR), net.minecraft.core.Direction.UP);
        ((net.minecraft.world.item.BlockItem) Items.RESPAWN_ANCHOR).place(ctx);
    }

    private void detonateAnchor(net.minecraft.core.BlockPos pos) {
        if (pos == null || level().dimension() == net.minecraft.world.level.Level.NETHER) return;
        net.minecraft.world.level.block.state.BlockState state = level().getBlockState(pos);
        if (!state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR)
                || state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE) <= 0) return;

        // A wrong-dimension Respawn Anchor uses Minecraft's native bad-respawn-
        // point explosion damage type, full block interaction, and vanilla blast
        // damage/knockback. ExplosionInteraction.NONE was the reason the old
        // "detonation" only removed the block and dealt no damage or terrain damage.
        Vec3 center = Vec3.atCenterOf(pos);
        level().setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level().explode(this, level().damageSources().badRespawnPointExplosion(center),
                null, center, 5.0F, true, Level.ExplosionInteraction.BLOCK);
    }

    private void removeAnchor(net.minecraft.core.BlockPos pos) {
        if (pos != null && level().getBlockState(pos).is(
                net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR)) {
            level().setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        }
    }

    /** Evade projectiles whose predicted path passes close to the bot. */
    private void dodgeIncomingProjectile() {
        var incoming = level().getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(8.0),
                projectile -> projectile.isAlive() && projectile.getOwner() != this
                        && projectile.getDeltaMovement().lengthSqr() > 0.04 && hasLineOfSight(projectile));
        for (Projectile projectile : incoming) {
            Vec3 relative = projectile.position().subtract(position());
            Vec3 velocity = projectile.getDeltaMovement();
            double time = Math.max(0.0, Math.min(1.25,
                    -relative.dot(velocity) / velocity.lengthSqr()));
            Vec3 closest = relative.add(velocity.scale(time));
            // Ender pearls are handled by tickPearlCatch (catch or ambush), not dodged.
            if (isPearl(projectile)) continue;
            if (relative.lengthSqr() < 64.0 && closest.lengthSqr() < 2.25) {
                double cross = relative.x * velocity.z - relative.z * velocity.x;
                float side = cross >= 0.0 ? -1.0F : 1.0F;
                getMoveControl().strafe(-0.2F, side * 1.15F);
                if (onGround()) jumpControl.jump();
                setSprinting(true);
                return;
            }
        }
    }


    private static boolean isPearl(net.minecraft.world.entity.Entity e) {
        return e.getType().toString().toLowerCase(java.util.Locale.ROOT).contains("ender_pearl");
    }

    private boolean solidAt(double x, double y, double z) {
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(x, y, z);
        return !level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
    }

    /** A standable block near (x, z): solid floor, two air blocks above. Scans downward from refY + 3. */
    private net.minecraft.core.BlockPos findStandable(double x, double z, double refY) {
        int top = (int) Math.floor(refY) + 3;
        for (int y = top; y >= top - 10; y--) {
            if (solidAt(x, y - 1, z) && !solidAt(x, y, z) && !solidAt(x, y + 1, z))
                return net.minecraft.core.BlockPos.containing(x, y, z);
        }
        return null;
    }

    /**
     * Throw a REAL ender pearl (a ThrownEnderpearl entity). The vanilla pearl does the
     * teleport when it lands. The throw angle comes from RiftAerial.Pearl.solve (pearl
     * gravity and drag simulated), and the flight line is checked for blocks first.
     * Offensive: land behind a target 14-30 blocks away, then re-enter with the pearl combo.
     * Escape: when nearly dead with no apple left, pearl 18 blocks directly away.
     */
    private void usePearl() {
        if (level().isClientSide() || capturedPearlCharges <= 0 || pearlCooldown > 0
                || thrownPearlUuid != null || isPassenger() || isVehicle()
                || isInWater() || isInLava() || aerial.active() || healing) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        double d2 = distanceToSqr(enemy);
        boolean escape = getHealth() <= getMaxHealth() * 0.30F && goldenAppleCharges <= 0 && d2 < 100.0;
        boolean gapClose = !escape && d2 >= 196.0 && d2 <= 900.0;
        if (!escape && !gapClose) return;
        double gx, gz;
        if (escape) {
            Vec3 away = new Vec3(getX() - enemy.getX(), 0.0, getZ() - enemy.getZ());
            if (away.lengthSqr() < 0.01) away = new Vec3(1.0, 0.0, 0.0);
            away = away.normalize();
            gx = getX() + away.x * 18.0;
            gz = getZ() + away.z * 18.0;
        } else {
            double ex = -Math.sin(enemy.getYRot() * Math.PI / 180.0), ez = Math.cos(enemy.getYRot() * Math.PI / 180.0);
            gx = enemy.getX() - ex * 1.8;
            gz = enemy.getZ() - ez * 1.8;
        }
        net.minecraft.core.BlockPos ground = findStandable(gx, gz, escape ? getY() : enemy.getY());
        if (ground == null) { pearlCooldown = 40; return; }
        Vec3 eye = getEyePosition();
        double tx = ground.getX() + 0.5, ty = ground.getY() + 0.3, tz = ground.getZ() + 0.5;
        var th = RiftAerial.Pearl.solve(eye.x, eye.y, eye.z, tx, ty, tz);
        if (th == null || th.miss() > 1.5) { pearlCooldown = 40; return; }
        for (double[] pt : RiftAerial.Pearl.trajectory(eye.x, eye.y, eye.z, th.yaw(), th.pitch(), th.ticks())) {
            if (solidAt(pt[0], pt[1], pt[2])) { pearlCooldown = 40; return; }   // a wall is in the way
        }
        var pearl = net.minecraft.world.entity.EntityTypes.ENDER_PEARL.create(level(),
                net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        if (pearl == null) return;
        double yr = Math.toRadians(th.yaw()), pr = Math.toRadians(th.pitch());
        pearl.setOwner(this);
        pearl.setPos(eye.x, eye.y, eye.z);
        pearl.shoot(-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr),
                (float) RiftAerial.Pearl.SPEED, 0.0F);
        if (!level().addFreshEntity(pearl)) return;
        setYRot((float) th.yaw());
        setYHeadRot((float) th.yaw());
        setXRot((float) th.pitch());
        swing(InteractionHand.MAIN_HAND);
        capturedPearlCharges--;
        pearlCooldown = 120;
        thrownPearlUuid = pearl.getUUID();
        pearlThrowFrom = position();
        pearlWatchTicks = Math.max(40, th.ticks() + 30);
        pearlWasOffensive = gapClose;
    }

    /** Watch RIFT's own pearl: when it is gone and RIFT moved, the vanilla teleport happened. */
    private void watchOwnPearl() {
        if (thrownPearlUuid == null) return;
        var e = level().getEntity(thrownPearlUuid);
        boolean gone = e == null || !e.isAlive();
        if (gone && pearlThrowFrom != null && position().distanceToSqr(pearlThrowFrom) > 16.0
                && pearlWasOffensive) {
            pearlComboTicks = 10;
            pearlComboDirection = getRandom().nextBoolean() ? 1.0F : -1.0F;
            setSprinting(true);
        }
        if (gone || --pearlWatchTicks <= 0) thrownPearlUuid = null;
    }

    /**
     * Pearl catch. Only the TARGET's pearls are touched (never the owner's).
     * Catch: a pearl that passes within 3 blocks is plucked out of the air, so the
     * thrower gets no teleport and RIFT keeps the pearl. Ambush: a pearl that will land
     * 2.5-14 blocks away makes RIFT move to the landing spot and hit him on arrival.
     */
    /** Destroying an enemy ender pearl and keeping it is not a vanilla interaction, so it is off by default (RiftFairnessAuditTest checks the guard). */
    private static final boolean UNVANILLA_PEARL_CATCH = Boolean.getBoolean("rift.unvanillaPearlCatch");

    private void tickPearlCatch() {
        if (level().isClientSide()) return;
        if (pearlCatchCooldown > 0) pearlCatchCooldown--;
        watchOwnPearl();
        if (ambushTicks > 0) tickAmbush();
        if (trackedPearl != null) {
            var e = level().getEntity(trackedPearl);
            if (e == null || !e.isAlive()) trackedPearl = null;
            else if (UNVANILLA_PEARL_CATCH && e.distanceToSqr(this) <= 9.0) {
                // NOT VANILLA: deleting the opponent's pearl and keeping it has no vanilla equivalent. OFF unless -Drift.unvanillaPearlCatch=true.
                e.discard();
                capturedPearlCharges = Math.min(Math.max(6, dev.rift.ai.RiftSupplies.DEFAULT_PEARLS), capturedPearlCharges + 1);
                trackedPearl = null;
                ambushTicks = 0;
                ambushPoint = null;
                pearlCatchCooldown = 20;
                playSound(SoundEvents.ENDERMAN_TELEPORT, 0.6F, 1.6F);
            }
        }
        if (tickCount % 2 != 0 || trackedPearl != null) return;
        var enemy = getTarget();
        if (enemy == null || !enemy.isAlive()) return;
        var pearls = level().getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(48.0),
                pr -> pr.isAlive() && pr.getOwner() == enemy && isPearl(pr) && hasLineOfSight(pr));   // only pearls RIFT can actually see
        for (Projectile pr : pearls) {
            Vec3 v = pr.getDeltaMovement(), p = pr.position();
            double[] land = RiftAerial.Pearl.landing(p.x, p.y, p.z, v.x, v.y, v.z, this::solidAt, 200);
            if (land == null) continue;
            trackedPearl = pr.getUUID();
            var plan = RiftAerial.catchPlan(getX(), getZ(), land[0], land[2]);
            if (plan == RiftAerial.CatchPlan.AMBUSH && ambushTicks <= 0 && pearlCatchCooldown <= 0) {
                ambushPoint = new Vec3(land[0], land[1], land[2]);
                ambushTicks = (int) land[3] + 25;
            }
            break;
        }
    }

    private void tickAmbush() {
        ambushTicks--;
        var enemy = getTarget();
        if (ambushPoint == null || enemy == null || !enemy.isAlive() || aerial.active()) {
            ambushTicks = 0;
            ambushPoint = null;
            return;
        }
        // Stand just off the landing point; do not walk onto it.
        if (position().distanceTo(ambushPoint) > 2.8) {
            getNavigation().moveTo(ambushPoint.x, ambushPoint.y, ambushPoint.z, 1.25);
            setSprinting(true);
        } else {
            getNavigation().stop();
        }
        lookControl.setLookAt(ambushPoint.x, ambushPoint.y + 1.0, ambushPoint.z);
        // The moment he arrives, hit him.
        if (enemy.position().distanceTo(ambushPoint) < 3.0 && distanceToSqr(enemy) <= 9.0
                && level() instanceof net.minecraft.server.level.ServerLevel server) {
            performAnimatedComboHit(server, enemy);
            ambushTicks = 0;
            ambushPoint = null;
            pearlCatchCooldown = 40;
        }
    }

    /**
     * Follow a successful pearl reposition with a short, adaptive re-entry:
     * close distance while alternating the approach angle so the first sword
     * exchange is not a predictable straight-line rush. Normal attack timing
     * and damage remain controlled by Minecraft's combat system.
     */
    private void tickPearlCombo() {
        var enemy = getTarget();
        if (pearlComboTicks <= 0 || enemy == null || !enemy.isAlive()) return;
        pearlComboTicks--;
        Vec3 toEnemy = enemy.position().subtract(position());
        Vec3 horizontal = new Vec3(toEnemy.x, 0.0, toEnemy.z);
        if (horizontal.lengthSqr() < 0.01) return;
        Vec3 forward = horizontal.normalize();
        Vec3 lateral = new Vec3(-forward.z, 0.0, forward.x).scale(pearlComboDirection);
        double speed = pearlComboTicks > 5 ? 0.30 : 0.18;
        // Real input only: ask the vanilla move control to walk (sprinting) toward a point ahead and to the side.
        double reachAhead = speed > 0.25 ? 3.0 : 1.5;
        Vec3 pearlGoal = position().add(forward.scale(reachAhead)).add(lateral.scale(0.8));
        getMoveControl().setWantedPosition(pearlGoal.x, pearlGoal.y, pearlGoal.z, 1.0);
        setSprinting(true);
        lookControl.setLookAt(enemy, 40.0F, 30.0F);
        if (pearlComboTicks == 5) pearlComboDirection = -pearlComboDirection;
    }

    /** Find a nearby water block to extinguish fire damage. */
    private net.minecraft.core.BlockPos findNearbyWater() {
        net.minecraft.core.BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        net.minecraft.core.BlockPos origin = blockPosition();
        for (int dx = -8; dx <= 8; dx++) for (int dy = -4; dy <= 4; dy++) for (int dz = -8; dz <= 8; dz++) {
            net.minecraft.core.BlockPos pos = origin.offset(dx, dy, dz);
            if (level().getBlockState(pos).getFluidState().is(net.minecraft.tags.FluidTags.WATER)
                    && level().getBlockState(pos.above()).isAir()) {
                double distance = pos.distToCenterSqr(position());
                if (distance < bestDistance) { best = pos; bestDistance = distance; }
            }
        }
        return best;
    }

    private final class AdaptiveFightGoal extends MeleeAttackGoal {
        private int decisionTicks;
        // Short-lived opponent model: remember repeated shield and jump habits
        // for the current target, then let the weapon selector counter those habits.
        private UUID observedTarget;
        private OpponentProfile opponentProfile;
        private int shieldMemoryTicks;
        private int aerialMemoryTicks;
        private int targetJumpCount;
        private boolean previousTargetAirborne;
        // Short-term W/S-tap recognition from the opponent's radial movement.
        private int forwardBursts;
        private int backwardBursts;
        private int lastRadialDirection;
        // Learn the opponent's swing rhythm and pre-raise the shield against
        // repeated, timed attacks instead of reacting only after the swing begins.
        private boolean previousEnemySwing;
        private int lastEnemySwingTick = -100;
        private int enemySwingInterval = 10;
        private int enemySwingSamples;
        // Recognize repeated close-range attack strings and their approach style.
        private int enemyComboAttacks;
        private int enemyComboPressureTicks;
        private int enemyComboSprintAttacks;
        private int enemyComboAerialAttacks;
        private int maceSlamCooldown;
        private int crystalEvadeTicks;
        private UUID lastCountedCrystal;
        private int phase;
        private int phaseTicks;
        private int sprintReset;
        private float strafe = 1.0F;
        // Measure close-range exchange progress over short windows. This is
        // deliberately conservative: health loss is observable, but a blocked
        // or out-of-range swing is not directly exposed as a reliable hit event.
        private int exchangeTicks;
        private int noProgressWindows;
        private float exchangeHealthSnapshot = 20.0F;

        AdaptiveFightGoal() { super(RiftCombatBot.this, 1.0, true); }

        @Override public void tick() {
            super.tick();
            var enemy = getTarget();
            updateStrategyTrial(enemy);
            if (aerial.active() || ambushTicks > 0) return;   // aerial dive / pearl ambush own the movement
            if (enemy == null || !enemy.isAlive()) { setSprinting(false); return; }
            double distance = distanceToSqr(enemy);
            if (maceSlamCooldown > 0) maceSlamCooldown--;
            lookControl.setLookAt(enemy, 35.0F, 35.0F);

            boolean enemySwinging = enemy.getAttackAnim(0.0F) > 0.55F;
            if (enemyComboPressureTicks > 0) enemyComboPressureTicks--;
            if (enemySwinging && !previousEnemySwing) {
                int interval = tickCount - lastEnemySwingTick;
                if (lastEnemySwingTick >= 0 && interval >= 5 && interval <= 40) {
                    enemySwingInterval = enemySwingSamples == 0 ? interval
                            : (enemySwingInterval * 2 + interval) / 3;
                    enemySwingSamples = Math.min(5, enemySwingSamples + 1);
                }
                // A close attack string is a sequence of real observed swing
                // animations, not guessed damage events. Track whether it relies
                // on sprint entries or aerial hits so RIFT can vary its counter.
                if (distance < 25.0 && hasLineOfSight(enemy)) {
                    if (interval >= 5 && interval <= 18)
                        enemyComboAttacks = Math.min(6, enemyComboAttacks + 1);
                    else enemyComboAttacks = 1;
                    if (enemy.isSprinting())
                        enemyComboSprintAttacks = Math.min(6, enemyComboSprintAttacks + 1);
                    if (!enemy.onGround())
                        enemyComboAerialAttacks = Math.min(6, enemyComboAerialAttacks + 1);
                    if (enemyComboAttacks >= 3) enemyComboPressureTicks = 12;
                } else {
                    enemyComboAttacks = 0;
                    enemyComboSprintAttacks = Math.max(0, enemyComboSprintAttacks - 1);
                    enemyComboAerialAttacks = Math.max(0, enemyComboAerialAttacks - 1);
                }
                lastEnemySwingTick = tickCount;
            }
            previousEnemySwing = enemySwinging;
            int ticksSinceEnemySwing = tickCount - lastEnemySwingTick;
            boolean predictedEnemySwing = enemySwingSamples >= 2
                    && ticksSinceEnemySwing >= enemySwingInterval - 2
                    && ticksSinceEnemySwing <= enemySwingInterval + 1;

            // Learn from actual exchange outcomes. If RIFT stays close and has
            // line of sight but the opponent's health does not fall across two
            // 20-tick windows, abandon the current angle and try a different
            // lateral/approach phase. A health decrease clears the failure count.
            if (distance < 25.0 && hasLineOfSight(enemy)) {
                if (++exchangeTicks >= 20) {
                    if (enemy.getHealth() < exchangeHealthSnapshot - 0.25F) {
                        noProgressWindows = 0;
                    } else {
                        noProgressWindows = Math.min(4, noProgressWindows + 1);
                    }
                    exchangeHealthSnapshot = enemy.getHealth();
                    exchangeTicks = 0;
                }
            } else {
                exchangeTicks = 0;
                exchangeHealthSnapshot = enemy.getHealth();
                if (distance >= 36.0) noProgressWindows = Math.max(0, noProgressWindows - 1);
            }

            // Learn the current opponent's repeated habits instead of reacting only
            // to a single frame. The model resets when RIFT changes targets.
            UUID targetId = enemy.getUUID();
            if (!targetId.equals(observedTarget)) {
                observedTarget = targetId;
                opponentProfile = OPPONENT_MEMORY.computeIfAbsent(targetId, ignored -> new OpponentProfile());
                if (targetId.equals(rememberedOpponentUuid) && rememberedOpponentProfile != null) {
                    copyOpponentProfile(rememberedOpponentProfile, opponentProfile);
                }
                rememberedOpponentUuid = targetId;
                rememberedOpponentProfile = opponentProfile; currentOpponent = opponentProfile;
                shieldMemoryTicks = 0;
                aerialMemoryTicks = 0;
                targetJumpCount = 0;
                previousTargetAirborne = false;
                previousEnemySwing = false;
                lastEnemySwingTick = -100;
                enemySwingInterval = 10;
                enemySwingSamples = 0;
                enemyComboAttacks = 0;
                enemyComboPressureTicks = 0;
                enemyComboSprintAttacks = 0;
                enemyComboAerialAttacks = 0;
                exchangeTicks = 0;
                noProgressWindows = 0;
                exchangeHealthSnapshot = enemy.getHealth();
            }
            // Read equipment changes and survival resources as part of the opponent model.
            if (opponentProfile != null) {
                rememberedOpponentProfile = opponentProfile; currentOpponent = opponentProfile;
                int armor = enemy.getArmorValue();
                if (opponentProfile.lastArmor >= 0 && armor != opponentProfile.lastArmor)
                    opponentProfile.armorChanges = Math.min(100, opponentProfile.armorChanges + 1);
                opponentProfile.lastArmor = armor;
                boolean hasTotem = enemy.getMainHandItem().is(Items.TOTEM_OF_UNDYING)
                        || enemy.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
                if (hasTotem) opponentProfile.totemHeldTicks = Math.min(200, opponentProfile.totemHeldTicks + 1);
                else opponentProfile.totemHeldTicks = Math.max(0, opponentProfile.totemHeldTicks - 1);
                // A totem restores the victim from its lethal-health state.
                // Detect the recovery edge rather than counting the approach to 1 HP.
                float observedHealth = enemy.getHealth();
                if (enemy.isAlive() && opponentProfile.lastHealth <= 1.0F
                        && observedHealth > 1.0F && opponentProfile.totemHeldTicks > 0) {
                    opponentProfile.totemPops = Math.min(20, opponentProfile.totemPops + 1);
                    // A popped totem is a strong signal to avoid wasting a
                    // committed burst; force a brief spacing/reset decision.
                    noProgressWindows = Math.max(noProgressWindows, 1);
                    phaseTicks = Math.max(phaseTicks, 8);
                }
                opponentProfile.lastHealth = observedHealth;
            }
            // Recognize repeated forward/backward pressure changes (W/S taps).
            Vec3 enemyToBot = position().subtract(enemy.position());
            Vec3 horizontalEnemyToBot = new Vec3(enemyToBot.x, 0.0, enemyToBot.z);
            int radialDirection = 0;
            if (horizontalEnemyToBot.lengthSqr() > 0.01) {
                double radialVelocity = motionOf(enemy).dot(horizontalEnemyToBot.normalize());
                if (radialVelocity > 0.065) radialDirection = 1;
                else if (radialVelocity < -0.065) radialDirection = -1;
            }
            if (radialDirection != 0 && lastRadialDirection != 0
                    && radialDirection != lastRadialDirection) {
                if (radialDirection > 0) forwardBursts = Math.min(12, forwardBursts + 1);
                else backwardBursts = Math.min(12, backwardBursts + 1);
            }
            if (radialDirection != 0) lastRadialDirection = radialDirection;
            if (tickCount % 30 == 0) {
                forwardBursts = Math.max(0, forwardBursts - 1);
                backwardBursts = Math.max(0, backwardBursts - 1);
            }

            // Learn lateral movement and sprint-reset habits from actual movement.
            if (opponentProfile != null) {
                double dx = enemy.getX() - opponentProfile.lastX;
                double dz = enemy.getZ() - opponentProfile.lastZ;
                if (opponentProfile.hasPosition && dx * dx + dz * dz > 0.0004) {
                    Vec3 towardBot = position().subtract(enemy.position());
                    double cross = towardBot.x * dz - towardBot.z * dx;
                    if (cross > 0.0) opponentProfile.leftStrafes = Math.min(100, opponentProfile.leftStrafes + 1);
                    else if (cross < 0.0) opponentProfile.rightStrafes = Math.min(100, opponentProfile.rightStrafes + 1);
                }
                opponentProfile.lastX = enemy.getX();
                opponentProfile.lastZ = enemy.getZ();
                opponentProfile.hasPosition = true;
                if (enemy.isSprinting() && !opponentProfile.wasSprinting)
                    opponentProfile.sprintStarts = Math.min(100, opponentProfile.sprintStarts + 1);
                if (!enemy.isSprinting() && opponentProfile.wasSprinting)
                    opponentProfile.sprintStops = Math.min(100, opponentProfile.sprintStops + 1);
                opponentProfile.wasSprinting = enemy.isSprinting();

                String weapon = enemy.getMainHandItem().getItem().toString();
                if (!weapon.equals(opponentProfile.lastWeapon)) {
                    if (!opponentProfile.lastWeapon.isEmpty())
                        opponentProfile.weaponSwitches = Math.min(100, opponentProfile.weaponSwitches + 1);
                    // Count a mace being equipped, not every tick it remains held.
                    if (enemy.getMainHandItem().is(Items.MACE))
                        opponentProfile.maceSightings = Math.min(100, opponentProfile.maceSightings + 1);
                    opponentProfile.lastWeapon = weapon;
                }
            }
            if (enemy.isBlocking()) shieldMemoryTicks = Math.min(60, shieldMemoryTicks + 3);
            else shieldMemoryTicks = Math.max(0, shieldMemoryTicks - 1);
            boolean targetAirborne = !enemy.onGround();
            if (targetAirborne && !previousTargetAirborne) {
                targetJumpCount = Math.min(12, targetJumpCount + 1);
                aerialMemoryTicks = Math.min(50, aerialMemoryTicks + 8);
            }
            previousTargetAirborne = targetAirborne;
            if (aerialMemoryTicks > 0) aerialMemoryTicks--;

            // Crystal and charged-anchor awareness: leave the blast zone instead of
            // trying to trade hits while an explosive is armed nearby.
            boolean explosiveDanger = evadeExplosiveThreats();
            if (explosiveDanger) {
                setSprinting(true);
                getNavigation().stop();
                return;
            }

            // Do not cancel a golden-apple use to attack.
            if (healing) { setSprinting(false); getNavigation().stop(); return; }

            // Low-health survival decision: if no apple is currently available,
            // create space instead of repeatedly trading while one hit from death.
            // Re-enter once health recovers or the opponent is no longer close.
            if (getHealth() <= getMaxHealth() * 0.15F && goldenAppleCharges <= 0
                    && healCooldown > 0 && distance < 36.0 && enemy.isAlive()) {
                Vec3 away = position().subtract(enemy.position());
                away = new Vec3(away.x, 0.0, away.z);
                if (away.lengthSqr() < 0.01) away = new Vec3(1.0, 0.0, 0.0);
                away = away.normalize();
                Vec3 escape = position().add(away.scale(7.0));
                setSprinting(true);
                getNavigation().moveTo(escape.x, escape.y, escape.z, 1.0);
                getMoveControl().strafe(-0.55F, strafe * 0.8F);
                return;
            }

            // Raise the offhand shield briefly when a nearby opponent begins a swing.
            if (isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND) {
                if (--shieldBlockTicks <= 0) {
                    stopUsingItem();
                    if (shieldTemporarilyEquipped && totemLoadoutEnabled()) {
                        equipTotemFromReserve();
                        shieldTemporarilyEquipped = false;
                    }
                } else { setSprinting(false); return; }
            }
            boolean shouldBlock = totemLockTicks <= 0 && distance < 16.0
                    && (enemySwinging || (predictedEnemySwing
                    && !enemy.getMainHandItem().is(Items.MACE))
                    || (enemyComboPressureTicks > 0 && !enemy.getMainHandItem().is(Items.MACE)
                    && ticksSinceEnemySwing >= enemySwingInterval - 1));
            if (!isUsingItem() && shouldBlock
                    && (getOffhandItem().is(Items.SHIELD)
                    || (totemLoadoutEnabled() && getOffhandItem().is(Items.TOTEM_OF_UNDYING)))) {
                if (getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
                    setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                    shieldTemporarilyEquipped = true;
                }
                shieldBlockTicks = predictedEnemySwing ? 4 : 5 + getRandom().nextInt(4);
                startUsingItem(InteractionHand.OFF_HAND);
                setSprinting(false);
                return;
            }

            boolean shield = enemy.isBlocking();
            // Break a learned combo's line: sprint-heavy strings get a sharper
            // lateral angle; aerial strings get a grounded sidestep rather than
            // jumping into the opponent's next hit.
            if (enemyComboPressureTicks > 0 && distance < 25.0) {
                Vec3 enemyMotion = motionOf(enemy);
                double cross = enemyMotion.x * (getZ() - enemy.getZ())
                        - enemyMotion.z * (getX() - enemy.getX());
                if (Math.abs(cross) > 0.015) strafe = cross > 0.0 ? -1.0F : 1.0F;
                if (enemyComboSprintAttacks >= 2) {
                    sprintReset = Math.max(sprintReset, 2);
                    phase = 1;
                    phaseTicks = Math.max(phaseTicks, 5);
                }
                if (enemyComboAerialAttacks >= 2) {
                    jumpResetCooldown = Math.max(jumpResetCooldown, 3);
                    phase = 2;
                    phaseTicks = Math.max(phaseTicks, 4);
                }
            }
            // Mirror a predictable strafe rather than following directly behind it.
            if (opponentProfile != null) {
                int left = opponentProfile.leftStrafes;
                int right = opponentProfile.rightStrafes;
                if (left > right + 4) strafe = -1.0F;
                else if (right > left + 4) strafe = 1.0F;
                // Frequent sprint resets call for shorter, less telegraphed sprint bursts.
                if (opponentProfile.sprintStops > 5 && opponentProfile.sprintStops > opponentProfile.sprintStarts)
                    sprintReset = Math.max(sprintReset, 1 + getRandom().nextInt(3));
            }
            if ("auto".equals(style)) {
                // If the opponent repeatedly taps backward to escape, cut off the
                // retreat line rather than chasing their current position.
                if (backwardBursts >= 3 && distance > 9.0 && distance < 144.0) {
                    Vec3 retreatMotion = motionOf(enemy);
                    double intercept = Math.min(5.0, Math.sqrt(distance) * 0.45);
                    getNavigation().moveTo(
                            enemy.getX() + Math.max(-1.8, Math.min(1.8, retreatMotion.x * intercept)),
                            enemy.getY(),
                            enemy.getZ() + Math.max(-1.8, Math.min(1.8, retreatMotion.z * intercept)),
                            1.65);
                    setSprinting(true);
                }
                // Combine live reads with remembered habits: a target that repeatedly
                // raises a shield can still draw the axe just after lowering it, while
                // frequent jumpers get anticipated with the mace.
                boolean shieldHabit = shield || shieldMemoryTicks >= 12;
                boolean aerialOpening = distance < 64.0
                        && (motionOf(enemy).y < -0.15 || enemy.getY() > getY() + 1.25);
                boolean jumpHabit = aerialMemoryTicks >= 8 || (targetJumpCount >= 3 && targetAirborne);
                boolean armorNearBreak = hasNearlyBrokenArmor(enemy);
                boolean armoredTarget = enemy.getArmorValue() >= 15 && !armorNearBreak;
                boolean finishingWindow = enemy.getHealth() <= enemy.getMaxHealth() * 0.35F;
                boolean maceThreat = opponentProfile != null && opponentProfile.maceSightings >= 3;
                boolean opponentHasTotem = opponentProfile != null
                        && (opponentProfile.totemHeldTicks > 0 || opponentProfile.totemPops > 0);
                boolean enemyHasPearl = hasPlayerItem(enemy, Items.ENDER_PEARL);
                boolean enemyHasGapple = hasPlayerItem(enemy, Items.GOLDEN_APPLE);
                boolean enemyHasCrystals = hasPlayerItem(enemy, Items.END_CRYSTAL);
                boolean enemyHasAnchorKit = hasPlayerItem(enemy, Items.RESPAWN_ANCHOR)
                        && hasPlayerItem(enemy, Items.GLOWSTONE);
                if (enemyHasPearl && distance > 36.0 && distance < 225.0) {
                    // A player with pearls can escape or flank; keep moving off-axis
                    // instead of offering a stationary, predictable chase line.
                    strafe = getRandom().nextBoolean() ? 1.0F : -1.0F;
                }
                if ((enemyHasCrystals || enemyHasAnchorKit) && distance < 64.0) {
                    // Explosive kits demand constant lateral movement while RIFT
                    // watches for an actual placed crystal or charged anchor.
                    strafe = getRandom().nextBoolean() ? 1.0F : -1.0F;
                }
                boolean enemyEatingGoldenApple = enemy.isUsingItem()
                        && enemy.getUseItem().is(Items.GOLDEN_APPLE);
                if ((enemyEatingGoldenApple || (enemyHasGapple
                        && enemy.getHealth() < enemy.getMaxHealth() * 0.70F))
                        && distance < 64.0) {
                    // Punish the healing window: close the gap and vary the entry
                    // angle instead of allowing a free golden-apple reset.
                    setSprinting(true);
                    strafe = getRandom().nextBoolean() ? 1.0F : -1.0F;
                    phaseTicks = Math.max(phaseTicks, 5);
                }
                // Opponents repeatedly swapping armor are likely changing combat sets;
                // keep the weapon choice responsive instead of locking into a long phase.
                if (opponentProfile != null && opponentProfile.armorChanges > 3)
                    decisionTicks = Math.min(decisionTicks, 1);
                if (opponentHasTotem && distance < 36.0) {
                    // A totem user is harder to finish in one burst: keep moving and
                    // avoid predictable stationary swings while maintaining pressure.
                    strafe = getRandom().nextBoolean() ? 1.0F : -1.0F;
                }
                ItemStack counterWeapon = shieldHabit ? new ItemStack(Items.NETHERITE_AXE)
                        : (aerialOpening || jumpHabit || armoredTarget) && !finishingWindow
                        ? createBreachMace() : new ItemStack(Items.NETHERITE_SWORD);
                // Against a repeatedly observed mace user, favor lateral movement and
                // avoid jumping into their falling-attack window.
                if (maceThreat && distance < 25.0 && motionOf(enemy).y < -0.05) {
                    // A known mace user is descending inside close range: break
                    // the vertical trade with a fast lateral escape, not a jump.
                    Vec3 away = position().subtract(enemy.position());
                    away = new Vec3(away.x, 0.0, away.z);
                    if (away.lengthSqr() < 0.001) away = new Vec3(1.0, 0.0, 0.0);
                    away = away.normalize();
                    double sideSign = getRandom().nextBoolean() ? 1.0 : -1.0;
                    Vec3 side = new Vec3(-away.z * sideSign, 0.0, away.x * sideSign);
                    getNavigation().stop();
                    Vec3 sidestep = position().add(side.scale(2.5)).add(away.scale(0.8));
                    getMoveControl().setWantedPosition(sidestep.x, getY(), sidestep.z, 1.0);   // real input, no velocity write
                    setSprinting(false);
                    return;
                }
                setBaseWeapon(counterWeapon.is(Items.NETHERITE_AXE) ? Weapon.AXE
                        : counterWeapon.is(Items.MACE) ? Weapon.MACE : Weapon.SWORD);
            }
            boolean axe = getMainHandItem().is(Items.NETHERITE_AXE);
            boolean mace = getMainHandItem().is(Items.MACE);
            boolean hurt = getHealth() < getMaxHealth() * Math.min(0.65F, 0.4F * activeGenome.defenseBias());
            // Keep the base attack attribute at the normal vanilla value.
            // Weapon damage and enchantments come from the equipped item instead.

            if (--decisionTicks <= 0) {
                // Hold each movement choice long enough to look intentional.
                // Rapid phase flips were making RIFT jitter and run side-to-side.
                decisionTicks = 8 + getRandom().nextInt(7);
                phaseTicks = 8 + getRandom().nextInt(8);
                if (getRandom().nextInt(5) == 0) strafe = -strafe;
                // RIFT does not panic-disengage when hurt: he keeps pressure on
                // the opponent and changes angles instead of backing away.
                if (axe && shield) phase = getRandom().nextInt(3) == 0 ? 2 : 0;
                else if (mace) phase = getRandom().nextInt(4) == 0 ? 3 : getRandom().nextInt(3);
                else phase = getRandom().nextInt(4);
                // Repeated no-progress exchanges trigger a deliberate tactical
                // switch: change the strafe side and use a wider/angled entry.
                if (noProgressWindows >= 2) {
                    strafe = -strafe;
                    phase = getRandom().nextBoolean() ? 1 : 2;
                    phaseTicks = 10 + getRandom().nextInt(6);
                    noProgressWindows = 0;
                }
                if (distance > 4.0 && distance < 225.0
                        && getRandom().nextFloat() < Math.min(0.9F, 0.25F * activeGenome.aggression())) {
                    setSprinting(true);
                    sprintReset = 0;
                } else if (getRandom().nextBoolean()) {
                    sprintReset = 2 + getRandom().nextInt(4);
                }
            }

            if (sprintReset > 0) { sprintReset--; setSprinting(false); }
            else if (distance > 4.0 && distance < 225.0) setSprinting(true);

            if (phaseTicks > 0 && distance > 2.0 && distance < 100.0) {
                phaseTicks--;
                float forward = switch (phase) {
                    case 0 -> 1.0F;
                    case 1 -> 0.45F;
                    case 2 -> 0.15F;
                    case 3 -> 0.75F;
                    default -> 0.7F;
                };
                float side = switch (phase) {
                    case 0 -> strafe * activeGenome.strafeScale() * (axe && shield ? 0.08F : 0.22F);
                    case 1, 3 -> strafe * activeGenome.strafeScale() * (mace ? 0.32F : 0.42F);
                    case 2 -> -strafe * activeGenome.strafeScale() * 0.48F;
                    default -> strafe * activeGenome.strafeScale() * 0.5F;
                };
                if (hurt) side *= activeGenome.defenseBias();
                float safeForward = forward;
                float safeSide = side;
                double yaw = getYRot() * Math.PI / 180.0;
                Vec3 forwardVector = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw)).scale(forward);
                Vec3 sideVector = new Vec3(-Math.sin(yaw + Math.PI / 2.0), 0.0,
                        Math.cos(yaw + Math.PI / 2.0)).scale(side);
                if (forward > 0.1F && !hasGroundSupport(forwardVector)) safeForward = 0.0F;
                if (Math.abs(side) > 0.1F && !hasGroundSupport(sideVector)) safeSide = 0.0F;
                // Let path navigation handle the approach. Repeated STRAFE
                // commands at medium range fought the path controller and made
                // RIFT wobble/side-step instead of walking naturally.
                // Only use a small, deliberate orbit once inside melee range.
                if (distance <= 9.0) {
                    getNavigation().stop();
                    getMoveControl().strafe(Math.min(0.35F, safeForward),
                            Math.max(-0.30F, Math.min(0.30F, safeSide)));
                }
            }

            // Jump-reset timing: hop as a combo is about to reconnect, then sprint
            // back in. This varies the reset timing so it is not a fixed macro.
            boolean enemyMaceDropThreat = opponentProfile != null
                    && opponentProfile.maceSightings >= 3
                    && enemy.getMainHandItem().is(Items.MACE)
                    && motionOf(enemy).y < -0.05;
            // Set up a real falling mace hit against grounded, armored targets.
            // The lead vector accounts for their current movement so the jump is
            // aimed at where they are going, not where they were.
            if (mace && maceSlamCooldown == 0 && onGround() && enemy.onGround()
                    && enemy.getArmorValue() >= 12 && !enemy.isBlocking()
                    && !enemyMaceDropThreat && !enemy.getMainHandItem().is(Items.MACE)
                    && distance > 9.0 && distance < 36.0
                    && level().getBlockState(blockPosition().above(2)).isAir()
                    && getRandom().nextFloat() < activeGenome.jumpChance()) {
                Vec3 predictedTarget = enemy.position().add(motionOf(enemy).scale(3.0));
                Vec3 toward = predictedTarget.subtract(position());
                toward = new Vec3(toward.x, 0.0, toward.z);
                if (toward.lengthSqr() > 0.01) {
                    toward = toward.normalize();
                    // Real input: sprint toward the predicted position and use the vanilla jump control (no velocity write).
                    getMoveControl().setWantedPosition(predictedTarget.x, getY(), predictedTarget.z, 1.0);
                    if (onGround()) getJumpControl().jump();
                    setSprinting(true);
                    maceSlamCooldown = 50;
                    jumpResetCooldown = Math.max(jumpResetCooldown, 8);
                }
            }
            boolean usefulJumpWindow = !enemy.onGround()
                    || enemy.getY() > getY() + 0.65
                    || (enemyComboPressureTicks > 0 && distance > 9.0 && distance < 30.0)
                    || (distance > 16.0 && distance < 30.0
                    && getRandom().nextFloat() < activeGenome.jumpChance());
            if (jumpResetCooldown == 0 && critActionCooldown == 0 && onGround() && !enemyMaceDropThreat
                    && distance < 49.0 && usefulJumpWindow) {
                jumpControl.jump();
                // Longer recovery prevents repeated bunny-hops and two-block
                // vertical spikes while retaining occasional real jump resets.
                jumpResetCooldown = 14 + getRandom().nextInt(9);
            }
            // Short randomized hit strings: sprint-in, lateral hit angle, then a
            // quick re-engage. Vanilla attack cooldown still governs actual hit rate.
            if (comboCooldown == 0 && distance < 16.0 && phaseTicks > 0) {
                comboStage = (comboStage + 1) % 3;
                comboCooldown = Math.max(2, Math.round((3 + getRandom().nextInt(3)) / activeGenome.comboTempo()));
                if (comboStage == 0) setSprinting(true);
                else if (comboStage == 1) getMoveControl().strafe(0.35F, strafe);
                else getMoveControl().strafe(1.0F, -strafe * 0.55F);
            }
            if (distance > 12.0 && getRandom().nextInt(7) == 0) {
                // Lead a moving target slightly so pursuit cuts off its path
                // instead of repeatedly aiming at the position it just left.
                Vec3 targetMotion = motionOf(enemy);
                double leadTicks = Math.min(activeGenome.predictionTicks(), Math.sqrt(distance) * 0.35);
                double leadX = Math.max(-1.5, Math.min(1.5, targetMotion.x * leadTicks));
                double leadZ = Math.max(-1.5, Math.min(1.5, targetMotion.z * leadTicks));
                getNavigation().moveTo(enemy.getX() + leadX, enemy.getY(),
                        enemy.getZ() + leadZ, 1.15 + activeGenome.aggression() * 0.2 + getRandom().nextDouble() * 0.25);
            }
        }

        private boolean evadeExplosiveThreats() {
            EndCrystal crystal = level().getEntitiesOfClass(EndCrystal.class,
                    getBoundingBox().inflate(10.0), e -> e.isAlive()
                            && (activeCrystalUuid == null || !e.getUUID().equals(activeCrystalUuid)))
                    .stream().min(java.util.Comparator.comparingDouble(RiftCombatBot.this::distanceToSqr))
                    .orElse(null);
            net.minecraft.core.BlockPos chargedAnchor = null;
            if (anchorStage == 0) {
                net.minecraft.core.BlockPos origin = blockPosition();
                for (int dx = -4; dx <= 4 && chargedAnchor == null; dx++)
                    for (int dy = -2; dy <= 2 && chargedAnchor == null; dy++)
                        for (int dz = -4; dz <= 4; dz++) {
                            net.minecraft.core.BlockPos pos = origin.offset(dx, dy, dz);
                            var state = level().getBlockState(pos);
                            if (state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR)
                                    && state.getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE) > 0
                                    && pos.distToCenterSqr(position()) < 56.25) {
                                chargedAnchor = pos;
                                break;
                            }
                        }
            }
            Vec3 threat = crystal != null ? crystal.position()
                    : chargedAnchor != null ? Vec3.atCenterOf(chargedAnchor) : null;
            if (threat == null) return false;
            Vec3 away = position().subtract(threat);
            away = new Vec3(away.x, 0.0, away.z);
            if (away.lengthSqr() < 0.001) away = new Vec3(1.0, 0.0, 0.0);
            away = away.normalize();
            Vec3 side = new Vec3(-away.z, 0.0, away.x).scale(strafe);
            Vec3 evadeGoal = position().add(away.scale(3.0)).add(side.scale(1.0));
            getMoveControl().setWantedPosition(evadeGoal.x, getY(), evadeGoal.z, 1.0);   // real input, no velocity write
            // Count each crystal once, not once per AI tick while it remains nearby.
            if (opponentProfile != null && crystal != null
                    && !crystal.getUUID().equals(lastCountedCrystal)) {
                opponentProfile.crystalThreats = Math.min(100, opponentProfile.crystalThreats + 1);
                lastCountedCrystal = crystal.getUUID();
            }
            crystalEvadeTicks = 6;
            return true;
        }

        @Override public void stop() { super.stop(); setSprinting(false); }
    }

    private static void copyOpponentProfile(OpponentProfile from, OpponentProfile to) {
        to.leftStrafes = from.leftStrafes;
        to.rightStrafes = from.rightStrafes;
        to.sprintStarts = from.sprintStarts;
        to.sprintStops = from.sprintStops;
        to.weaponSwitches = from.weaponSwitches;
        to.maceSightings = from.maceSightings;
        to.crystalThreats = from.crystalThreats;
        to.totemPops = from.totemPops;
        to.totemHeldTicks = from.totemHeldTicks;
        to.lastHealth = from.lastHealth;
        to.armorChanges = from.armorChanges;
        to.lastArmor = from.lastArmor;
        to.lastWeapon = from.lastWeapon;
        to.wasSprinting = from.wasSprinting;
        to.lastX = from.lastX;
        to.lastZ = from.lastZ;
        to.hasPosition = from.hasPosition;
    }

    @Override protected void addAdditionalSaveData(net.minecraft.world.level.storage.ValueOutput output) {
        super.addAdditionalSaveData(output);
        if (ownerUuid != null) output.store("RiftOwner", UUIDUtil.CODEC, ownerUuid);
        output.putString("RiftStyle", style);
        output.putInt("RiftGoldenAppleCharges", goldenAppleCharges);
        output.putInt("RiftTotemReserve", totemReserve);
        output.putInt("RiftGlowstoneReserve", glowstoneReserve);
        output.putInt("RiftWindCharges", supplies.count(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE));
        output.putInt("RiftTntCarts", supplies.count(dev.rift.ai.RiftSupplies.Item.TNT_MINECART));
        output.putInt("RiftObsidian", crystalCombo.obsidian());
        output.putInt("RiftCrystals", crystalCombo.crystals());
        output.putBoolean("RiftHelmetRefreshed", helmetRefreshed);
        output.putBoolean("RiftChestplateRefreshed", chestplateRefreshed);
        output.putBoolean("RiftLeggingsRefreshed", leggingsRefreshed);
        output.putBoolean("RiftBootsRefreshed", bootsRefreshed);
        output.putBoolean("RiftWeaponRefreshed", weaponRefreshed);
        output.putBoolean("RiftShieldRefreshed", shieldRefreshed);
        output.putBoolean("RiftEmergencyTotemPrepared", emergencyTotemPrepared);
        output.putBoolean("RiftEmergencyTotemSpent", emergencyTotemSpent);
        if (rememberedOpponentUuid != null && rememberedOpponentProfile != null) {
            OpponentProfile p = rememberedOpponentProfile;
            output.store("RiftRememberedOpponent", UUIDUtil.CODEC, rememberedOpponentUuid);
            output.putInt("RiftOppLeft", p.leftStrafes);
            output.putInt("RiftOppRight", p.rightStrafes);
            output.putInt("RiftOppSprintStarts", p.sprintStarts);
            output.putInt("RiftOppSprintStops", p.sprintStops);
            output.putInt("RiftOppWeaponSwitches", p.weaponSwitches);
            output.putInt("RiftOppMaceSightings", p.maceSightings);
            output.putInt("RiftOppCrystalThreats", p.crystalThreats);
            output.putInt("RiftOppTotemPops", p.totemPops);
            output.putInt("RiftOppTotemTicks", p.totemHeldTicks);
            output.putInt("RiftOppArmorChanges", p.armorChanges);
            output.putInt("RiftOppLastArmor", p.lastArmor);
            output.putFloat("RiftOppLastHealth", p.lastHealth);
            output.putString("RiftOppLastWeapon", p.lastWeapon);
            output.putBoolean("RiftOppWasSprinting", p.wasSprinting);
            output.putDouble("RiftOppLastX", p.lastX);
            output.putDouble("RiftOppLastZ", p.lastZ);
            output.putBoolean("RiftOppHasPosition", p.hasPosition);
        }
        // Keep a bounded roster so RIFT can recognize several returning opponents
        // after a world restart, not only the most recently targeted player.
        java.util.LinkedHashMap<UUID, OpponentProfile> savedProfiles = new java.util.LinkedHashMap<>();
        if (rememberedOpponentUuid != null && rememberedOpponentProfile != null)
            savedProfiles.put(rememberedOpponentUuid, rememberedOpponentProfile);
        OPPONENT_MEMORY.forEach((id, profile) -> {
            if (savedProfiles.size() < 12) savedProfiles.putIfAbsent(id, profile);
        });
        StringBuilder memory = new StringBuilder();
        savedProfiles.forEach((id, profile) -> {
            if (memory.length() > 0) memory.append(';');
            memory.append(id).append(',')
                    .append(profile.leftStrafes).append(',')
                    .append(profile.rightStrafes).append(',')
                    .append(profile.sprintStarts).append(',')
                    .append(profile.sprintStops).append(',')
                    .append(profile.weaponSwitches).append(',')
                    .append(profile.maceSightings).append(',')
                    .append(profile.crystalThreats).append(',')
                    .append(profile.totemPops).append(',')
                    .append(profile.totemHeldTicks).append(',')
                    .append(profile.lastHealth).append(',')
                    .append(profile.armorChanges).append(',')
                    .append(profile.lastArmor).append(',')
                    .append(profile.lastWeapon).append(',')
                    .append(profile.wasSprinting).append(',')
                    .append(profile.lastX).append(',')
                    .append(profile.lastZ).append(',')
                    .append(profile.hasPosition);
        });
        output.putString("RiftOpponentMemory", memory.toString());
    }

    @Override protected void readAdditionalSaveData(net.minecraft.world.level.storage.ValueInput input) {
        super.readAdditionalSaveData(input);
        ownerUuid = input.read("RiftOwner", UUIDUtil.CODEC).orElse(null);
        goldenAppleCharges = input.getIntOr("RiftGoldenAppleCharges", 2);
        totemReserve = input.getIntOr("RiftTotemReserve", dev.rift.ai.RiftSupplies.DEFAULT_TOTEMS);
        glowstoneReserve = input.getIntOr("RiftGlowstoneReserve", dev.rift.ai.RiftSupplies.DEFAULT_GLOWSTONE);
        supplies.set(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE, input.getIntOr("RiftWindCharges", dev.rift.ai.RiftSupplies.defaultFor(dev.rift.ai.RiftSupplies.Item.WIND_CHARGE)));
        supplies.set(dev.rift.ai.RiftSupplies.Item.TNT_MINECART, input.getIntOr("RiftTntCarts", dev.rift.ai.RiftSupplies.defaultFor(dev.rift.ai.RiftSupplies.Item.TNT_MINECART)));
        crystalCombo.refill(input.getIntOr("RiftObsidian", dev.rift.ai.RiftSupplies.DEFAULT_OBSIDIAN), input.getIntOr("RiftCrystals", dev.rift.ai.RiftSupplies.DEFAULT_CRYSTALS));
        helmetRefreshed = input.getBooleanOr("RiftHelmetRefreshed", false);
        chestplateRefreshed = input.getBooleanOr("RiftChestplateRefreshed", false);
        leggingsRefreshed = input.getBooleanOr("RiftLeggingsRefreshed", false);
        bootsRefreshed = input.getBooleanOr("RiftBootsRefreshed", false);
        weaponRefreshed = input.getBooleanOr("RiftWeaponRefreshed", false);
        shieldRefreshed = input.getBooleanOr("RiftShieldRefreshed", false);
        emergencyTotemPrepared = input.getBooleanOr("RiftEmergencyTotemPrepared", false);
        emergencyTotemSpent = input.getBooleanOr("RiftEmergencyTotemSpent", false);
        rememberedOpponentUuid = input.read("RiftRememberedOpponent", UUIDUtil.CODEC).orElse(null);
        if (rememberedOpponentUuid != null) {
            OpponentProfile p = new OpponentProfile();
            p.leftStrafes = input.getIntOr("RiftOppLeft", 0);
            p.rightStrafes = input.getIntOr("RiftOppRight", 0);
            p.sprintStarts = input.getIntOr("RiftOppSprintStarts", 0);
            p.sprintStops = input.getIntOr("RiftOppSprintStops", 0);
            p.weaponSwitches = input.getIntOr("RiftOppWeaponSwitches", 0);
            p.maceSightings = input.getIntOr("RiftOppMaceSightings", 0);
            p.crystalThreats = input.getIntOr("RiftOppCrystalThreats", 0);
            p.totemPops = input.getIntOr("RiftOppTotemPops", 0);
            p.totemHeldTicks = input.getIntOr("RiftOppTotemTicks", 0);
            p.armorChanges = input.getIntOr("RiftOppArmorChanges", 0);
            p.lastArmor = input.getIntOr("RiftOppLastArmor", -1);
            p.lastHealth = input.getFloatOr("RiftOppLastHealth", 20.0F);
            p.lastWeapon = input.getStringOr("RiftOppLastWeapon", "");
            p.wasSprinting = input.getBooleanOr("RiftOppWasSprinting", false);
            p.lastX = input.getDoubleOr("RiftOppLastX", 0.0);
            p.lastZ = input.getDoubleOr("RiftOppLastZ", 0.0);
            p.hasPosition = input.getBooleanOr("RiftOppHasPosition", false);
            rememberedOpponentProfile = p;
            OPPONENT_MEMORY.put(rememberedOpponentUuid, p);
        }
        // Load the bounded opponent roster. Older saves without this field still
        // retain compatibility through the single-opponent fields above.
        String encodedMemory = input.getStringOr("RiftOpponentMemory", "");
        if (!encodedMemory.isEmpty()) {
            for (String record : encodedMemory.split(";")) {
                String[] fields = record.split(",", -1);
                if (fields.length != 18) continue;
                try {
                    UUID id = UUID.fromString(fields[0]);
                    OpponentProfile p = new OpponentProfile();
                    p.leftStrafes = Integer.parseInt(fields[1]);
                    p.rightStrafes = Integer.parseInt(fields[2]);
                    p.sprintStarts = Integer.parseInt(fields[3]);
                    p.sprintStops = Integer.parseInt(fields[4]);
                    p.weaponSwitches = Integer.parseInt(fields[5]);
                    p.maceSightings = Integer.parseInt(fields[6]);
                    p.crystalThreats = Integer.parseInt(fields[7]);
                    p.totemPops = Integer.parseInt(fields[8]);
                    p.totemHeldTicks = Integer.parseInt(fields[9]);
                    p.lastHealth = Float.parseFloat(fields[10]);
                    p.armorChanges = Integer.parseInt(fields[11]);
                    p.lastArmor = Integer.parseInt(fields[12]);
                    p.lastWeapon = fields[13];
                    p.wasSprinting = Boolean.parseBoolean(fields[14]);
                    p.lastX = Double.parseDouble(fields[15]);
                    p.lastZ = Double.parseDouble(fields[16]);
                    p.hasPosition = Boolean.parseBoolean(fields[17]);
                    OPPONENT_MEMORY.put(id, p);
                } catch (IllegalArgumentException ignored) {
                    // Ignore a malformed profile without preventing the bot loading.
                }
            }
        }
        setStyle(input.getStringOr("RiftStyle", "auto"));
    }
}
