package io.github.waldas1981.mineprism.core.tactics;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Per-tactic counters: how often an opening was detected, how often the agent acted on it, how often the outcome was
 * observed (confirmed), and the latency from first detection to first action. An "episode" is a run of consecutive
 * detection ticks (gaps of up to 3 ticks are bridged).
 */
public final class OpeningStats {
	public static final class Counter {
		public long detectedTicks, episodes, actedTicks, actedEpisodes, confirmed;
		public long latencySum, latencyN;
		long lastDetect = Long.MIN_VALUE, episodeStart, lastActEpisode = -1, lastConfirmEpisode = -1, lastAct = Long.MIN_VALUE;

		public double meanLatency() {
			return latencyN == 0 ? Double.NaN : (double) latencySum / latencyN;
		}
	}

	private final Map<Integer, Counter> byId = new TreeMap<>();

	public Counter get(int id) {
		return byId.computeIfAbsent(id, k -> new Counter());
	}

	public void detected(int id, long tick) {
		Counter c = get(id);
		c.detectedTicks++;
		if (c.lastDetect == Long.MIN_VALUE || tick - c.lastDetect > 3) {
			c.episodes++;
			c.episodeStart = tick;
		}
		c.lastDetect = tick;
	}

	public void acted(int id, long tick) {
		Counter c = get(id);
		c.actedTicks++;
		c.lastAct = tick;
		if (c.lastActEpisode != c.episodes) {
			c.lastActEpisode = c.episodes;
			c.actedEpisodes++;
			c.latencySum += tick - c.episodeStart;
			c.latencyN++;
		}
	}

	/** The outcome of an opening we acted on within the last {@code withinTicks} ticks was observed. */
	public boolean confirm(int id, long tick, int withinTicks) {
		Counter c = get(id);
		if (c.lastAct == Long.MIN_VALUE || tick - c.lastAct > withinTicks || c.lastConfirmEpisode == c.episodes
				|| c.lastActEpisode != c.episodes) return false;
		c.lastConfirmEpisode = c.episodes;
		c.confirmed++;
		return true;
	}

	public Map<Integer, Counter> all() {
		return byId;
	}

	public String summary() {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<Integer, Counter> e : byId.entrySet()) {
			Counter c = e.getValue();
			if (sb.length() > 0) sb.append(", ");
			sb.append(String.format(Locale.ROOT, "#%d %d/%d/%d", e.getKey(), c.episodes, c.actedEpisodes, c.confirmed));
		}
		return sb.length() == 0 ? "none yet" : sb + " (detected/acted/confirmed episodes)";
	}
}
