package io.github.waldas1981.mineprism.core.sim;

import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.LatencyProfiler;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.junit.Test;

/**
 * Repeatable match matrix in the {@link DuelSim} model: every opponent style x kit x seed. Prints a report
 * ("MinePrism sim ...") and writes build/mineprism-sim.txt. These are results in a simplified model, not in
 * Minecraft; they are for comparing versions of the decision code under identical conditions.
 */
public class SimMatchTest {
	public static final int SEEDS = Integer.getInteger("mineprism.sim.seeds", 8);
	public static final int MAX_TICKS = 2400;

	public static final class Row {
		public final DuelSim.Style style;
		public final DuelSim.Kit kit;
		public int win, loss, draw, n;
		public double survival, dealt, taken, healed, hits, taken_hits, swings, failures;
		public final Map<String, Integer> act = new TreeMap<>(), out = new TreeMap<>(), open = new TreeMap<>();
		final LatencyProfiler lat = new LatencyProfiler(200000, 2_000_000);

		Row(DuelSim.Style s, DuelSim.Kit k) {
			style = s;
			kit = k;
		}
	}

	/** The baseline matrix: both kits against the six original opponents (comparable across versions). */
	public static List<Row> runMatrix(AgentConfig base, int seeds) {
		return runMatrix(base, seeds, DuelSim.Style.BASELINE);
	}

	public static List<Row> runMatrix(AgentConfig base, int seeds, List<DuelSim.Style> styles) {
		List<Row> rows = new ArrayList<>();
		for (DuelSim.Kit kit : DuelSim.Kit.values()) {
			for (DuelSim.Style st : styles) {
				Row r = new Row(st, kit);
				for (int s = 1; s <= seeds; s++) {
					AgentConfig c = base.copy();
					DuelSim sim = new DuelSim(c, st, kit, 1000L * st.ordinal() + 37L * s + kit.ordinal());
					sim.latencySink = r.lat;
					DuelSim.Result res = sim.run(MAX_TICKS);
					r.n++;
					switch (res.outcome) {
						case WIN -> r.win++;
						case LOSS -> r.loss++;
						default -> r.draw++;
					}
					r.survival += res.outcome == DuelSim.Outcome.LOSS ? res.ticks : MAX_TICKS;
					r.dealt += res.damageDealt;
					r.taken += res.damageTaken;
					r.healed += res.healed;
					r.hits += res.hitsLanded;
					r.taken_hits += res.hitsTaken;
					r.swings += res.swings;
					r.failures += res.failures;
					res.activations.forEach((k, v) -> r.act.merge(k, v, Integer::sum));
					res.outcomes.forEach((k, v) -> r.out.merge(k, v, Integer::sum));
					res.openings.forEach((k, v) -> r.open.merge(k, v, Integer::sum));
				}
				rows.add(r);
			}
		}
		return rows;
	}

	public static String format(List<Row> rows) {
		StringBuilder b = new StringBuilder();
		b.append("| kit | opponent | W-L-D | survival s | dmg dealt/taken | heal | hits/swings | failed | decide p95 ms |\n");
		b.append("|---|---|---|---|---|---|---|---|---|\n");
		int w = 0, l = 0, d = 0;
		for (Row r : rows) {
			w += r.win;
			l += r.loss;
			d += r.draw;
			b.append(String.format(Locale.ROOT, "| %s | %s | %d-%d-%d | %.1f | %.1f / %.1f | %.1f | %.1f / %.1f | %.1f | %.3f |\n",
					r.kit, r.style, r.win, r.loss, r.draw, r.survival / r.n / 20.0, r.dealt / r.n, r.taken / r.n, r.healed / r.n,
					r.hits / r.n, r.swings / r.n, r.failures / r.n, r.lat.stats().p95Ms()));
		}
		b.append(String.format(Locale.ROOT, "\nTotal W-L-D %d-%d-%d (%d matches)\n", w, l, d, w + l + d));
		for (Row r : rows) {
			b.append("\n").append(r.kit).append(" vs ").append(r.style).append(": activations ").append(r.act)
					.append("\n    outcomes ").append(r.out);
			if (!r.open.isEmpty()) b.append("\n    openings ").append(r.open);
		}
		return b.toString();
	}

	@Test
	public void matchMatrix() {
		List<Row> rows = runMatrix(new AgentConfig(), SEEDS);
		String report = format(rows);
		for (String line : report.split("\n")) System.out.println("MinePrism sim " + line);
		File f = new File("build/mineprism-sim.txt");
		f.getParentFile().mkdirs();
		try (FileWriter wr = new FileWriter(f)) {
			wr.write(report);
		} catch (IOException ignored) {
			// reporting only
		}
		// Loose sanity bounds only; the numbers are reported, not promised.
		for (Row r : rows) assertTrue(r.kit + " vs " + r.style + ": no swings at all", r.swings > 0);
	}

	private static int open(List<Row> rows, DuelSim.Style st, DuelSim.Kit kit, int id, String field) {
		int n = 0;
		for (Row r : rows)
			if (r.style == st && (kit == null || r.kit == kit)) n += r.open.getOrDefault("#" + id + " " + field, 0);
		return n;
	}

	/**
	 * Activation of the openings that the baseline opponents never offer. Each targeted opponent must make the agent
	 * detect (and act on) its opening at least once over the seeds; how often it is confirmed is reported, not promised.
	 */
	@Test
	public void openingsMatrix() {
		List<Row> rows = runMatrix(new AgentConfig(), SEEDS, DuelSim.Style.OPENINGS);
		String report = format(rows);
		for (String line : report.split("\n")) System.out.println("MinePrism sim-openings " + line);
		File f = new File("build/mineprism-sim-openings.txt");
		f.getParentFile().mkdirs();
		try (FileWriter wr = new FileWriter(f)) {
			wr.write(report);
		} catch (IOException ignored) {
			// reporting only
		}
		Object[][] expect = {
				{DuelSim.Style.SPAMMER, null, 56},
				{DuelSim.Style.PEARLER, null, 59},
				{DuelSim.Style.BLOCKER, DuelSim.Kit.UTILITY, 63},
				{DuelSim.Style.BLOCKER, null, 60},
				{DuelSim.Style.POTTER, null, 65},
				{DuelSim.Style.TOTEMER, null, 64},
				{DuelSim.Style.TOTEMER, null, 69}};
		for (Object[] e : expect) {
			DuelSim.Style st = (DuelSim.Style) e[0];
			DuelSim.Kit kit = (DuelSim.Kit) e[1];
			int id = (Integer) e[2];
			assertTrue("#" + id + " never detected vs " + st, open(rows, st, kit, id, "episodes") > 0);
			assertTrue("#" + id + " detected but never acted on vs " + st, open(rows, st, kit, id, "actedEpisodes") > 0);
		}
	}
}
