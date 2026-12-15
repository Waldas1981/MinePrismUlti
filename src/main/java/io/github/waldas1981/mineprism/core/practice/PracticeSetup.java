package io.github.waldas1981.mineprism.core.practice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Practice mode settings and the server commands that build a drill (singleplayer only: they run on the integrated
 * server, like a command block would). Pure Java so the command text is unit-tested.
 *
 * <ul>
 * <li><b>MOB_FIGHT</b>: summons 1–3 named practice mobs ("MinePrism Dummy") in front of the player; the agent fights
 * only them (target mode {@code PRACTICE_DUMMY}), never other mobs, animals or villagers.</li>
 * <li><b>FALL_CLUTCH</b>: teleports the player 25 blocks up with the agent running, so its fall clutches (water,
 * cobweb, block) can be watched.</li>
 * <li><b>EDGE_KNOCKBACK</b>: builds a 3x3 stone platform 30 blocks up, stands the player 0.7 blocks from its east
 * edge and gives a vanilla-strength hit (0.4 horizontal, 0.36 up) to test the block clutch.</li>
 * </ul>
 */
public final class PracticeSetup {
	/** Custom name of every practice mob: what the client can see and the agent targets. */
	public static final String DUMMY_NAME = "MinePrism Dummy";
	/** Entity tag of every practice mob (server side, used to remove them again). */
	public static final String TAG = "mineprism_practice";
	/** Height of the fall drill and of the edge drill's platform above the player's feet. */
	public static final int FALL_HEIGHT = 25, EDGE_HEIGHT = 30;
	/** Knockback of the edge drill (blocks/tick): vanilla's base 0.4 with the 0.36 lift of a hit taken standing. */
	public static final double EDGE_KB_X = 0.4, EDGE_KB_Y = 0.36;

	public enum Drill {
		MOB_FIGHT, FALL_CLUTCH, EDGE_KNOCKBACK
	}

	public enum Opponent {
		ZOMBIE, HUSK, SKELETON, SPIDER, VINDICATOR, WITHER_SKELETON, PIGLIN_BRUTE, IRON_GOLEM;

		public String id() {
			return "minecraft:" + name().toLowerCase(Locale.ROOT);
		}
	}

	public enum Armor {
		NONE, IRON, DIAMOND, NETHERITE
	}

	/** Items given to the player before the drill (added to the inventory; nothing is cleared). */
	public enum Kit {
		NONE, SWORD, CLUTCH, FULL
	}

	public Drill drill = Drill.MOB_FIGHT;
	public Opponent opponent = Opponent.ZOMBIE;
	public Armor armor = Armor.NONE;
	public Kit kit = Kit.SWORD;
	public int count = 1;
	/** Off = the mobs stand still (NoAI): a training dummy for combos and crits. */
	public boolean mobAi = true;
	/** The drill ends by itself after this many seconds. */
	public int timeLimitSeconds = 120;

	public PracticeSetup validate() {
		count = Math.max(1, Math.min(3, count));
		timeLimitSeconds = Math.max(10, Math.min(600, timeLimitSeconds));
		if (drill == null) drill = Drill.MOB_FIGHT;
		if (opponent == null) opponent = Opponent.ZOMBIE;
		if (armor == null) armor = Armor.NONE;
		if (kit == null) kit = Kit.SWORD;
		return this;
	}

	public PracticeSetup copy() {
		PracticeSetup c = new PracticeSetup();
		c.drill = drill;
		c.opponent = opponent;
		c.armor = armor;
		c.kit = kit;
		c.count = count;
		c.mobAi = mobAi;
		c.timeLimitSeconds = timeLimitSeconds;
		return c;
	}

	/** Player names are 3–16 of [A-Za-z0-9_]; anything else is refused so it cannot inject command text. */
	public static boolean validPlayerName(String name) {
		return name != null && name.matches("[A-Za-z0-9_]{1,16}");
	}

	/** Commands that give the kit to {@code player}. */
	public List<String> kitCommands(String player) {
		List<String> out = new ArrayList<>();
		boolean sword = kit == Kit.SWORD || kit == Kit.FULL;
		boolean clutch = kit == Kit.CLUTCH || kit == Kit.FULL;
		if (sword) {
			out.add("give " + player + " minecraft:diamond_sword");
			out.add("give " + player + " minecraft:shield");
			out.add("give " + player + " minecraft:golden_apple 8");
			out.add("give " + player + " minecraft:cooked_beef 16");
		}
		if (kit == Kit.FULL) {
			out.add("give " + player + " minecraft:diamond_axe");
			out.add("give " + player + " minecraft:mace");
			out.add("give " + player + " minecraft:bow");
			out.add("give " + player + " minecraft:arrow 32");
			out.add("give " + player + " minecraft:totem_of_undying");
			out.add("give " + player + " minecraft:splash_potion[minecraft:potion_contents={potion:\"minecraft:strong_healing\"}] 3");
		}
		if (clutch) {
			out.add("give " + player + " minecraft:water_bucket");
			out.add("give " + player + " minecraft:cobblestone 64");
			out.add("give " + player + " minecraft:cobweb 8");
			out.add("give " + player + " minecraft:ender_pearl 8");
		}
		return out;
	}

