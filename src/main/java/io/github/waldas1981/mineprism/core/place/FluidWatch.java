package io.github.waldas1981.mineprism.core.place;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacedSources.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Incremental cache of fluid cells around the player that notices fluid sources <em>placed by someone else</em>.
 *
 * <p>Every {@link #SCAN_INTERVAL} ticks a box of radius {@link #RADIUS} around the feet is read; the last observed
 * state per cell is remembered (cells far away are forgotten, so the map stays small). A cell counts as a new
 * hostile source when it was last seen <em>without</em> fluid and now holds a source, it is not one of the agent's
 * own entries, and it is not part of a pool (two or more horizontal neighbours that are sources of the same fluid
 * — infinite water refills itself, so that is not a placement). Natural lakes therefore never show up: their
 * cells were already sources the first time they were seen.
 */
public final class FluidWatch {
	public static final int SCAN_INTERVAL = 5;
	public static final int RADIUS = 5;
	private static final byte NONE = 0, WATER_SRC = 1, LAVA_SRC = 2, FLOWING = 3;

	private final Map<Pos, Byte> seen = new HashMap<>();
	private long lastScan = Long.MIN_VALUE / 2;
	private int hostileSeen;
	private long lastScanNanos;

	public int hostileSeen() {
		return hostileSeen;
	}

	/** Duration of the last scan, for the profiler. */
	public long lastScanNanos() {
		return lastScanNanos;
	}

	public int cachedCells() {
		return seen.size();
	}

	public void clear() {
		seen.clear();
		lastScan = Long.MIN_VALUE / 2;
	}

	private static byte state(WorldView w, int x, int y, int z) {
		BlockTraits t = w.traitsAt(x, y, z);
		if (!t.water() && !t.lava()) return NONE;
		if (!w.fluidSource(x, y, z)) return FLOWING;
		return t.water() ? WATER_SRC : LAVA_SRC;
	}

	/**
	 * Scans (rate-limited) and registers newly placed foreign sources with {@code sources} as hostile entries.
	 * Returns log lines for the new ones.
	 */
	public List<String> scan(WorldView w, Pos feet, long tick, PlacedSources sources) {
		if (tick - lastScan < SCAN_INTERVAL) return List.of();
		lastScan = tick;
		long t0 = System.nanoTime();
		List<String> out = new ArrayList<>();
		for (Iterator<Pos> it = seen.keySet().iterator(); it.hasNext();) {
			Pos p = it.next();
			if (Math.abs(p.x() - feet.x()) > RADIUS + 3 || Math.abs(p.z() - feet.z()) > RADIUS + 3
					|| Math.abs(p.y() - feet.y()) > RADIUS + 3) {
				it.remove();
			}
		}
		for (int dx = -RADIUS; dx <= RADIUS; dx++) {
			for (int dz = -RADIUS; dz <= RADIUS; dz++) {
				if (!w.isLoaded(feet.x() + dx, feet.z() + dz)) continue;
				for (int dy = -2; dy <= 3; dy++) {
					Pos p = new Pos(feet.x() + dx, feet.y() + dy, feet.z() + dz);
					byte now = state(w, p.x(), p.y(), p.z());
					Byte before = seen.put(p, now);
					if (before == null || before != NONE || (now != WATER_SRC && now != LAVA_SRC)) continue;
					Kind kind = now == WATER_SRC ? Kind.WATER : Kind.LAVA;
					if (sources.knows(kind, p) || pool(w, p, now)) continue;
					sources.foreign(kind, p, tick);
					hostileSeen++;
					out.add("hostile " + kind.name().toLowerCase() + " appeared at " + PlacedSources.str(p)
							+ " (not ours, was empty)");
				}
			}
		}
		lastScanNanos = System.nanoTime() - t0;
		return out;
	}

	private static boolean pool(WorldView w, Pos p, byte kind) {
		int n = 0;
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
			if (state(w, p.x() + d[0], p.y(), p.z() + d[1]) == kind) n++;
		}
		return n >= 2;
	}
}
