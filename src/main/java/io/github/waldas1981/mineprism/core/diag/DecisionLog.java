package io.github.waldas1981.mineprism.core.diag;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Bounded, structured log of agent decisions. Each entry records the tick, a category, the observed facts
 * that drove the decision, the chosen plan, its expected benefit and (later) the outcome.
 *
 * <p>Entries contain only game-state facts produced by the agent itself (no file paths, account names,
 * server addresses or chat), so they are safe to show in game or write to the log file.
 */
public final class DecisionLog {
	public enum Kind {
		GOAL, ACTION, OUTCOME, FAILURE, RECOVERY, INVENTORY, SAFETY, INFO
	}

	public record Entry(long tick, Kind kind, String summary, String facts, double expectedBenefit) {
		public String format() {
			StringBuilder sb = new StringBuilder();
			sb.append('[').append(tick).append("] ").append(kind).append(": ").append(summary);
			if (!Double.isNaN(expectedBenefit)) sb.append(String.format(" (score %.2f)", expectedBenefit));
			if (facts != null && !facts.isEmpty()) sb.append(" | ").append(facts);
			return sb.toString();
		}
	}

	private final int capacity;
	private final Deque<Entry> entries = new ArrayDeque<>();
	private Consumer<Entry> sink = e -> {
	};
	private String lastSummary = "";
	private long lastTick = Long.MIN_VALUE;

	public DecisionLog(int capacity) {
		this.capacity = Math.max(8, capacity);
	}

	/** Optional external sink (e.g. the mod logger when verbose logging is enabled). */
	public void setSink(Consumer<Entry> sink) {
		this.sink = sink == null ? e -> {
		} : sink;
	}

	private final long[] kindCounts = new long[Kind.values().length];

	private final java.util.Map<String, Long> actionCounts = new java.util.TreeMap<>();

	/**
	 * Technique name of an action summary: the text before the first ':', '(', '|' or " -> " ("block clutch: catch"
	 * gives "block clutch"), lower case.
	 */
	public static String actionKey(String summary) {
		String s = summary == null ? "" : summary;
		int cut = s.length();
		for (String c : new String[] {":", "(", "|", " -> "}) {
			int i = s.indexOf(c);
			if (i >= 0 && i < cut) cut = i;
		}
		String k = s.substring(0, cut).strip().toLowerCase(java.util.Locale.ROOT);
		return k.isEmpty() ? "?" : k;
	}

	/** ACTION entries per technique ({@link #actionKey}) since this log was created (survives {@link #clear()}). */
	public synchronized java.util.Map<String, Long> actionCounts() {
		return new java.util.LinkedHashMap<>(actionCounts);
	}

	/** Entries of a kind added so far (after collapsing repeats), including ones already evicted. */
	public synchronized long count(Kind kind) {
		return kindCounts[kind.ordinal()];
	}

	public synchronized void add(long tick, Kind kind, String summary, String facts, double expectedBenefit) {
		// Collapse identical consecutive entries within 20 ticks to keep the log readable.
		if (summary.equals(lastSummary) && tick - lastTick < 20) return;
		kindCounts[kind.ordinal()]++;
		if (kind == Kind.ACTION) actionCounts.merge(actionKey(summary), 1L, Long::sum);
		lastSummary = summary;
		lastTick = tick;
		Entry e = new Entry(tick, kind, summary, facts, expectedBenefit);
		entries.addLast(e);
		while (entries.size() > capacity) entries.removeFirst();
		sink.accept(e);
	}

	public void add(long tick, Kind kind, String summary) {
		add(tick, kind, summary, "", Double.NaN);
	}

	public synchronized List<Entry> recent(int n) {
		List<Entry> all = new ArrayList<>(entries);
		return all.subList(Math.max(0, all.size() - n), all.size());
	}

	public synchronized int size() {
		return entries.size();
	}

	public synchronized void clear() {
		entries.clear();
		lastSummary = "";
		lastTick = Long.MIN_VALUE;
	}
}
