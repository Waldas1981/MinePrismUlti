package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.TargetTracker;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacedSources;
import io.github.waldas1981.mineprism.core.place.PlacedSources.Kind;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tactics that put something into the world or take it back: water against cobwebs and fire, offensive lava and
 * cobwebs, and picking placed fluids up again. Each method only <em>plans</em> (aim point, item, block to use
 * the item on); the agent gates the actual use on the smoothed crosshair hitting the planned face, registers the
 * expectation with {@link PlacedSources}, and the outcome is verified from later world state.
 */
public final class PlacementTactics {
	/** A planned interaction for this tick. Exactly one of {@code useOnBlock} / {@code useOnFluid} is set. */
	public record Plan(Vec3d aim, ItemRole hold, Pos useOnBlock, int face, Pos useOnFluid, Kind kind, Pos target,
			String purpose, long ttl, PlacedSources.Entry recover, String label) {
	}

	private final AgentConfig config;
	private final PlacedSources sources;
	private long waterForWebsBlockedUntil = Long.MIN_VALUE, lavaCooldownUntil = Long.MIN_VALUE,
			webCooldownUntil = Long.MIN_VALUE;
	private final List<Pos> watchedWebs = new ArrayList<>();
	private long watchWebsUntil = Long.MIN_VALUE;
	private int websRemovedByWater;
	private boolean watchFire;

	public PlacementTactics(AgentConfig config, PlacedSources sources) {
		this.config = config;
		this.sources = sources;
	}

	public void reset() {
		watchedWebs.clear();
		watchFire = false;
	}

	public int websRemovedByWater() {
		return websRemovedByWater;
	}

	// ------------------------------------------------------------------ helpers

	public static boolean waterEvaporates(SelfView s) {
		return "minecraft:the_nether".equals(s.dimension());
	}

	/** Dimension fallback plus the live environment attribute at the player's feet. */
	public static boolean waterEvaporates(Snapshot snap) {
		SelfView s = snap.self();
		Pos f = Pos.of(s.pos());
		return waterEvaporates(s) || snap.world().waterEvaporates(f.x(), f.y(), f.z());
	}

	static int count(SelfView s, ItemRole role) {
		int n = 0;
		for (int i = 0; i <= 40; i++) {
			if (ItemClassifier.roles(s.slot(i)).contains(role)) n += Math.max(1, s.slot(i).count());
		}
		return n;
	}

	/** Item counts per {@link Kind} ordinal, as needed by {@link PlacedSources#update}. */
	public static int[] counts(SelfView s) {
		return new int[] {count(s, ItemRole.WATER_BUCKET), count(s, ItemRole.LAVA_BUCKET), count(s, ItemRole.COBWEB)};
	}

	static boolean has(SelfView s, ItemRole r) {
		return count(s, r) > 0;
	}

	static boolean isWeb(WorldView w, Pos p) {
		return "minecraft:cobweb".equals(w.traitsAt(p.x(), p.y(), p.z()).id());
	}

	/** Block cells overlapped by a box. */
	static List<Pos> cells(Box b) {
		List<Pos> out = new ArrayList<>();
		for (int x = (int) Math.floor(b.minX()); x <= (int) Math.floor(b.maxX() - 1e-6); x++)
			for (int y = (int) Math.floor(b.minY()); y <= (int) Math.floor(b.maxY() - 1e-6); y++)
				for (int z = (int) Math.floor(b.minZ()); z <= (int) Math.floor(b.maxZ() - 1e-6); z++) out.add(new Pos(x, y, z));
		return out;
	}

