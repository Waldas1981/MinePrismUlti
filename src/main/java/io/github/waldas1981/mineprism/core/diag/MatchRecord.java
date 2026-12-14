package io.github.waldas1981.mineprism.core.diag;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * One line of the opt-in local match log ({@code logs/mineprism-matches.jsonl}): what happened in a session from
 * start to stop, built only from data the agent already has (no world contents, no other players' names).
 * The file is for offline evaluation (e.g. {@code scripts/match_report.py}); nothing reads it back to change the
 * agent's behaviour automatically.
 */
public final class MatchRecord {
	private MatchRecord() {
	}

	/**
	 * @param modVersion  mod version string
	 * @param mcVersion   game version string
	 * @param startTick   agent start tick
	 * @param endTick     tick of the stop
	 * @param endReason   stop reason (e.g. "user", "low health", "disconnect")
	 * @param kitMode     configured kit
	 * @param configHash  hash of the active config (to group runs by settings)
	 * @param log         the decision log (kind counts are cumulative since the log was created)
	 * @param metrics     action metrics for the session
	 */
	public static String json(String modVersion, String mcVersion, long startTick, long endTick, String endReason,
			String kitMode, int configHash, DecisionLog log, ActionMetrics metrics) {
		StringBuilder b = new StringBuilder(256);
		b.append('{');
		str(b, "mod", modVersion).append(',');
		str(b, "mc", mcVersion).append(',');
		b.append("\"ticks\":").append(Math.max(0, endTick - startTick)).append(',');
		str(b, "end", endReason).append(',');
		str(b, "kit", kitMode).append(',');
		b.append("\"config\":\"").append(String.format(Locale.ROOT, "%08x", configHash)).append("\",");
		b.append("\"actions\":").append(metrics.actions()).append(',');
		b.append("\"failures\":").append(metrics.failures()).append(',');
		b.append("\"log\":{");
		boolean first = true;
		for (DecisionLog.Kind k : DecisionLog.Kind.values()) {
			if (!first) b.append(',');
			first = false;
			b.append('"').append(k.name().toLowerCase(Locale.ROOT)).append("\":").append(log.count(k));
		}
		b.append("},\"reaction\":{");
		first = true;
		for (Map.Entry<String, double[]> e : reactions(metrics).entrySet()) {
			if (!first) b.append(',');
			first = false;
			double[] v = e.getValue();
			b.append('"').append(escape(e.getKey())).append("\":{\"median\":").append(fmt(v[0])).append(",\"n\":")
					.append((int) v[1]).append('}');
		}
		b.append("}}");
		return b.toString();
	}

	private static Map<String, double[]> reactions(ActionMetrics m) {
		Map<String, double[]> r = new TreeMap<>();
		for (String k : m.kinds()) {
			r.put(k, new double[] {m.medianTicks(k), m.samples(k)});
		}
		return r;
	}

	private static String fmt(double d) {
		return Double.isNaN(d) ? "null" : String.format(Locale.ROOT, "%.1f", d);
	}

	private static StringBuilder str(StringBuilder b, String key, String value) {
		return b.append('"').append(key).append("\":\"").append(escape(value == null ? "" : value)).append('"');
	}

	static String escape(String s) {
		StringBuilder b = new StringBuilder(s.length());
		for (char c : s.toCharArray()) {
			switch (c) {
				case '"' -> b.append("\\\"");
				case '\\' -> b.append("\\\\");
				case '\n' -> b.append("\\n");
				case '\r' -> b.append("\\r");
				case '\t' -> b.append("\\t");
				default -> {
					if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
					else b.append(c);
				}
			}
		}
		return b.toString();
	}
}
