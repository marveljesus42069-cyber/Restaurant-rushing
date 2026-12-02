package dev.rift.ai;

import java.util.*;
import java.util.function.*;

/**
 * Low-latency combo scheduler (pure). Holds a queue of legitimate follow-up steps and decides, every (sub-)tick, whether the head
 * step can run NOW, must keep waiting for a real condition, should be prepared, or is obsolete and must be cancelled.
 *
 * It never runs anything itself and never shortens a real wait: a step with {@code ATTACK_COOLDOWN} is not ready before its
 * predicted ready tick, and a step waiting on a projectile/landing/block/item use is ready only when the game reports the condition.
 */
public final class RiftComboScheduler {
    /** Why a step cannot run yet. IMMEDIATE steps run on the first tick they are asked about. */
    public enum Wait { IMMEDIATE, ATTACK_COOLDOWN, ITEM_USE, PROJECTILE, LANDING, BLOCK_OR_ENTITY }
    public enum Act { RUN, PREPARE, WAIT, CANCEL, EMPTY }
    /** Why the CALLER did not run a step that was ready. Only some reasons are legitimate. */
    public enum Defer {
        SURVIVAL_PREEMPT(true), ITEM_USE_LOCK(true), WORLD_REFUSED(true), SWITCH_RATE_LIMIT(false), BOT_BUSY(false), UNKNOWN(false);
        public final boolean legitimate; Defer(boolean l) { legitimate = l; }
    }

    public static final int PREPARE_LEAD_TICKS = 3, MAX_RUNS_PER_TICK = 4;

    public static final class Step {
        public final String id; public final Wait wait; public final String prepareItem;
        final BooleanSupplier stillValid, conditionMet; final IntSupplier readyTickSource;
        int readyTick; boolean prepared; long enqueuedTick;
        /**
         * @param readyTick       predicted first legal tick (ATTACK_COOLDOWN); ignored by other kinds
         * @param prepareItem     what to ready (hotbar slot) before the step becomes legal; null = nothing
         * @param stillValid      false -> the plan's setup broke; the step is cancelled at once
         * @param conditionMet    event-waits (ITEM_USE/PROJECTILE/LANDING/BLOCK_OR_ENTITY): the game says the condition happened
         * @param readyTickSource optional live recomputation (target moved, cooldown restarted); a negative result cancels the step
         */
        public Step(String id, Wait wait, int readyTick, String prepareItem, BooleanSupplier stillValid, BooleanSupplier conditionMet, IntSupplier readyTickSource) {
            this.id = id; this.wait = wait; this.readyTick = readyTick; this.prepareItem = prepareItem;
            this.stillValid = stillValid == null ? () -> true : stillValid; this.conditionMet = conditionMet == null ? () -> false : conditionMet;
            this.readyTickSource = readyTickSource;
        }
        public int readyTick() { return readyTick; }
    }

    public record Decision(Act kind, Step step, String detail) {}

    private final ArrayDeque<Step> queue = new ArrayDeque<>();
    private long lastRunTick = Long.MIN_VALUE;
    public int runs, cancels, prepares;
    public final EnumMap<Wait, Integer> waitedTicks = new EnumMap<>(Wait.class);
    public final EnumMap<Defer, Integer> deferredTicks = new EnumMap<>(Defer.class);
    public final List<String> cancelReasons = new ArrayList<>();
    public double transitionTicksSum; public int transitions; public int worstTransition;

    public RiftComboScheduler() { for (Wait w : Wait.values()) waitedTicks.put(w, 0); for (Defer d : Defer.values()) deferredTicks.put(d, 0); }

    public void enqueue(Step s, long now) { s.enqueuedTick = now; queue.addLast(s); }
    public int size() { return queue.size(); }
    public List<String> pendingIds() { List<String> l = new ArrayList<>(); for (Step s : queue) l.add(s.id + "(" + s.wait + ")"); return l; }