	/** Removes every practice mob (from this or an earlier session). */
	public static String removeMobsCommand() {
		return "kill @e[tag=" + TAG + "]";
	}

	/**
	 * Commands that set up a MOB_FIGHT: old practice mobs removed, kit, mobs summoned 6 blocks in front of the player
	 * (side by side, 2 blocks apart, on the player's level whatever the pitch), fire resistance so daylight does not
	 * burn undead dummies, and armour.
	 */
	public List<String> mobFightCommands(String player) {
		List<String> out = new ArrayList<>();
		out.add(removeMobsCommand());
		out.addAll(kitCommands(player));
		String nbt = "{Tags:[\"" + TAG + "\"],CustomName:\"" + DUMMY_NAME + "\",CustomNameVisible:1b,PersistenceRequired:1b"
				+ (mobAi ? "" : ",NoAI:1b") + "}";
		for (int i = 0; i < count; i++) {
			double dx = (i - (count - 1) / 2.0) * 2.0;
			out.add(String.format(Locale.ROOT, "execute as %s at @s rotated ~ 0 run summon %s ^%.1f ^ ^6 %s", player,
					opponent.id(), dx, nbt));
		}
		out.add("effect give @e[tag=" + TAG + "] minecraft:fire_resistance infinite 0 true");
		if (armor != Armor.NONE) {
			String m = armor.name().toLowerCase(Locale.ROOT);
			String[][] slots = {{"armor.head", "helmet"}, {"armor.chest", "chestplate"}, {"armor.legs", "leggings"},
					{"armor.feet", "boots"}};
			for (String[] s : slots) {
				out.add("item replace entity @e[tag=" + TAG + "] " + s[0] + " with minecraft:" + m + "_" + s[1]);
			}
		}
		return out;
	}

	/** True when the kit brings clutch items (water bucket, cobblestone, cobwebs, pearls). */
	public boolean kitHasClutchItems() {
		return kit == Kit.CLUTCH || kit == Kit.FULL;
	}

	/**
	 * FALL_CLUTCH: kit, then teleport {@link #FALL_HEIGHT} blocks straight up (the agent is already running). A kit
	 * without clutch items gets one water bucket, so a failed drill is not simply a death.
	 */
	public List<String> fallCommands(String player) {
		List<String> out = new ArrayList<>(kitCommands(player));
		if (!kitHasClutchItems()) out.add("give " + player + " minecraft:water_bucket");
		out.add("execute as " + player + " at @s run tp @s ~ ~" + FALL_HEIGHT + " ~");
		return out;
	}

	/**
	 * EDGE_KNOCKBACK at feet block (x, y, z): a 3x3 stone platform at {@code y + EDGE_HEIGHT - 1} centred on (x, z), and
	 * the player 0.7 blocks from its east edge (x + 2) facing west, so the hit (+x) throws it over that edge.
	 */
	public List<String> edgeCommands(String player, int x, int y, int z) {
		List<String> out = new ArrayList<>(kitCommands(player));
		if (!kitHasClutchItems()) out.add("give " + player + " minecraft:cobblestone 16"); // the block clutch needs blocks
		int py = y + EDGE_HEIGHT - 1;
		out.add(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 1, py, z - 1, x + 1, py, z + 1));
		out.add(String.format(Locale.ROOT, "tp %s %.1f %d %.1f 90 10", player, x + 1.3, py + 1, z + 0.5));
		return out;
	}

	/** Region that must be empty (air) before the edge drill, and is cleared again afterwards: {x0,y0,z0,x1,y1,z1}. */
	public static int[] edgeRegion(int x, int y, int z) {
		int py = y + EDGE_HEIGHT - 1;
		return new int[] {x - 6, py - 4, z - 6, x + 6, py + 3, z + 6};
	}

	/** Removes the edge drill's platform and every block the agent placed there (the region was checked empty). */
	public static String edgeCleanupCommand(int x, int y, int z) {
		int[] r = edgeRegion(x, y, z);
		return String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", r[0], r[1], r[2], r[3], r[4], r[5]);
	}

	/** One-line description for the panel and the report. */
	public String describe() {
		return switch (drill) {
			case MOB_FIGHT -> String.format(Locale.ROOT, "%d x %s, armour %s, %s, kit %s, limit %d s", count,
					opponent.name().toLowerCase(Locale.ROOT), armor.name().toLowerCase(Locale.ROOT),
					mobAi ? "moving" : "standing still", kit.name().toLowerCase(Locale.ROOT), timeLimitSeconds);
			case FALL_CLUTCH -> "fall of " + FALL_HEIGHT + " blocks, kit " + kit.name().toLowerCase(Locale.ROOT);
			case EDGE_KNOCKBACK -> "knocked off a sky platform (" + EDGE_HEIGHT + " blocks up), kit "
					+ kit.name().toLowerCase(Locale.ROOT);
		};
	}
}
