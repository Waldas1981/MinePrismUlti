package io.github.waldas1981.mineprism.core.math;

import java.util.SplittableRandom;

/**
 * Reproducible randomness for human-like variation. Every source of variation in the agent draws from an
 * instance of this class, so tests (and bug reports that include the seed) can replay behaviour exactly.
 */
public final class SeededRandom {
	private final long seed;
	private SplittableRandom rnd;

	public SeededRandom(long seed) {
		this.seed = seed;
		this.rnd = new SplittableRandom(seed);
	}

	public long seed() {
		return seed;
	}

	public void reset() {
		rnd = new SplittableRandom(seed);
	}

	public double nextDouble() {
		return rnd.nextDouble();
	}

	public double range(double lo, double hi) {
		return lo + (hi - lo) * rnd.nextDouble();
	}

	public int rangeInt(int loInclusive, int hiInclusive) {
		if (hiInclusive <= loInclusive) return loInclusive;
		return loInclusive + rnd.nextInt(hiInclusive - loInclusive + 1);
	}

	public boolean chance(double p) {
		return rnd.nextDouble() < p;
	}

	/** Gaussian sample clamped to +-{@code clampSigmas} standard deviations (bounded variation). */
	public double gaussian(double mean, double sigma, double clampSigmas) {
		// Box-Muller on the splittable stream.
		double u1 = Math.max(1.0e-12, rnd.nextDouble()), u2 = rnd.nextDouble();
		double z = Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2 * Math.PI * u2);
		z = Math.max(-clampSigmas, Math.min(clampSigmas, z));
		return mean + sigma * z;
	}
}
