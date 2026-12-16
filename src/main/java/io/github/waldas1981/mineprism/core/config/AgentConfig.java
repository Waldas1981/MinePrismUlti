package io.github.waldas1981.mineprism.core.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.Locale;
import java.util.Properties;

/**
 * All user-configurable agent settings with safe defaults, validation (clamping) and plain
 * {@code .properties} persistence. Mutable on purpose: the control screen edits it on the client thread.
 */
public final class AgentConfig {
	public enum TargetMode {
		NEAREST_PLAYER, LOWEST_HEALTH_PLAYER, CROSSHAIR_PLAYER, NAMED_PLAYER,
		/** Players and hostile/neutral mobs. Useful for practice against mobs and for automated tests. */
		NEAREST_LIVING,
		/** Only practice-mode mobs (named "MinePrism Dummy"); set by the Practice tab while a drill runs. */
		PRACTICE_DUMMY
	}

	public enum KitMode {
		AUTO, SWORD, AXE_SHIELD, MACE, CRYSTAL, ANCHOR, RANGED, POTION, SURVIVAL, MIXED
	}

	public enum Strategy {
		AGGRESSIVE, BALANCED, DEFENSIVE
	}

	public enum TotemPolicy {
		ALWAYS_OFFHAND, WHEN_LOW, NEVER
	}

	// Targeting
	public TargetMode targetMode = TargetMode.NEAREST_PLAYER;
	public String targetName = "";
	public boolean respectTeams = true;
	public double maxEngageRange = 32.0;
	public double maxChaseRange = 48.0;

	// Strategy
	public KitMode kitMode = KitMode.AUTO;
	public Strategy strategy = Strategy.BALANCED;
	public double healThreshold = 0.45; // fraction of max health (absorption counted)
	public double retreatThreshold = 0.30;
	public TotemPolicy totemPolicy = TotemPolicy.WHEN_LOW;

	// Melee technique
	public double minAttackCharge = 0.92; // attack strength scale required before swinging
	public boolean useCrits = true;
	public boolean useSprintHits = true;
	public boolean useStrafing = true;
	public double maxAttacksPerSecond = 8.0;
	/** Jump while sprinting on the tick a knockback hit arrives, facing the attacker (roughly halves knockback). */
	public boolean useJumpReset = true;
	/**
	 * Throw a trident at 8–30 blocks when it has Loyalty (it flies back, so it is not lost) and no Riptide (Riptide
	 * launches the thrower instead of throwing). Tridents without Loyalty are never thrown.
	 */
	public boolean useTridentThrow = true;
	/**
	 * Block clutches (user clutch list #1–10, #66–69, #83): place building blocks to catch a fall or knockback into
	 * the void or into fall damage, and bridge back from a lone block. Also needs {@link #allowBlockPlacement}.
	 */
	public boolean useBlockClutch = true;
	/**
	 * Other fall saves (FallSave) when the water/web/block clutches have nothing: landing block (slime, hay, honey,
	 * powder snow), ladder on a wall, boat, elytra glide (fireworks over the void), wind charge at the ground, ender
	 * pearl down or onto land. Block items also need {@link #allowBlockPlacement}; pearls need {@link #allowPearls}.
	 */
	public boolean useFallSaves = true;
	/** Bed bombing: outside the Overworld, place a bed next to a close opponent and click it (power 5). Needs allowExplosives. */
	public boolean useBedBombs = true;
	/** Fishing rod: cast at an opponent 4-12 blocks away to hook them (knockback, breaks their sprint), reel in after. */
	public boolean useRod = true;
	/** Snowballs / eggs: throw at an opponent 5-20 blocks away while closing in (0 damage; interrupts). */
	public boolean useSnowballs = true;
	/** Crit spam: keep jumping in melee range so every charged hit lands as a falling crit (no sprint hits). */
	public boolean critSpam = false;
	/** Double-handing: at low health with 2+ totems, also hold a totem in the main hand when not about to attack. */
	public boolean doubleHandTotems = true;
	/**
	 * Knockback cancel without blocks: knocked toward an edge while still over the floor, put a cobweb (stops the
	 * motion) or water (halves how far it carries) on the floor in the body's path. Needs allowBlockPlacement and
	 * allowWebs / allowWater.
	 */
	public boolean useKnockbackCancel = true;
	/**
	 * 1v2 play when two or more opponents are within 10 blocks: focus the one that dies first, strafe so the target
	 * stands between us and the second one, and snowball the second one while our hit recharges.
	 */
	public boolean outnumberedTactics = true;
	/** Probability of attempting a jump-reset on a given hit (humans miss many; 1.0 = always). */
	public double jumpResetChance = 0.6;
	/** After a sprint hit, step back (S-tap) instead of releasing forward (W-tap) when the opponent rushes in. */
	public boolean useSTap = true;
	/** Right after taking knockback, answer with a full-strength sprint hit: it cuts our own knockback by 40 %. */
	public boolean useHitSelect = true;
	/** Swing at 84.8 % charge when that already kills or the target is about to leave reach. */
	public boolean allowHalfSwing = true;
	/** Dodge or block (shield) an incoming mace smash from above. */
	public boolean antiMace = true;
	/** Falling with a mace onto a raised shield: axe hit first, then the mace (needs both in the hotbar). */
	public boolean useStunSlam = true;

