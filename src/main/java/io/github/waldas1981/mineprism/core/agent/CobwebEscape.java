package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Chooses how to get out of cobwebs and explains why. Every option gets an estimated time to freedom (ticks) and a
 * resource penalty; the lowest score wins and the rejected options are kept for the decision log.
 *
 * <p>Mechanics behind the estimates (26.3):
 * <ul>
 * <li>Flowing water destroys webs: {@code FlowingFluid#canHoldAnyFluid} = {@code BlockTags.WASHED_AWAY_BY_FLUIDS},
 * which contains {@code cobweb} (API probe round 9). A bucket cannot put water <em>into</em> a web
 * ({@code forceSolidOn}), so the source goes above or beside it and flows in. Water spreads every 5 ticks
 * ({@code WaterFluid#getTickDelay}), one cell per spread step.</li>
 * <li>Shears and swords break a web in 0.4 s = 8 ticks (minecraft.wiki/w/Cobweb); a sword loses 2 durability. Mining
 * while not on the ground is 5× slower (vanilla {@code Player#getDestroySpeed}), and a webbed player is often
 * airborne because webs scale vertical speed by 0.05 ({@code WebBlock#entityInside}).</li>
 * <li>Walking in a web: horizontal speed × 0.25 ({@code WebBlock}). Walking speed ≈ 0.1 blocks/tick → 0.025.</li>
 * <li>Ender pearl: 1 s cooldown, 5 fall-type damage on landing, momentum reset (probe rounds 7–8). Used only when
 * under threat, because it costs a pearl and health.</li>
 * </ul>
 * The tick figures are estimates for ranking, not measurements; the game test reports the real times.
 */
public final class CobwebEscape {
	public enum Option {
		WATER_FLOW, SHEARS, SWORD, STEP_OUT, PEARL, NONE
	}

	/** Facts about the current situation, gathered by the agent from the snapshot. */
	public record Inputs(int webCells, boolean grounded, boolean blockBreakingAllowed, boolean hasShears, boolean hasSword,
			double swordDurabilityFraction, boolean waterPlanAvailable, String waterUnavailableReason,
			double stepOutDistance, boolean pearlsAllowed, boolean pearlReady, boolean underThreat) {
	}

	public record Scored(Option option, int etaTicks, double score, String note) {
		String describe() {
			return option.name().toLowerCase(Locale.ROOT).replace('_', ' ')
					+ (etaTicks >= 0 ? " ~" + etaTicks + "t" : "") + (note.isEmpty() ? "" : " (" + note + ")");
		}
	}

	public record Choice(Option option, int etaTicks, List<Scored> ranked, List<String> unavailable) {
		/** One line for the decision log: the winner, then the alternatives and why others were impossible. */
		public String explain() {
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < ranked.size(); i++) {
				if (i > 0) b.append(" > ");
				b.append(ranked.get(i).describe());
			}
			for (String u : unavailable) b.append(b.length() > 0 ? "; " : "").append(u);
			return b.toString();
		}
	}

	public static final int CUT_TICKS_GROUNDED = 8;
	public static final int AIRBORNE_MINING_FACTOR = 5;
	public static final int WATER_SPREAD_TICKS = 5;
	public static final double WEB_WALK_SPEED = 0.1 * 0.25;
	/** Resource penalties in tick-equivalents. */
	static final double SWORD_DURABILITY_PENALTY = 3, WATER_FOLLOW_UP_PENALTY = 0, PEARL_PENALTY = 25;

	private CobwebEscape() {
	}

	public static int cutTicks(int webCells, boolean grounded) {
		int per = grounded ? CUT_TICKS_GROUNDED : CUT_TICKS_GROUNDED * AIRBORNE_MINING_FACTOR;
		return 1 + Math.max(1, webCells) * per; // +1: select the tool
	}

	/** Source placed above the top web: the column clears one cell per spread step. */
	public static int waterTicks(int webCells) {
		return 3 + Math.max(1, webCells) * WATER_SPREAD_TICKS; // select + aim + click, then the flow
	}

	public static int stepOutTicks(double distance) {
		return (int) Math.ceil(distance / WEB_WALK_SPEED);
	}

	/** Web cells overlapped by the box. */
	public static List<Pos> webCells(WorldView w, Box box) {
		List<Pos> out = new ArrayList<>();
		for (Pos c : PlacementTactics.cells(box)) if (PlacementTactics.isWeb(w, c)) out.add(c);
		return out;
	}

	public record StepOut(Vec3d direction, double distance) {
	}

	/**
	 * Shortest horizontal walk (±x or ±z) after which the box overlaps no web, ending in cells that are passable,
	 * not webbed, not hazardous, and with something to stand on (no stepping off an edge). Null if no side works.
	 */
	public static StepOut stepOut(WorldView w, Box box) {
		List<Pos> webs = webCells(w, box);
		if (webs.isEmpty()) return new StepOut(new Vec3d(0, 0, 0), 0);
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (Pos p : webs) {
			minX = Math.min(minX, p.x());
			maxX = Math.max(maxX, p.x());
			minZ = Math.min(minZ, p.z());
			maxZ = Math.max(maxZ, p.z());
		}
		double eps = 1e-3;
		double[][] dirs = {{1, 0, maxX + 1 - box.minX() + eps}, {-1, 0, box.maxX() - minX + eps},
				{0, 1, maxZ + 1 - box.minZ() + eps}, {0, -1, box.maxZ() - minZ + eps}};
		StepOut best = null;
		for (double[] d : dirs) {
			Vec3d dir = new Vec3d(d[0], 0, d[1]);
			double dist = d[2];
			Box end = box.move(dir.scale(dist));
			boolean ok = true;
			for (Pos c : PlacementTactics.cells(end)) {
				BlockTraits t = w.traitsAt(c.x(), c.y(), c.z());
				if (!t.passable() || t.hazardous() || PlacementTactics.isWeb(w, c)) {
					ok = false;
					break;
				}
			}
			int fy = (int) Math.floor(end.minY() + 1e-6) - 1;
			if (ok && !w.isStandable((int) Math.floor((end.minX() + end.maxX()) / 2), fy,
					(int) Math.floor((end.minZ() + end.maxZ()) / 2))) {
				ok = false;
			}
			if (ok && (best == null || dist < best.distance())) best = new StepOut(dir, dist);
		}
		return best;
	}

	public static Choice choose(Inputs in) {
		return choose(in, Set.of());
	}

	/**
	 * Ranks the options like {@link #choose(Inputs)}, leaving out {@code suppressed} ones (options that recently
	 * failed their progress check, so they are not repeated while they cannot work).
	 */
	public static Choice choose(Inputs in, Set<Option> suppressed) {
		Choice all = rank(in);
		if (suppressed.isEmpty()) return all;
		List<Scored> s = new ArrayList<>();
		List<String> no = new ArrayList<>(all.unavailable());
		for (Scored sc : all.ranked()) {
			if (suppressed.contains(sc.option())) no.add(sc.option().name().toLowerCase(Locale.ROOT).replace('_', ' ')
					+ ": suppressed after making no progress");
			else s.add(sc);
		}
		if (s.isEmpty()) return new Choice(Option.NONE, -1, s, no);
		return new Choice(s.get(0).option(), s.get(0).etaTicks(), s, no);
	}

	private static Choice rank(Inputs in) {
		List<Scored> s = new ArrayList<>();
		List<String> no = new ArrayList<>();
		if (in.waterPlanAvailable()) {
			int eta = waterTicks(in.webCells());
			s.add(new Scored(Option.WATER_FLOW, eta, eta + WATER_FOLLOW_UP_PENALTY, "picked up again after"));
		} else {
			no.add("water: " + (in.waterUnavailableReason() == null ? "no plan" : in.waterUnavailableReason()));
		}
		if (!in.blockBreakingAllowed()) {
			if (in.hasShears() || in.hasSword()) no.add("cutting: block breaking disabled");
		} else {
			int eta = cutTicks(in.webCells(), in.grounded());
			String air = in.grounded() ? "" : "airborne, 5x slower";
			if (in.hasShears()) s.add(new Scored(Option.SHEARS, eta, eta, air));
			if (in.hasSword()) {
				if (in.swordDurabilityFraction() < 0.05) no.add("sword: almost broken");
				else s.add(new Scored(Option.SWORD, eta, eta + SWORD_DURABILITY_PENALTY,
						(air.isEmpty() ? "" : air + ", ") + "costs 2 durability per web"));
			}
		}
		if (!Double.isNaN(in.stepOutDistance())) {
			int eta = stepOutTicks(in.stepOutDistance());
			s.add(new Scored(Option.STEP_OUT, eta, eta, String.format(Locale.ROOT, "%.2f blocks", in.stepOutDistance())));
		} else {
			no.add("step out: every side webbed or blocked");
		}
		if (in.pearlsAllowed() && in.pearlReady()) {
			if (in.underThreat()) s.add(new Scored(Option.PEARL, 18, 18 + PEARL_PENALTY, "costs a pearl and 5 HP"));
			else no.add("pearl: kept for emergencies (no threat)");
		}
		s.sort((a, b) -> Double.compare(a.score(), b.score()));
		if (s.isEmpty()) return new Choice(Option.NONE, -1, s, no);
		return new Choice(s.get(0).option(), s.get(0).etaTicks(), s, no);
	}
}
