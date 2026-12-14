package io.github.waldas1981.mineprism.core.diag;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Two numbers the agent cannot fake: how often its world actions fail verification, and how many ticks pass
 * between a situation appearing and the agent's first response to it.
 *
 * <ul>
 * <li><b>Failed-action rate</b> = verified failures / issued world actions (placements, pickups, block breaks,
 * item uses). A failure is what the verifiers report: a placement or pickup not observed, a shield not disabled,
 * water that did not clear a web, a heal without effect, an inventory desync.</li>
 * <li><b>Reaction latency</b> per trigger (e.g. {@code web}, {@code hostile-fluid}, {@code dangerous-fall}):
 * {@link #trigger} on the tick the condition first appears, {@link #respond} on the tick the first matching
 * action is issued. Includes the deliberately humanlike reaction delay and aim time, so it is the
 * end-to-end figure.</li>
 * </ul>
 * All in ticks (50 ms at 20 TPS); bounded memory (last 64 latencies per trigger).
 */
public final class ActionMetrics {
	private static final int KEEP = 64;

	private static final class Series {
		final int[] ring = new int[KEEP];
		int size, next;
		long open = Long.MIN_VALUE;
		int missed;

		void add(int v) {
			ring[next] = v;
			next = (next + 1) % KEEP;
			if (size < KEEP) size++;
		}

		int[] sorted() {
			int[] c = Arrays.copyOf(ring, size);
			Arrays.sort(c);
			return c;
		}
	}

	private final Map<String, Series> series = new LinkedHashMap<>();
	private long actions, failures;

	public void action() {
		actions++;
	}

	public void failure() {
		failures++;
	}

	public long actions() {
		return actions;
	}

	public long failures() {
		return failures;
	}

	/** Failures per issued action (NaN before the first action). */
	public double failedActionRate() {
		return actions == 0 ? Double.NaN : (double) failures / actions;
	}

	/** The condition appeared (no effect while an earlier trigger of the same kind is still open). */
	public void trigger(String kind, long tick) {
		Series s = series.computeIfAbsent(kind, k -> new Series());
		if (s.open == Long.MIN_VALUE) s.open = tick;
	}

	/** The first response to an open trigger; returns the latency in ticks, or -1 if none was open. */
	public int respond(String kind, long tick) {
		Series s = series.get(kind);
		if (s == null || s.open == Long.MIN_VALUE) return -1;
		int lat = (int) Math.max(0, tick - s.open);
		s.add(lat);
		s.open = Long.MIN_VALUE;
		return lat;
	}

	/** The condition went away without any response (counted, no latency sample). */
	public void lapse(String kind) {
		Series s = series.get(kind);
		if (s == null || s.open == Long.MIN_VALUE) return;
		s.open = Long.MIN_VALUE;
		s.missed++;
	}

	public boolean open(String kind) {
		Series s = series.get(kind);
		return s != null && s.open != Long.MIN_VALUE;
	}

	/** Median latency in ticks for a trigger kind (NaN without samples). */
	public double medianTicks(String kind) {
		Series s = series.get(kind);
		if (s == null || s.size == 0) return Double.NaN;
		int[] c = s.sorted();
		return c[c.length / 2];
	}

	public int samples(String kind) {
		Series s = series.get(kind);
		return s == null ? 0 : s.size;
	}

	/** Trigger kinds seen so far, in first-seen order. */
	public java.util.List<String> kinds() {
		return java.util.List.copyOf(series.keySet());
	}

	public void reset() {
		series.clear();
		actions = failures = 0;
	}

	public String summary() {
		StringBuilder b = new StringBuilder();
		b.append(String.format(Locale.ROOT, "failed actions %d/%d", failures, actions));
		if (actions > 0) b.append(String.format(Locale.ROOT, " (%.0f%%)", 100.0 * failures / actions));
		for (Map.Entry<String, Series> e : series.entrySet()) {
			Series s = e.getValue();
			if (s.size == 0 && s.missed == 0) continue;
			int[] c = s.sorted();
			b.append(" | react ").append(e.getKey()).append(": ");
			if (c.length > 0) {
				b.append(String.format(Locale.ROOT, "median %d t, max %d t (n=%d)", c[c.length / 2], c[c.length - 1], c.length));
			}
			if (s.missed > 0) b.append(c.length > 0 ? ", " : "").append(s.missed).append(" unanswered");
		}
		return b.toString();
	}
}