	// Human-like behaviour
	/** Version of the aim model whose defaults this file was written with (used to migrate old defaults). */
	public static final int AIM_MODEL = 2;
	public double aimMaxSpeed = 28.0;
	public double aimMaxAccel = 9.0;
	public double aimGain = 0.5;
	/** Optional artificial aim noise (degrees); 0 = none (default since 1.2.0-beta.2). */
	public double aimNoise = 0.0;
	/** Optional chance of a small overshoot on big flicks; 0 = never (default). */
	public double aimOvershoot = 0.0;
	/**
	 * Move the camera every rendered frame along a smooth curve toward the tick's aim (no once-per-tick jumps).
	 * Actions are then checked against the rotation the camera has actually reached. false = legacy per-tick.
	 */
	public boolean frameAim = true;
	/** Use the timing/resource openings (#56-#69) at all. */
	public boolean useOpenings = true;
	/** Comma-separated technique catalogue ids switched off in the Techniques tab. */
	public String disabledTechniques = "";

	/** Whether a technique (catalogue id) is enabled in the Techniques tab. */
	public boolean techniqueEnabled(String id) {
		if (id == null || disabledTechniques.isEmpty()) return true;
		for (String x : disabledTechniques.split(",")) if (x.trim().equals(id)) return false;
		return true;
	}

	/** Switches a technique on or off (persisted with the config). */
	public void setTechniqueEnabled(String id, boolean on) {
		java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
		for (String x : disabledTechniques.split(",")) if (!x.isBlank()) set.add(x.trim());
		if (on) set.remove(id);
		else set.add(id);
		disabledTechniques = String.join(",", set);
	}
	public int reactionTicksMin = 2;
	public int reactionTicksMax = 5;
	public double mistakeChance = 0.03; // probability of a deliberately sub-optimal (but safe) choice
	public long seed = 0L; // 0 = new random seed every start

	// Permissions / limits
	public boolean allowBlockPlacement = true;
	public boolean allowBlockBreaking = true;
	public boolean allowWebs = true;
	public boolean allowWater = true;
	public boolean allowLava = false;
	public boolean allowExplosives = false; // crystals, anchors, beds, TNT
	public boolean allowPearls = true;
	public boolean allowPotions = true;
	public boolean allowInventoryMoves = true;
	public int pathNodeBudget = 3000;

