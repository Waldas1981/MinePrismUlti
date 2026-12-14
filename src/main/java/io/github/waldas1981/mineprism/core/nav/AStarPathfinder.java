package io.github.waldas1981.mineprism.core.nav;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Budgeted A* over walkable block positions.
 *
 * <p>Moves: 8-way walking on the same level (diagonals require both orthogonal neighbours to be passable so
 * the player cannot clip corners), stepping up one block with a jump (requires head room), and dropping down
 * up to {@code maxDrop} blocks. Drops above the safe-fall height add an expected-fall-damage cost. Each node
 * also pays {@link PathWorld#hazardCost}. Unloaded columns are never expanded.
 *
 * <p>A hard node budget keeps a single search well under a millisecond budget on the client thread. If the
 * goal is not reached within the budget the best partial path (closest by heuristic) is returned and marked
 * partial, so the follower can make progress and replan.
 */
public final class AStarPathfinder {
	/** Search goal. */
	public interface Goal {
		boolean isGoal(Pos p);

		/** Admissible-ish estimate of the remaining cost. */
		double heuristic(Pos p);

		static Goal near(Pos target, double radius) {
			return new Goal() {
				@Override
				public boolean isGoal(Pos p) {
					return p.distSq(target) <= radius * radius;
				}

				@Override
				public double heuristic(Pos p) {
					return Math.max(0, Math.sqrt(p.distSq(target)) - radius);
				}
			};
		}

		/** Reach any position at least {@code minDist} (horizontal) away from {@code threat}. */
		static Goal awayFrom(Pos threat, double minDist) {
			return new Goal() {
				private double d(Pos p) {
					double dx = p.x() - threat.x(), dz = p.z() - threat.z();
					return Math.sqrt(dx * dx + dz * dz);
				}

				@Override
				public boolean isGoal(Pos p) {
					return d(p) >= minDist;
				}

				@Override
				public double heuristic(Pos p) {
					return Math.max(0, minDist - d(p));
				}
			};
		}
	}

	public record Result(List<Pos> path, boolean reachedGoal, int expanded, boolean budgetExhausted) {
		public boolean found() {
			return !path.isEmpty();
		}
	}

	private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	private final int nodeBudget;
	private final int maxDrop;
	private final int safeFall;
	private final double jumpCost;

	public AStarPathfinder(int nodeBudget, int maxDrop, int safeFall, double jumpCost) {
		this.nodeBudget = Math.max(16, nodeBudget);
		this.maxDrop = Math.max(1, maxDrop);
		this.safeFall = Math.max(0, safeFall);
		this.jumpCost = jumpCost;
	}

	public static AStarPathfinder defaults() {
		return new AStarPathfinder(3000, 4, 3, 0.6);
	}

	private record Node(Pos pos, double g, double f) {
	}

	/** True if an entity can stand with its feet in {@code p}. */
	public static boolean canStand(PathWorld w, Pos p) {
		return w.isLoaded(p.x(), p.z()) && w.isPassable(p.x(), p.y(), p.z()) && w.isPassable(p.x(), p.y() + 1, p.z())
				&& w.isStandable(p.x(), p.y() - 1, p.z());
	}

	public Result find(PathWorld w, Pos start, Goal goal) {
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		Map<Pos, Double> best = new HashMap<>();
		Map<Pos, Pos> parent = new HashMap<>();
		open.add(new Node(start, 0, goal.heuristic(start)));
		best.put(start, 0.0);
		Pos closest = start;
		double closestH = goal.heuristic(start);
		int expanded = 0;
		while (!open.isEmpty()) {
			Node cur = open.poll();
			Double known = best.get(cur.pos);
			if (known != null && cur.g > known + 1e-9) continue; // stale entry
			if (goal.isGoal(cur.pos)) {
				return new Result(rebuild(parent, cur.pos), true, expanded, false);
			}
			if (++expanded > nodeBudget) {
				return new Result(closest.equals(start) ? List.of() : rebuild(parent, closest), false, expanded, true);
			}
			for (Edge e : neighbours(w, cur.pos)) {
				double ng = cur.g + e.cost;
				Double old = best.get(e.to);
				if (old == null || ng < old - 1e-9) {
					best.put(e.to, ng);
					parent.put(e.to, cur.pos);
					double h = goal.heuristic(e.to);
					open.add(new Node(e.to, ng, ng + h * 1.05));
					if (h < closestH) {
						closestH = h;
						closest = e.to;
					}
				}
			}
		}
		return new Result(closest.equals(start) ? List.of() : rebuild(parent, closest), false, expanded, false);
	}

	private record Edge(Pos to, double cost) {
	}

	private List<Edge> neighbours(PathWorld w, Pos p) {
		List<Edge> out = new ArrayList<>(12);
		for (int[] d : DIRS) {
			boolean diag = d[0] != 0 && d[1] != 0;
			if (diag) {
				// No corner cutting: both orthogonal columns must be clear at body height.
				if (!clearColumn(w, p.x() + d[0], p.y(), p.z()) || !clearColumn(w, p.x(), p.y(), p.z() + d[1])) continue;
			}
			double base = diag ? Math.sqrt(2) : 1.0;
			int nx = p.x() + d[0], nz = p.z() + d[1];
			if (!w.isLoaded(nx, nz)) continue;
			Pos flat = new Pos(nx, p.y(), nz);
			if (canStand(w, flat)) {
				addIfAllowed(w, out, flat, base);
				continue;
			}
			// Step up one block: needs head room above the current position for the jump.
			Pos up = new Pos(nx, p.y() + 1, nz);
			if (!diag && w.isPassable(p.x(), p.y() + 2, p.z()) && canStand(w, up)) {
				addIfAllowed(w, out, up, base + jumpCost);
				continue;
			}
			// Drop down: the column we walk into must be clear, then find the first floor below.
			if (clearColumn(w, nx, p.y(), nz)) {
				for (int drop = 1; drop <= maxDrop; drop++) {
					Pos down = new Pos(nx, p.y() - drop, nz);
					if (!w.isPassable(nx, down.y(), nz)) break;
					if (w.isStandable(nx, down.y() - 1, nz)) {
						double fallPenalty = drop > safeFall ? (drop - safeFall) * 4.0 : 0.0;
						addIfAllowed(w, out, down, base + 0.2 * drop + fallPenalty);
						break;
					}
				}
			}
		}
		return out;
	}

	private static boolean clearColumn(PathWorld w, int x, int y, int z) {
		return w.isPassable(x, y, z) && w.isPassable(x, y + 1, z);
	}

	private static void addIfAllowed(PathWorld w, List<Edge> out, Pos to, double cost) {
		double hz = w.hazardCost(to.x(), to.y(), to.z());
		if (Double.isInfinite(hz) || Double.isNaN(hz)) return;
		out.add(new Edge(to, cost + Math.max(0, hz)));
	}

	private static List<Pos> rebuild(Map<Pos, Pos> parent, Pos end) {
		List<Pos> path = new ArrayList<>();
		for (Pos p = end; p != null; p = parent.get(p)) path.add(p);
		Collections.reverse(path);
		return path;
	}
}
