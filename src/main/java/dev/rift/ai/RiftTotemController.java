package dev.rift.ai;

/**
 * Auto-totem decision logic (pure). The Minecraft side reports what it OBSERVES (offhand contents, inventory totem slot,
 * real pop events) and executes the returned operation through a normal inventory move, then calls {@link #confirm}.
 * Nothing here creates, duplicates or fakes a totem.
 *
 * Survival has the highest action priority ({@link RiftSubTickEngine.Priority#SURVIVAL}); {@link Order#interruptsOffense()} tells the
 * caller to drop weapon switching, combo steps, spear/mace/anchor/crystal preparation and ordinary movement for this tick.
 */
public final class RiftTotemController {
    public enum Op { NONE, SWAP_TOTEM_TO_OFFHAND }

    /**
     * @param releaseOffhandUse stop using the offhand item first (a raised shield cannot be swapped out)
     * @param displacesOffhand  the offhand is occupied; the vanilla swap moves that item to the inventory (nothing is deleted or duplicated)
     * @param interruptsOffense the caller must interrupt offensive work for this tick
     */
    public record Order(Op op, int inventorySlot, String reason, boolean releaseOffhandUse, boolean displacesOffhand, boolean interruptsOffense) {
        public Order(Op op, int inventorySlot, String reason) { this(op, inventorySlot, reason, false, false, false); }
    }

    public record View(long tick, double health, double absorption, boolean offhandIsTotem, int spareTotemSlot,
                       double predictedThreat, boolean wantsShield, boolean popObservedThisTick,
                       boolean offhandItemInUse, boolean offhandOccupied, boolean lethalImminent) {
        public View(long tick, double health, double absorption, boolean offhandIsTotem, int spareTotemSlot,
                    double predictedThreat, boolean wantsShield, boolean popObservedThisTick) {
            this(tick, health, absorption, offhandIsTotem, spareTotemSlot, predictedThreat, wantsShield, popObservedThisTick, false, false, false);
        }
    }

    /** Verdict for an explosive sequence (quadruple anchor, crystal chain, TNT minecart). */
    public record Verdict(boolean allowed, int expectedPops, boolean mayDie, String reason) {}

    private static final int SHIELD_COOLDOWN_AFTER_TOTEM = 40, MAX_FAILURES = 3, OSCILLATION_WINDOW = 60;
    private long lastTotemRestoreTick = -1000, popTick = -1, lastAwayTick = -1000;
    private int consecutiveFailures;
    public int pops, replacements, failedReplacements, popsWithoutSpare, oscillations, refusedLeaves, deathsFromDelayedHandling, deaths;
    public int lastReplaceLatencyTicks = -1, worstReplaceLatencyTicks; public long replaceLatencySumTicks;

    /** Called every tick and on every sub-tick evaluation. Returns the earliest legitimate inventory operation. */
    public Order evaluate(View v) {
        if (v.popObservedThisTick() && popTick < 0) { popTick = v.tick(); pops++; }
        double effective = v.health() + v.absorption();
        if (v.offhandIsTotem()) {
            if (popTick >= 0) finishReplacement(v.tick());
            return new Order(Op.NONE, -1, "totem equipped");
        }
        if (v.spareTotemSlot() < 0) { if (popTick >= 0) { popsWithoutSpare++; popTick = -1; } return new Order(Op.NONE, -1, "no spare totem"); }
        if (consecutiveFailures >= MAX_FAILURES) return new Order(Op.NONE, -1, "inventory op failing; not retrying blindly");
        boolean popped = popTick >= 0;
        boolean danger = effective <= 12 || v.predictedThreat() >= effective * 0.4 || v.lethalImminent();
        if (popped || danger || !v.wantsShield()) {
            String why = popped ? "totem consumed" : v.lethalImminent() ? "lethal threat predicted: totem before impact" : danger ? "danger: restore protection" : "offhand empty";
            return new Order(Op.SWAP_TOTEM_TO_OFFHAND, v.spareTotemSlot(), why, v.offhandItemInUse(), v.offhandOccupied(), popped || danger);
        }
        boolean shieldOk = v.tick() - lastTotemRestoreTick > SHIELD_COOLDOWN_AFTER_TOTEM;
        return new Order(Op.NONE, -1, shieldOk ? "safe to hold shield" : "holding");
    }

    /** Minecraft reports the offhand after the operation. Never assume success. */
    public void confirm(long tick, boolean offhandNowTotem) {
        if (offhandNowTotem) {
            if (popTick < 0 && tick - lastAwayTick <= OSCILLATION_WINDOW) oscillations++;   // went to a shield and straight back
            consecutiveFailures = 0; lastTotemRestoreTick = tick; if (popTick >= 0) finishReplacement(tick);
        } else { consecutiveFailures++; failedReplacements++; }
    }