	// Tactics (each still needs the matching permission above)
	/** Escape cobwebs by placing water so it flows into the web (needs allowWater; not in the Nether). */
	public boolean waterEscapesWebs = true;
	/** Pick placed water/lava back up with an empty bucket once it has done its job. */
	public boolean recoverBuckets = true;
	/** Pick up water/lava sources someone else placed nearby with an empty bucket (denies them, stocks us). */
	public boolean drainHostileFluids = true;
	/** Place lava at the opponent's predicted feet (needs allowLava). */
	public boolean offensiveLava = true;
	/** Ticks a placed lava source is left before it is picked up again (earlier if the opponent left it). */
	public int lavaRetrieveTicks = 60;
	/** Place cobwebs at the opponent's predicted feet (needs allowWebs and allowBlockPlacement). */
	public boolean offensiveWebs = true;
	/** Minimum ticks between two offensive cobwebs. */
	public int webCooldownTicks = 40;
	/** Eat a golden apple / drink missing buff potions before a fight when the opponent is still far away. */
	public boolean preFightBuffs = true;
	/** Before closing in, compare the worst 3 s of damage with our health; hold off a fight that could kill us. */
	public boolean riskGate = true;
	/** Remember how the agent died this session and make the risk gate stricter about that cause. */
	public boolean deathLessons = true;
	/** Random delay (0..n ticks) before swapping to the axe against a raised shield (avoids a fixed rhythm). */
	public int shieldBreakMaxDelay = 4;
	/** Ignore shields that are raised and lowered rapidly (baiting the axe swap). */
	public boolean shieldBaitGuard = true;
	/** Maximum distance from the eye to a block face the agent clicks to place something. */
	public double placementReach = 4.2;

	// Inventory layout
	/** Desired hotbar slots 1–9, comma separated (sword, axe, mace, bow, water, lava, bucket, web, heal, potion,
	 * gapple, egapple, pearl, food, wind, crystal, obsidian, anchor, glowstone, blocks, totem, '-' = free). */
	public String hotbarLayout = "sword,axe,water,lava,web,heal,gapple,pearl,food";
	/** Actively move items into the layout slots (only when no opponent is near). Off = layout only reserves. */
	public boolean sortHotbar = false;

	// Safety / lifecycle
	public boolean multiplayerPermissionConfirmed = false;
	public boolean pauseOnManualInput = true;
	/** Also pause when the view is turned by the mouse (sustained, not small bumps). Off by default. */
	public boolean pauseOnMouseLook = false;
	/** After a manual-input pause, take over again once the player has been idle this long (0 = never). */
	public int autoResumeSeconds = 5;
	public boolean autoRespawn = false;
	public boolean stopOnDeath = true;

	// Diagnostics
	public boolean showHud = true;
	public boolean explainInChat = false;
	public boolean verboseLog = false;
	/** Show decision/perception latency and FPS on the HUD. */
	public boolean showProfiler = false;
	/** Opt-in: append one summary line per session to logs/mineprism-matches.jsonl (local file only). */
	public boolean recordMatchLogs = false;

	/** Clamp every numeric field into a sane range. */
	public AgentConfig validate() {
		maxEngageRange = clamp(maxEngageRange, 3, 128);
		maxChaseRange = clamp(maxChaseRange, maxEngageRange, 256);
		healThreshold = clamp(healThreshold, 0.05, 0.95);
		retreatThreshold = clamp(retreatThreshold, 0.0, healThreshold);
		minAttackCharge = clamp(minAttackCharge, 0.1, 1.0);
		maxAttacksPerSecond = clamp(maxAttacksPerSecond, 1, 20);
		aimMaxSpeed = clamp(aimMaxSpeed, 2, 180);
		aimMaxAccel = clamp(aimMaxAccel, 0.5, 180);
		aimGain = clamp(aimGain, 0.05, 1.0);
		aimNoise = clamp(aimNoise, 0, 5);
		aimOvershoot = clamp(aimOvershoot, 0, 1);
		jumpResetChance = clamp(jumpResetChance, 0, 1);
		reactionTicksMin = (int) clamp(reactionTicksMin, 0, 40);
		reactionTicksMax = (int) clamp(reactionTicksMax, reactionTicksMin, 60);
		mistakeChance = clamp(mistakeChance, 0, 0.5);
		pathNodeBudget = (int) clamp(pathNodeBudget, 200, 20000);
		autoResumeSeconds = (int) clamp(autoResumeSeconds, 0, 60);
		lavaRetrieveTicks = (int) clamp(lavaRetrieveTicks, 10, 400);
		webCooldownTicks = (int) clamp(webCooldownTicks, 10, 400);
		shieldBreakMaxDelay = (int) clamp(shieldBreakMaxDelay, 0, 20);
		placementReach = clamp(placementReach, 2.0, 4.5);
		if (hotbarLayout == null) hotbarLayout = "";
		if (hotbarLayout.length() > 200) hotbarLayout = hotbarLayout.substring(0, 200);
		if (targetName == null) targetName = "";
		targetName = targetName.strip();
		if (targetName.length() > 16) targetName = targetName.substring(0, 16);
		return this;
	}

