package dev.rift.ai;

import java.util.*;
import java.util.function.*;

/**
 * Quadruple Anchor controller (pure). It PLANS and tracks; the Minecraft side performs the real block placement, the real
 * Glowstone interaction and the real detonation, then reports what the world actually shows.
 *
 * Vanilla facts relied on: an anchor with charge >= 1 explodes (power 5) when used outside the Nether, so charge 1 is enough for a
 * detonation; invulnerability frames mean explosions inside ~10 ticks of each other do not stack, so detonations are spaced.
 */
public final class RiftQuadAnchor {
    public static final int INVULN_SPACING_TICKS = 10, CHARGE_TIMEOUT_TICKS = 20, PLACE_TIMEOUT_TICKS = 20, MAX_SLOTS = 4;

    public static final class Slot {
        public final int x, y, z; public int order = -1;
        public boolean placed, detonated, valid = true; public int charge;
        public long placedTick = -1, chargeTick = -1;
        public double targetExposure, selfExposure;     // estimated damage (pre-armor) to each fighter
        Slot(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public double[] center() { return new double[]{x + 0.5, y + 0.5, z + 0.5}; }
    }

    public enum State { IDLE, PLACING, CHARGING, ARMED, DETONATING, DONE, ABORTED }
    public enum Kind { NONE, PLACE, CHARGE, PLACE_CHARGE, DETONATE, ABORT }
    public record Action(Kind kind, int slot, String reason) {}

    public interface World {
        boolean canPlaceAnchor(int x, int y, int z);                      // real block-space / support / obstruction check
        double exposure(double[] from, double[] to);                      // 0..1 line-of-blast exposure
    }

    private final List<Slot> slots = new ArrayList<>(); private State state = State.IDLE; private String abortReason = "";
    private final int minCharge, spacing; private final boolean combined; private long lastDetonationTick = -1000;
    private double[] targetPos = new double[3], selfPos = new double[3];
    private long phaseStart;

    /** Strict vanilla pacing: one world action per tick and 10 ticks between blasts (full damage on every blast). */
    public RiftQuadAnchor(int minCharge) { this(minCharge, INVULN_SPACING_TICKS, false); }

    /**
     * @param spacing   ticks between blasts (10 = no wasted damage; smaller is faster but later blasts may be partly absorbed by damage immunity)
     * @param combined  place and charge in the same tick (place, detonate, place, detonate...: 4 anchors in 8 ticks at spacing 2)
     */
    public RiftQuadAnchor(int minCharge, int spacing, boolean combined) {
        this.minCharge = Math.max(1, Math.min(4, minCharge)); this.spacing = Math.max(1, spacing); this.combined = combined;
    }

    public List<Slot> slots() { return Collections.unmodifiableList(slots); }
    public State state() { return state; }
    public String abortReason() { return abortReason; }

    // ---- planning -------------------------------------------------------------------------
    /** Picks the four best distinct valid positions: high target exposure, low self exposure, close enough to place. */
    public boolean plan(double[] self, double[] target, int[][] candidates, World w, int armor, int epf, long tick) {
        slots.clear(); state = State.IDLE; abortReason = ""; targetPos = target.clone(); selfPos = self.clone();
        List<Slot> pool = new ArrayList<>();
        for (int[] c : candidates) {
            if (!w.canPlaceAnchor(c[0], c[1], c[2])) continue;
            Slot s = new Slot(c[0], c[1], c[2]);
            double dT = dist(s.center(), target), dS = dist(s.center(), self);
            if (dT > 6.0 || dS > 5.0) continue;                          // placeable reach and sane blast placement
            s.targetExposure = RiftCombatMath.explosionRawDamage(RiftCombatMath.ANCHOR_POWER, dT, w.exposure(s.center(), target));
            s.selfExposure = RiftCombatMath.explosionRawDamage(RiftCombatMath.ANCHOR_POWER, dS, w.exposure(s.center(), self));
            pool.add(s);
        }
        // Vanilla damage falls with distance to the victim's feet and rises with exposure, so an anchor level with the target
        // (centre ~0.5 above their feet) hits hardest. The tiny level term only breaks ties between otherwise equal spots.
        pool.sort(Comparator.comparingDouble((Slot s) -> s.targetExposure - 1.6 * s.selfExposure
                - 0.05 * Math.abs(s.center()[1] - (target[1] + 0.5))).reversed());
        for (Slot s : pool) { if (slots.size() == MAX_SLOTS) break; if (!tooClose(s)) slots.add(s); }
        if (slots.size() < MAX_SLOTS) { state = State.ABORTED; abortReason = "fewer than four valid anchor positions"; slots.clear(); return false; }
        // detonation order: highest target exposure per self exposure first
        slots.sort(Comparator.comparingDouble((Slot s) -> s.targetExposure / (1.0 + s.selfExposure)).reversed());
        for (int i = 0; i < slots.size(); i++) slots.get(i).order = i;
        state = State.PLACING; phaseStart = tick; return true;
    }

