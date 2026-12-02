import dev.rift.ai.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

/**
 * Section 24 fairness. Part 1 proves the gates (reach, line of sight, cooldown, damage bound, supplies, hidden information,
 * attributes). Part 2 audits the Minecraft-facing source itself for calls that would break vanilla rules. Run from the project root.
 */
public class FairnessTest {
    static int fails = 0;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) fails++; }

    public static void main(String[] args) throws Exception {
        // ---- RIFT cannot attack through walls
        check(!RiftFairness.attackAllowed(1.5, false, 1.0, 0.9, true), "no attack without line of sight, even point blank");
        check(RiftFairness.attackAllowed(1.5, true, 1.0, 0.9, true), "same attack with line of sight is allowed (the gate is not just always-false)");
        // ---- outside legitimate reach
        check(RiftFairness.attackAllowed(3.0, true, 1.0, 0.9, true) && !RiftFairness.attackAllowed(3.01, true, 1.0, 0.9, true), "reach is exactly vanilla 3.0 blocks");
        check(!RiftFairness.attackAllowed(3.5, true, 1.0, 0.9, true, 3.0), "a weapon-specific reach argument can not lower or fake the limit (3.0 passed)");
        check(!RiftFairness.attackAllowed(2.0, true, 1.0, 0.9, false), "no attack without an attack item in hand");
        // ---- cooldowns
        check(RiftFairness.cooldownTicks(1.6) == 12.5 && RiftFairness.cooldownTicks(1.0) == 20.0 && Math.abs(RiftFairness.cooldownTicks(0.6) - 33.333333) < 1e-5, "cooldowns follow vanilla attack speed (sword 12.5, axe 20, mace 33.3 ticks)");
        check(!RiftFairness.attackAllowed(2, true, RiftFairness.strength(5, 1.6), 0.9, true), "sword swing 5 ticks after the last is refused");
        check(RiftFairness.attackAllowed(2, true, RiftFairness.strength(12, 1.6), 0.9, true), "sword swing at 90% charge (12 ticks) is allowed");
        check(!RiftFairness.attackAllowed(2, true, RiftFairness.strength(20, 0.6), 0.9, true) && RiftFairness.attackAllowed(2, true, RiftFairness.strength(31, 0.6), 0.9, true), "mace needs ~30 ticks, not 20");
        for (int t = 0; t < 40; t++) if (RiftFairness.strength(t, 1.6) < 0.9 && RiftFairness.attackAllowed(2, true, RiftFairness.strength(t, 1.6), 0.9, true)) { check(false, "cooldown bypass at tick " + t); }
        check(true, "no tick below 90% charge ever passes the gate (0..39 swept)");
        check(RiftComboScheduler.attackReadyTick(0, 1.6, 0.9) >= 12, "combo scheduler never predicts a swing earlier than the cooldown allows");
        // ---- fake damage
        check(RiftFairness.damageIsVanilla(8.0, "sword", 0, false, 1.0, 0) && RiftFairness.damageIsVanilla(12.0, "sword", 0, true, 1.0, 0), "netherite sword: 8, crit 12 are vanilla");
        check(!RiftFairness.damageIsVanilla(8.1, "sword", 0, false, 1.0, 0), "a hit above the vanilla maximum is flagged");
        check(!RiftFairness.damageIsVanilla(8.0, "sword", 0, false, 0.3, 0), "full damage from a 30% charged swing is flagged");
        check(!RiftFairness.damageIsVanilla(5.0, "fist", 0, false, 1.0, 0), "a fist can not hit for 5");
        check(RiftFairness.maxMeleeDamage("mace", 0, false, 1.0, RiftCombatMath.maceBonusDamage(10, 0)) > 6.0, "the mace smash bonus is allowed only through the vanilla fall-distance rule");
        // ---- explosions are never ignored
        double e1 = RiftCombatMath.explosionDamage(5, 2.0, 1.0, 2, 0, 0, 0, 0), e2 = RiftCombatMath.explosionDamage(5, 2.0, 1.0, 2, 20, 12, 16, 0);
        check(e1 > e2 && e2 > 0 && RiftCombatMath.explosionDamage(5, 11, 1, 2, 0, 0, 0, 0) == 0, "explosion damage reduced only by real armor and enchantments, never zero inside the radius");
        check(RiftCombatMath.difficultyScale(10, 3) > RiftCombatMath.difficultyScale(10, 2) && RiftCombatMath.difficultyScale(10, 0) == 0, "difficulty scaling is the vanilla one");
        check(RiftThreatLedger.explosion("x", RiftThreatLedger.Kind.ANCHOR, 5, 2, 1, 5, new RiftThreatLedger.Mitigation(2, 20, 12, 16, 0), true).damage() > 0, "the threat ledger counts explosion damage RIFT will really take");
        // ---- unavailable inventory items
        check(!RiftFairness.canUseItem(0) && RiftFairness.canUseItem(1), "an item with count 0 can not be used");
        RiftSupplies sup = new RiftSupplies(); for (RiftSupplies.Item it : RiftSupplies.Item.values()) sup.set(it, 0);
        boolean any = false; for (RiftSupplies.Item it : RiftSupplies.Item.values()) any |= sup.spend(it);
        check(!any && sup.refused == RiftSupplies.Item.values().length && !sup.has(RiftSupplies.Item.WIND_CHARGE), "empty supplies: spending is refused and counted, nothing goes negative");
        check(new RiftTotemController().evaluate(new RiftTotemController.View(1, 1, 0, false, -1, 50, false, true)).op() == RiftTotemController.Op.NONE, "no totem in the inventory: no totem order");
        check(RiftExplosiveChooser.choose(new RiftExplosiveChooser.Situation(20, 0, false, 20, 0, true, 1, false, false, false, false, false, false),
                List.of(new RiftExplosiveChooser.Offer(RiftExplosiveChooser.Option.ANCHOR_4, 99, 0, 1, 1.0, 4, false))).option() == RiftExplosiveChooser.Option.NONE, "an unavailable option is never chosen, however good it looks");
        // ---- hidden information
        check(!RiftFairness.canObserve(10, false, false), "an enemy behind a wall is not observable");
        check(!RiftFairness.canObserve(10, true, true), "the enemy's hidden inventory is never observable");
        check(!RiftFairness.canObserve(RiftFairness.VISION_RANGE + 1, true, false) && RiftFairness.canObserve(20, true, false), "vision is limited by distance and line of sight");
        RiftThreatLedger led = new RiftThreatLedger();
        check(!led.put(new RiftThreatLedger.Hazard("behindWall", RiftThreatLedger.Kind.CRYSTAL, 20, 5, false)) && led.size() == 0 && led.rejectedHidden == 1, "the threat ledger refuses hazards that were not observable");
        Set<String> comps = Arrays.stream(RiftSubTickEngine.Snapshot.class.getRecordComponents()).map(c -> c.getName()).collect(Collectors.toSet());
        Set<String> allowed = Set.of("tick", "epoch", "nanos", "selfHealth", "selfAbsorption", "offhandTotem", "spareTotems", "incomingThreat", "enemyDistance", "attackReady", "targetId", "popObserved", "firstLethalTick", "ticksToAttackReady");
        check(allowed.containsAll(comps), "the worker thread's snapshot holds only RIFT's own state and observable facts " + comps.stream().filter(c -> !allowed.contains(c)).toList());
        double[] pr = RiftQuadAnchor.predictTarget(new double[]{0, 0, 0}, new double[]{0.2, 0, 0}, 1000);
        check(pr[0] <= RiftQuadAnchor.MAX_PREDICT_BLOCKS + 1e-9, "target prediction uses observed velocity only and is clamped (no perfect tracking)");
        // ---- health and attack damage
        check(RiftFairness.attributesAreVanilla(20, 1.0) && !RiftFairness.attributesAreVanilla(40, 1.0) && !RiftFairness.attributesAreVanilla(20, 5.0), "attribute gate: 20 health and 1.0 base damage only");

        // ================== Part 2: source audit ==================
        Path root = Paths.get("src/main/java/dev/rift");
        if (!Files.isDirectory(root)) { System.out.println("SKIP source audit (run from the project root)"); finish(); return; }
        Map<String, List<String>> src = new TreeMap<>();
        for (String dir : List.of("entity", "ai")) try (var st = Files.walk(root.resolve(dir))) {
            for (Path p : st.filter(x -> x.toString().endsWith(".java")).toList()) src.put(root.relativize(p).toString(), strip(Files.readString(p)));
        }
        record Rule(String name, Pattern re, Pattern allow) {}
        List<Rule> rules = List.of(
                new Rule("free velocity writes", Pattern.compile("setDeltaMovement|addDeltaMovement|\\.push\\("), null),
                new Rule("teleporting", Pattern.compile("teleportTo|\\.teleport\\(|randomTeleport|absMoveTo|(?<!getNavigation\\(\\))\\.moveTo\\("), null),
                new Rule("position writes", Pattern.compile("\\bsetPos\\("), Pattern.compile("(charge|arrow|pearl|cart|rocket)\\.setPos\\(")),
                new Rule("health/absorption writes", Pattern.compile("setHealth\\(|setAbsorptionAmount\\(|\\.heal\\("), null),
                new Rule("invulnerability or flight tricks", Pattern.compile("setInvulnerable|invulnerableTime|setNoGravity|setOnGround|setInvisible|\\.kill\\("), null),
                new Rule("granting effects", Pattern.compile("addEffect\\(|new MobEffectInstance"), null),
                new Rule("direct damage calls", Pattern.compile("\\.hurtServer\\(|\\.hurt\\("), Pattern.compile("super\\.hurtServer\\(")),
                new Rule("fall distance writes", Pattern.compile("fallDistance\\s*=[^=]"), null),
                new Rule("attribute modifiers", Pattern.compile("addTransientModifier|addPermanentModifier|new AttributeModifier"), null),
                new Rule("attribute base writes", Pattern.compile("setBaseValue\\("), Pattern.compile("movement\\.setBaseValue\\(0\\.10\\)|attackDamage\\.setBaseValue\\(1\\.0\\)|attackAttr\\.setBaseValue\\(baseBefore"
                        + "( \\+ \\(dev\\.rift\\.ai\\.RiftCrit\\.CRIT_MULTIPLIER - 1\\.0\\) \\* attackAttr\\.getValue\\(\\))?\\)")));
        int violations = 0;
        for (Rule r : rules) {
            List<String> bad = new ArrayList<>();
            for (var f : src.entrySet()) { List<String> ls = f.getValue(); for (int i = 0; i < ls.size(); i++) {
                Matcher m = r.re().matcher(ls.get(i)); while (m.find()) { if (r.allow() != null && r.allow().matcher(ls.get(i)).find()) continue; bad.add(f.getKey() + ":" + (i + 1) + " " + ls.get(i).trim()); } } }
            check(bad.isEmpty(), "source audit: no " + r.name() + (bad.isEmpty() ? "" : " -> " + bad));
            violations += bad.size();
        }
        List<String> bot = src.get("entity/RiftCombatBot.java");
        // exactly one explosion call (the anchor's, with the vanilla damage source) and it must not use a custom damage calculator
        List<String> expl = new ArrayList<>(); for (int i = 0; i < bot.size(); i++) if (bot.get(i).contains(".explode(")) expl.add((i + 1) + ":" + bot.get(i).trim());
        check(expl.size() == 1 && String.join(" ", bot).contains("badRespawnPointExplosion") && !String.join(" ", bot).contains("ExplosionDamageCalculator"),
                "exactly one explode() call (the anchor, vanilla damage source, no custom damage calculator) " + expl);
        // discard(): only RIFT's own cart/arrow and the opt-in pearl catch, which must be guarded
        List<String> disc = new ArrayList<>(); for (int i = 0; i < bot.size(); i++) if (bot.get(i).contains(".discard()")) disc.add(bot.get(i).trim() + (i > 0 ? " <- " + bot.get(i - 1).trim() + " <- " + bot.get(Math.max(0, i - 3)).trim() : ""));
        boolean discOk = true; for (int i = 0; i < bot.size(); i++) if (bot.get(i).contains(".discard()")) {
            String l = bot.get(i); boolean own = l.contains("lastPlacedCart.discard()") || l.contains("instaCart.discard()");
            boolean guarded = false; for (int k = Math.max(0, i - 4); k <= i; k++) if (bot.get(k).contains("UNVANILLA_PEARL_CATCH")) guarded = true;
            if (!own && !guarded) { discOk = false; disc.add("UNGUARDED " + l.trim()); } }
        check(discOk, "entity removal only for RIFT's own cart and the guarded opt-in pearl catch");
        check(Files.readString(root.resolve("entity/RiftCombatBot.java")).contains("UNVANILLA_PEARL_CATCH = Boolean.getBoolean(\"rift.unvanillaPearlCatch\")"), "the non-vanilla pearl catch defaults to OFF");
        // attributes: exactly the vanilla set
        String all = String.join("\n", bot); int a = all.indexOf("createAttributes()"); String blk = all.substring(a, all.indexOf(";", all.indexOf("FOLLOW_RANGE", a)) + 1);
        Matcher am = Pattern.compile("\\.add\\(Attributes\\.(\\w+),\\s*([0-9.]+)\\)").matcher(blk); Map<String, Double> attrs = new TreeMap<>(); while (am.find()) attrs.put(am.group(1), Double.parseDouble(am.group(2)));
        check(attrs.equals(Map.of("MAX_HEALTH", 20.0, "MOVEMENT_SPEED", 0.10, "ATTACK_DAMAGE", 1.0, "FOLLOW_RANGE", 96.0)), "base attributes are exactly 20 health, 0.10 speed, 1.0 damage, follow range " + attrs);
        check(RiftFairness.attributesAreVanilla(attrs.get("MAX_HEALTH"), attrs.get("ATTACK_DAMAGE")), "the bot's real attributes pass the attribute gate");
        // every melee attack goes through the gate with vanilla reach 3.0
        Matcher gm = Pattern.compile("RiftFairness\\.attackAllowed\\(([^;]*)\\)\\)").matcher(all); boolean sawGate = false, reachOk = true;
        while (gm.find()) { sawGate = true; if (!gm.group(1).trim().endsWith("3.0")) reachOk = false; }
        check(sawGate && reachOk, "the melee attack path calls RiftFairness.attackAllowed with reach 3.0");
        check(all.contains("super.doHurtTarget("), "damage is dealt by vanilla doHurtTarget, not a hand-written damage call");
        System.out.println("audit scanned " + src.size() + " files, " + src.values().stream().mapToInt(List::size).sum() + " lines; violations: " + violations);
        finish();
    }

    static void finish() { System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED"); System.exit(fails == 0 ? 0 : 1); }

    /** Removes comments and string literals so the audit only sees executable code; keeps line numbers. */
    static List<String> strip(String text) {
        StringBuilder sb = new StringBuilder(); int n = text.length(); boolean block = false;
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i), d = i + 1 < n ? text.charAt(i + 1) : 0;
            if (block) { if (c == '*' && d == '/') { block = false; i++; } else if (c == '\n') sb.append('\n'); continue; }
            if (c == '/' && d == '*') { block = true; i++; continue; }
            if (c == '/' && d == '/') { while (i < n && text.charAt(i) != '\n') i++; sb.append('\n'); continue; }
            if (c == '"') { sb.append('"'); i++; while (i < n && text.charAt(i) != '"') { if (text.charAt(i) == '\\') i++; i++; } sb.append('"'); continue; }
            sb.append(c);
        }
        return Arrays.asList(sb.toString().split("\n", -1));
    }
}