    /** Cancel everything at once (survival preempt, target gone, setup invalid). */
    public void cancelAll(String reason) { for (Step s : queue) { cancels++; note(s.id + ": " + reason); } queue.clear(); }

    /** Vanilla cooldown helper: first tick at which the swing strength reaches minStrength. */
    public static int attackReadyTick(long lastSwingTick, double attackSpeed, double minStrength) {
        return (int) (lastSwingTick + Math.ceil(RiftFairness.cooldownTicks(attackSpeed) * minStrength));
    }

    /** What to do right now for the head of the queue. Call every tick and on every sub-tick evaluation. */
    public Decision tick(long now) {
        while (!queue.isEmpty()) {
            Step h = queue.peekFirst();
            if (!h.stillValid.getAsBoolean()) { queue.pollFirst(); cancels++; note(h.id + ": setup no longer valid"); continue; }
            if (h.readyTickSource != null) {
                int r = h.readyTickSource.getAsInt();
                if (r < 0) { queue.pollFirst(); cancels++; note(h.id + ": recompute says impossible"); continue; }
                h.readyTick = r;
            }
            boolean ready = switch (h.wait) {
                case IMMEDIATE -> true;
                case ATTACK_COOLDOWN -> now >= h.readyTick;
                default -> h.conditionMet.getAsBoolean();
            };
            if (ready) {
                if (lastRunTick != Long.MIN_VALUE) {
                    int gap = (int) (now - lastRunTick); transitionTicksSum += gap; transitions++; worstTransition = Math.max(worstTransition, gap);
                }
                return new Decision(Act.RUN, h, "first valid tick");
            }
            waitedTicks.merge(h.wait, 1, Integer::sum);
            if (h.prepareItem != null && !h.prepared && h.wait == Wait.ATTACK_COOLDOWN && h.readyTick - now <= PREPARE_LEAD_TICKS) {
                h.prepared = true; prepares++;
                return new Decision(Act.PREPARE, h, "ready in " + (h.readyTick - now) + " ticks");
            }
            return new Decision(Act.WAIT, h, "waiting on " + h.wait);
        }
        return new Decision(Act.EMPTY, null, "queue empty");
    }

    /** The caller ran the step the scheduler returned from {@link #tick}. */
    public void ran(Step s, long now) { if (queue.peekFirst() == s) queue.pollFirst(); runs++; lastRunTick = now; }

    /** The caller had a ready step and did NOT run it. Counted by reason; non-legitimate reasons are avoidable idle time. */
    public void deferred(Defer why) { deferredTicks.merge(why, 1, Integer::sum); }

    public int avoidableIdleTicks() { int n = 0; for (Defer d : Defer.values()) if (!d.legitimate) n += deferredTicks.get(d); return n; }

    /** Runs every consecutively ready step in the same tick (e.g. equip, place, hit) up to MAX_RUNS_PER_TICK. A false result cancels the rest. */
    public int drain(long now, Predicate<Step> executor) {
        int n = 0;
        while (n < MAX_RUNS_PER_TICK) {
            Decision d = tick(now);
            if (d.kind() != Act.RUN) break;
            boolean ok = executor.test(d.step());
            ran(d.step(), now); n++;
            if (!ok) { cancelAll("step " + d.step().id + " failed"); break; }
        }
        return n;
    }

    private void note(String s) { if (cancelReasons.size() >= 32) cancelReasons.remove(0); cancelReasons.add(s); }

    public double averageTransitionTicks() { return transitions == 0 ? 0 : transitionTicksSum / transitions; }

    public String report() {
        return String.format("queue %s | runs %d, cancels %d, prepared %d | transitions avg %.2f ticks worst %d | waits %s | deferred %s | avoidable idle %d ticks",
                pendingIds(), runs, cancels, prepares, averageTransitionTicks(), worstTransition, waitedTicks, deferredTicks, avoidableIdleTicks());
    }
}