    private boolean tooClose(Slot s) { for (Slot o : slots) if (o.x == s.x && o.y == s.y && o.z == s.z) return true; return false; }
    private static double dist(double[] a, double[] b) { return Math.sqrt(Math.pow(a[0]-b[0],2)+Math.pow(a[1]-b[1],2)+Math.pow(a[2]-b[2],2)); }

    /** Expected value of firing n anchors (n=1..4) from the plan, after armor/enchants. Used by AUTO to compare 1/2/3/4. */
    public double[] expectedDamage(int n, double armor, double toughness, int epf, int difficulty) {
        double tgt = 0, self = 0; int count = 0;
        List<Slot> ordered = new ArrayList<>(slots); ordered.sort(Comparator.comparingInt(s -> s.order));
        for (Slot s : ordered) {
            if (count++ >= n) break;
            tgt += RiftCombatMath.afterEnchants(RiftCombatMath.afterArmor(RiftCombatMath.difficultyScale(s.targetExposure, difficulty), armor, toughness), epf);
            self += RiftCombatMath.afterEnchants(RiftCombatMath.afterArmor(RiftCombatMath.difficultyScale(s.selfExposure, difficulty), armor, toughness), epf);
        }
        return new double[]{tgt, self};
    }

    public static final class Context {
        public long tick; public double[] target = new double[3]; public double[] self = new double[3];
        public double health, absorption; public int totems; public int glowstone; public boolean lethalThreat, offhandTotem = true;
        public double selfArmor = 20, selfToughness = 12; public int selfEpf = 16; public int difficulty = 2;
        public double targetHealth = 20; public boolean targetHasTotem = true;
        /** Observed target velocity in blocks/tick (from real movement only). Used to predict where they will stand at the next blast. */
        public double[] targetVel = new double[3];
        /** Most pops RIFT will accept from the remaining sequence. */
        public int maxPops = 2;
    }

    /** Longest look-ahead used for target prediction, in ticks, and the largest displacement we trust (blocks). */
    public static final int MAX_PREDICT_TICKS = 12; public static final double MAX_PREDICT_BLOCKS = 6.0;
    /** AUTO's expected-value choice: fire only this many anchors (0 = all valid ones). */
    public int maxBlasts;
    private int totemWaitTicks; public int detonationsDone() { int n = 0; for (Slot s : slots) if (s.detonated) n++; return n; }

    /** Where the target will stand after the given ticks, extrapolated from OBSERVED velocity and clamped (never uses hidden information). */
    public static double[] predictTarget(double[] pos, double[] vel, int ticks) {
        int t = Math.max(0, Math.min(MAX_PREDICT_TICKS, ticks));
        double dx = vel[0] * t, dy = vel[1] * t, dz = vel[2] * t, len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double k = len > MAX_PREDICT_BLOCKS ? MAX_PREDICT_BLOCKS / len : 1.0;
        return new double[]{pos[0] + dx * k, pos[1] + dy * k, pos[2] + dz * k};
    }