	public AgentConfig copy() {
		AgentConfig c = new AgentConfig();
		c.read(toProperties());
		return c;
	}

	public Properties toProperties() {
		Properties p = new Properties();
		p.setProperty("targetMode", targetMode.name());
		p.setProperty("targetName", targetName);
		p.setProperty("respectTeams", Boolean.toString(respectTeams));
		p.setProperty("maxEngageRange", Double.toString(maxEngageRange));
		p.setProperty("maxChaseRange", Double.toString(maxChaseRange));
		p.setProperty("kitMode", kitMode.name());
		p.setProperty("strategy", strategy.name());
		p.setProperty("healThreshold", Double.toString(healThreshold));
		p.setProperty("retreatThreshold", Double.toString(retreatThreshold));
		p.setProperty("totemPolicy", totemPolicy.name());
		p.setProperty("minAttackCharge", Double.toString(minAttackCharge));
		p.setProperty("useCrits", Boolean.toString(useCrits));
		p.setProperty("useSprintHits", Boolean.toString(useSprintHits));
		p.setProperty("useStrafing", Boolean.toString(useStrafing));
		p.setProperty("maxAttacksPerSecond", Double.toString(maxAttacksPerSecond));
		p.setProperty("aimMaxSpeed", Double.toString(aimMaxSpeed));
		p.setProperty("aimMaxAccel", Double.toString(aimMaxAccel));
		p.setProperty("aimGain", Double.toString(aimGain));
		p.setProperty("aimNoise", Double.toString(aimNoise));
		p.setProperty("aimOvershoot", Double.toString(aimOvershoot));
		p.setProperty("frameAim", Boolean.toString(frameAim));
		p.setProperty("useOpenings", Boolean.toString(useOpenings));
		p.setProperty("disabledTechniques", disabledTechniques);
		p.setProperty("aimModel", Integer.toString(AIM_MODEL));
		p.setProperty("reactionTicksMin", Integer.toString(reactionTicksMin));
		p.setProperty("reactionTicksMax", Integer.toString(reactionTicksMax));
		p.setProperty("mistakeChance", Double.toString(mistakeChance));
		p.setProperty("seed", Long.toString(seed));
		p.setProperty("allowBlockPlacement", Boolean.toString(allowBlockPlacement));
		p.setProperty("allowBlockBreaking", Boolean.toString(allowBlockBreaking));
		p.setProperty("allowWebs", Boolean.toString(allowWebs));
		p.setProperty("allowWater", Boolean.toString(allowWater));
		p.setProperty("allowLava", Boolean.toString(allowLava));
		p.setProperty("allowExplosives", Boolean.toString(allowExplosives));
		p.setProperty("allowPearls", Boolean.toString(allowPearls));
		p.setProperty("allowPotions", Boolean.toString(allowPotions));
		p.setProperty("allowInventoryMoves", Boolean.toString(allowInventoryMoves));
		p.setProperty("pathNodeBudget", Integer.toString(pathNodeBudget));
		p.setProperty("waterEscapesWebs", Boolean.toString(waterEscapesWebs));
		p.setProperty("recoverBuckets", Boolean.toString(recoverBuckets));
		p.setProperty("drainHostileFluids", Boolean.toString(drainHostileFluids));
		p.setProperty("useJumpReset", Boolean.toString(useJumpReset));
		p.setProperty("useTridentThrow", Boolean.toString(useTridentThrow));
		p.setProperty("useBlockClutch", Boolean.toString(useBlockClutch));
		p.setProperty("useFallSaves", Boolean.toString(useFallSaves));
		p.setProperty("useBedBombs", Boolean.toString(useBedBombs));
		p.setProperty("useRod", Boolean.toString(useRod));
		p.setProperty("useSnowballs", Boolean.toString(useSnowballs));
		p.setProperty("critSpam", Boolean.toString(critSpam));
		p.setProperty("doubleHandTotems", Boolean.toString(doubleHandTotems));
		p.setProperty("useKnockbackCancel", Boolean.toString(useKnockbackCancel));
		p.setProperty("outnumberedTactics", Boolean.toString(outnumberedTactics));
		p.setProperty("jumpResetChance", Double.toString(jumpResetChance));
		p.setProperty("useSTap", Boolean.toString(useSTap));
		p.setProperty("useHitSelect", Boolean.toString(useHitSelect));
		p.setProperty("allowHalfSwing", Boolean.toString(allowHalfSwing));
		p.setProperty("antiMace", Boolean.toString(antiMace));
		p.setProperty("useStunSlam", Boolean.toString(useStunSlam));
		p.setProperty("offensiveLava", Boolean.toString(offensiveLava));
		p.setProperty("lavaRetrieveTicks", Integer.toString(lavaRetrieveTicks));
		p.setProperty("offensiveWebs", Boolean.toString(offensiveWebs));
		p.setProperty("webCooldownTicks", Integer.toString(webCooldownTicks));
		p.setProperty("preFightBuffs", Boolean.toString(preFightBuffs));
		p.setProperty("riskGate", Boolean.toString(riskGate));
		p.setProperty("deathLessons", Boolean.toString(deathLessons));
		p.setProperty("shieldBreakMaxDelay", Integer.toString(shieldBreakMaxDelay));
		p.setProperty("shieldBaitGuard", Boolean.toString(shieldBaitGuard));
		p.setProperty("placementReach", Double.toString(placementReach));
		p.setProperty("hotbarLayout", hotbarLayout);
		p.setProperty("sortHotbar", Boolean.toString(sortHotbar));
		p.setProperty("multiplayerPermissionConfirmed", Boolean.toString(multiplayerPermissionConfirmed));
		p.setProperty("pauseOnManualInput", Boolean.toString(pauseOnManualInput));
		p.setProperty("pauseOnMouseLook", Boolean.toString(pauseOnMouseLook));
		p.setProperty("autoResumeSeconds", Integer.toString(autoResumeSeconds));
		p.setProperty("autoRespawn", Boolean.toString(autoRespawn));
		p.setProperty("stopOnDeath", Boolean.toString(stopOnDeath));
		p.setProperty("showHud", Boolean.toString(showHud));
		p.setProperty("explainInChat", Boolean.toString(explainInChat));
		p.setProperty("verboseLog", Boolean.toString(verboseLog));
		p.setProperty("recordMatchLogs", Boolean.toString(recordMatchLogs));
		p.setProperty("showProfiler", Boolean.toString(showProfiler));
		return p;
	}

