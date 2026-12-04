package dev.legion.entity;

import dev.legion.LegionTactics;
import dev.legion.LegionTactics.Mode;
import dev.legion.LegionTactics.Order;
import dev.legion.Roster;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Items;

import java.util.EnumSet;

/**
 * Drives positioning only (ring, flank, retreat, regroup). It runs when the tactics say "not close enough to just swing"
 * and hands control back to the vanilla MeleeAttackGoal for ATTACK and RUSH, so reach, cooldown and damage stay vanilla.
 * Thinks every 4th tick, staggered by soldier id, so a large army stays cheap.
 */
final class LegionTacticsGoal extends Goal {
    private final LegionSoldier me;
    private Order order;
    private boolean retreating;
    private int airborneTicks, recoverTicks;

    LegionTacticsGoal(LegionSoldier me) { this.me = me; setFlags(EnumSet.of(Flag.MOVE)); }

    private void think() {
        LivingEntity t = me.getTarget();
        if (t == null) { order = null; return; }
        if (!t.onGround()) airborneTicks += 4; else { if (airborneTicks >= 12 && t.getMainHandItem().is(Items.MACE)) recoverTicks = 40; airborneTicks = 0; }
        if (recoverTicks > 0) recoverTicks -= 4;
        boolean explosive = t.getMainHandItem().is(Items.END_CRYSTAL) || t.getMainHandItem().is(Items.RESPAWN_ANCHOR)
                || t.getOffhandItem().is(Items.END_CRYSTAL) || t.getMainHandItem().is(Items.TNT_MINECART);
        double hp = me.getHealth() / Math.max(1.0F, me.getMaxHealth());
        LegionTactics.Enemy e = new LegionTactics.Enemy(t.getId(), t.getX(), t.getZ(), t.getYRot(),
                t.getHealth() / Math.max(1.0F, t.getMaxHealth()), explosive, recoverTicks > 0, true);
        LegionTactics.Duty duty = LegionTactics.duty(me.soldierClass(), me.isCommander(), me.soldierId());
        order = LegionTactics.order(duty, me.soldierId(), me.getX(), me.getZ(), e, hp, retreating, me.getX() - (t.getX() - me.getX()), me.getZ() - (t.getZ() - me.getZ()));
        if (duty == LegionTactics.Duty.SUPPORT && !retreating) {
            LegionSoldier ally = null; double best = 1e9;
            for (LegionSoldier a : me.level().getEntitiesOfClass(LegionSoldier.class, me.getBoundingBox().inflate(16.0),
                    x -> x != me && x.getHealth() < x.getMaxHealth() * 0.6F)) {
                double d = me.distanceToSqr(a); if (d < best) { best = d; ally = a; }
            }
            if (ally != null) { double[] sp = LegionTactics.supportSpot(ally.getX(), ally.getZ(), t.getX(), t.getZ()); order = new Order(Mode.RING, sp[0], sp[1]); }
        }
        if (duty == LegionTactics.Duty.ASSASSIN) {
            int allies = me.level().getEntitiesOfClass(LegionSoldier.class, t.getBoundingBox().inflate(5.0), x -> x != me).size();
            order = LegionTactics.coordinate(duty, order, e, me.getX(), me.getZ(), allies);
        }
        retreating = order.mode() == Mode.RETREAT || order.mode() == Mode.REGROUP;
    }

    @Override public boolean canUse() {
        if (Roster.thinksThisTick(me.soldierId(), me.tickCount, 4)) think();
        return order != null && me.getTarget() != null && !me.maceActive() && order.mode() != Mode.ATTACK && order.mode() != Mode.RUSH;
    }

    @Override public boolean canContinueToUse() { return canUse(); }

    @Override public void tick() {
        if (order != null) me.getNavigation().moveTo(order.x(), me.getY(), order.z(), order.mode() == Mode.RETREAT ? 1.25 : 1.1);
    }
}
