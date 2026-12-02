import dev.rift.ai.*;
import dev.rift.ai.RiftAerial.*;

public class AerialTest {
    static int fails = 0;
    static void check(boolean ok, String msg) { System.out.println((ok ? "PASS " : "FAIL ") + msg); if (!ok) fails++; }

    public static void main(String[] a) {
        weapons(); pearl(); aerial(12, 0); aerial(9, 0); aerial(14, 2); aerial(12, 0, 0.12, 0); aerial(10, 0, -0.1, 0); aerial(12, 0, 0, 0.15); catches();
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static void weapons() {
        var w = new RiftWeaponAuthority();
        check(w.resolve(0) == RiftWeaponAuthority.Weapon.SWORD, "base is sword");
        w.setBase(RiftWeaponAuthority.Weapon.AXE);
        w.request(RiftWeaponAuthority.Weapon.MACE, RiftWeaponAuthority.COMBO, 5, 10);
        check(w.resolve(12) == RiftWeaponAuthority.Weapon.MACE, "combo holds");
        check(!w.request(RiftWeaponAuthority.Weapon.SWORD, RiftWeaponAuthority.TACTIC, 5, 12), "lower priority rejected");
        check(w.request(RiftWeaponAuthority.Weapon.GOLDEN_APPLE, RiftWeaponAuthority.SURVIVAL, 50, 12), "survival preempts");
        check(w.resolve(30) == RiftWeaponAuthority.Weapon.GOLDEN_APPLE, "apple holds");
        w.release(RiftWeaponAuthority.Weapon.GOLDEN_APPLE);
        check(w.resolve(31) == RiftWeaponAuthority.Weapon.AXE, "release falls back to base");
        w.request(RiftWeaponAuthority.Weapon.MACE, RiftWeaponAuthority.COMBO, 3, 40);
        check(w.resolve(44) == RiftWeaponAuthority.Weapon.AXE, "expiry falls back to base");
    }

    static void pearl() {
        double[][] targets = {{20, 0, 0}, {10, 3, 10}, {25, -4, 5}, {-15, 0, 18}};
        for (double[] t : targets) {
            var th = RiftAerial.Pearl.solve(0, 1.6, 0, t[0], t[1], t[2]);
            check(th.miss() < 1.0, String.format("pearl solves to (%.0f,%.0f,%.0f) miss=%.2f pitch=%.1f t=%d", t[0], t[1], t[2], th.miss(), th.pitch(), th.ticks()));
        }
        // landing on flat ground at y=0
        var th = RiftAerial.Pearl.solve(0, 1.6, 0, 20, 0, 0);
        var tr = RiftAerial.Pearl.trajectory(0, 1.6, 0, th.yaw(), th.pitch(), 80);
        var hit = RiftAerial.Pearl.landing(0, 1.6, 0,
            -Math.sin(Math.toRadians(th.yaw())) * Math.cos(Math.toRadians(th.pitch())) * 1.5,
            -Math.sin(Math.toRadians(th.pitch())) * 1.5,
            Math.cos(Math.toRadians(th.yaw())) * Math.cos(Math.toRadians(th.pitch())) * 1.5,
            (x, y, z) -> y < 0, 200);
        check(hit != null && Math.abs(hit[0] - 20) < 2.5 && Math.abs(hit[2]) < 2.5, "landing() agrees with solver: " + (hit == null ? "null" : hit[0] + "," + hit[2]));
        check(tr.size() == 80, "trajectory length");
    }

    static void catches() {
        check(RiftAerial.catchPlan(0, 0, 1, 1) == RiftAerial.CatchPlan.INTERCEPT, "pearl on us -> intercept");
        check(RiftAerial.catchPlan(0, 0, 8, 0) == RiftAerial.CatchPlan.AMBUSH, "pearl nearby -> ambush");
        check(RiftAerial.catchPlan(0, 0, 30, 0) == RiftAerial.CatchPlan.IGNORE, "pearl far -> ignore");
    }

    /** Vanilla elytra + gravity sim driving the planner. */
    static void aerial(double dist, double enemyUp) { aerial(dist, enemyUp, 0, 0); }
    static void aerial(double dist, double enemyUp, double evx, double evz) {
        var p = new RiftAerial();
        double x = 0, y = 0, z = 0, vx = 0, vy = 0, vz = 0, fall = 0;
        double ex = dist, ey = enemyUp, ez = 0;
        boolean gliding = false, struck = false;
        double yawNow = 0, pitchNow = 0, fallAtStrike = 0, missAtStrike = 999;
        for (int t = 0; t < 400 && !struck; t++) {
            boolean onGround = y <= 0 && vy <= 0 && !gliding || (y <= ey && false);
            if (y <= 0 && vy <= 0) { y = 0; vy = 0; onGround = true; }
            var in = new Input(x, y, z, vx, vy, vz, ex, ey, ez, evx, 0, evz, onGround, false, fall, true, true);
            var o = p.step(in); if (t % 5 == 0 && System.getenv("DBG") != null) System.out.printf("t=%d %s x=%.1f y=%.1f vx=%.2f vy=%.2f fall=%.1f pitch=%.0f gl=%b%n", t, o.phase, x, y, vx, vy, fall, o.pitch, gliding);
            if (o.throwWindCharge) { vy = 1.45; onGround = false; if (o.launchForward) vx = 0.45; }   // wind charge burst + sprint push
            if (o.deployElytra && !onGround) gliding = true;
            if (o.retractElytra) gliding = false;
            if (o.attack) {
                struck = true; fallAtStrike = fall;
                missAtStrike = Math.sqrt((x - ex) * (x - ex) + (y - ey) * (y - ey) + (z - ez) * (z - ez));
                break;
            }
            if (gliding) {
                yawNow = o.yaw; pitchNow = o.pitch;
                double pr = Math.toRadians(pitchNow), yr = Math.toRadians(yawNow);
                double lx = -Math.sin(yr) * Math.cos(pr), ly = -Math.sin(pr), lz = Math.cos(yr) * Math.cos(pr);
                double hl = Math.sqrt(lx * lx + lz * lz), hs = Math.sqrt(vx * vx + vz * vz);
                double lift = Math.cos(pr); lift = lift * lift;
                vy += 0.08 * (-1 + lift * 0.75);
                if (vy < 0 && hl > 0) { double d = vy * -0.1 * lift; vx += lx * d / hl; vy += d; vz += lz * d / hl; }
                if (pr < 0 && hl > 0) { double d = hs * -Math.sin(pr) * 0.04; vx += -lx * d / hl; vy += d * 3.2; vz += -lz * d / hl; }
                if (hl > 0) { vx += (lx / hl * hs - vx) * 0.1; vz += (lz / hl * hs - vz) * 0.1; }
                vx *= 0.99; vy *= 0.98; vz *= 0.99;
                if (vy > -0.5 && fall > 1) fall = 1;
            } else if (!onGround) {
                vy = (vy - 0.08) * 0.98; vx *= 0.98; vz *= 0.98;
                if (o.steer) { double n = Math.sqrt(o.steerX*o.steerX+o.steerZ*o.steerZ); if (n > 0.01) { vx += o.steerX/n*RiftAerial.STEER_ACCEL; vz += o.steerZ/n*RiftAerial.STEER_ACCEL; double h=Math.sqrt(vx*vx+vz*vz); if (h>0.45){vx*=0.45/h;vz*=0.45/h;} } }
            }
            ex += evx; ez += evz;
            double oy = y; x += vx; y += vy; z += vz;
            if (y < oy) fall += oy - y;
            if (y <= 0 && vy < 0) { y = 0; vy = 0; fall = 0; }
        }
        check(struck, String.format("elytra-mace strikes (enemy %.0f away, +%.0f up, moving %.2f,%.2f) phase=%s", dist, enemyUp, evx, evz, p.phase()));
        if (struck) {
            check(missAtStrike <= 4.1, String.format("strike within reach: %.2f blocks", missAtStrike));
            check(fallAtStrike >= RiftAerial.MIN_SMASH_FALL, String.format("fall distance at strike %.1f", fallAtStrike));
        }
    }
}