    // ---- stepping -------------------------------------------------------------------------
    /** Called each (sub-)tick with fresh observations. Returns the single next thing to do, or ABORT with a reason. */
    public Action next(Context c, World w) {
        if (state == State.DONE || state == State.ABORTED || state == State.IDLE) return new Action(Kind.NONE, -1, state.name());
        if (c.lethalThreat) return abort("imminent lethal threat");
        if (!c.offhandTotem && c.totems > 0) {
            // Before the sequence: restore first. Mid-sequence (a blast just popped the totem): the replacement is in flight, give it a
            // few ticks, never fire the next blast without a totem, and abort if the replacement does not arrive.
            if (state != State.DETONATING) return abort("totem not equipped; restore first");
            if (++totemWaitTicks > 3) return abort("totem replacement failed");
            return new Action(Kind.NONE, -1, "waiting for totem replacement");
        }
        totemWaitTicks = 0;
        if (maxBlasts > 0 && detonationsDone() >= maxBlasts) { state = State.DONE; return new Action(Kind.NONE, -1, "chosen partial sequence finished"); }
        if (c.targetHealth <= 0) { state = State.DONE; return new Action(Kind.NONE, -1, "target down: remaining anchors not needed"); }
        long needGlow = slots.stream().filter(s -> !s.detonated && s.charge < minCharge).count();
        if (state != State.DETONATING && c.glowstone < needGlow) return abort("not enough Glowstone");
        for (Slot s : slots) {
            if (s.detonated) continue;
            if (!s.placed && !w.canPlaceAnchor(s.x, s.y, s.z)) { s.valid = false; return abort("anchor " + s.order + " obstructed"); }
            if (s.placed && s.charge > 0 && !s.valid) return abort("anchor " + s.order + " invalid");
        }
        // target movement between stages: recompute exposure, abort when no remaining anchor can reach them
        double bestRemaining = 0;
        double[] where = predictTarget(c.target, c.targetVel, spacing);      // where they will stand at the next blast
        for (Slot s : slots) if (!s.detonated) {
            s.targetExposure = RiftCombatMath.explosionRawDamage(RiftCombatMath.ANCHOR_POWER, dist(s.center(), where), w.exposure(s.center(), where));
            s.selfExposure = RiftCombatMath.explosionRawDamage(RiftCombatMath.ANCHOR_POWER, dist(s.center(), c.self), w.exposure(s.center(), c.self));
            bestRemaining += s.targetExposure;
        }
        if (bestRemaining < 6.0 && state != State.DETONATING) return abort("target left the effective area");

        long t = c.tick;
        // Streaming pipeline (one world action per tick, highest priority first): detonate a ready anchor, else charge a placed one,
        // else place the next. The first blast can fire ~2 ticks after the plan instead of after all four are built; the later
        // anchors are prepared during the mandatory damage-immunity gaps. Total time is bounded by (3 gaps x 10 ticks).
        if (t - lastDetonationTick >= spacing) {
            for (Slot s : slots) if (!s.detonated && s.valid && s.placed && s.charge >= minCharge) {
                if (s.targetExposure < 3.0) { s.valid = false; continue; }   // opponent left this blast: skip it, do not waste it
                double[] mine = remainingSelfDamage(c);
                long[] eta = new long[mine.length];
                for (int i = 0; i < eta.length; i++) eta[i] = Math.max(t, lastDetonationTick + spacing) + (long) i * spacing;
                int spare = Math.max(0, c.totems - (c.offhandTotem ? 1 : 0));
                var v = RiftTotemController.judgeSequence(mine, eta, c.health, c.absorption, c.offhandTotem, spare, c.maxPops, 1);
                if (!v.allowed()) return abort("detonation unsafe for us: " + v.reason());
                state = State.DETONATING;
                return new Action(Kind.DETONATE, s.order, "detonate anchor " + s.order);
            }
        }
        for (Slot s : slots) if (!s.detonated && s.valid && s.placed && s.charge < minCharge) {
            state = state == State.DETONATING ? state : State.CHARGING;
            if (s.chargeTick < 0 && t - s.placedTick > CHARGE_TIMEOUT_TICKS) return abort("anchor " + s.order + " failed to charge");
            return new Action(Kind.CHARGE, s.order, "glowstone into anchor " + s.order);
        }
        for (Slot s : slots) if (!s.detonated && s.valid && !s.placed) {
            if (combined) return new Action(Kind.PLACE_CHARGE, s.order, "place and charge anchor " + s.order);
            if (t - phaseStart > PLACE_TIMEOUT_TICKS * (long) MAX_SLOTS + 4L * INVULN_SPACING_TICKS) return abort("placement timed out");
            return new Action(Kind.PLACE, s.order, "place anchor " + s.order);
        }
        if (slots.stream().allMatch(s -> s.detonated || !s.valid)) { state = State.DONE; return new Action(Kind.NONE, -1, "sequence finished"); }
        return new Action(Kind.NONE, -1, "waiting out damage immunity");
    }

    private double[] remainingSelfDamage(Context c) {
        List<Slot> rem = new ArrayList<>(); for (Slot s : slots) if (!s.detonated) rem.add(s);
        rem.sort(Comparator.comparingInt(s -> s.order));
        double[] d = new double[rem.size()];
        for (int i = 0; i < d.length; i++)
            d[i] = RiftCombatMath.afterEnchants(RiftCombatMath.afterArmor(RiftCombatMath.difficultyScale(rem.get(i).selfExposure, c.difficulty), c.selfArmor, c.selfToughness), c.selfEpf);
        return d;
    }

    private Action abort(String why) { state = State.ABORTED; abortReason = why; return new Action(Kind.ABORT, -1, why); }

    // ---- world reports (the only way state changes: from what the world actually shows) ----------------
    public void onPlaced(int order, boolean blockIsAnchor, long tick) {
        Slot s = bySlot(order); if (s == null) return;
        if (!blockIsAnchor) { s.valid = false; abort("anchor " + order + " did not appear"); return; }
        s.placed = true; s.placedTick = tick;
    }
    /** Report the REAL CHARGE value read from the block state after a real glowstone interaction. */
    public void onChargeObserved(int order, int realCharge, long tick) {
        Slot s = bySlot(order); if (s == null) return;
        if (realCharge > s.charge) s.chargeTick = tick;
        s.charge = realCharge;
    }
    /** Report whether the anchor block is actually gone after the detonation (real explosion consumed it). */
    public void onDetonationObserved(int order, boolean blockGone, long tick) {
        Slot s = bySlot(order); if (s == null) return;
        if (blockGone) { s.detonated = true; lastDetonationTick = tick; }
        else { s.valid = false; abort("anchor " + order + " did not explode"); }
    }
    private Slot bySlot(int order) { for (Slot s : slots) if (s.order == order) return s; return null; }
}