	private Plan place(Snapshot snap, List<Pos> targets, boolean water, boolean fluid, ItemRole hold, Kind kind,
			String purpose, long ttl, String label) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		Vec3d look = Angles.direction(s.yaw(), s.pitch());
		PlacementEngine.Placement p = PlacementEngine.plan(w, s.eye(), look, config.placementReach, targets,
				fluid ? (q -> PlacementEngine.fluidPlaceable(w, q, water)) : (q -> PlacementEngine.blockPlaceable(w, q)));
		if (p == null) return null;
		return new Plan(p.hit(), hold, p.support(), p.face(), null, kind, p.target(), purpose, ttl, null,
				String.format("%s (%d,%d,%d)", label, p.target().x(), p.target().y(), p.target().z()));
	}

	// ------------------------------------------------------------------ verification hooks

	/** Called every tick after {@link PlacedSources#update}; returns log lines (prefix "!" = failure). */
	public List<String> verify(Snapshot snap, long tick, List<PlacedSources.Event> events) {
		List<String> out = new ArrayList<>();
		WorldView w = snap.world();
		for (PlacedSources.Event e : events) {
			// The use did not happen or was rejected (nothing was placed, the item was not spent): the 5 s
			// cooldown meant for a placed source should not block a new attempt.
			if (e.status() == PlacedSources.Status.FAILED && e.entry().kind == Kind.LAVA) {
				lavaCooldownUntil = Math.min(lavaCooldownUntil, tick + 20);
			}
			if (e.status() == PlacedSources.Status.FAILED && e.entry().kind == Kind.COBWEB) {
				webCooldownUntil = Math.min(webCooldownUntil, tick + 20);
			}
			if (e.status() == PlacedSources.Status.FAILED && e.entry().kind == Kind.WATER
					&& e.entry().purpose.startsWith("cobweb")) {
				waterForWebsBlockedUntil = tick + 60;
				out.add("!water placement for the cobweb failed; falling back to cutting/walking for 3 s");
			}
		}
		if (!watchedWebs.isEmpty()) {
			watchedWebs.removeIf(p -> {
				if (!isWeb(w, p)) {
					websRemovedByWater++;
					out.add("cobweb at " + p.x() + "," + p.y() + "," + p.z() + " removed by water (verified: block gone)");
					return true;
				}
				return false;
			});
			if (!watchedWebs.isEmpty() && tick > watchWebsUntil) {
				out.add("!water did not remove the cobweb within 2.5 s; falling back to cutting/walking");
				watchedWebs.clear();
				waterForWebsBlockedUntil = tick + 100;
			}
		}
		if (watchFire && !snap.self().onFire()) {
			watchFire = false;
			out.add("fire extinguished (verified: no longer burning)");
		}
		return out;
	}

	// ------------------------------------------------------------------ defensive water

	/**
	 * Water escape from cobwebs (26.3 mechanics, API probe round 9):
	 * <ul>
	 * <li>A bucket cannot put water <em>into</em> a web: {@code Blocks.COBWEB} is {@code forceSolidOn}, and
	 * {@code canBeReplaced(state, fluid)} is {@code replaceable || !isSolid()}.</li>
	 * <li>But <em>flowing</em> water destroys webs: {@code FlowingFluid#canHoldAnyFluid} accepts blocks tagged
	 * {@code washed_away_by_fluids}, which includes {@code cobweb}; {@code WaterFluid#beforeDestroyingBlock} drops
	 * the string. So the source goes into the air cell above the top web (it flows down the whole column), or
	 * beside a web on solid ground (water only spreads sideways where it cannot fall).</li>
	 * </ul>
	 * Checks: allowed by config, water does not evaporate here (Nether), a water bucket, no pending placement,
	 * reach and line of sight to a support face (PlacementEngine), no lava next to the target cell (water + lava
	 * makes stone that could box the player in), not recently failed (protected regions, rejected uses). The
	 * result is verified ({@link #verify}: the web block must disappear within 2.5 s) and the source is picked up
	 * again by {@link #retrieve}. When this returns null, {@link #webWaterReason()} says why.
	 */
	public Plan webEscape(Snapshot snap, long tick) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		webWaterReason = null;
		if (!s.inWeb()) return reason("not in a web");
		if (!config.allowWater || !config.waterEscapesWebs) return reason("water disabled in config");
		if (waterEvaporates(snap)) return reason("water evaporates here (" + s.dimension() + ")");
		if (!has(s, ItemRole.WATER_BUCKET)) {
			return reason(has(s, ItemRole.EMPTY_BUCKET) ? "bucket is empty" : "no water bucket");
		}
		if (tick < waterForWebsBlockedUntil) return reason("water failed recently (retry in " + (waterForWebsBlockedUntil - tick) + "t)");
		if (sources.pendingAny()) return reason("waiting for an earlier placement to resolve");
		List<Pos> webs = new ArrayList<>();
		for (Pos c : cells(s.box())) {
			if (isWeb(w, c) && (w.fluidWashesAway(c.x(), c.y(), c.z()) || w.fluidCanReplace(c.x(), c.y(), c.z(), true))) webs.add(c);
		}
		if (webs.isEmpty()) return reason("these webs are not washed away by water here");
		Set<Pos> cand = new LinkedHashSet<>();
		Pos top = webs.get(0);
		for (Pos p : webs) if (p.y() > top.y()) top = p;
		cand.add(top.offset(0, 1, 0)); // above the top web: flows down through every web in the column
		for (Pos p : webs) {
			if (w.fluidCanReplace(p.x(), p.y(), p.z(), true)) cand.add(p); // only on rule sets where webs take fluid
		}
		for (Pos p : webs) {
			for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
				Pos n = p.offset(d[0], 0, d[1]);
				if (w.isStandable(n.x(), n.y() - 1, n.z())) cand.add(n); // spreads sideways only on ground
			}
		}
		int lavaRejected = 0;
		for (java.util.Iterator<Pos> it = cand.iterator(); it.hasNext();) {
			Pos c = it.next();
			if (lavaAround(w, c)) {
				it.remove();
				lavaRejected++;
			}
		}
		if (cand.isEmpty()) return reason("lava next to every water cell");
		Plan plan = place(snap, new ArrayList<>(cand), true, true, ItemRole.WATER_BUCKET, Kind.WATER,
				"cobweb escape", 400, "escape cobweb: water");
		if (plan == null) {
			return reason("no reachable face with line of sight for " + cand.size() + " water cell(s)"
					+ (lavaRejected > 0 ? ", " + lavaRejected + " skipped for lava" : ""));
		}
		watchedWebs.clear();
		watchedWebs.addAll(webs);
		watchWebsUntil = tick + 50;
		return plan;
	}

	private String webWaterReason;

	/** True while a water placement for a cobweb is pending or its effect on the webs is being watched. */
	public boolean webWaterInFlight() {
		return !watchedWebs.isEmpty() || sources.pending("cobweb");
	}

	/** Drops the web watch set up by a {@link #webEscape} plan that the agent decided not to execute. */
	public void cancelWebWatch() {
		watchedWebs.clear();
	}


	/** Why the last {@link #webEscape} call returned null (null if it produced a plan). */
	public String webWaterReason() {
		return webWaterReason;
	}

	private Plan reason(String why) {
		webWaterReason = why;
		return null;
	}

	static boolean lavaAround(WorldView w, Pos c) {
		for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}, {0, 0, 0}}) {
			if (w.traitsAt(c.x() + d[0], c.y() + d[1], c.z() + d[2]).lava()) return true;
		}
		return false;
	}

	/** Extinguish: water at the feet while burning (not in lava, not in the Nether). */
	public Plan extinguish(Snapshot snap, long tick) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (!s.onFire() || s.inWater() || s.inLava() || !config.allowWater || waterEvaporates(snap)) return null;
		if (!has(s, ItemRole.WATER_BUCKET) || sources.pendingAny()) return null;
		Pos feet = Pos.of(s.pos());
		// Lava next to the target cell would turn into obsidian/cobblestone: leave that to walking out.
		for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}}) {
			BlockTraits t = w.traitsAt(feet.x() + d[0], feet.y() + d[1], feet.z() + d[2]);
			if (t.lava()) return null;
		}
		Plan p = place(snap, List.of(feet), true, true, ItemRole.WATER_BUCKET, Kind.WATER, "extinguish fire", 400,
				"extinguish: water at feet");
		if (p != null) watchFire = true;
		return p;
	}

	/** Effective health at or below which {@link #waterDefence} is used. */
	public static final double WATER_DEFENCE_HEALTH = 6.0;

	/**
	 * Water at 1 HP (user clutch list #56): at critical health with the opponent within 3.5 blocks, empty a water
	 * bucket at our feet. In 26.3 a critical hit needs the attacker out of water ({@code Player#canCriticalAttack}
	 * checks {@code isInWater}), and the flow pushes and slows whoever stands in it, so the next hits are plain hits
	 * while we heal or get away. Kept (not picked up) while the opponent is near; once per 10 s.
	 */
	public Plan waterDefence(Snapshot snap, EntityView t, long tick) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (t == null || !config.allowWater || !config.allowBlockPlacement || waterEvaporates(snap)) return null;
		if (s.effectiveHealth() > WATER_DEFENCE_HEALTH || !s.onGround() || s.inWater() || s.inLava() || s.inWeb()) return null;
		if (!has(s, ItemRole.WATER_BUCKET) || sources.pendingAny() || sources.placedWithin(Kind.WATER, tick, 200) > 0) return null;
		if (t.pos().distanceTo(s.pos()) > 3.5) return null;
		Pos feet = Pos.of(s.pos());
		for (int[] d : new int[][] {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}}) {
			if (w.traitsAt(feet.x() + d[0], feet.y() + d[1], feet.z() + d[2]).lava()) return null;
		}
		return place(snap, List.of(feet), true, true, ItemRole.WATER_BUCKET, Kind.WATER, "crit denial water", 400,
				"low health: water at feet (no crits in water)");
	}

	// ------------------------------------------------------------------ recovery

	/**
	 * Picks up an own water/lava source with an empty bucket once it is no longer needed. Water: as soon as the
	 * player is out of the web it was placed for (or landed, for a clutch). Lava: after {@code lavaRetrieveTicks},
	 * earlier when the opponent left it, immediately when the player itself gets close to it.
	 */
	public Plan retrieve(Snapshot snap, EntityView t, long tick) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (!config.recoverBuckets || !has(s, ItemRole.EMPTY_BUCKET)) return null;
		for (Kind k : new Kind[] {Kind.LAVA, Kind.WATER}) {
			PlacedSources.Entry e = sources.recoverable(w, k, s.eye(), config.placementReach);
			if (e == null) continue;
			Vec3d cell = new Vec3d(e.pos.x() + 0.5, e.pos.y(), e.pos.z() + 0.5);
			if (k == Kind.WATER) {
				if (s.inWeb()) continue;
				if (e.purpose.startsWith("fall") && !s.onGround()) continue;
				if (e.purpose.startsWith("extinguish") && s.onFire() && e.age(tick) < 40) continue;
				if (e.purpose.startsWith("crit denial") && e.age(tick) < 200 && t != null
						&& t.pos().horizontalDistanceTo(cell) < 6) continue;
			} else {
				double selfDist = Math.max(Math.abs(Math.floor(s.pos().x()) - e.pos.x()), Math.abs(Math.floor(s.pos().z()) - e.pos.z()));
				boolean urgent = selfDist <= 2;
				boolean targetLeft = t == null || t.pos().horizontalDistanceTo(cell) > 3.0;
				if (!urgent && e.age(tick) < config.lavaRetrieveTicks && !(targetLeft && e.age(tick) > 15)) continue;
			}
			Vec3d aim = PlacementEngine.pickupAim(w, s.eye(), config.placementReach, e.pos);
			if (aim == null) continue;
			return new Plan(aim, ItemRole.EMPTY_BUCKET, null, 0, e.pos, k, e.pos, "recover", 0, e,
					"recover " + k.name().toLowerCase() + " (" + e.pos.x() + "," + e.pos.y() + "," + e.pos.z() + ")");
		}
		return null;
	}

	/**
	 * Picks up a fluid source someone else placed (found by {@link io.github.waldas1981.mineprism.core.place.FluidWatch})
	 * with an empty bucket. Lava first when it is within 3 blocks of us (a hazard, and an offence resource for us);
	 * water when we have no water bucket (the stolen source then serves the cobweb escape) or when it is near the
	 * opponent (denies their escape/clutch water). Verified like an own pickup: the source must vanish and a filled
	 * bucket must appear ({@link PlacedSources} RECOVERING → RECOVERED).
	 *
	 * @param forWebEscape only water, only when we have no water bucket (called while stuck in a web)
	 */
	public Plan drainHostile(Snapshot snap, EntityView t, boolean forWebEscape) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (!config.drainHostileFluids || !has(s, ItemRole.EMPTY_BUCKET) || sources.pendingAny()) return null;
		Pos feet = Pos.of(s.pos());
		for (Kind k : forWebEscape ? new Kind[] {Kind.WATER} : new Kind[] {Kind.LAVA, Kind.WATER}) {
			PlacedSources.Entry e = sources.hostileSource(w, k, s.eye(), config.placementReach);
			if (e == null) continue;
			int self = Math.max(Math.abs(e.pos.x() - feet.x()), Math.abs(e.pos.z() - feet.z()));
			if (k == Kind.WATER) {
				boolean needWater = !has(s, ItemRole.WATER_BUCKET);
				boolean nearTarget = t != null && t.pos().horizontalDistanceTo(new Vec3d(e.pos.x() + 0.5, e.pos.y(), e.pos.z() + 0.5)) < 3;
				if (forWebEscape ? !needWater : !(needWater || nearTarget)) continue;
			} else if (self > 3) {
				continue;
			}
			Vec3d aim = PlacementEngine.pickupAim(w, s.eye(), config.placementReach, e.pos);
			if (aim == null) continue;
			return new Plan(aim, ItemRole.EMPTY_BUCKET, null, 0, e.pos, k, e.pos, "drain", 0, e,
					"drain hostile " + k.name().toLowerCase() + " (" + e.pos.x() + "," + e.pos.y() + "," + e.pos.z() + ")");
		}
		return null;
	}

	// ------------------------------------------------------------------ offence

	/** Cells (with a margin) the agent intends to walk through, which must stay free of its own lava/webs. */
	static boolean nearPath(Pos p, List<Pos> path, int margin) {
		if (path == null) return false;
		for (Pos q : path) {
			if (Math.abs(q.x() - p.x()) <= margin && Math.abs(q.z() - p.z()) <= margin && Math.abs(q.y() - p.y()) <= 2) return true;
		}
		return false;
	}

	/**
	 * Lava at the opponent's predicted feet. Self-safety: horizontal (Chebyshev) distance ≥ 3 cells from the own
	 * feet (≥ 5 in the Nether where lava spreads farther and faster), not above the own feet level unless farther
	 * away, solid ground under the cell, clear of the own planned path, at most one own lava source at a time.
	 */
	public Plan lavaOffence(Snapshot snap, EntityView t, TargetTracker tr, List<Pos> ownPath, long tick) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (t == null || !config.allowLava || !config.offensiveLava || tick < lavaCooldownUntil) return null;
		if (!has(s, ItemRole.LAVA_BUCKET) || sources.active(Kind.LAVA) > 0 || sources.pendingAny()) return null;
		if (s.inWater() || s.inWeb()) return null;
		double hd = t.pos().horizontalDistanceTo(s.pos());
		if (hd < 2.8 || hd > 5.5) return null;
		Pos tf = Pos.of(t.pos());
		if (w.traitsAt(tf.x(), tf.y(), tf.z()).lava()) return null;
		Vec3d pred = tr == null ? null : tr.predict(4);
		Pos own = Pos.of(s.pos());
		// Lava spreads in 4-neighbour steps: 3 blocks in the Overworld/End (drop-off 2), 7 blocks where water
		// evaporates (ultrawarm, drop-off 1). The source must be farther than that (Manhattan) from our feet
		// so its flow can never reach the cell we stand in, and at least 3 blocks away in every direction.
		int spread = waterEvaporates(snap) ? 7 : 3;
		int minDist = 3;
		Set<Pos> cand = new LinkedHashSet<>();
		if (pred != null) cand.add(Pos.of(pred));
		cand.add(tf);
		List<Pos> ok = new ArrayList<>();
		for (Pos p : cand) {
			int cheb = Math.max(Math.abs(p.x() - own.x()), Math.abs(p.z() - own.z()));
			if (cheb < minDist) continue;
			if (Math.abs(p.x() - own.x()) + Math.abs(p.z() - own.z()) <= spread) continue;
			if (p.y() > own.y() && cheb < minDist + 2) continue; // would flow down toward us
			if (!w.isStandable(p.x(), p.y() - 1, p.z())) continue;
			if (nearPath(p, ownPath, 1)) continue;
			ok.add(p);
		}
		if (ok.isEmpty()) return null;
		return place(snap, ok, false, true, ItemRole.LAVA_BUCKET, Kind.LAVA, "lava at opponent's feet",
				config.lavaRetrieveTicks, "lava at opponent's feet");
	}

	/** Called by the agent once a planned placement was actually issued. */
	public void onPlaced(Kind kind, long tick) {
		if (kind == Kind.LAVA) lavaCooldownUntil = tick + 100;
		if (kind == Kind.COBWEB) webCooldownUntil = tick + config.webCooldownTicks;
	}

	public static boolean targetWebbed(WorldView w, EntityView t) {
		if (t == null) return false;
		for (Pos c : cells(t.box())) if (isWeb(w, c)) return true;
		return false;
	}

	/**
	 * Cobweb at the opponent's predicted feet. Never into the agent's own cells, the cell in front of its
	 * movement, or its planned path; at most two webs per 10 s and not while the opponent is already webbed
	 * (chaining only after it got out). {@code comboBreak} relaxes the cooldown to answer a combo.
	 */
	public Plan webOffence(Snapshot snap, EntityView t, TargetTracker tr, List<Pos> ownPath, long tick,
			boolean comboBreak) {
		return webAt(snap, t, tr, ownPath, tick, comboBreak,
				comboBreak ? "cobweb combo break" : "cobweb at opponent's feet",
				comboBreak ? "combo break: cobweb" : "cobweb at opponent's feet");
	}

	/**
	 * 1v2 cobweb split (user clutch list #89): a web at the feet of the second opponent as it closes in, so the
	 * fight with the target is one against one while it is stuck (a web slows to 0.25 per tick; a sword needs ~8
	 * ticks to cut it, a hand much longer). Same placement rules and rate limit as {@link #webOffence}.
	 */
	public Plan webSplit(Snapshot snap, EntityView second, List<Pos> ownPath, long tick) {
		return webAt(snap, second, null, ownPath, tick, false, "cobweb 1v2 split", "1v2: cobweb the second");
	}

	private Plan webAt(Snapshot snap, EntityView t, TargetTracker tr, List<Pos> ownPath, long tick, boolean comboBreak,
			String purpose, String label) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (t == null || !config.allowWebs || !config.offensiveWebs || !config.allowBlockPlacement) return null;
		if (!has(s, ItemRole.COBWEB) || sources.pendingAny() || s.inWeb()) return null;
		if (tick < webCooldownUntil - (comboBreak ? config.webCooldownTicks / 2 : 0)) return null;
		if (sources.placedWithin(Kind.COBWEB, tick, 200) >= 2) return null;
		if (targetWebbed(w, t)) return null;
		double d = t.pos().distanceTo(s.pos());
		if (d < 1.6 || d > 4.2) return null;
		Vec3d pred = tr == null ? null : tr.predict(3);
		Set<Pos> cand = new LinkedHashSet<>();
		if (pred != null) cand.add(Pos.of(pred));
		cand.add(Pos.of(t.pos()));
		List<Pos> mine = cells(s.box());
		Pos own = Pos.of(s.pos());
		Vec3d moveDir = s.velocity().horizontal();
		List<Pos> ok = new ArrayList<>();
		for (Pos p : cand) {
			if (mine.contains(p)) continue;
			int cheb = Math.max(Math.abs(p.x() - own.x()), Math.abs(p.z() - own.z()));
			if (cheb < 1) continue;
			if (cheb == 1 && moveDir.lengthSq() > 1e-4
					&& new Vec3d(p.x() - own.x(), 0, p.z() - own.z()).normalize().dot(moveDir.normalize()) > 0.5) continue;
			if (nearPath(p, ownPath, 0)) continue;
			ok.add(p);
		}
		if (ok.isEmpty()) return null;
		return place(snap, ok, false, false, ItemRole.COBWEB, Kind.COBWEB, purpose, 600, label);
	}
}