	/** Reads values present in {@code p}; missing or malformed values keep their current value. */
	public AgentConfig read(Properties p) {
		targetMode = enumOr(p, "targetMode", TargetMode.class, targetMode);
		targetName = p.getProperty("targetName", targetName);
		respectTeams = bool(p, "respectTeams", respectTeams);
		maxEngageRange = dbl(p, "maxEngageRange", maxEngageRange);
		maxChaseRange = dbl(p, "maxChaseRange", maxChaseRange);
		kitMode = enumOr(p, "kitMode", KitMode.class, kitMode);
		strategy = enumOr(p, "strategy", Strategy.class, strategy);
		healThreshold = dbl(p, "healThreshold", healThreshold);
		retreatThreshold = dbl(p, "retreatThreshold", retreatThreshold);
		totemPolicy = enumOr(p, "totemPolicy", TotemPolicy.class, totemPolicy);
		minAttackCharge = dbl(p, "minAttackCharge", minAttackCharge);
		useCrits = bool(p, "useCrits", useCrits);
		useSprintHits = bool(p, "useSprintHits", useSprintHits);
		useStrafing = bool(p, "useStrafing", useStrafing);
		maxAttacksPerSecond = dbl(p, "maxAttacksPerSecond", maxAttacksPerSecond);
		aimMaxSpeed = dbl(p, "aimMaxSpeed", aimMaxSpeed);
		aimMaxAccel = dbl(p, "aimMaxAccel", aimMaxAccel);
		aimGain = dbl(p, "aimGain", aimGain);
		aimNoise = dbl(p, "aimNoise", aimNoise);
		aimOvershoot = dbl(p, "aimOvershoot", aimOvershoot);
		frameAim = bool(p, "frameAim", frameAim);
		useOpenings = bool(p, "useOpenings", useOpenings);
		disabledTechniques = p.getProperty("disabledTechniques", disabledTechniques).replaceAll("[^a-z0-9,\\-]", "");
		if (p.getProperty("aimModel") == null && p.getProperty("aimNoise") != null) {
			// Files written before aim model 2 stored the old defaults (noise 0.35, gain 0.45) whether or not the user
			// chose them. Only those exact old defaults are migrated; any other value is the user's choice and is kept.
			if (aimNoise == 0.35) aimNoise = 0.0;
			if (aimGain == 0.45) aimGain = 0.5;
		}
		reactionTicksMin = (int) dbl(p, "reactionTicksMin", reactionTicksMin);
		reactionTicksMax = (int) dbl(p, "reactionTicksMax", reactionTicksMax);
		mistakeChance = dbl(p, "mistakeChance", mistakeChance);
		try {
			seed = Long.parseLong(p.getProperty("seed", Long.toString(seed)).trim());
		} catch (NumberFormatException ignored) {
			// keep current
		}
		allowBlockPlacement = bool(p, "allowBlockPlacement", allowBlockPlacement);
		allowBlockBreaking = bool(p, "allowBlockBreaking", allowBlockBreaking);
		allowWebs = bool(p, "allowWebs", allowWebs);
		allowWater = bool(p, "allowWater", allowWater);
		allowLava = bool(p, "allowLava", allowLava);
		allowExplosives = bool(p, "allowExplosives", allowExplosives);
		allowPearls = bool(p, "allowPearls", allowPearls);
		allowPotions = bool(p, "allowPotions", allowPotions);
		allowInventoryMoves = bool(p, "allowInventoryMoves", allowInventoryMoves);
		pathNodeBudget = (int) dbl(p, "pathNodeBudget", pathNodeBudget);
		waterEscapesWebs = bool(p, "waterEscapesWebs", waterEscapesWebs);
		recoverBuckets = bool(p, "recoverBuckets", recoverBuckets);
		drainHostileFluids = bool(p, "drainHostileFluids", drainHostileFluids);
		useJumpReset = bool(p, "useJumpReset", useJumpReset);
		useTridentThrow = bool(p, "useTridentThrow", useTridentThrow);
		useBlockClutch = bool(p, "useBlockClutch", useBlockClutch);
		useFallSaves = bool(p, "useFallSaves", useFallSaves);
		useBedBombs = bool(p, "useBedBombs", useBedBombs);
		useRod = bool(p, "useRod", useRod);
		useSnowballs = bool(p, "useSnowballs", useSnowballs);
		critSpam = bool(p, "critSpam", critSpam);
		doubleHandTotems = bool(p, "doubleHandTotems", doubleHandTotems);
		useKnockbackCancel = bool(p, "useKnockbackCancel", useKnockbackCancel);
		outnumberedTactics = bool(p, "outnumberedTactics", outnumberedTactics);
		jumpResetChance = dbl(p, "jumpResetChance", jumpResetChance);
		useSTap = bool(p, "useSTap", useSTap);
		useHitSelect = bool(p, "useHitSelect", useHitSelect);
		allowHalfSwing = bool(p, "allowHalfSwing", allowHalfSwing);
		antiMace = bool(p, "antiMace", antiMace);
		useStunSlam = bool(p, "useStunSlam", useStunSlam);
		offensiveLava = bool(p, "offensiveLava", offensiveLava);
		lavaRetrieveTicks = (int) dbl(p, "lavaRetrieveTicks", lavaRetrieveTicks);
		offensiveWebs = bool(p, "offensiveWebs", offensiveWebs);
		webCooldownTicks = (int) dbl(p, "webCooldownTicks", webCooldownTicks);
		preFightBuffs = bool(p, "preFightBuffs", preFightBuffs);
		riskGate = bool(p, "riskGate", riskGate);
		deathLessons = bool(p, "deathLessons", deathLessons);
		shieldBreakMaxDelay = (int) dbl(p, "shieldBreakMaxDelay", shieldBreakMaxDelay);
		shieldBaitGuard = bool(p, "shieldBaitGuard", shieldBaitGuard);
		placementReach = dbl(p, "placementReach", placementReach);
		hotbarLayout = p.getProperty("hotbarLayout", hotbarLayout);
		sortHotbar = bool(p, "sortHotbar", sortHotbar);
		multiplayerPermissionConfirmed = bool(p, "multiplayerPermissionConfirmed", multiplayerPermissionConfirmed);
		pauseOnManualInput = bool(p, "pauseOnManualInput", pauseOnManualInput);
		pauseOnMouseLook = bool(p, "pauseOnMouseLook", pauseOnMouseLook);
		autoResumeSeconds = (int) dbl(p, "autoResumeSeconds", autoResumeSeconds);
		autoRespawn = bool(p, "autoRespawn", autoRespawn);
		stopOnDeath = bool(p, "stopOnDeath", stopOnDeath);
		showHud = bool(p, "showHud", showHud);
		explainInChat = bool(p, "explainInChat", explainInChat);
		verboseLog = bool(p, "verboseLog", verboseLog);
		recordMatchLogs = bool(p, "recordMatchLogs", recordMatchLogs);
		showProfiler = bool(p, "showProfiler", showProfiler);
		return validate();
	}

