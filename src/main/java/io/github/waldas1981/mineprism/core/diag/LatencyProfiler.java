package io.github.waldas1981.mineprism.core.diag;

import java.util.Arrays;

/**
 * Rolling latency statistics (nanosecond samples, fixed-size ring buffer, no allocation per sample). Used to
 * measure how long perception and decision-making take on the client thread each tick, and the interval
 * between client ticks. Percentiles are computed on demand from a copy (cheap for the default 600 samples).
 */
public final class LatencyProfiler {
	public record Stats(int samples, double meanMs, double p50Ms, double p95Ms, double p99Ms, double maxMs,
			long overBudget) {
		public String format() {
			return samples == 0 ? "n/a"
					: String.format("p50 %.3f / p95 %.3f / p99 %.3f / max %.3f ms (n=%d)", p50Ms, p95Ms, p99Ms, maxMs, samples);
		}
	}

	private final long[] ring;
	private final long budgetNanos;
	private int size, next;
	private long total, overBudget;

	/** @param budgetNanos samples above this count as "over budget" (reported, not enforced) */
	public LatencyProfiler(int capacity, long budgetNanos) {
		this.ring = new long[Math.max(16, capacity)];
		this.budgetNanos = budgetNanos;
	}

	public void record(long nanos) {
		ring[next] = nanos;
		next = (next + 1) % ring.length;
		if (size < ring.length) size++;
		total++;
		if (nanos > budgetNanos) overBudget++;
	}

	public long total() {
		return total;
	}

	public void reset() {
		size = next = 0;
		total = overBudget = 0;
	}

	public Stats stats() {
		if (size == 0) return new Stats(0, 0, 0, 0, 0, 0, 0);
		long[] c = Arrays.copyOf(ring, size);
		Arrays.sort(c);
		long sum = 0;
		for (long v : c) sum += v;
		return new Stats(size, sum / (double) size / 1e6, pct(c, 0.50), pct(c, 0.95), pct(c, 0.99), c[size - 1] / 1e6,
				overBudget);
	}

	private static double pct(long[] sorted, double q) {
		int i = (int) Math.ceil(q * sorted.length) - 1;
		return sorted[Math.max(0, Math.min(sorted.length - 1, i))] / 1e6;
	}
}