    /** The bot deliberately moved the totem out of the offhand (e.g. raised a shield). Used to detect shield/totem oscillation. */
    public void noteLeftTotem(long tick) { lastAwayTick = tick; }

    private void finishReplacement(long tick) {
        lastReplaceLatencyTicks = (int) (tick - popTick); worstReplaceLatencyTicks = Math.max(worstReplaceLatencyTicks, lastReplaceLatencyTicks);
        replaceLatencySumTicks += lastReplaceLatencyTicks; replacements++; popTick = -1; lastTotemRestoreTick = tick;
    }

    public double averageReplaceLatencyTicks() { return replacements == 0 ? 0 : replaceLatencySumTicks / (double) replacements; }

    /** Death bookkeeping: a death with a spare totem and an empty offhand is a delayed-inventory-handling death. */
    public void onDeath(boolean offhandWasTotem, boolean spareAvailable) {
        deaths++; if (!offhandWasTotem && spareAvailable) deathsFromDelayedHandling++;
    }

    /** May the bot take the shield/another item into the offhand right now? Refuses whenever the totem matters. */
    public boolean mayLeaveTotem(View v) {
        double effective = v.health() + v.absorption();
        boolean ok = v.offhandIsTotem() && effective > 14 && v.predictedThreat() < effective * 0.25 && !v.lethalImminent()
                && v.tick() - lastTotemRestoreTick > SHIELD_COOLDOWN_AFTER_TOTEM && v.tick() - lastAwayTick > SHIELD_COOLDOWN_AFTER_TOTEM;
        if (!ok) refusedLeaves++;
        return ok;
    }

    /**
     * Judge a planned explosive sequence BEFORE it starts (and again after every blast). Damages are RIFT's own reduced damage per
     * blast, impact ticks the server ticks they land. A popped totem can only be replaced if the next blast is at least
     * replaceTicks away. No totem equipped and no way to replace one -> only a sequence that RIFT survives with margin is allowed.
     */
    public static Verdict judgeSequence(double[] selfDamage, long[] eta, double health, double absorption, boolean offhandTotem,
                                 int spareTotems, int maxPops, int replaceTicks) {
        double[] d = RiftThreatLedger.applyImmunity(selfDamage, eta);
        double life = health + absorption; int equipped = offhandTotem ? 1 : 0, spare = Math.max(0, spareTotems), pops = 0;
        double total = 0; for (double x : d) total += x;
        if (equipped == 0 && spare > 0) return new Verdict(false, 0, total >= life, "equip a totem before the sequence");
        if (equipped == 0 && total >= life - 2.0) return new Verdict(false, 0, total >= life, "no totem and not survivable with margin");
        double abs = absorption, hp = health;
        for (int i = 0; i < d.length; i++) {
            double left = d[i], a = Math.min(abs, left); abs -= a; left -= a; hp -= left;
            if (hp <= 0) {
                if (equipped == 0) return new Verdict(false, pops, true, "dies at blast " + (i + 1) + " (no totem in place)");
                pops++; equipped = 0; hp = 1.0; abs = 8.0;
                boolean gapOk = i + 1 >= d.length || eta[i + 1] - eta[i] >= replaceTicks;
                if (spare > 0 && gapOk) { spare--; equipped = 1; }
            }
        }
        if (pops > maxPops) return new Verdict(false, pops, false, "costs " + pops + " totems (max " + maxPops + ")");
        return new Verdict(true, pops, false, pops == 0 ? "no pop expected" : "survivable with " + pops + " pop(s)");
    }

    /**
     * Vanilla totem model: lethal hit with a totem in a hand -> health 1, Absorption II (8), Regeneration II. Damage list is the
     * per-explosion damage in detonation order (already armor-reduced). Returns {pops, died(1/0)}.
     */
    public static int[] simulateSequence(double[] damages, double health, double absorption, int totems) {
        int pops = 0;
        for (double d : damages) {
            double left = d;
            double absorbed = Math.min(absorption, left); absorption -= absorbed; left -= absorbed;
            health -= left;
            if (health <= 0) {
                if (totems > 0) { totems--; pops++; health = 1.0; absorption = 8.0; }
                else return new int[]{pops, 1};
            }
        }
        return new int[]{pops, 0};
    }

    public static boolean sequenceSurvivable(double[] damages, double health, double absorption, int totems, int maxPopsAllowed) {
        int[] r = simulateSequence(damages, health, absorption, totems);
        return r[1] == 0 && r[0] <= maxPopsAllowed;
    }

    public String report() {
        return String.format("pops %d, replaced %d (avg %.2f ticks, worst %d), failed %d, no-spare pops %d, shield/totem oscillations %d, refused leaves %d, deaths %d (delayed handling %d)",
                pops, replacements, averageReplaceLatencyTicks(), worstReplaceLatencyTicks, failedReplacements, popsWithoutSpare, oscillations, refusedLeaves, deaths, deathsFromDelayedHandling);
    }
}
