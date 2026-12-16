package io.github.waldas1981.mineprism.core.combat;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Projectile trajectory simulation and aim solving using the 26.3 tick order
 * ({@code pos += v; v *= drag; v.y -= gravity}) read from {@code AbstractArrow#tick}.
 */
public final class Ballistics {
	/** Physical parameters of one projectile type. */
	public record Projectile(double speed, double gravity, double drag, double waterDrag) {
		public static final double ARROW_GRAVITY = 0.05;

		public static Projectile bow(double power) {
			return new Projectile(3.0 * MeleeRules.clamp(power, 0, 1), ARROW_GRAVITY, 0.99, 0.6);
		}

		public static Projectile crossbowArrow() {
			return new Projectile(3.15, ARROW_GRAVITY, 0.99, 0.6);
		}

		public static Projectile trident() {
			return new Projectile(2.5, ARROW_GRAVITY, 0.99, 0.99);
		}

		/** Ender pearl (power 1.5). Gravity 0.03 is the ThrowableProjectile default (not re-verified in 26.3 code). */
		public static Projectile pearl() {
			return new Projectile(1.5, 0.03, 0.99, 0.8);
		}

		/** Snowball / egg (power 1.5, ThrowableProjectile gravity 0.03 and drag 0.99, as the pearl). */
		public static Projectile snowball() {
			return new Projectile(1.5, 0.03, 0.99, 0.8);
		}

		/**
		 * Fishing hook (probe round 18: gravity 0.03, inertia 0.92). Launch speed is {@code 0.6 + ~0.5 * |dir|} in
		 * {@code FishingHook}'s constructor; about 1.1 for a level cast. Estimate.
		 */
		public static Projectile fishingHook() {
			return new Projectile(1.1, 0.03, 0.92, 0.92);
		}

		/** Splash/lingering potion thrown by a player (power 0.5, gravity 0.05) — hypothesis, see research notes. */
		public static Projectile splashPotion() {
			return new Projectile(0.5, 0.05, 0.99, 0.8);
		}
	}

	private Ballistics() {
	}

	/** Bow draw power after {@code ticksHeld} ticks ({@code BowItem#getPowerForTime}). */
	public static double bowPower(int ticksHeld) {
		double p = ticksHeld / 20.0;
		p = (p * p + p * 2.0) / 3.0;
		return Math.min(1.0, p);
	}

	/** Unit direction vector for a yaw/pitch as in {@code Projectile#shootFromRotation}. */
	public static Vec3d direction(double yawDeg, double pitchDeg) {
		double y = Math.toRadians(yawDeg), p = Math.toRadians(pitchDeg);
		return new Vec3d(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
	}

	/**
	 * Simulates a shot in still air (no collisions).
	 *
	 * @return position after each tick; index 0 is the position after the first tick
	 */
	public static Vec3d[] simulate(Vec3d origin, Vec3d velocity, Projectile p, int ticks) {
		Vec3d[] out = new Vec3d[Math.max(0, ticks)];
		Vec3d pos = origin, v = velocity;
		for (int i = 0; i < out.length; i++) {
			pos = pos.add(v);
			v = v.scale(p.drag());
			v = new Vec3d(v.x(), v.y() - p.gravity(), v.z());
			out[i] = pos;
		}
		return out;
	}

	/** Horizontal distance and height after {@code t} ticks for launch speed {@code s} at pitch angle (up positive). */
	private static double[] state(double s, double elevRad, Projectile p, int t) {
		double vh = s * Math.cos(elevRad), vy = s * Math.sin(elevRad);
		double h = 0, y = 0;
		for (int i = 0; i < t; i++) {
			h += vh;
			y += vy;
			vh *= p.drag();
			vy = vy * p.drag() - p.gravity();
		}
		return new double[] {h, y};
	}

	/** Result of an aim solution. {@code pitch} uses Minecraft convention (negative = up). */
	public record Solution(double yaw, double pitch, int flightTicks, Vec3d aimPoint) {
	}

	/**
	 * Finds the low-arc pitch that makes the projectile pass through a static point.
	 *
	 * @return pitch in Minecraft degrees, or NaN if out of range
	 */
	public static double solvePitch(Vec3d from, Vec3d to, Projectile p, int maxTicks) {
		double dh = to.horizontalDistanceTo(from);
		double dy = to.y() - from.y();
		// Sweep elevation from -60° to 60°, find the first sign change of the height error at the target distance.
		double prevErr = Double.NaN, prevAng = 0;
		for (double ang = -60; ang <= 60.0001; ang += 1.0) {
			double err = heightErrorAt(dh, dy, Math.toRadians(ang), p, maxTicks);
			if (!Double.isNaN(err) && !Double.isNaN(prevErr) && Math.signum(err) != Math.signum(prevErr)) {
				double lo = prevAng, hi = ang, elo = prevErr;
				for (int i = 0; i < 40; i++) {
					double mid = (lo + hi) / 2;
					double em = heightErrorAt(dh, dy, Math.toRadians(mid), p, maxTicks);
					if (Double.isNaN(em)) break;
					if (Math.signum(em) == Math.signum(elo)) {
						lo = mid;
						elo = em;
					} else {
						hi = mid;
					}
				}
				return -(lo + hi) / 2;
			}
			if (!Double.isNaN(err)) {
				prevErr = err;
				prevAng = ang;
			}
		}
		return Double.NaN;
	}

	/** Projectile height minus target height when the projectile reaches horizontal distance {@code dh}. */
	private static double heightErrorAt(double dh, double dy, double elev, Projectile p, int maxTicks) {
		double vh = p.speed() * Math.cos(elev), vy = p.speed() * Math.sin(elev);
		double h = 0, y = 0;
		for (int i = 0; i < maxTicks; i++) {
			double nh = h + vh, ny = y + vy;
			if (nh >= dh) {
				double f = vh <= 1e-9 ? 0 : (dh - h) / (nh - h);
				return (y + (ny - y) * f) - dy;
			}
			h = nh;
			y = ny;
			vh *= p.drag();
			vy = vy * p.drag() - p.gravity();
			if (vh < 1e-4) return Double.NaN;
		}
		return Double.NaN;
	}

	/** Ticks needed to cover horizontal distance {@code dh} at the given Minecraft pitch. */
	public static int flightTicks(double dh, double pitchDeg, Projectile p, int maxTicks) {
		double vh = p.speed() * Math.cos(Math.toRadians(-pitchDeg));
		double h = 0;
		for (int i = 1; i <= maxTicks; i++) {
			h += vh;
			if (h >= dh) return i;
			vh *= p.drag();
		}
		return -1;
	}

	/**
	 * Iterative lead solution against a target predicted by {@code predictor} (feet position after t ticks).
	 * Aims at {@code aimHeight} above the predicted feet position.
	 */
	public static Solution lead(Vec3d eye, java.util.function.IntFunction<Vec3d> predictor, double aimHeight,
			Projectile p, int maxTicks) {
		int t = 0;
		Vec3d aim = predictor.apply(0).add(0, aimHeight, 0);
		double pitch = Double.NaN;
		for (int iter = 0; iter < 6; iter++) {
			aim = predictor.apply(t).add(0, aimHeight, 0);
			pitch = solvePitch(eye, aim, p, maxTicks);
			if (Double.isNaN(pitch)) return null;
			int nt = flightTicks(aim.horizontalDistanceTo(eye), pitch, p, maxTicks);
			if (nt < 0) return null;
			if (nt == t) break;
			t = nt;
		}
		double yaw = Math.toDegrees(Math.atan2(-(aim.x() - eye.x()), aim.z() - eye.z()));
		return new Solution(yaw, pitch, t, aim);
	}

	/** Expected arrow damage on impact before armour: {@code ceil(speed × baseDamage)}. */
	public static double arrowImpactDamage(double speedAtImpact, double baseDamage) {
		return Math.ceil(speedAtImpact * baseDamage);
	}

	/** Arrow base damage with Power level n (vanilla: +0.5 per level + 0.5, i.e. 2 + 0.5(n+1) for n ≥ 1). */
	public static double arrowBaseDamage(int powerLevel) {
		return 2.0 + (powerLevel <= 0 ? 0 : 0.5 * powerLevel + 0.5);
	}
}
