package io.github.waldas1981.mineprism.core.place;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Short-lived record of blocks/fluids the agent itself placed (water, lava, cobwebs), verified from the world
 * state and the inventory rather than assumed:
 * <ul>
 * <li>PENDING → CONFIRMED when the cell shows the expected block <em>and</em> the item count dropped;</li>
 * <li>PENDING → FAILED if that does not happen within {@link #CONFIRM_TICKS};</li>
 * <li>CONFIRMED → RECOVERING when the agent tries to pick it up again → RECOVERED when the cell no longer
 * holds the source <em>and</em> a filled bucket was gained; back to CONFIRMED if not within
 * {@link #CONFIRM_TICKS};</li>
 * <li>CONFIRMED → GONE when the block disappears for another reason (flowed away, broken, picked up by
 * someone else);</li>
 * <li>entries expire after their time-to-live (they are only a memory aid, the world stays the truth).</li>
 * </ul>
 */
public final class PlacedSources {
	public enum Kind {
		WATER, LAVA, COBWEB
	}

	public enum Status {
		PENDING, CONFIRMED, RECOVERING, FAILED, RECOVERED, GONE
	}

	public static final int CONFIRM_TICKS = 10;

	public static final class Entry {
		public final Kind kind;
		public final Pos pos;
		public final String purpose;
		public final long placedTick;
		public final long ttl;
		final int countBefore;
		Status status = Status.PENDING;
		long statusTick;
		int recoverCountBefore;

		Entry(Kind kind, Pos pos, String purpose, long tick, long ttl, int countBefore) {
			this.kind = kind;
			this.pos = pos;
			this.purpose = purpose;
			this.placedTick = tick;
			this.ttl = ttl;
			this.countBefore = countBefore;
			this.statusTick = tick;
		}

		public Status status() {
			return status;
		}

		public long statusTick() {
			return statusTick;
		}

		public long age(long tick) {
			return tick - placedTick;
		}

		@Override
		public String toString() {
			return kind.name().toLowerCase() + "@" + pos.x() + "," + pos.y() + "," + pos.z() + " " + status;
		}
	}

	/** Verification outcome reported to the decision log. */
	public record Event(Entry entry, Status status, String text) {
		public boolean failure() {
			return status == Status.FAILED || (status == Status.CONFIRMED && text.contains("not"));
		}
	}

	private final List<Entry> entries = new ArrayList<>();
	private int confirmed, failed, recovered, drained;

	public List<Entry> entries() {
		return entries;
	}

	public int confirmedCount() {
		return confirmed;
	}

	public int failedCount() {
		return failed;
	}

	public int recoveredCount() {
		return recovered;
	}

	public void clear() {
		entries.clear();
	}

	/**
	 * Registers an expected placement. {@code itemCountBefore} is the number of items of the placing kind
	 * (filled buckets of that fluid, or cobwebs) in the inventory before the use.
	 */
	public Entry expect(Kind kind, Pos pos, String purpose, long tick, long ttl, int itemCountBefore) {
		for (Entry e : entries) {
			if (e.pos.equals(pos) && e.kind == kind && (e.status == Status.PENDING || e.status == Status.CONFIRMED)) return e;
		}
		Entry e = new Entry(kind, pos, purpose, tick, ttl, itemCountBefore);
		entries.add(e);
		return e;
	}

	/** True if an entry for this cell and kind exists in any live state (own placement or known foreign source). */
	public boolean knows(Kind kind, Pos pos) {
		for (Entry e : entries) {
			if (e.pos.equals(pos) && e.kind == kind && e.status != Status.FAILED && e.status != Status.GONE
					&& e.status != Status.RECOVERED) return true;
		}
		return false;
	}

	public static final String HOSTILE = "hostile";

	/** Registers a source someone else placed (see {@link FluidWatch}); it can be drained with the normal pickup check. */
	public Entry foreign(Kind kind, Pos pos, long tick) {
		Entry e = new Entry(kind, pos, HOSTILE + " " + kind.name().toLowerCase(), tick, 600, 0);
		e.status = Status.CONFIRMED;
		entries.add(e);
		return e;
	}

	public boolean hostile(Entry e) {
		return e.purpose.startsWith(HOSTILE);
	}

	public int drainedCount() {
		return drained;
	}

	/** Marks a pickup attempt; {@code filledBefore} = filled buckets of that fluid before the use. */
	public void recovering(Entry e, long tick, int filledBefore) {
		if (e.status != Status.CONFIRMED) return;
		e.status = Status.RECOVERING;
		e.statusTick = tick;
		e.recoverCountBefore = filledBefore;
	}

	public static boolean present(WorldView w, Kind kind, Pos p) {
		BlockTraits t = w.traitsAt(p.x(), p.y(), p.z());
		return switch (kind) {
			case WATER -> t.water();
			case LAVA -> t.lava();
			case COBWEB -> "minecraft:cobweb".equals(t.id());
		};
	}

	/**
	 * Verifies every entry against the current world and inventory counts.
	 *
	 * @param counts current item counts indexed by {@link Kind#ordinal()} (water buckets, lava buckets, cobwebs)
	 */
	public List<Event> update(WorldView w, long tick, int[] counts) {
		List<Event> out = new ArrayList<>();
		Iterator<Entry> it = entries.iterator();
		while (it.hasNext()) {
			Entry e = it.next();
			boolean here = present(w, e.kind, e.pos);
			int count = counts[e.kind.ordinal()];
			switch (e.status) {
				case PENDING -> {
					if (here && count < e.countBefore) {
						set(e, Status.CONFIRMED, tick);
						confirmed++;
						out.add(new Event(e, Status.CONFIRMED, e.kind.name().toLowerCase() + " placed at " + str(e.pos)
								+ " for " + e.purpose + " (verified: block present, item used)"));
					} else if (tick - e.placedTick > CONFIRM_TICKS) {
						set(e, Status.FAILED, tick);
						failed++;
						out.add(new Event(e, Status.FAILED, e.kind.name().toLowerCase() + " placement at " + str(e.pos)
								+ " not observed (" + (here ? "block present but item not used" : "block absent") + ")"));
					}
				}
				case RECOVERING -> {
					boolean source = here && w.fluidSource(e.pos.x(), e.pos.y(), e.pos.z());
					if (!source && count > e.recoverCountBefore) {
						set(e, Status.RECOVERED, tick);
						if (hostile(e)) {
							drained++;
							out.add(new Event(e, Status.RECOVERED, "hostile " + e.kind.name().toLowerCase() + " drained at "
									+ str(e.pos) + " (verified: source gone, filled bucket gained)"));
						} else {
							recovered++;
							out.add(new Event(e, Status.RECOVERED, e.kind.name().toLowerCase() + " recovered from " + str(e.pos)
									+ " (verified: source gone, filled bucket gained)"));
						}
					} else if (tick - e.statusTick > CONFIRM_TICKS) {
						set(e, Status.CONFIRMED, tick);
						out.add(new Event(e, Status.CONFIRMED, "pickup at " + str(e.pos) + " not confirmed"
								+ (source ? " (source still there)" : " (no bucket gained)")));
					}
				}
				case CONFIRMED -> {
					if (!here) {
						set(e, Status.GONE, tick);
						out.add(new Event(e, Status.GONE, e.kind.name().toLowerCase() + " at " + str(e.pos) + " is gone"));
					}
				}
				default -> {
				}
			}
			boolean finished = e.status == Status.FAILED || e.status == Status.RECOVERED || e.status == Status.GONE;
			if ((finished && tick - e.statusTick > 40) || tick - e.placedTick > e.ttl + 200) it.remove();
		}
		return out;
	}

	/** A confirmed own fluid source of {@code kind} that is still a source and within reach, nearest first. */
	public Entry recoverable(WorldView w, Kind kind, Vec3d eye, double reach) {
		return nearest(w, kind, eye, reach, false);
	}

	/** A known hostile fluid source of {@code kind} that is still a source and within reach, nearest first. */
	public Entry hostileSource(WorldView w, Kind kind, Vec3d eye, double reach) {
		return nearest(w, kind, eye, reach, true);
	}

	private Entry nearest(WorldView w, Kind kind, Vec3d eye, double reach, boolean wantHostile) {
		Entry best = null;
		double bestD = Double.MAX_VALUE;
		for (Entry e : entries) {
			if (e.kind != kind || e.status != Status.CONFIRMED || hostile(e) != wantHostile) continue;
			if (!present(w, kind, e.pos) || !w.fluidSource(e.pos.x(), e.pos.y(), e.pos.z())) continue;
			double d = eye.distanceTo(new Vec3d(e.pos.x() + 0.5, e.pos.y() + 0.5, e.pos.z() + 0.5));
			if (d <= reach && d < bestD) {
				best = e;
				bestD = d;
			}
		}
		return best;
	}

	/** Number of entries of a kind that are pending, confirmed or being recovered. */
	public int active(Kind kind) {
		int n = 0;
		for (Entry e : entries) {
			if (e.kind == kind && !hostile(e)
					&& (e.status == Status.PENDING || e.status == Status.CONFIRMED || e.status == Status.RECOVERING)) n++;
		}
		return n;
	}

	/** Entries of a kind placed within the last {@code window} ticks (any status except FAILED). */
	public int placedWithin(Kind kind, long tick, long window) {
		int n = 0;
		for (Entry e : entries) if (e.kind == kind && !hostile(e) && e.status != Status.FAILED && tick - e.placedTick <= window) n++;
		return n;
	}

	/** True if an entry whose purpose starts with the prefix is still awaiting confirmation. */
	public boolean pending(String purposePrefix) {
		for (Entry e : entries) if (e.status == Status.PENDING && e.purpose.startsWith(purposePrefix)) return true;
		return false;
	}

	public boolean pendingAny() {
		for (Entry e : entries) if (e.status == Status.PENDING || e.status == Status.RECOVERING) return true;
		return false;
	}

	private static void set(Entry e, Status s, long tick) {
		e.status = s;
		e.statusTick = tick;
	}

	static String str(Pos p) {
		return p.x() + "," + p.y() + "," + p.z();
	}
}