	/**
	 * Deterministic text form (sorted {@code key=value} lines, escaped as {@link Properties#store} does, no
	 * timestamp), readable by {@link #load}. Equal settings give equal text, so unchanged saves can be skipped.
	 */
	public String serialize() {
		java.io.StringWriter sw = new java.io.StringWriter();
		try {
			toProperties().store(sw, null);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		java.util.List<String> lines = new java.util.ArrayList<>();
		for (String line : sw.toString().split("\\R")) {
			if (!line.isEmpty() && !line.startsWith("#")) lines.add(line);
		}
		java.util.Collections.sort(lines);
		return "# MinePrism Ulti agent configuration\n" + String.join("\n", lines) + "\n";
	}

	public void save(Writer w) throws IOException {
		toProperties().store(w, "MinePrism Ulti agent configuration");
	}

	public static AgentConfig load(Reader r) throws IOException {
		Properties p = new Properties();
		p.load(r);
		return new AgentConfig().read(p);
	}

	private static double clamp(double v, double lo, double hi) {
		if (Double.isNaN(v)) return lo;
		return v < lo ? lo : (v > hi ? hi : v);
	}

	private static boolean bool(Properties p, String k, boolean def) {
		String v = p.getProperty(k);
		if (v == null) return def;
		v = v.trim().toLowerCase(Locale.ROOT);
		if (v.equals("true")) return true;
		if (v.equals("false")) return false;
		return def;
	}

	private static double dbl(Properties p, String k, double def) {
		String v = p.getProperty(k);
		if (v == null) return def;
		try {
			double d = Double.parseDouble(v.trim());
			return Double.isFinite(d) ? d : def;
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static <E extends Enum<E>> E enumOr(Properties p, String k, Class<E> type, E def) {
		String v = p.getProperty(k);
		if (v == null) return def;
		try {
			return Enum.valueOf(type, v.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			return def;
		}
	}
}
