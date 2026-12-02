package dev.rift.ai;

import dev.rift.ai.RiftSubTickEngine.*;
import java.util.*;

/**
 * Worker-thread decider (pure). Reads ONLY the immutable snapshot; it can not touch the world. It turns the snapshot into prioritised
 * requests whose actions are server-thread hooks; the server thread re-validates every one of them against live state before acting
 * (the hooks must call the normal, gated bot methods, never act directly).
 *
 * It requests survival work (totem), and weapon preparation just before an attack cooldown ends. It deliberately never requests an
 * attack itself: attacks stay in the bot's single gated attack path so a queued request can not become a duplicate or stale swing.
 */
public final class RiftSubTickBrain implements Decider {
    public interface Hooks { void restoreTotem(); void prepareWeapon(); }

    private final Hooks hooks;
    public RiftSubTickBrain(Hooks hooks) { this.hooks = hooks; }

    public static final double ATTACK_REACH_PREP = 6.0;

    @Override public List<Request> decide(Snapshot s, double tickFraction) {
        List<Request> out = new ArrayList<>(2);
        double effective = s.selfHealth() + s.selfAbsorption();
        long now = System.nanoTime();
        // Time left until the predicted lethal impact, in ticks, shrinking as the tick fraction grows (the sub-tick part).
        double lethalIn = s.firstLethalTick() == Long.MAX_VALUE ? Double.MAX_VALUE : s.firstLethalTick() - s.tick() - tickFraction;
        boolean needTotem = !s.offhandTotem() && s.spareTotems() > 0
                && (s.popObserved() || effective <= 8 || s.incomingThreat() >= effective * 0.4 || lethalIn <= 25);
        if (needTotem)
            out.add(new Request("survive.totem", Priority.SURVIVAL, s.tick() + 1, s.epoch(), now, 0, hooks::restoreTotem));
        if (!needTotem && s.ticksToAttackReady() > 0 && s.ticksToAttackReady() <= RiftComboScheduler.PREPARE_LEAD_TICKS
                && s.enemyDistance() <= ATTACK_REACH_PREP && s.targetId() != 0)
            out.add(new Request("prepare.weapon", Priority.COMBO, s.tick() + 1, s.epoch(), now, s.targetId(), hooks::prepareWeapon));
        return out;
    }
}
