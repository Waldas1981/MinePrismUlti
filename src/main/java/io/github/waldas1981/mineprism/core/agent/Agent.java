package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.aim.AimController;
import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.Ballistics;
import io.github.waldas1981.mineprism.core.combat.MaceSafety;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.model.OpponentModel;
import io.github.waldas1981.mineprism.core.combat.MeleeTactics;
import io.github.waldas1981.mineprism.core.combat.AntiMace;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.config.AgentConfig.KitMode;
import io.github.waldas1981.mineprism.core.diag.ActionMetrics;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryExecutor;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.InventoryPlanner;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.inventory.KitDetector;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.TargetTracker;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.AStarPathfinder;
import io.github.waldas1981.mineprism.core.nav.PathFollower;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.FluidWatch;
import io.github.waldas1981.mineprism.core.place.PlacedSources;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import io.github.waldas1981.mineprism.core.combat.SplashAim;
import io.github.waldas1981.mineprism.core.inventory.HotbarLayout;
import io.github.waldas1981.mineprism.core.planner.Goal;
import io.github.waldas1981.mineprism.core.planner.Situation;
import io.github.waldas1981.mineprism.core.planner.UtilityPlanner;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The decision-making core. Pure Java: it receives one {@link Snapshot} per client tick and returns one
 * {@link ControlIntent}. It never touches game objects, which keeps it deterministic for a given seed and
 * testable without Minecraft.
 *
 * <p>Pipeline per tick: lifecycle/safety checks → target selection and tracking → kit detection →
 * situation features → utility goal selection (hysteresis, commitment, timeouts) → goal tactics (movement,
 * aim point, attack/use) → inventory planning and verified execution → humanlike aim smoothing.
 */
public final class Agent {
	public enum State {
		STOPPED, RUNNING, PAUSED
	}

	private final AgentConfig config;
	private final DecisionLog log;
	private SeededRandom rnd = new SeededRandom(1);
	private AimController aim;
	private UtilityPlanner planner;
	private InventoryExecutor inventory;
	private final PathFollower follower = new PathFollower();
	private State state = State.STOPPED;
	private String stateReason = "not started";
	private long tick;

	// Targeting
	private int targetId = -1;
	private TargetTracker tracker;
	private long targetLostSince = -1;
	private KitMode kit = KitMode.SURVIVAL;

	// Melee technique state
	private long lastAttackTick = Long.MIN_VALUE / 2;
	private int strafeDir = 1;
	private long strafeUntil;
	private int wtapTicks;
	private int stapTicks;
	private final OpponentModel opponent = new OpponentModel();
	private final io.github.waldas1981.mineprism.core.model.MotionTracker motion = new io.github.waldas1981.mineprism.core.model.MotionTracker();
	private boolean swungAtTargetLastTick;
	private final io.github.waldas1981.mineprism.core.model.FightMemory memory = new io.github.waldas1981.mineprism.core.model.FightMemory();
	private final java.util.ArrayDeque<io.github.waldas1981.mineprism.core.model.CombatEvent> pendingEvents = new java.util.ArrayDeque<>();
	private final io.github.waldas1981.mineprism.core.tactics.OpeningStats openingStats = new io.github.waldas1981.mineprism.core.tactics.OpeningStats();
	private io.github.waldas1981.mineprism.core.tactics.Openings.Opening activeOpening;
	private int lastHitsOnThem;
	private long pearlSeenAt = Long.MIN_VALUE, pearlLandJudgedAt = Long.MIN_VALUE;
	private io.github.waldas1981.mineprism.core.math.Vec3d selfAtPearlThrow;
	private int prevSelfHurt;
	private int stunSlamPhase;
	private long stunSlamStarted;
	private boolean stunSlamDoneThisFall;
	private long maceThreatSince = Long.MIN_VALUE;
	private int maceThreatDelay;
	private int maceThreatLogged = -1;
	private String lastChargeReason = "full charge";
	private long jumpResets, hitSelects, earlySwings, sTaps, stunSlams, maceDodges, maceBlocks, swapsAvoided;
	/** Attacks sent while the crit conditions held / while sprinting / W-taps after a sprint hit. */
	private long critSwings, sprintHits, wTaps;
	private String lastKeepLog;
	private int critPhase; // 0 none, 1 stop sprint, 2 jump issued, 3 airborne waiting
	private long critStarted;

	// Item use state
	private ItemRole using;
	private long useStarted;
	private boolean sawUsing;
	private long lastUseOnceTick = Long.MIN_VALUE / 2;
	private boolean placedClutchWater;
	private boolean placedClutchWeb;
	/** Cobweb fall clutches started (counted once per fall). */
	private int webClutches;
	private int webClutchesLanded;
	private int tridentThrows;
	// Block clutch (EdgeClutch): one plan per tick, the placement gate, counters.
	private EdgeClutch.Plan edgePlan = EdgeClutch.Plan.NONE;
	private long edgePlanTick = Long.MIN_VALUE;
	private boolean edgeVoid;
	private boolean edgeGate;
	private long lastEdgePlaceTick = Long.MIN_VALUE / 2;
	private boolean edgeClutchActive;
	private int blockClutches, blockClutchBlocks, blockClutchesLanded, bridgeBlocks;
	// Other fall saves (FallSave): active method, health when it started, counters, cached pearl shot.
	private FallSave.Method saveActive = FallSave.Method.NONE;
	private double saveStartHealth;
	private int fallSaves, fallSavesLanded;
	private FallSave.Choice saveChoice = FallSave.Choice.NONE;
	private long saveChoiceTick = Long.MIN_VALUE;
	private FallSave.PearlShot savePearlShot;
	private long savePearlShotTick = Long.MIN_VALUE / 2;
	private long saveFireworkTick = Long.MIN_VALUE / 2;
	private boolean saveUsed;
	// Utility techniques (UtilityTactics): bed bombs, rod, snowballs, double-handing.
	private long lastBedPlaceTick = Long.MIN_VALUE / 2, lastRodCastTick = Long.MIN_VALUE / 2, rodReelAt = -1;
	private long lastSnowballTick = Long.MIN_VALUE / 2;
	private int bedBombs, bedsPlaced, rodCasts, rodReels, snowballs, doubleHands, critSpamJumps;
	private boolean doubleHanding;
	private boolean windLaunchPending;
	private long windLaunchStarted, lastBedClickTick = Long.MIN_VALUE / 2;
	private int windLaunches;
	/** Knockback cancels (cobweb / water on the floor in the path) started, and the tick of the last plan. */
	private int kbCancels;
	/** 1v2: line-up strafes started, snowballs thrown at the second opponent; tick of the last line-up. */
	private int lineUps, disruptThrows;
	private long lastLineUpTick = Long.MIN_VALUE / 2;
	private long lastKbTick = Long.MIN_VALUE / 2;
	private KnockbackCancel.Plan kbPlan, kbGate;
	private long kbPlanTick = Long.MIN_VALUE;

	// Placement, verification and reflexes (v1.1)
	private final PlacedSources sources = new PlacedSources();
	private final FluidWatch fluidWatch = new FluidWatch();
	private final ActionMetrics metrics = new ActionMetrics();
	private long failureBase;
	private boolean metricsInWeb, metricsFall;
	private Pos lastAttackBlock;

	/** Failed-action rate and reaction latencies since the last start. */
	public ActionMetrics metrics() {
		return metrics;
	}

	public FluidWatch fluidWatch() {
		return fluidWatch;
	}
	private PlacementTactics placement;
	private ShieldBreaker shield;
	private PlacementTactics.Plan plan;
	private long evaporationNotedTick = Long.MIN_VALUE / 2;
	private long lastPlaceTick = Long.MIN_VALUE / 2;
	private long healCheckUntil = -1, effectCheckUntil = -1, preFightBlockedUntil = Long.MIN_VALUE / 2;
	private double healCheckHp;
	private List<String> effectCheckIds = List.of();
	private String effectCheckWhat = "";
	private boolean preFightActive;
	private final long[] hurtTicks = new long[6];
	private int hurtIdx, lastSelfHurtTime, lastTargetHurtTime, combosDetected;
	private long lastLandedHitTick = Long.MIN_VALUE / 2;
	private boolean comboed;

	// Path state
	private long lastPlanTick = Long.MIN_VALUE / 2;
	private Pos lastPlanGoal;
	private int replans;

	// Statistics for the HUD/report
	private int attacksIssued, goalSwitches;
	private Goal lastGoal = Goal.IDLE;
	private String lastLabel = "";
	private Situation lastSituation;

	public Agent(AgentConfig config, DecisionLog log) {
		this.config = config;
		this.log = log;
		this.failureBase = log.count(DecisionLog.Kind.FAILURE);
	}

	/** Starts a new measurement window for {@link #metrics()}. */
	public void resetMetrics() {
		metrics.reset();
		failureBase = log.count(DecisionLog.Kind.FAILURE);
	}

	// ------------------------------------------------------------------ lifecycle

	public State state() {
		return state;
	}

	public String stateReason() {
		return stateReason;
	}

	public long seed() {
		return rnd.seed();
	}

	private long startedAt;

	/** Tick of the last {@link #start}. */
	public long startedAt() {
		return startedAt;
	}

	public DecisionLog log() {
		return log;
	}

	public AgentConfig config() {
		return config;
	}

	public void start(long tick, long seed) {
		config.validate();
		this.rnd = new SeededRandom(seed);
		this.aim = new AimController(aimSettings(), rnd);
		this.planner = new UtilityPlanner(rnd, config.mistakeChance);
		this.inventory = new InventoryExecutor(rnd);
		this.placement = new PlacementTactics(config, sources);
		this.shield = new ShieldBreaker(rnd);
		sources.clear();
		fluidWatch.clear();
		resetMetrics();
		startedAt = tick;
		resetTransient(tick);
		state = State.RUNNING;
		stateReason = "running";
		log.add(tick, DecisionLog.Kind.INFO, "agent started", "seed=" + seed + " kit=" + config.kitMode
				+ " target=" + config.targetMode, Double.NaN);
	}

	public void pause(long tick, String reason) {
		if (state != State.RUNNING) return;
		state = State.PAUSED;
		stateReason = reason;
		resetTransient(tick);
		log.add(tick, DecisionLog.Kind.SAFETY, "paused: " + reason);
	}

	public void resume(long tick) {
		if (state != State.PAUSED) return;
		config.validate();
		aim.setSettings(aimSettings());
		planner.setMistakeChance(config.mistakeChance);
		state = State.RUNNING;
		stateReason = "running";
		resetTransient(tick);
		log.add(tick, DecisionLog.Kind.INFO, "resumed");
	}

	/** Re-reads tunable settings (aim, mistakes) from the shared config while running or paused. */
	public void applyConfig(long tick) {
		config.validate();
		if (aim != null) aim.setSettings(aimSettings());
		if (planner != null) planner.setMistakeChance(config.mistakeChance);
		log.add(tick, DecisionLog.Kind.INFO, "settings applied");
	}

	/** Stops immediately. The caller must apply {@link ControlIntent#NEUTRAL} (release every input) right away. */
	public void stop(long tick, String reason) {
		if (state == State.STOPPED) return;
		state = State.STOPPED;
		stateReason = reason;
		resetTransient(tick);
		sources.clear();
		fluidWatch.clear();
		log.add(tick, DecisionLog.Kind.SAFETY, "stopped: " + reason);
	}

	private long webStuckSince = Long.MIN_VALUE;
	// Committed cobweb-escape option and its progress check (audit A2: no flip-flopping, no repeating what fails).
	private CobwebEscape.Option webPlan;
	private long webPlanSince, webPlanBestTick;
	private int webPlanEta;
	private double webPlanBest;
	private final java.util.EnumMap<CobwebEscape.Option, Long> webSuppressed = new java.util.EnumMap<>(
			CobwebEscape.Option.class);
	private int webReactDelay;

	private void resetTransient(long tick) {
		this.tick = tick;
		webStuckSince = Long.MIN_VALUE;
		targetId = -1;
		tracker = null;
		targetLostSince = -1;
		follower.clear();
		critPhase = 0;
		wtapTicks = 0;
		stapTicks = 0;
		stunSlamPhase = 0;
		maceThreatSince = Long.MIN_VALUE;
		maceThreatLogged = -1;
		swungAtTargetLastTick = false;
		pendingEvents.clear();
		memory.reset(-1);
		activeOpening = null;
		lastHitsOnThem = 0;
		pearlSeenAt = Long.MIN_VALUE;
		pearlLandJudgedAt = Long.MIN_VALUE;
		selfAtPearlThrow = null;
		using = null;
		sawUsing = false;
		placedClutchWater = false;
		placedClutchWeb = false;
		plan = null;
		healCheckUntil = effectCheckUntil = -1;
		preFightActive = false;
		comboed = false;
		java.util.Arrays.fill(hurtTicks, Long.MIN_VALUE / 2);
		if (placement != null) placement.reset();
		if (shield != null) shield.reset();
		if (aim != null) aim.reset();
		if (planner != null) planner.reset(tick);
		if (inventory != null) inventory.reset();
	}

	/**
	 * Queues something the client saw or heard (swing, totem, shield sound, projectile); consumed on the next tick.
	 * Safe to call from the client thread between ticks.
	 */
	public void observe(io.github.waldas1981.mineprism.core.model.CombatEvent e) {
		if (e != null && pendingEvents.size() < 256) pendingEvents.add(e);
	}

	/** Tick of the last decision. */
	public long lastTick() {
		return tick;
	}

		public io.github.waldas1981.mineprism.core.model.FightMemory fightMemory() {
		return memory;
	}

	public io.github.waldas1981.mineprism.core.tactics.OpeningStats openingStats() {
		return openingStats;
	}

	/** The opening acted on this tick, or null. */
	public io.github.waldas1981.mineprism.core.tactics.Openings.Opening activeOpening() {
		return activeOpening;
	}

	private void ingestEvents(EntityView target, SelfView self) {
		for (io.github.waldas1981.mineprism.core.model.CombatEvent e; (e = pendingEvents.poll()) != null;) {
			memory.onEvent(e, target, self);
			if (target != null && e.kind() == io.github.waldas1981.mineprism.core.model.CombatEvent.Kind.SWING
					&& e.entityId() == target.id()) {
				opponent.onSwing(e.tick());
			}
		}
		if (target == null) return;
		memory.observe(tick, target, self);
		// Confirmation: our hit landed (their hurt animation restarted after our swing) while an opening was acted on.
		int hits = opponent.hitsOnThem();
		if (hits > lastHitsOnThem) {
			for (int id = 56; id <= 69; id++) {
				if (id == io.github.waldas1981.mineprism.core.tactics.Openings.PEARL) continue;
				if (openingStats.confirm(id, tick, 12)) {
					log.add(tick, DecisionLog.Kind.OUTCOME, "opening #" + id + " confirmed", "our hit landed while it was acted on",
							Double.NaN);
				}
			}
		}
		lastHitsOnThem = hits;
		// Pearl follow (#59) is confirmed when we are back in melee reach of them within 60 t (3 s) of the observed
		// landing; how close we got during the flight is logged for diagnosis.
		io.github.waldas1981.mineprism.core.math.Vec3d land = memory.pearlLandPos();
		if (memory.pearlThrownAt() != pearlSeenAt) {
			pearlSeenAt = memory.pearlThrownAt();
			selfAtPearlThrow = self.pos();
		}
		if (land != null && memory.pearlLandedAt() != pearlLandJudgedAt && tick - memory.pearlLandedAt() <= 60
				&& target.box().distanceTo(self.eye()) <= self.entityReach() + 0.5) {
			pearlLandJudgedAt = memory.pearlLandedAt();
			if (openingStats.confirm(io.github.waldas1981.mineprism.core.tactics.Openings.PEARL, tick, 60)) {
				log.add(tick, DecisionLog.Kind.OUTCOME, "opening #59 confirmed", String.format(java.util.Locale.ROOT,
						"back in reach %d t after their pearl landed (landing spot was %.1f blocks from us at the throw)",
						tick - memory.pearlLandedAt(), selfAtPearlThrow == null ? Double.NaN : land.horizontalDistanceTo(selfAtPearlThrow)),
						Double.NaN);
			}
		}
	}

	/** Picks the opening to act on this tick (re-evaluated every tick), counts detections and logs alternatives. */
	private io.github.waldas1981.mineprism.core.tactics.Openings.Opening chooseOpening(SelfView s, EntityView t, double reach,
			int readyIn) {
		activeOpening = null;
		if (!config.useOpenings || t == null) return null;
		var all = io.github.waldas1981.mineprism.core.tactics.Openings.evaluate(new io.github.waldas1981.mineprism.core.tactics.Openings.Inputs(
				tick, s, t, memory, reach, readyIn, opponent.theirReadyIn(tick), tracker == null ? 0 : tracker.strafeRate(),
				tracker == null ? null : tracker.velocity(), expectedDamageOn(s, t, 1.0), kit == KitMode.CRYSTAL));
		io.github.waldas1981.mineprism.core.tactics.Openings.Opening best = null;
		StringBuilder rejected = new StringBuilder();
		for (var o : all) {
			openingStats.detected(o.id(), tick);
			boolean enabled = config.techniqueEnabled(io.github.waldas1981.mineprism.core.tactics.Openings.catalogId(o.id()));
			if (best == null && enabled) {
				best = o;
			} else {
				if (rejected.length() > 0) rejected.append("; ");
				rejected.append('#').append(o.id()).append(enabled ? " lower confidence" : " disabled");
			}
		}
		if (best != null) {
			openingStats.acted(best.id(), tick);
			if (lastOpeningLogged != best.id() || tick - lastOpeningLogTick > 40) {
				log.add(tick, DecisionLog.Kind.ACTION, "opening " + best.format(),
						rejected.length() == 0 ? "no alternatives" : "rejected: " + rejected, Double.NaN);
				lastOpeningLogged = best.id();
				lastOpeningLogTick = tick;
			}
		}
		activeOpening = best;
		return best;
	}

	private int lastOpeningLogged = -1;
	private long lastOpeningLogTick;

	private AimController.Settings aimSettings() {
		return new AimController.Settings(config.aimMaxSpeed, config.aimMaxAccel, config.aimGain, config.aimNoise, config.aimOvershoot,
				config.reactionTicksMin, config.reactionTicksMax);
	}

	// ------------------------------------------------------------------ accessors for HUD / screen

	public Goal goal() {
		return planner == null ? Goal.IDLE : planner.current();
	}

	public int targetId() {
		return targetId;
	}

	public TargetTracker tracker() {
		return tracker;
	}

	public KitMode kit() {
		return kit;
	}

	public String lastLabel() {
		return lastLabel;
	}

	/** Habits of the current opponent, estimated from observations (uncertain; see {@link OpponentModel}). */
	public OpponentModel opponentModel() {
		return opponent;
	}

	/** Counts of melee techniques used since start, for the HUD and tests. */
	public String techniqueSummary() {
		return String.format(java.util.Locale.ROOT,
				"jump-resets %d, hit-selects %d, early swings %d, s-taps %d, stun-slams %d, mace dodges %d, mace blocks %d, swaps avoided %d",
				jumpResets, hitSelects, earlySwings, sTaps, stunSlams, maceDodges, maceBlocks, swapsAvoided);
	}

	/**
	 * Every technique counter of this session by name (for the practice report and diagnostics). Counts only grow
	 * while the agent object lives; a report takes differences.
	 */
	public java.util.Map<String, Long> techniqueCounters() {
		java.util.Map<String, Long> m = new java.util.LinkedHashMap<>();
		m.put("attacks", (long) attacksIssued);
		m.put("crit swings", critSwings);
		m.put("sprint hits", sprintHits);
		m.put("w-taps", wTaps);
		m.put("s-taps", sTaps);
		m.put("jump resets", jumpResets);
		m.put("hit selects", hitSelects);
		m.put("early swings", earlySwings);
		m.put("stun slams", stunSlams);
		m.put("mace dodges", maceDodges);
		m.put("mace blocks", maceBlocks);
		m.put("combos taken", (long) combosDetected);
		m.put("cobweb fall clutches", (long) webClutches);
		m.put("block clutches", (long) blockClutches);
		m.put("block clutch blocks", (long) blockClutchBlocks);
		m.put("block clutches landed", (long) blockClutchesLanded);
		m.put("bridge-back blocks", (long) bridgeBlocks);
		m.put("trident throws", (long) tridentThrows);
		m.put("fall saves", (long) fallSaves);
		m.put("beds placed", (long) bedsPlaced);
		m.put("bed bombs", (long) bedBombs);
		m.put("rod casts", (long) rodCasts);
		m.put("rod reels", (long) rodReels);
		m.put("snowballs thrown", (long) snowballs);
		m.put("double-hand totems", (long) doubleHands);
		m.put("crit-spam jumps", (long) critSpamJumps);
		m.put("wind-charge launches", (long) windLaunches);
		m.put("knockback cancels", (long) kbCancels);
		m.put("1v2 line-ups", (long) lineUps);
		m.put("1v2 snowballs at the second", (long) disruptThrows);
		m.put("1v2 cobweb splits", (long) webSplits);
		m.put("low-health water", (long) waterDefences);
		m.put("shield up before a pearl", (long) shieldPearls);
		m.put("risk gate holds", (long) riskHolds);
		m.put("risk gate preparations", (long) riskPrepares);
		m.put("deaths remembered", (long) deaths.total());
		m.put("fall saves ended", (long) fallSavesLanded);
		m.put("shields disabled", shield == null ? 0L : (long) shield.disables());
		m.put("goal switches", (long) goalSwitches);
		return m;
	}

	/** Cobweb fall clutches started this session. */
	public int webClutches() {
		return webClutches;
	}

	/** Block clutches started / blocks placed for them / clutches that ended standing / bridge-back blocks. */
	public int[] blockClutchCounts() {
		return new int[] {blockClutches, blockClutchBlocks, blockClutchesLanded, bridgeBlocks};
	}

	/** Other fall saves (boat, ladder, landing block, elytra, wind charge, pearl) started / ended this session. */
	public int[] fallSaveCounts() {
		return new int[] {fallSaves, fallSavesLanded};
	}

	/**
	 * Beds placed / bed bombs detonated / rod casts / rod reels / snowballs / double-hand starts / crit-spam jumps /
	 * wind-charge launches / knockback cancels / 1v2 line-ups / 1v2 snowballs at the second opponent / 1v2 cobweb splits / low-health water / shield up before a pearl.
	 */
	public int[] utilityCounts() {
		return new int[] {bedsPlaced, bedBombs, rodCasts, rodReels, snowballs, doubleHands, critSpamJumps, windLaunches,
				kbCancels, lineUps, disruptThrows, webSplits, waterDefences, shieldPearls};
	}

	/** Times the risk gate held the agent off a fight / made it prepare first (each counted on the switch). */
	public int[] riskCounts() {
		return new int[] {riskHolds, riskPrepares};
	}

	/** What earlier deaths taught the agent this session (survives start/stop). */
	public DeathMemory deathMemory() {
		return deaths;
	}

	/** The most recent risk-gate assessment, or {@code null}. */
	public RiskGate.Result lastRisk() {
		return lastRisk;
	}

	/** Loyalty-trident throws released this session. */
	public int tridentThrows() {
		return tridentThrows;
	}

	/** Cobweb clutches that ended with the agent in a web (the fall reset). */
	public int webClutchesLanded() {
		return webClutchesLanded;
	}

	public long jumpResets() {
		return jumpResets;
	}

	public long maceDodges() {
		return maceDodges;
	}

	public long maceBlocks() {
		return maceBlocks;
	}

	public long stunSlams() {
		return stunSlams;
	}

	public int attacksIssued() {
		return attacksIssued;
	}

	public int goalSwitches() {
		return goalSwitches;
	}

	public int replans() {
		return replans;
	}

	public InventoryExecutor inventoryExecutor() {
		return inventory;
	}

	public Situation lastSituation() {
		return lastSituation;
	}

	public UtilityPlanner planner() {
		return planner;
	}

	/** Own placed water/lava/cobwebs and their verification state. */
	public PlacedSources sources() {
		return sources;
	}

	public ShieldBreaker shieldBreaker() {
		return shield;
	}

	public PlacementTactics placementTactics() {
		return placement;
	}

	public int combosDetected() {
		return combosDetected;
	}

	public boolean comboed() {
		return comboed;
	}

	// ------------------------------------------------------------------ main tick

	public ControlIntent tick(Snapshot snap) {
		this.tick = snap.tick();
		if (state != State.RUNNING) return ControlIntent.NEUTRAL;
		SelfView self = snap.self();
		// Cobweb clutch outcome: entering the web resets the fall (Entity.makeStuckInBlock); landing outside it did not.
		if (placedClutchWeb && self.inWeb()) {
			placedClutchWeb = false;
			webClutchesLanded++;
			log.add(tick, DecisionLog.Kind.OUTCOME, "cobweb clutch: landed in the web", "verified: in a web after the fall",
					Double.NaN);
		} else if (placedClutchWeb && (self.onGround() || self.inWater())) {
			log.add(tick, DecisionLog.Kind.FAILURE, "cobweb clutch missed", "landed outside a web", Double.NaN);
		}
		if (edgeClutchActive && (self.onGround() || self.inWater())) {
			edgeClutchActive = false;
			blockClutchesLanded++;
			log.add(tick, DecisionLog.Kind.OUTCOME, "block clutch: standing again", String.format(java.util.Locale.ROOT,
					"at y=%.2f, fall distance %.1f", self.pos().y(), self.fallDistance()), Double.NaN);
		}
		if (saveActive != FallSave.Method.NONE && (self.onGround() || self.inWater() || self.passenger()
				|| self.onClimbable() || self.inWeb())) {
			double lost = saveStartHealth - self.effectiveHealth();
			fallSavesLanded++;
			log.add(tick, DecisionLog.Kind.OUTCOME, "fall save: " + saveName(saveActive) + " ended",
					String.format(java.util.Locale.ROOT, "%s at y=%.2f, health lost %.1f", self.passenger() ? "riding"
							: self.onClimbable() ? "on a climbable" : self.inWater() ? "in water" : "on the ground",
							self.pos().y(), Math.max(0, lost)), Double.NaN);
			saveActive = FallSave.Method.NONE;
			saveUsed = false;
		}
		if (self.onGround() || self.inWater()) {
			placedClutchWater = false; // a new fall may clutch again
			placedClutchWeb = false;
			lastMaceSmash = null;
		}

		// Lifecycle safety.
		if (self.spectator()) {
			pause(tick, "spectator mode");
			return ControlIntent.NEUTRAL;
		}
		if (self.health() <= 0) {
			if (!deathNoted) {
				deathNoted = true;
				if (config.deathLessons && lastClues != null) {
					DeathMemory.Cause cause = deaths.record(lastClues);
					log.add(tick, DecisionLog.Kind.OUTCOME, "death autopsy: " + cause.name().toLowerCase(java.util.Locale.ROOT)
							.replace('_', ' '), "remembered: " + deaths.summary(), Double.NaN);
				}
			}
			if (config.stopOnDeath) {
				stop(tick, "died");
				return ControlIntent.NEUTRAL;
			}
			ControlIntent.Builder b = ControlIntent.builder().label("dead");
			b.respawn = config.autoRespawn;
			resetTransient(tick);
			return b.build();
		}
		deathNoted = false;
		lastClues = clues(snap);
		if (self.screenOpen()) {
			// A foreign screen (chat, menu, container) is open: hold still but stay running.
			lastLabel = "waiting: screen open";
			using = null;
			return ControlIntent.builder().label(lastLabel).build();
		}

		// Targeting.
		EntityView target = TargetSelector.select(snap, config, targetId);
		if (target != null && target.id() != targetId) {
			targetId = target.id();
			tracker = new TargetTracker(targetId);
			aim.onNewTarget();
			follower.clear();
			log.add(tick, DecisionLog.Kind.GOAL, "target acquired: " + target.name(),
					String.format("dist=%.1f hp=%.1f armor=%.0f", target.pos().distanceTo(self.pos()), target.effectiveHealth(),
							target.armor()),
					Double.NaN);
		}
		if (target == null && targetId != -1) {
			if (targetLostSince < 0) targetLostSince = tick;
			if (tick - targetLostSince > 40) {
				log.add(tick, DecisionLog.Kind.GOAL, "target lost");
				targetId = -1;
				tracker = null;
			}
		} else {
			targetLostSince = -1;
		}
		if (target != null) tracker.observe(tick, target, self.pos());
		if (target != null) opponent.observe(tick, target, self, swungAtTargetLastTick);
		swungAtTargetLastTick = false;
		ingestEvents(target, self);

		kit = config.kitMode == KitMode.AUTO ? KitDetector.detect(self, config.allowExplosives) : config.kitMode;

		// Verification of earlier actions from the current state (placements, pickups, shield, heals).
		int[] counts = PlacementTactics.counts(self);
		List<PlacedSources.Event> events = sources.update(snap.world(), tick, counts);
		for (PlacedSources.Event e : events) {
			log.add(tick, e.failure() ? DecisionLog.Kind.FAILURE : DecisionLog.Kind.OUTCOME, e.text());
		}
		boolean hostileAppeared = false;
		for (String line : fluidWatch.scan(snap.world(), Pos.of(self.pos()), tick, sources)) {
			log.add(tick, DecisionLog.Kind.INFO, line);
			hostileAppeared = true;
		}
		for (String line : placement.verify(snap, tick, events)) {
			boolean bad = line.startsWith("!");
			log.add(tick, bad ? DecisionLog.Kind.FAILURE : DecisionLog.Kind.OUTCOME, bad ? line.substring(1) : line);
		}
		shield.observe(tick, target, config.shieldBaitGuard, config.shieldBreakMaxDelay);
		String shieldEvent = shield.takeEvent();
		if (shieldEvent != null) {
			log.add(tick, shieldEvent.startsWith("shield disabled") ? DecisionLog.Kind.OUTCOME : DecisionLog.Kind.FAILURE,
					shieldEvent);
		}
		updateCombo(self, target);
		verifyHealing(self);
		plan = null;

		// Situation and goal.
		Situation sit = situation(snap, target);
		lastSituation = sit;
		double progress = target == null ? 0 : -target.pos().distanceTo(self.pos());
		if (planner.current() == Goal.HEAL || planner.current() == Goal.RECOVER) progress = self.effectiveHealth() * 2;
		if (planner.current() == Goal.ESCAPE && target != null) progress = target.pos().distanceTo(self.pos());
		Goal g = riskGate(snap, target, planner.decide(tick, sit, progress));
		if (g != lastGoal) {
			goalSwitches++;
			log.add(tick, DecisionLog.Kind.GOAL, "goal " + lastGoal + " -> " + g, planner.lastReason(),
					planner.lastScores().getOrDefault(g, Double.NaN));
			lastGoal = g;
			if (using != null && g != Goal.HEAL && g != Goal.DEFEND) using = null;
			critPhase = 0;
		}

		// Tactics. Reflexes that put something into the world (or take it back) come first.
		ControlIntent.Builder b = ControlIntent.builder();
		Vec3d aimPoint = null;
		ItemRole hold = null;
		// Humanlike reaction to getting stuck in a web: nothing new happens for a sampled reaction time
		// (reactionTicksMin..Max) after the first stuck tick, even when the camera already faces the web.
		if (self.inWeb()) {
			if (webStuckSince == Long.MIN_VALUE) {
				webStuckSince = tick;
				webReactDelay = rnd.rangeInt(config.reactionTicksMin, config.reactionTicksMax);
			}
		} else {
			webStuckSince = Long.MIN_VALUE;
			webPlan = null;
		}
		boolean noticingWeb = g == Goal.RECOVER && self.inWeb() && tick - webStuckSince < webReactDelay;
		// Mace smash from above: dodge out of reach, or block with the shield, after a humanlike reaction delay.
		AntiMace.Threat maceThreat = null;
		List<EntityView> measured = motion.update(tick, snap.entities());
		if (config.antiMace && !self.inWeb() && !self.inWater()) {
			AntiMace.Threat seen = AntiMace.assess(self, measured, shieldReady(self), true, 0);
			if (seen == null) {
				maceThreatSince = Long.MIN_VALUE;
			} else {
				if (maceThreatSince == Long.MIN_VALUE) {
					maceThreatSince = tick;
					maceThreatDelay = rnd.rangeInt(config.reactionTicksMin, config.reactionTicksMax);
				}
				if (tick - maceThreatSince >= maceThreatDelay) {
					maceThreat = AntiMace.assess(self, measured, shieldReady(self), true, 0);
				}
			}
		}
		boolean maceDefence = maceThreat != null && (maceThreat.response() == AntiMace.Response.DODGE
				|| maceThreat.response() == AntiMace.Response.SHIELD);
		PlacementTactics.Plan reflex = noticingWeb || maceDefence ? null : reflexPlan(snap, target, g, sit);
		// Knockback toward an edge is a reflex too: the web/water has to be down before the body passes the edge.
		boolean urgentAim = maceDefence || reflex != null || noticingWeb || kbCancel(snap) != null;
		if (maceDefence) {
			aimPoint = maceDefend(snap, maceThreat, b);
		} else if (noticingWeb) {
			b.label("recover: stuck in a web (reaction " + webReactDelay + " t)");
		} else if (reflex != null) {
			plan = reflex;
			aimPoint = reflex.aim();
			hold = reflex.hold();
			if (reflex.useOnBlock() != null) {
				b.useOnBlock = reflex.useOnBlock();
				b.useOnFace = reflex.face();
			} else {
				b.useOnFluid = reflex.useOnFluid();
			}
			b.sneak = reflex.useOnBlock() != null; // sneaking avoids opening a clicked container/door
			b.label(reflex.label());
		} else switch (g) {
			case ENGAGE -> {
				Object[] r = engage(snap, target, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case CHASE -> {
				Object[] r = chase(snap, target, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case DISENGAGE -> aimPoint = disengage(snap, target, b);
			case HEAL -> {
				Object[] r = heal(snap, target, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case REPOSITION -> aimPoint = reposition(snap, target, b);
			case ESCAPE -> {
				Object[] r = escape(snap, target, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case DEFEND -> {
				aimPoint = defend(snap, target, b);
				hold = bestMeleeRole(self);
			}
			case COUNTER -> {
				aimPoint = counter(snap, target, b);
				hold = ItemRole.AXE;
			}
			case RESTOCK -> {
				b.label("restocking inventory");
				if (target != null) aimPoint = target.eye();
			}
			case RECOVER -> {
				Object[] r = recover(snap, target, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case IDLE -> b.label("no target");
		}

		// Jump-reset: jump while sprinting on the tick a knockback hit arrives, facing the attacker.
		if (config.useJumpReset && target != null && (g == Goal.ENGAGE || g == Goal.CHASE || g == Goal.COUNTER)) {
			double facing = Math.abs(Angles.wrap(Angles.yawTo(self.eye(), target.eye()) - self.yaw()));
			if (MeleeTactics.shouldJumpReset(self.hurtTime(), prevSelfHurt, self.onGround(), facing,
					self.inWater() || self.inLava() || self.inWeb(), target.pos().distanceTo(self.pos()))
					&& rnd.chance(config.jumpResetChance)) {
				b.jump = true;
				b.forward = true;
				b.back = false;
				b.sprint = self.food() > 6;
				stapTicks = 0;
				jumpResets++;
				log.add(tick, DecisionLog.Kind.ACTION, "jump-reset", String.format(java.util.Locale.ROOT,
						"facing error %.0f deg; knockback ~%.2f -> ~%.2f b/t", facing, MeleeTactics.BASE_KNOCKBACK,
						MeleeTactics.knockbackAfterJumpReset(MeleeTactics.BASE_KNOCKBACK, facing)), Double.NaN);
			}
		}
		prevSelfHurt = self.hurtTime();

		// Double-handing: at low health under an explosion threat, a second totem in the main hand between hits.
		if (config.doubleHandTotems && g != Goal.RECOVER && g != Goal.HEAL && b.attackEntity < 0 && !b.useOnce
				&& b.useOnBlock == null && !b.holdUse && b.useOnFluid == null) {
			int totems = 0;
			for (int i = 0; i <= 40; i++) if (ItemClassifier.roles(self.slot(i)).contains(ItemRole.TOTEM)) totems++;
			boolean threat = kit == KitMode.CRYSTAL || kit == KitMode.ANCHOR;
			for (EntityView e : snap.entities()) {
				if (e.kind() == EntityView.Kind.END_CRYSTAL && e.pos().distanceTo(self.pos()) < 8) threat = true;
			}
			boolean ready = MeleeRules.strength(self.attackTicker(), self.attackSpeed()) >= config.minAttackCharge
					&& target != null && target.box().distanceTo(self.eye()) <= self.entityReach();
			boolean dh = UtilityTactics.doubleHand(self.effectiveHealth(), totems,
					ItemClassifier.roles(self.offHand()).contains(ItemRole.TOTEM), threat, ready);
			if (dh) {
				hold = ItemRole.TOTEM;
				if (!doubleHanding) {
					doubleHands++;
					log.add(tick, DecisionLog.Kind.ACTION, "double-hand totem", String.format(java.util.Locale.ROOT,
							"health %.1f, %d totems, explosion threat", self.effectiveHealth(), totems), Double.NaN);
				}
			}
			doubleHanding = dh;
		}

		// Inventory.
		InventoryPlanner.Needs needs = needs(self, hold, target);
		InventoryOp want = InventoryPlanner.next(self, needs, config.allowInventoryMoves).orElse(null);
		final ControlIntent.Builder fb = b;
		String invEvent = inventory.tick(tick, self, want, op -> {
			fb.inventoryOp = op;
			return true;
		}, 2, 5);
		if (invEvent != null) {
			log.add(tick, invEvent.contains("desync") || invEvent.contains("not") ? DecisionLog.Kind.FAILURE
					: DecisionLog.Kind.INVENTORY, invEvent);
		}
		if (b.inventoryOp != null && !(b.inventoryOp instanceof InventoryOp.Select)) {
			// A player cannot walk or fight while clicking in the inventory.
			b.forward = b.back = b.left = b.right = b.jump = b.sprint = false;
			b.attackEntity = -1;
			b.holdUse = false;
			b.useOnce = false;
			b.useOnBlock = null;
			b.useOnFluid = null;
		}
		// Only act with the item we intended: if the needed item is not in hand yet, do not use/attack with another.
		if (hold != null && !ItemClassifier.roles(self.mainHand()).contains(hold) && hold != ItemRole.SHIELD
				&& hold != ItemRole.TOTEM) {
			b.holdUse = false;
			b.useOnce = false;
			b.useOnBlock = null;
			b.useOnFluid = null;
			if (hold != ItemRole.MELEE && hold != ItemRole.SWORD && hold != ItemRole.AXE && hold != ItemRole.MACE) {
				b.attackEntity = -1;
			}
		}

		// Aim smoothing. Survival goals may accelerate harder (still bounded, never a snap).
		aim.setUrgent(g.emergency() || urgentAim);
		// The rotation the next attack/placement is actually sent with: with per-frame aim the client sends this
		// tick's actions from the rotation the camera has reached (the previous tick's aim); the new rotation is
		// where the camera moves during this tick. Legacy per-tick aim applies the new rotation before acting.
		Rotation actingRotation = new Rotation(self.yaw(), self.pitch());
		if (aimPoint != null) {
			Vec3d eye = self.eye();
			Rotation desired = b.rotation != null ? b.rotation
					: new Rotation(Angles.yawTo(eye, aimPoint), Angles.pitchTo(eye, aimPoint));
			b.rotation = aim.step(new Rotation(self.yaw(), self.pitch()), desired);
		} else if (b.rotation != null) {
			b.rotation = aim.step(new Rotation(self.yaw(), self.pitch()), b.rotation);
		}

		// Attack gating by aim: the swing must actually be on the target hitbox with the new rotation.
		if (b.attackEntity >= 0) {
			EntityView victim = snap.entity(b.attackEntity);
			Rotation r = config.frameAim ? actingRotation : b.rotation != null ? b.rotation : actingRotation;
			if (victim == null || victim.box().inflate(0.05).rayIntersect(self.eye(), Angles.direction(r.yaw(), r.pitch()),
					self.entityReach()) < 0) {
				b.attackEntity = -1;
			} else if (tick - lastAttackTick < Math.ceil(20.0 / config.maxAttacksPerSecond)) {
				b.attackEntity = -1;
			} else {
				lastAttackTick = tick;
				attacksIssued++;
				if (!self.onGround() && self.fallDistance() > 0 && !self.sprinting() && !self.inWater() && !self.onClimbable()) {
					critSwings++;
				}
				if (self.sprinting()) sprintHits++;
				if (ItemClassifier.roles(self.mainHand()).contains(ItemRole.AXE) && (g == Goal.COUNTER
						|| victim.id() == targetId && victim.blocking() && shield.wantAxe())) shield.onAxeHit(tick);
				if (victim.id() == targetId) swungAtTargetLastTick = true;
				if (self.sprinting() && config.useSprintHits) {
					Vec3d toUs = self.pos().sub(victim.pos()).horizontal().normalize();
					double closing = tracker != null && tracker.velocity() != null ? tracker.velocity().horizontal().dot(toUs) : 0;
					MeleeTactics.TapChoice tap = MeleeTactics.afterSprintHit(closing, victim.box().distanceTo(self.eye()),
							config.useSTap, rnd.nextDouble());
					if (tap.tap() == MeleeTactics.Tap.S_TAP) {
						stapTicks = tap.ticks();
						sTaps++;
					} else {
						wtapTicks = tap.ticks();
						wTaps++;
					}
				}
				if (stunSlamPhase == 1 && ItemClassifier.roles(self.mainHand()).contains(ItemRole.AXE)) {
					stunSlamPhase = 2; // axe hit sent: the mace follows next tick
				} else if (stunSlamPhase == 2 && ItemClassifier.roles(self.mainHand()).contains(ItemRole.MACE)) {
					stunSlamPhase = 0;
					stunSlamDoneThisFall = true;
					stunSlams++;
					log.add(tick, DecisionLog.Kind.ACTION, "stun-slam: mace after the axe hit",
							String.format(java.util.Locale.ROOT, "fall %.1f, smash bonus %.1f (not reduced by the low charge)",
									self.fallDistance(), MeleeRules.maceBonus(self.fallDistance(), self.gliding())), Double.NaN);
				}
				if (critPhase != 0) critPhase = 0;
			}
		}
		gatePlacement(snap, b, counts, config.frameAim ? actingRotation : null);
		gateEdge(snap, b, config.frameAim ? actingRotation : null);
		gateKb(snap, b, config.frameAim ? actingRotation : null);
		if (b.useOnce || b.useOnBlock != null || b.useOnFluid != null) lastUseOnceTick = tick;

		ControlIntent out = b.build();
		lastLabel = out.label();
		updateMetrics(self, sit, out, hostileAppeared);
		return out;
	}

	// ------------------------------------------------------------------ situation

	private Situation situation(Snapshot snap, EntityView t) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		double hp = s.maxHealth() <= 0 ? 1 : Math.min(1, s.effectiveHealth() / s.maxHealth());
		boolean hasTarget = t != null;
		double dist = hasTarget ? t.box().distanceTo(s.eye()) : Double.MAX_VALUE;
		boolean visible = hasTarget && w.lineOfSight(s.eye(), t.eye());
		boolean canHeal = canHeal(s);
		boolean healReady = healReady(s);
		boolean hazard = s.inLava() || feetHazard(snap) || s.inWeb(); // traps are escaped even without an opponent
		boolean fall = fallClutch(snap).method() != FallClutch.Method.NONE;
		boolean edge = edgeClutch(snap).kind() != EdgeClutch.Kind.NONE;
		fall |= edge;
		fall |= kbCancel(snap) != null;
		FallSave.Choice save = fallSave(snap);
		boolean saveVoid = save.method() != FallSave.Method.NONE && save.expectedDamage() < 0;
		fall |= save.method() != FallSave.Method.NONE;
		// Mace: a smash that connects cancels the fall damage, so clutching would throw the hit away. Clutch only
		// when the smash is not going to reach the target (a miss takes the whole fall damage).
		MaceSafety.Assessment mace = maceAssessment(snap, t);
		lastMace = mace;
		if (fall && mace != null && mace.smashLikely() && !(edge && edgeVoid) && !saveVoid) { // a smash does not save a void fall
			fall = false;
			maceDecision(true, mace);
		} else if (fall && mace != null) {
			maceDecision(false, mace);
		}
		boolean ranged = (hasRole(s, ItemRole.BOW) || hasRole(s, ItemRole.CROSSBOW)) && hasRole(s, ItemRole.ARROW);
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		boolean ready = strength >= config.minAttackCharge;
		// Counter only once the shield breaker committed (after its randomised / anti-bait delay).
		boolean blocking = hasTarget && t.blocking() && shield != null && shield.wantAxe();
		boolean breaker = hasRole(s, ItemRole.AXE);
		boolean shield = ItemClassifier.roles(s.offHand()).contains(ItemRole.SHIELD);
		boolean attacking = hasTarget && dist < 4.0 && Angles.angleToPoint(t.eye(), t.yaw(), t.pitch(), s.box().center()) < 25;
		int enemies = 0;
		for (EntityView e : snap.entities()) {
			if (TargetSelector.eligible(e, config, snap) && e.pos().distanceTo(s.pos()) < 10) enemies++;
		}
		boolean invWork = config.allowInventoryMoves && !inventory.busy()
				&& InventoryPlanner.next(s, needs(s, null, t), true).isPresent();
		double aggression = switch (config.strategy) {
			case AGGRESSIVE -> 0.9;
			case BALANCED -> 0.5;
			case DEFENSIVE -> 0.2;
		};
		// Audit F3: progress of a heal consumption under way (client-visible use ticks; 32 for apples, potions, food).
		double consumeProgress = planner.current() == Goal.HEAL && using != null && s.usingItem()
				? Math.max(0.05, Math.min(1.0, s.useTicks() / 32.0)) : 0;
		return new Situation(hasTarget, dist, visible, s.entityReach(), hp, hasTarget ? Math.min(1, t.healthFraction()) : 0,
				canHeal, healReady, hazard, s.inLava() || feetHazard(snap) || s.onFire(), fall, s.food() <= 6, ranged, ready,
				s.hurtTime() > 0 || comboed, blocking, breaker, shield, attacking, enemies, invWork, true, config.retreatThreshold,
				config.healThreshold, aggression, consumeProgress);
	}

	private static boolean feetHazard(Snapshot snap) {
		SelfView s = snap.self();
		Pos p = Pos.of(s.pos());
		BlockTraits t = snap.world().traitsAt(p.x(), p.y(), p.z());
		BlockTraits below = snap.world().traitsAt(p.x(), p.y() - 1, p.z());
		return t.lava() || t.fire() || (t.damagePerTick() >= 1.0) || (below.damagePerTick() >= 1.0 && s.onGround()
				&& !s.sneaking());
	}

	/** In the hotbar: selecting it is one key press, safe in an emergency (no inventory clicks mid-fall). */
	private static boolean inHotbar(SelfView s, ItemRole r) {
		for (int i = 0; i <= 8; i++) if (ItemClassifier.roles(s.slot(i)).contains(r)) return true;
		return false;
	}

	private static boolean hasRole(SelfView s, ItemRole r) {
		for (int i = 0; i <= 40; i++) if (ItemClassifier.roles(s.slot(i)).contains(r)) return true;
		return false;
	}

	private boolean canHeal(SelfView s) {
		if (hasRole(s, ItemRole.GOLDEN_APPLE) || hasRole(s, ItemRole.ENCHANTED_GOLDEN_APPLE)) return true;
		if (config.allowPotions && (hasRole(s, ItemRole.HEAL_POTION) || hasRole(s, ItemRole.SPLASH_HEAL_POTION))) return true;
		return hasRole(s, ItemRole.FOOD) && s.food() < 18; // natural regeneration needs food ≥ 18
	}

	private boolean healReady(SelfView s) {
		if (config.allowPotions && hasRole(s, ItemRole.SPLASH_HEAL_POTION)) return true;
		if (hasRole(s, ItemRole.GOLDEN_APPLE) && s.cooldown("minecraft:golden_apple") <= 0) return true;
		if (hasRole(s, ItemRole.ENCHANTED_GOLDEN_APPLE)) return true;
		return hasRole(s, ItemRole.FOOD) && s.food() < 20;
	}

	// ------------------------------------------------------------------ tactics

	private MaceSafety.Assessment lastMace;
	private Boolean lastMaceSmash;

	/** The latest mace fall assessment (null when not falling with a mace toward a target). */
	public MaceSafety.Assessment lastMaceAssessment() {
		return lastMace;
	}

	/** Falling with a mace (in hand or in the hotbar for the mace kit) toward a target: will the smash connect? */
	private MaceSafety.Assessment maceAssessment(Snapshot snap, EntityView t) {
		SelfView s = snap.self();
		if (t == null || s.onGround() || s.gliding() || s.inWater() || s.velocity().y() >= 0) return null;
		boolean maceInHand = ItemClassifier.roles(s.mainHand()).contains(ItemRole.MACE);
		if (!maceInHand && !(kit == KitMode.MACE && hasRole(s, ItemRole.MACE))) return null;
		double ground = snap.world().groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 64);
		int n = MaceSafety.ticksToLand(s.pos().y(), s.velocity().y(), Double.isNaN(ground) ? s.pos().y() - 64 : ground, 200);
		Vec3d at = tracker != null ? tracker.predict(Math.min(n, 40)) : null;
		Box box = at == null ? t.box() : t.box().move(at.sub(t.pos()));
		int density = 0;
		for (int i = 0; i <= 40; i++) {
			if (ItemClassifier.roles(s.slot(i)).contains(ItemRole.MACE)) density = Math.max(density, s.slot(i).enchant("minecraft:density"));
		}
		return MaceSafety.assess(s.pos(), s.velocity(), s.eye().y() - s.pos().y(), s.fallDistance(), ground, box,
				s.entityReach(), density);
	}

	private void maceDecision(boolean smash, MaceSafety.Assessment a) {
		if (lastMaceSmash != null && lastMaceSmash == smash) return;
		lastMaceSmash = smash;
		log.add(tick, DecisionLog.Kind.ACTION, smash ? "mace: go for the smash, no clutch" : "mace: smash will miss, clutch",
				a.describe(), smash ? a.smashBonus() : -a.fallDamage());
	}

	private ItemRole bestMeleeRole(SelfView s) {
		if (kit == KitMode.MACE && hasRole(s, ItemRole.MACE)) return ItemRole.MACE;
		// Audit F1: the axe is the main weapon only without a sword. With both, MELEE scoring picks the sword (higher
		// sustained DPS) and prefers the axe by itself while the opponent blocks; ShieldBreaker handles the disable.
		if (kit == KitMode.AXE_SHIELD && hasRole(s, ItemRole.AXE) && !hasRole(s, ItemRole.SWORD)) return ItemRole.AXE;
		return ItemRole.MELEE;
	}

	/** Point on the target to aim at: inside the hitbox, biased toward the upper body, with prediction lead. */
	private Vec3d hitboxAimPoint(SelfView s, EntityView t) {
		// Legacy per-tick aim led the target by one tick here. The current controller adds the target's observed
		// angular velocity itself (feed-forward), so an extra lead would aim ahead of the target.
		Vec3d lead = !config.frameAim && tracker != null && tracker.predict(1) != null ? tracker.predict(1).sub(t.pos())
				: Vec3d.ZERO;
		Box b = t.box().move(lead);
		double w = (b.maxX() - b.minX());
		Box inner = new Box(b.minX() + w * 0.2, b.minY() + (b.maxY() - b.minY()) * 0.45, b.minZ() + w * 0.2,
				b.maxX() - w * 0.2, b.maxY() - 0.15, b.maxZ() - w * 0.2);
		return inner.closestPoint(s.eye());
	}

	/** Damage of our melee hit on {@code t} at a given charge, after a conservative armour estimate. */
	private static double expectedDamageOn(SelfView s, EntityView t, double charge) {
		double sharp = MeleeRules.sharpnessBonus(s.mainHand().enchant("minecraft:sharpness"));
		double raw = MeleeRules.damage(s.attackDamage(), sharp, 0, charge, false);
		// Opponent toughness and Protection are not reliably known: assume strong ones (netherite-like toughness
		// for full armour, Protection IV), so early "kill shots" only happen when they are clearly lethal.
		double toughness = t.armor() >= 15 ? 12 : t.armor() * 0.4;
		double afterArmor = DamageModel.afterArmor(raw, t.armor(), toughness);
		return t.armor() > 0 ? DamageModel.afterEnchantProtection(afterArmor, 16) : afterArmor;
	}

	/** A shield in the offhand that is not on cooldown. */
	private static boolean shieldReady(SelfView s) {
		return ItemClassifier.roles(s.offHand()).contains(ItemRole.SHIELD) && s.cooldown(s.offHand().id()) <= 0;
	}

	/** Executes the anti-mace response; returns the aim point. */
	private Vec3d maceDefend(Snapshot snap, AntiMace.Threat th, ControlIntent.Builder b) {
		SelfView s = snap.self();
		EntityView attacker = snap.entity(th.attackerId());
		if (th.attackerId() != maceThreatLogged) {
			maceThreatLogged = th.attackerId();
			log.add(tick, DecisionLog.Kind.ACTION, "anti-mace: " + th.response().name().toLowerCase(java.util.Locale.ROOT),
					th.reason(), th.predictedBonus());
			if (th.response() == AntiMace.Response.DODGE) maceDodges++;
			else maceBlocks++;
		}
		if (th.response() == AntiMace.Response.DODGE) {
			Vec3d dir = th.dodgeDir();
			if (!safeStep(snap, dir)) {
				// Try the two perpendicular directions, then give up on moving.
				Vec3d l = new Vec3d(-dir.z(), 0, dir.x()), r = new Vec3d(dir.z(), 0, -dir.x());
				dir = safeStep(snap, l) ? l : (safeStep(snap, r) ? r : Vec3d.ZERO);
			}
			if (dir.lengthSq() > 0 || !shieldReady(s)) {
				Movement.steer(b, s.yaw(), dir);
				b.sprint = b.forward && s.food() > 6;
				b.label(dir.lengthSq() > 0 ? "anti-mace: dodge" : "anti-mace: brace (no safe dodge, no shield)");
				return attacker == null ? null : attacker.eye();
			}
			// Every dodge direction is unsafe: block instead.
		}
		// Shield: face the attacker horizontally (the block angle is horizontal), look moderately up.
		b.holdUse = true;
		b.rotation = new Rotation(th.faceYaw(), -25.0);
		b.label("anti-mace: shield up");
		return null;
	}

	private Object[] engage(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return new Object[] {null, null};
		// Explosive kits get first chance when allowed.
		if (config.allowExplosives && (kit == KitMode.CRYSTAL || kit == KitMode.ANCHOR)) {
			Object[] r = explosive(snap, t, b);
			if (r != null) return r;
		}
		if (config.useBedBombs && config.allowExplosives && !snap.world().bedWorks()) {
			Object[] r = bedBomb(snap, t, b);
			if (r != null) return r;
		}
		ItemRole weapon = bestMeleeRole(s);
		boolean shieldDown = shield.followUp(tick);
		if (shieldDown && hasRole(s, ItemRole.SWORD)) weapon = ItemRole.SWORD; // axe did its job: sword DPS
		boolean webbed = PlacementTactics.targetWebbed(snap.world(), t);
		Vec3d aimPoint = hitboxAimPoint(s, t);
		double dist = t.box().distanceTo(s.eye());
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		double reach = s.entityReach();
		// Charge to wait for: kill shot / hit-select / closing window may justify an earlier swing.
		Vec3d next = tracker != null && tracker.predict(1) != null ? tracker.predict(1) : t.pos();
		double distNext = t.box().move(next.sub(t.pos())).distanceTo(s.eye().add(s.velocity()));
		double halfDmg = expectedDamageOn(s, t, MeleeTactics.HALF_SWING_CHARGE);
		MeleeTactics.ChargeChoice charge = MeleeTactics.chargeThreshold(new MeleeTactics.ChargeInputs(config.minAttackCharge,
				halfDmg, t.effectiveHealth(), dist, distNext, reach, s.hurtTime() >= 7, s.sprinting(), config.allowHalfSwing,
				config.useHitSelect));
		lastChargeReason = charge.reason();
		int readyIn = Math.max(0, MeleeRules.ticksUntilStrength(charge.threshold(), s.attackSpeed()) - s.attackTicker());
		boolean ready = strength >= charge.threshold();
		boolean hitSelect = charge.reason().startsWith("hit-select");
		EntityView second = config.outnumberedTactics ? Outnumbered.second(snap, config, t) : null;
		if (second != null && readyIn > 8) {
			Object[] r = disruptSecond(snap, second, b);
			if (r != null) return r;
		}
		io.github.waldas1981.mineprism.core.tactics.Openings.Opening op = chooseOpening(s, t, reach, readyIn);
		io.github.waldas1981.mineprism.core.tactics.Openings.Act act = op == null ? null : op.act();
		if (act == io.github.waldas1981.mineprism.core.tactics.Openings.Act.STRIKE_READY && hitSelect) {
			hitSelect = false; // swing on the normal threshold instead of holding for a hit-select
			ready = strength >= config.minAttackCharge;
		}
		if (act == io.github.waldas1981.mineprism.core.tactics.Openings.Act.SWITCH_DPS && weapon == ItemRole.AXE
				&& hasRole(s, ItemRole.SWORD)) {
			weapon = ItemRole.SWORD; // their shield is (probably) disabled: the axe's job is done
		}

		// Spacing ("outspacing"): from our readiness and the opponent's estimated readiness (their visible weapon
		// and when they last hit us; unknown = assume ready).
		double desired = MeleeTactics.desiredDistance(readyIn, opponent.theirReadyIn(tick), reach,
				MeleeTactics.DEFAULT_OPPONENT_REACH, comboed);
		Vec3d toTarget = t.pos().sub(s.pos()).horizontal().normalize();
		if (act != null) {
			switch (act) {
				case PRESS, SWITCH_DPS -> desired = Math.min(desired, Math.max(1.6, reach - 0.4));
				case BAIT -> desired = Math.max(desired, io.github.waldas1981.mineprism.core.model.FightMemory.OPPONENT_REACH + 0.4);
				case RESET -> desired = Math.max(desired, reach + 3.0);
				default -> {
				}
			}
		}
		Vec3d move = Vec3d.ZERO;
		if (dist > desired + 0.25) move = toTarget;
		else if (dist < desired - 0.7) move = toTarget.scale(-1);
		boolean intercept = act == io.github.waldas1981.mineprism.core.tactics.Openings.Act.INTERCEPT && op.moveTo() != null;
		if (intercept) move = op.moveTo().sub(s.pos()).horizontal().normalize();

		// Strafing around the opponent.
		if (config.useStrafing && !intercept) {
			if (tick >= strafeUntil || s.horizontalCollision()) {
				strafeDir = rnd.chance(0.5) ? 1 : -1;
				strafeUntil = tick + rnd.rangeInt(8, 25);
			}
			Vec3d base = new Vec3d(-toTarget.z(), 0, toTarget.x());
			// 1v2: strafe toward the side that puts the target between us and the second opponent.
			Vec3d lineUp = second == null ? Vec3d.ZERO : Outnumbered.lineUpStep(s.pos(), t.pos(), second.pos());
			if (lineUp.length() > 0) {
				strafeDir = base.dot(lineUp) >= 0 ? 1 : -1;
				strafeUntil = tick + 4;
				if (tick - lastLineUpTick > 40) {
					lineUps++;
					log.add(tick, DecisionLog.Kind.ACTION, "1v2: line up", String.format(java.util.Locale.ROOT,
							"%s is %.0f deg from %s; strafing %s", second.name(),
							Outnumbered.screenAngle(s.pos(), t.pos(), second.pos()), t.name(), strafeDir > 0 ? "left" : "right"),
							Double.NaN);
				}
				lastLineUpTick = tick;
			}
			Vec3d side = base.scale(strafeDir);
			move = move.add(side.scale(0.8));
		}
		// Never step into a hazard (lava we placed at the opponent's feet, fire, a drop) to land a hit.
		if (!safeStep(snap, move)) {
			Vec3d back = toTarget.scale(-1);
			move = safeStep(snap, back) ? back : Vec3d.ZERO;
		}
		Movement.steer(b, s.yaw(), move);
		b.sprint = b.forward && config.useSprintHits && dist > 1.2 && s.food() > 6;

		// W-tap: release forward briefly after a sprint hit to re-arm sprint knockback.
		if (wtapTicks > 0) {
			wtapTicks--;
			b.forward = false;
			b.sprint = false;
		}
		// S-tap: step back briefly after a sprint hit when they rush in (space before their counter-hit).
		if (stapTicks > 0) {
			stapTicks--;
			Vec3d back = toTarget.scale(-1);
			if (safeStep(snap, back)) Movement.steer(b, s.yaw(), back);
			b.sprint = false;
		}

		// Critical hits: stop sprinting, jump, strike while falling.
		boolean maceSmash = weapon == ItemRole.MACE && s.fallDistance() > MeleeRules.MACE_SMASH_MIN_FALL;
		if (config.useCrits && weapon != ItemRole.MACE && !s.inWater() && !s.onClimbable() && !s.inWeb()
				&& !s.hasEffect("minecraft:blindness")) {
			switch (critPhase) {
				case 0 -> {
					boolean start = config.critSpam ? readyIn <= 10 && dist <= reach + 1.5
							: readyIn <= 6 && readyIn >= 2 && dist <= reach + 0.6;
					if (s.onGround() && start) {
						critPhase = s.sprinting() ? 1 : 2;
						critStarted = tick;
						if (critPhase == 2) b.jump = true;
						if (config.critSpam) critSpamJumps++;
					}
				}
				case 1 -> { // release forward so sprinting stops (vanilla stops sprint without forward impulse)
					b.forward = false;
					b.sprint = false;
					if (!s.sprinting()) {
						critPhase = 2;
						b.jump = true;
					}
				}
				case 2 -> {
					b.sprint = false;
					if (!s.onGround()) critPhase = 3;
					else b.jump = true;
				}
				default -> b.sprint = false;
			}
			if (critPhase != 0 && tick - critStarted > 16) critPhase = 0; // give up, attack normally
		}

		boolean critWindow = critPhase == 3 && !s.onGround() && s.velocity().y() < 0 && s.fallDistance() > 0;
		// Hit-select overrides the crit: the point is the sprint hit that cuts our knockback now.
		boolean waitForCrit = critPhase != 0 && !critWindow && !hitSelect;
		// Do not waste a charged hit into invulnerability frames.
		boolean targetInvulnerable = t.hurtTime() > 2;
		// Shield bait: do not swing a non-axe into a raised shield; a reset backs off unless they are on top of us.
		if (act == io.github.waldas1981.mineprism.core.tactics.Openings.Act.BAIT && t.blocking()
				&& !ItemClassifier.roles(s.mainHand()).contains(ItemRole.AXE)) ready = false;
		if (act == io.github.waldas1981.mineprism.core.tactics.Openings.Act.RESET && dist > 2.0) ready = false;
		// Shield break inside ENGAGE (COUNTER rarely wins against ENGAGE's hysteresis mid-fight): once the breaker
		// committed and the axe is in hand, swing at once. 26.3 (probe 16): any blocked hit that deals damage disables
		// the shield; charge does not matter, so waiting for a full axe charge only lets the window pass.
		boolean axeBreak = t.blocking() && shield.wantAxe() && ItemClassifier.roles(s.mainHand()).contains(ItemRole.AXE)
				&& act != io.github.waldas1981.mineprism.core.tactics.Openings.Act.RESET;
		if (axeBreak) {
			ready = true;
			waitForCrit = false;
		}
		if (ready && dist <= reach && !waitForCrit && !targetInvulnerable) {
			b.attackEntity = t.id();
			if (hitSelect) {
				hitSelects++;
				critPhase = 0;
			} else if (charge.threshold() < config.minAttackCharge && strength < config.minAttackCharge) {
				earlySwings++;
			}
		}
		if (maceSmash && dist <= reach) b.attackEntity = t.id();

		// Stun-slam: falling with a mace onto a shield. Axe first (disables the shield), then the mace on the next
		// tick; the smash bonus is not reduced by the low charge after the swap (26.3 code).
		boolean falling = !s.onGround() && s.velocity().y() < 0 && s.fallDistance() > MeleeRules.MACE_SMASH_MIN_FALL;
		if (s.onGround()) stunSlamDoneThisFall = false;
		if (config.useStunSlam && falling && t.blocking() && hasRole(s, ItemRole.MACE) && hasRole(s, ItemRole.AXE)
				&& dist <= reach && stunSlamPhase == 0 && !stunSlamDoneThisFall) {
			stunSlamPhase = 1;
			stunSlamStarted = tick;
		}
		if (stunSlamPhase != 0 && (!falling || tick - stunSlamStarted > 20)) stunSlamPhase = 0; // landed or gave up
		if (stunSlamPhase == 1) {
			weapon = ItemRole.AXE;
			b.attackEntity = ItemClassifier.roles(s.mainHand()).contains(ItemRole.AXE) && dist <= reach ? t.id() : -1;
			b.label("stun-slam: axe at the shield");
			return new Object[] {aimPoint, weapon};
		}
		if (stunSlamPhase == 2) {
			weapon = ItemRole.MACE;
			b.attackEntity = ItemClassifier.roles(s.mainHand()).contains(ItemRole.MACE) && dist <= reach ? t.id() : -1;
			b.label("stun-slam: mace");
			return new Object[] {aimPoint, weapon};
		}

		// Weapon swap cost: a different item resets the attack charge. Keep a charged weapon unless the other one
		// is clearly stronger (shield breaking and mace smashes are decided above and elsewhere).
		ItemRole holdRole = weapon;
		if (weapon == ItemRole.MELEE && !shieldDown) {
			int cand = InventoryPlanner.find(s, ItemRole.MELEE, t.blocking(), config.minAttackCharge);
			ItemDescriptor held = s.mainHand();
			boolean heldMelee = ItemClassifier.roles(held).contains(ItemRole.MELEE);
			if (cand >= 0 && cand <= 8 && cand != s.selectedSlot() && heldMelee) {
				ItemDescriptor other = s.slot(cand);
				boolean same = other.id().equals(held.id());
				if (!MeleeTactics.swapWorthIt(true, same, strength, held.attackDamage(), other.attackDamage(), dist <= reach)) {
					holdRole = null; // keep what is in hand
					swapsAvoided++;
					String msg = "keep " + held.id() + " (swap to " + other.id() + " would reset the charge)";
					if (!msg.equals(lastKeepLog)) {
						lastKeepLog = msg;
						log.add(tick, DecisionLog.Kind.ACTION, msg, String.format(java.util.Locale.ROOT,
								"charge %.0f%%, damage %.1f vs %.1f", strength * 100, held.attackDamage(), other.attackDamage()),
								Double.NaN);
					}
				}
			}
		}

		// Mace kit: launch with a wind charge when close and on the ground. Once chosen it is followed through:
		// select the charge and look down first (a throw with the mace still in hand would be dropped), then
		// jump and throw at the feet in the same tick.
		boolean launchOk = kit == KitMode.MACE && s.onGround() && dist < 3.0 && hasRole(s, ItemRole.WIND_CHARGE)
				&& s.cooldown("minecraft:wind_charge") <= 0 && tick - lastUseOnceTick > 30;
		if (launchOk && (windLaunchPending || rnd.chance(0.15))) {
			if (!windLaunchPending) windLaunchStarted = tick;
			windLaunchPending = tick - windLaunchStarted < 20;
			b.rotation = new Rotation(s.yaw(), 89.0);
			if (ItemClassifier.roles(s.mainHand()).contains(ItemRole.WIND_CHARGE) && s.pitch() > 80) {
				b.useOnce = true;
				b.jump = true;
				windLaunchPending = false;
				windLaunches++;
				log.add(tick, DecisionLog.Kind.ACTION, "wind-charge launch", String.format(java.util.Locale.ROOT,
						"%.1fm from %s; charge at the feet while jumping (knockback x1.22)", dist, t.name()), Double.NaN);
			}
			b.label("wind-charge launch");
			return new Object[] {null, ItemRole.WIND_CHARGE};
		}
		if (!launchOk) windLaunchPending = false;
		b.label(String.format("engage %s (%.1fm, charge %.0f%%%s%s%s%s%s%s)", t.name(), dist, strength * 100,
				axeBreak ? ", axe at the raised shield" : "",
				critWindow ? ", crit" : "", shieldDown ? ", shield down" : "", webbed ? ", target webbed" : "",
				comboed ? ", comboed" : "", charge.threshold() < config.minAttackCharge ? ", " + charge.reason() : ""));
		return new Object[] {aimPoint, holdRole};
	}

	private Object[] explosive(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		double reach = Math.min(4.5, s.entityReach() + 1.5);
		if (kit == KitMode.CRYSTAL) {
			int crystal = ExplosiveTactics.bestCrystalToBreak(snap, t, s.entityReach());
			if (crystal >= 0) {
				EntityView c = snap.entity(crystal);
				b.attackEntity = crystal;
				b.label("break crystal");
				return new Object[] {c.box().center(), null};
			}
			if (hasRole(s, ItemRole.END_CRYSTAL) && tick - lastUseOnceTick > 3) {
				ExplosiveTactics.Placement p = ExplosiveTactics.bestCrystalPlacement(snap, t, reach);
				if (p != null) {
					b.useOnBlock = p.block();
					b.useOnFace = p.face();
					b.label(String.format("place crystal (enemy %.1f / self %.1f)", p.evaluation().enemyDamage(),
							p.evaluation().selfDamage()));
					return new Object[] {p.hitPoint(), ItemRole.END_CRYSTAL};
				}
			}
			if (config.allowBlockPlacement && hasRole(s, ItemRole.OBSIDIAN) && tick - lastUseOnceTick > 6) {
				ExplosiveTactics.Placement p = ExplosiveTactics.supportPlacement(snap, t, reach);
				if (p != null) {
					b.useOnBlock = p.block();
					b.useOnFace = 1;
					b.label("place obsidian for crystal");
					return new Object[] {p.hitPoint(), ItemRole.OBSIDIAN};
				}
			}
			return null;
		}
		// Respawn anchor: only where anchors explode.
		if (snap.world().respawnAnchorWorks()) return null;
		Pos anchor = ExplosiveTactics.nearbyAnchor(snap, t, reach);
		if (anchor != null) {
			int charge = snap.world().respawnAnchorCharge(anchor.x(), anchor.y(), anchor.z());
			Vec3d top = new Vec3d(anchor.x() + 0.5, anchor.y() + 1.0, anchor.z() + 0.5);
			if (charge <= 0) {
				if (!hasRole(s, ItemRole.GLOWSTONE) || tick - lastUseOnceTick < 4) return null;
				b.useOnBlock = anchor;
				b.useOnFace = 1;
				b.label("charge anchor");
				return new Object[] {top, ItemRole.GLOWSTONE};
			}
			ExplosiveTactics.Evaluation ev = ExplosiveTactics.evaluate(snap, t,
					new Vec3d(anchor.x() + 0.5, anchor.y() + 0.5, anchor.z() + 0.5), 5.0);
			if (!ev.worth() || tick - lastUseOnceTick < 4) {
				b.label(String.format("anchor not safe (self %.1f / enemy %.1f)", ev.selfDamage(), ev.enemyDamage()));
				return null;
			}
			// Detonate with a non-glowstone item (the weapon).
			b.useOnBlock = anchor;
			b.useOnFace = 1;
			b.label(String.format("detonate anchor (enemy %.1f / self %.1f)", ev.enemyDamage(), ev.selfDamage()));
			return new Object[] {top, ItemRole.MELEE};
		}
		if (config.allowBlockPlacement && hasRole(s, ItemRole.RESPAWN_ANCHOR) && tick - lastUseOnceTick > 6) {
			ExplosiveTactics.Placement p = ExplosiveTactics.supportPlacement(snap, t, reach);
			if (p != null) {
				b.useOnBlock = p.block();
				b.useOnFace = 1;
				b.label("place respawn anchor");
				return new Object[] {p.hitPoint(), ItemRole.RESPAWN_ANCHOR};
			}
		}
		return null;
	}

	/**
	 * Bed bombing (where beds explode): click a bed already placed next to the enemy when the explosion is worth
	 * it, otherwise place one there (foot beside their feet, head along our facing). Clicked with the weapon, not
	 * with a bed (a bed item would try to place).
	 */
	private Object[] bedBomb(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		double reach = Math.min(4.5, s.entityReach() + 1.5);
		Pos bed = UtilityTactics.nearbyBed(snap, t, reach);
		if (bed != null && tick - lastBedPlaceTick >= 1) {
			ExplosiveTactics.Evaluation ev = ExplosiveTactics.evaluate(snap, t,
					new Vec3d(bed.x() + 0.5, bed.y() + 0.5, bed.z() + 0.5), io.github.waldas1981.mineprism.core.combat.ExplosionModel.BED_POWER);
			if (ev.worth()) {
				b.useOnBlock = bed;
				b.useOnFace = 1;
				b.sneak = false; // sneaking would place instead of using the bed
				if (tick - lastBedClickTick > 10) {
					lastBedClickTick = tick;
					bedBombs++;
					log.add(tick, DecisionLog.Kind.ACTION, "bed bomb", String.format(java.util.Locale.ROOT,
							"bed at %d,%d,%d: enemy ~%.1f / self ~%.1f (estimate)", bed.x(), bed.y(), bed.z(), ev.enemyDamage(),
							ev.selfDamage()), Double.NaN);
				}
				b.label(String.format(java.util.Locale.ROOT, "bed bomb (enemy %.1f / self %.1f)", ev.enemyDamage(), ev.selfDamage()));
				return new Object[] {new Vec3d(bed.x() + 0.5, bed.y() + 0.5625, bed.z() + 0.5), bestMeleeRole(s)};
			}
		}
		if (!config.allowBlockPlacement || !inHotbar(s, ItemRole.BED) || tick - lastBedPlaceTick < 8) return null;
		UtilityTactics.BedPlan p = UtilityTactics.bedPlacement(snap, t, reach);
		if (p == null) return null;
		b.useOnBlock = p.support();
		b.useOnFace = 1;
		b.sneak = true; // the support might be clickable
		if (ItemClassifier.roles(s.mainHand()).contains(ItemRole.BED)) {
			lastBedPlaceTick = tick;
			bedsPlaced++;
			log.add(tick, DecisionLog.Kind.ACTION, "place bed (bomb)", String.format(java.util.Locale.ROOT,
					"foot %d,%d,%d head %d,%d,%d: enemy ~%.1f / self ~%.1f (estimate)", p.foot().x(), p.foot().y(), p.foot().z(),
					p.head().x(), p.head().y(), p.head().z(), p.evaluation().enemyDamage(), p.evaluation().selfDamage()), Double.NaN);
		}
		b.label("place bed (bomb)");
		return new Object[] {p.hit(), ItemRole.BED};
	}

	/**
	 * Rod hooks and snowball pokes while closing in: aim on the ballistic lead, use once when on target, keep
	 * walking toward the target. A cast rod is reeled in after the hook's flight time (pulls a hooked target).
	 */
	private Object[] utilityThrow(Snapshot snap, EntityView t, ControlIntent.Builder b, boolean visible, double dist) {
		SelfView s = snap.self();
		Set<ItemRole> held = ItemClassifier.roles(s.mainHand());
		ItemRole role = null;
		Ballistics.Projectile proj = null;
		boolean reel = rodReelAt >= 0 && tick >= rodReelAt;
		if (reel) {
			rodReelAt = -1;
			if (held.contains(ItemRole.FISHING_ROD)) {
				b.useOnce = true;
				rodReels++;
				log.add(tick, DecisionLog.Kind.ACTION, "reel in rod", String.format(java.util.Locale.ROOT,
						"%.1fm; a hooked target is pulled by (us - hook) x 0.1", dist), Double.NaN);
				b.label("reel in rod");
				return new Object[] {t.eye(), ItemRole.FISHING_ROD};
			}
		}
		if (rodReelAt >= 0) {
			// Hook in flight: keep the rod in hand (switching away removes the hook) and keep closing in.
			closeIn(snap, t, b);
			b.label("rod hook in flight");
			return new Object[] {t.eye(), ItemRole.FISHING_ROD};
		}
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		if (config.useRod && inHotbar(s, ItemRole.FISHING_ROD)
				&& UtilityTactics.shouldCast(dist, visible, strength, tick - lastRodCastTick)) {
			role = ItemRole.FISHING_ROD;
			proj = Ballistics.Projectile.fishingHook();
		} else if (config.useSnowballs && inHotbar(s, ItemRole.SNOWBALL)
				&& UtilityTactics.shouldThrowSnowball(dist, visible, tick - lastSnowballTick)) {
			role = ItemRole.SNOWBALL;
			proj = Ballistics.Projectile.snowball();
		}
		if (role == null) return null;
		Ballistics.Solution sol = Ballistics.lead(s.eye().add(0, -0.1, 0), ticks -> {
			Vec3d p = tracker.predict(ticks);
			return p == null ? t.pos() : p;
		}, t.eyeHeight() * 0.6, proj, 60);
		if (sol == null) return null;
		b.rotation = new Rotation(sol.yaw(), sol.pitch());
		closeIn(snap, t, b);
		double err = Math.hypot(Angles.wrap(sol.yaw() - s.yaw()), sol.pitch() - s.pitch());
		if (held.contains(role) && err < 2.0) {
			b.useOnce = true;
			if (role == ItemRole.FISHING_ROD) {
				lastRodCastTick = tick;
				rodReelAt = tick + UtilityTactics.reelDelay(sol.flightTicks());
				rodCasts++;
			} else {
				lastSnowballTick = tick;
				snowballs++;
			}
			log.add(tick, DecisionLog.Kind.ACTION, role == ItemRole.FISHING_ROD ? "cast rod" : "throw snowball",
					String.format(java.util.Locale.ROOT, "%.1fm, flight %dt (estimate)", dist, sol.flightTicks()), Double.NaN);
		}
		b.label(String.format(java.util.Locale.ROOT, "%s at %s (%.1fm)", role == ItemRole.FISHING_ROD ? "rod" : "snowball",
				t.name(), dist));
		return new Object[] {null, role};
	}

	/** Walk (sprinting) straight at the target if the step is safe; used while throwing. */
	/**
	 * 1v2 snowball disrupt: while our hit recharges, a snowball at the second opponent when they close in (knockback
	 * and a sprint reset; 0 damage). Null when there is nothing to do.
	 */
	private Object[] disruptSecond(Snapshot snap, EntityView second, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (!config.useSnowballs || !inHotbar(s, ItemRole.SNOWBALL)) return null;
		double d = second.pos().distanceTo(s.pos());
		if (d < Outnumbered.DISRUPT_MIN || d > Outnumbered.DISRUPT_MAX || !Outnumbered.closingIn(s.pos(), second)) return null;
		if (tick - lastSnowballTick < UtilityTactics.SNOWBALL_INTERVAL) return null;
		if (!snap.world().lineOfSight(s.eye(), second.eye())) return null;
		Vec3d v = second.velocity() == null ? Vec3d.ZERO : second.velocity();
		Ballistics.Solution sol = Ballistics.lead(s.eye().add(0, -0.1, 0), ticks -> second.pos().add(v.horizontal().scale(ticks)),
				second.eyeHeight() * 0.6, Ballistics.Projectile.snowball(), 40);
		if (sol == null) return null;
		b.rotation = new Rotation(sol.yaw(), sol.pitch());
		double err = Math.hypot(Angles.wrap(sol.yaw() - s.yaw()), sol.pitch() - s.pitch());
		if (ItemClassifier.roles(s.mainHand()).contains(ItemRole.SNOWBALL) && err < 2.0) {
			b.useOnce = true;
			lastSnowballTick = tick;
			snowballs++;
			disruptThrows++;
			log.add(tick, DecisionLog.Kind.ACTION, "1v2: snowball the second", String.format(java.util.Locale.ROOT,
					"%s closing in at %.1fm while our hit recharges", second.name(), d), Double.NaN);
		}
		b.label(String.format(java.util.Locale.ROOT, "1v2: snowball at %s (%.1fm)", second.name(), d));
		return new Object[] {null, ItemRole.SNOWBALL};
	}

	private void closeIn(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		Vec3d dir = t.pos().sub(s.pos()).horizontal().normalize();
		if (!safeStep(snap, dir)) return;
		Movement.steer(b, s.yaw(), dir);
		b.jump = s.horizontalCollision() && s.onGround();
		b.sprint = b.forward && s.food() > 6;
	}

	private Object[] chase(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return new Object[] {null, null};
		// Falling with a mace onto a reachable target: steer and strike like in ENGAGE (the hit cancels the fall).
		if (lastMace != null && lastMace.smashLikely()) return engage(snap, t, b);
		double dist = t.pos().distanceTo(s.pos());
		boolean visible = snap.world().lineOfSight(s.eye(), t.eye());
		// Audit F2: the target is already in melee reach (e.g. it walked in during CHASE's minimum commitment).
		// Walking on without swinging gave free hits away; fight exactly like ENGAGE does.
		if (visible && t.box().distanceTo(s.eye()) <= s.entityReach()) return engage(snap, t, b);

		// Ranged option at medium range.
		boolean rangedKit = kit == KitMode.RANGED || kit == KitMode.MIXED;
		if (rangedKit && visible && dist >= 10 && dist <= 45 && hasRole(s, ItemRole.ARROW)
				&& (hasRole(s, ItemRole.BOW) || hasRole(s, ItemRole.CROSSBOW))) {
			return ranged(snap, t, b);
		}
		if (using == ItemRole.TRIDENT || (visible && dist >= TRIDENT_MIN && dist <= TRIDENT_MAX && throwableTrident(s) >= 0)) {
			Object[] thrown = tridentThrow(snap, t, b, visible);
			if (thrown != null) return thrown;
		}
		Object[] util = utilityThrow(snap, t, b, visible, dist);
		if (util != null) return util;
		Object[] buff = preFightBuff(snap, t, b);
		if (buff != null) return buff;
		using = null;

		// Openings are evaluated while chasing too: an INTERCEPT (pearl landing #59, strafe lead #61) moves the chase
		// goal from their body to where they will be. Everything else waits for ENGAGE.
		int readyNow = Math.max(0, MeleeRules.ticksUntilStrength(config.minAttackCharge, s.attackSpeed()) - s.attackTicker());
		io.github.waldas1981.mineprism.core.tactics.Openings.Opening op = chooseOpening(s, t, s.entityReach(), readyNow);
		boolean intercept = op != null && op.act() == io.github.waldas1981.mineprism.core.tactics.Openings.Act.INTERCEPT
				&& op.moveTo() != null;
		Vec3d chaseTo = intercept ? op.moveTo() : t.pos();
		double chaseDist = chaseTo.distanceTo(s.pos());
		Pos goal = Pos.of(chaseTo);
		boolean direct = (visible || intercept) && chaseDist < 8 && Math.abs(chaseTo.y() - s.pos().y()) < 1.5
				&& safeStep(snap, chaseTo.sub(s.pos())); // straight line would cross a hazard (e.g. our lava): path
		Vec3d dir;
		boolean jump = false;
		if (direct) {
			follower.clear();
			dir = chaseTo.sub(s.pos()).horizontal().normalize();
			jump = s.horizontalCollision() && s.onGround();
		} else {
			boolean needPlan = !follower.hasPath() || follower.stuck() || tick - lastPlanTick > 40
					|| lastPlanGoal == null || lastPlanGoal.distSq(goal) > 9;
			if (needPlan && tick - lastPlanTick >= 10) {
				AStarPathfinder pf = new AStarPathfinder(config.pathNodeBudget, 4, 3, 0.6);
				AStarPathfinder.Result r = pf.find(snap.world(), Pos.of(s.pos()), AStarPathfinder.Goal.near(goal, 2.0));
				lastPlanTick = tick;
				lastPlanGoal = goal;
				replans++;
				if (r.found()) follower.setPath(r.path());
				else follower.clear();
				if (!r.reachedGoal()) {
					log.add(tick, DecisionLog.Kind.INFO, r.found() ? "partial path toward target" : "no path to target",
							"expanded=" + r.expanded() + (r.budgetExhausted() ? " (budget)" : ""), Double.NaN);
				}
			}
			PathFollower.Step st = follower.tick(s.pos(), s.onGround(), s.horizontalCollision());
			dir = st.finished() ? chaseTo.sub(s.pos()).horizontal().normalize() : st.direction();
			jump = st.jump();
		}
		if (!safeStep(snap, dir)) {
			dir = Vec3d.ZERO; // no safe way closer (e.g. the opponent stands in lava): hold position, don't walk in
			jump = false;
		}
		Movement.steer(b, s.yaw(), dir);
		b.jump = jump;
		b.sprint = b.forward && s.food() > 6;
		b.label(String.format("chase %s (%.1fm%s%s)", t.name(), dist, follower.hasPath() ? ", path" : "",
				intercept ? String.format(java.util.Locale.ROOT, ", intercept #%d %.1fm", op.id(), chaseDist) : ""));
		// Look where we go when the target is not visible; otherwise watch the target.
		Vec3d look = visible ? t.eye() : s.eye().add(dir.scale(5));
		return new Object[] {look, bestMeleeRole(s)};
	}

	static final double TRIDENT_MIN = 8, TRIDENT_MAX = 30;
	/** TridentItem.THROW_THRESHOLD_TIME: a release before 10 ticks of use does nothing (probe round 17). */
	static final int TRIDENT_THROW_TICKS = 10;

	/** True if the trident returns when thrown (Loyalty) and is thrown rather than launching us (no Riptide). */
	static boolean safeToThrow(ItemDescriptor d) {
		return ItemClassifier.roles(d).contains(ItemRole.TRIDENT) && d.enchant("minecraft:loyalty") > 0
				&& d.enchant("minecraft:riptide") == 0 && !d.isBroken() && (d.maxDamage() <= 0 || d.maxDamage() - d.damage() > 1);
	}

	/** Slot (0–40) of a trident that is safe to throw, or -1 (also -1 when the feature is switched off). */
	private int throwableTrident(SelfView s) {
		if (!config.useTridentThrow) return -1;
		for (int i = 0; i <= 40; i++) if (safeToThrow(s.slot(i))) return i;
		return -1;
	}

	/**
	 * Trident throw: hold use for at least {@link #TRIDENT_THROW_TICKS}, release on the lead solution (power 2.5,
	 * arrow-like gravity 0.05 and drag 0.99). Only a Loyalty trident (it flies back), so no item is lost; vanilla
	 * discards attack clicks while an item is in use, so this is not combined with melee.
	 */
	private Object[] tridentThrow(Snapshot snap, EntityView t, ControlIntent.Builder b, boolean visible) {
		SelfView s = snap.self();
		boolean inHand = safeToThrow(s.mainHand());
		double dist = t.pos().distanceTo(s.pos());
		if (!visible || dist < TRIDENT_MIN - 2 || dist > TRIDENT_MAX + 5
				|| (using == ItemRole.TRIDENT && !inHand && throwableTrident(s) < 0)) {
			using = null; // lost sight, out of the throwing band, or the trident is in flight / was swapped away
			return null;
		}
		Ballistics.Solution sol = Ballistics.lead(s.eye().add(0, -0.1, 0), ticks -> {
			Vec3d p = tracker.predict(ticks);
			return p == null ? t.pos() : p;
		}, t.eyeHeight() * 0.7, Ballistics.Projectile.trident(), 80);
		if (sol == null) {
			using = null;
			return null;
		}
		b.rotation = new Rotation(sol.yaw(), sol.pitch());
		double err = Math.hypot(Angles.wrap(sol.yaw() - s.yaw()), sol.pitch() - s.pitch());
		if (using != ItemRole.TRIDENT) {
			using = ItemRole.TRIDENT;
			useStarted = tick;
		}
		boolean charged = s.usingItem() && s.useTicks() >= TRIDENT_THROW_TICKS;
		b.holdUse = inHand && !(charged && err < 1.5 && tracker.uncertainty(sol.flightTicks()) < 2.5);
		if (charged && !b.holdUse) {
			tridentThrows++;
			log.add(tick, DecisionLog.Kind.ACTION, "throw trident (Loyalty)", String.format(java.util.Locale.ROOT,
					"%.0fm, flight=%dt err=%.1f° unc=%.1fm (estimate)", t.pos().distanceTo(s.pos()), sol.flightTicks(), err,
					tracker.uncertainty(sol.flightTicks())), Double.NaN);
			using = null;
		}
		b.label(String.format(java.util.Locale.ROOT, "trident throw at %s (%.0fm, lead %dt, estimate)", t.name(),
				t.pos().distanceTo(s.pos()), sol.flightTicks()));
		return new Object[] {null, ItemRole.TRIDENT};
	}

	private Object[] ranged(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		boolean bow = hasRole(s, ItemRole.BOW);
		ItemRole weapon = bow ? ItemRole.BOW : ItemRole.CROSSBOW;
		Ballistics.Projectile proj = bow ? Ballistics.Projectile.bow(Ballistics.bowPower(Math.max(1, s.useTicks())))
				: Ballistics.Projectile.crossbowArrow();
		if (bow) proj = Ballistics.Projectile.bow(1.0); // aim for the full-draw trajectory we will release at
		Ballistics.Solution sol = Ballistics.lead(s.eye().add(0, -0.1, 0), ticks -> {
			Vec3d p = tracker.predict(ticks);
			return p == null ? t.pos() : p;
		}, t.eyeHeight() * 0.7, proj, 100);
		if (sol == null) {
			b.label("target out of bow range");
			return new Object[] {t.eye(), weapon};
		}
		b.rotation = new Rotation(sol.yaw(), sol.pitch());
		boolean inHand = ItemClassifier.roles(s.mainHand()).contains(weapon);
		double err = Math.hypot(Angles.wrap(sol.yaw() - s.yaw()), sol.pitch() - s.pitch());
		if (bow) {
			if (using != weapon) {
				using = weapon;
				useStarted = tick;
			}
			boolean full = s.usingItem() && s.useTicks() >= 20;
			b.holdUse = inHand && !(full && err < 1.2 && tracker.uncertainty(sol.flightTicks()) < 2.5);
			if (full && !b.holdUse) {
				log.add(tick, DecisionLog.Kind.ACTION, "release arrow",
						String.format("flight=%dt err=%.1f° unc=%.1fm (estimate)", sol.flightTicks(), err,
								tracker.uncertainty(sol.flightTicks())),
						Double.NaN);
				using = null;
			}
		} else {
			// Crossbow: hold to load, then fire with a single use once loaded (loaded state not visible here → retry).
			b.holdUse = inHand && s.usingItem() && s.useTicks() < 26;
			if (inHand && !s.usingItem() && err < 1.2) b.useOnce = true;
		}
		// Strafe slightly while drawing (slowed by item use).
		Vec3d side = new Vec3d(-(t.pos().z() - s.pos().z()), 0, t.pos().x() - s.pos().x()).normalize().scale(strafeDir);
		if (tick >= strafeUntil) {
			strafeDir = -strafeDir;
			strafeUntil = tick + rnd.rangeInt(10, 30);
		}
		Movement.steer(b, s.yaw(), side);
		b.label(String.format("ranged at %s (%.0fm, lead %dt, estimate)", t.name(), t.pos().distanceTo(s.pos()),
				sol.flightTicks()));
		return new Object[] {null, weapon};
	}

	/** State of this (living) tick, kept for the death autopsy. */
	private static DeathMemory.Clues clues(Snapshot snap) {
		SelfView s = snap.self();
		double explosive = Double.POSITIVE_INFINITY, enemy = Double.POSITIVE_INFINITY;
		int enemies = 0;
		for (EntityView e : snap.entities()) {
			double d = e.pos().distanceTo(s.pos());
			if (e.kind() == EntityView.Kind.END_CRYSTAL || e.kind() == EntityView.Kind.TNT) explosive = Math.min(explosive, d);
			else if (RiskGate.hostile(e) && e.health() > 0 && d <= RiskGate.FAR) {
				enemies++;
				enemy = Math.min(enemy, d);
			}
		}
		// Vanilla minimum build heights: overworld -64, nether and end 0 (custom dimensions: assume 0).
		double minY = s.dimension() != null && s.dimension().endsWith("overworld") ? -64 : 0;
		return new DeathMemory.Clues(s.pos().y() < minY, s.fallDistance(), s.inLava(), s.onFire(),
				s.health() + s.absorption(), explosive, enemies, enemy);
	}

	/**
	 * Risk gate before closing in (opponent farther than reach + 2): a fight whose worst 3 s kills us is not
	 * walked into while there is a way out. RETREAT holds off (DISENGAGE) for at least 2 s; PREPARE keeps the goal and
	 * makes {@link #needs} put a totem in hand and {@link #preFightBuff} eat a golden apple closer than usual.
	 */
	private Goal riskGate(Snapshot snap, EntityView t, Goal g) {
		SelfView s = snap.self();
		// Only before the fight: within reach + 2 blocks (one sprint step) it has started, and turning away hands
		// the opponent free hits; low health in the fight is HEAL / ESCAPE's job.
		boolean before = t != null && (g == Goal.CHASE || g == Goal.DISENGAGE || g == Goal.ENGAGE)
				&& t.pos().distanceTo(s.pos()) > s.entityReach() + 2.0;
		if (!config.riskGate || !before) {
			riskVerdict = RiskGate.Verdict.GO;
			return g;
		}
		RiskGate.Verdict was = riskVerdict;
		if (was == RiskGate.Verdict.RETREAT && tick < riskHoldUntil) return g == Goal.DISENGAGE ? g : Goal.DISENGAGE;
		lastRisk = RiskGate.assess(snap, t, haveExit(snap, t), config.deathLessons ? deaths : null);
		riskVerdict = lastRisk.verdict();
		if (riskVerdict != was) {
			if (riskVerdict == RiskGate.Verdict.RETREAT) riskHolds++;
			if (riskVerdict == RiskGate.Verdict.PREPARE) riskPrepares++;
			log.add(tick, riskVerdict == RiskGate.Verdict.GO ? DecisionLog.Kind.INFO : DecisionLog.Kind.GOAL,
					"risk gate: " + riskVerdict.name().toLowerCase(java.util.Locale.ROOT), lastRisk.summary(), Double.NaN);
		}
		if (riskVerdict == RiskGate.Verdict.RETREAT) {
			riskHoldUntil = tick + 40;
			return Goal.DISENGAGE;
		}
		return g;
	}

	/** A way out right now: a safe step away from (or beside) the threat, or a pearl we may throw. */
	private boolean haveExit(Snapshot snap, EntityView t) {
		SelfView s = snap.self();
		if (config.allowPearls && hasRole(s, ItemRole.ENDER_PEARL) && s.cooldown("minecraft:ender_pearl") <= 0) return true;
		Vec3d away = s.pos().sub(t.pos()).horizontal();
		if (away.lengthSq() < 1e-6) return false;
		away = away.normalize();
		Vec3d side = new Vec3d(-away.z(), 0, away.x());
		return safeStep(snap, away) || safeStep(snap, side) || safeStep(snap, side.scale(-1));
	}

	private boolean riskPrepare() {
		return config.riskGate && riskVerdict == RiskGate.Verdict.PREPARE;
	}

	private Vec3d disengage(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return null;
		Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
		Vec3d side = new Vec3d(-away.z(), 0, away.x()).scale(strafeDir);
		if (tick >= strafeUntil) {
			strafeDir = rnd.chance(0.5) ? 1 : -1;
			strafeUntil = tick + rnd.rangeInt(10, 20);
		}
		double dist = t.pos().distanceTo(s.pos());
		Vec3d move = dist < 6 ? away.add(side.scale(0.6)) : side;
		if (!safeStep(snap, move)) move = side.scale(-1);
		Movement.steer(b, s.yaw(), move);
		b.jump = s.horizontalCollision() && s.onGround();
		b.label(String.format("disengage (%.1fm)", dist));
		return t.eye();
	}

	/** True if walking one block in {@code dir} does not lead into a hazard or a deep drop. */
	private static boolean safeStep(Snapshot snap, Vec3d dir) {
		Vec3d h = dir.horizontal();
		if (h.lengthSq() < 1e-6) return true;
		Vec3d n = h.normalize();
		Vec3d side = new Vec3d(-n.z(), 0, n.x());
		Vec3d self = snap.self().pos();
		WorldView w = snap.world();
		// Sweep the player's footprint (half width 0.3) along the step, so diagonal moves cannot clip a hazard
		// corner that the end point alone misses.
		for (double d : new double[] {0.35, 0.7, 1.0}) {
			for (double o : new double[] {0, -0.3, 0.3}) {
				Vec3d c = self.add(n.scale(d)).add(side.scale(o));
				Pos cq = Pos.of(c);
				if (!w.isLoaded(cq.x(), cq.z())) return false;
				if (w.traitsAt(cq.x(), cq.y(), cq.z()).hazardous()) return false;
			}
		}
		Vec3d p = self.add(n.scale(1.0));
		double ground = w.groundBelow(p.x(), p.y() + 0.5, p.z(), 6);
		return !Double.isNaN(ground) && p.y() - ground <= 3.5;
	}

	private Object[] heal(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		ItemRole item = null;
		boolean splash = false;
		double hp = s.healthFraction();
		if (config.allowPotions && hasRole(s, ItemRole.SPLASH_HEAL_POTION)) {
			item = ItemRole.SPLASH_HEAL_POTION;
			splash = true;
		} else if (hp < 0.5 && hasRole(s, ItemRole.ENCHANTED_GOLDEN_APPLE)) item = ItemRole.ENCHANTED_GOLDEN_APPLE;
		else if (hasRole(s, ItemRole.GOLDEN_APPLE) && s.cooldown("minecraft:golden_apple") <= 0) item = ItemRole.GOLDEN_APPLE;
		else if (config.allowPotions && hasRole(s, ItemRole.HEAL_POTION)) item = ItemRole.HEAL_POTION;
		else if (hasRole(s, ItemRole.FOOD) && s.food() < 20) item = ItemRole.FOOD;
		if (item == null) {
			b.label("heal: nothing usable");
			return new Object[] {t == null ? null : t.eye(), null};
		}
		boolean inHand = ItemClassifier.roles(s.mainHand()).contains(item);
		// Create space first: move away from the opponent while healing.
		if (t != null) {
			Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
			if (t.pos().distanceTo(s.pos()) < 8 && safeStep(snap, away)) Movement.steer(b, s.yaw(), away);
			b.jump = s.horizontalCollision() && s.onGround();
		}
		if (splash) {
			// Aim so the potion lands where our feet will be (we keep moving away while it flies).
			Vec3d vel = new Vec3d(s.velocity().x(), s.onGround() ? 0 : s.velocity().y(), s.velocity().z());
			SplashAim.Solution sol = SplashAim.aimAtSelf(s.pos(), s.eyeHeight(), vel, s.onGround(), s.yaw());
			double yaw = sol == null ? s.yaw() : sol.yaw(), pitch = sol == null ? 90 : sol.pitch();
			b.rotation = new Rotation(yaw, pitch);
			double err = Math.hypot(Angles.wrap(yaw - s.yaw()), pitch - s.pitch());
			if (inHand && tick - lastUseOnceTick > 12 && healCheckUntil < tick && err < 5
					&& (sol == null || sol.miss() < 1.5)) {
				b.useOnce = true;
				healCheckUntil = tick + 25;
				healCheckHp = s.health();
				log.add(tick, DecisionLog.Kind.ACTION, "throw splash healing potion",
						String.format("hp=%.1f pitch=%.0f predicted miss=%.2fm flight=%dt (estimate)", s.effectiveHealth(),
								pitch, sol == null ? 0 : sol.miss(), sol == null ? 0 : sol.flightTicks()),
						Double.NaN);
			}
			b.label("heal: splash potion");
			return new Object[] {null, item};
		}
		consume(s, item, b, "heal");
		b.sprint = false;
		b.label("heal: " + item.name().toLowerCase());
		return new Object[] {t == null ? null : t.eye(), item};
	}

	/**
	 * Holds use on a consumable until vanilla reports the use finished (or a 60-tick timeout), then schedules a
	 * check that its effects actually appeared. Returns true on the tick the consumption finished.
	 */
	private boolean consume(SelfView s, ItemRole item, ControlIntent.Builder b, String why) {
		boolean inHand = ItemClassifier.roles(s.mainHand()).contains(item);
		if (using != item) {
			using = item;
			useStarted = tick;
			sawUsing = false;
		}
		if (s.usingItem()) sawUsing = true;
		boolean finished = sawUsing && !s.usingItem();
		if (finished || tick - useStarted > 60) {
			using = null;
			b.holdUse = false;
			log.add(tick, DecisionLog.Kind.OUTCOME, (finished ? "consumed " : "gave up consuming ") + item + " (" + why + ")",
					String.format("hp=%.1f food=%d", s.effectiveHealth(), s.food()), Double.NaN);
			if (finished) {
				ItemDescriptor d = s.mainHand();
				List<String> ids = new ArrayList<>();
				for (ItemDescriptor.Effect e : d.effects()) ids.add(e.id());
				if (!ids.isEmpty() || item == ItemRole.GOLDEN_APPLE || item == ItemRole.ENCHANTED_GOLDEN_APPLE) {
					effectCheckIds = ids;
					effectCheckWhat = item.name().toLowerCase();
					effectCheckUntil = tick + 10;
				}
			}
			return finished;
		}
		b.holdUse = inHand;
		return false;
	}

	/** Verifies splash heals (health went up) and consumables (their effects appeared) from the live state. */
	private void verifyHealing(SelfView s) {
		if (healCheckUntil >= 0) {
			if (s.health() >= healCheckHp + 1.0) {
				log.add(tick, DecisionLog.Kind.OUTCOME, "splash heal took effect",
						String.format("verified: health %.1f -> %.1f", healCheckHp, s.health()), Double.NaN);
				healCheckUntil = -1;
			} else if (tick > healCheckUntil) {
				log.add(tick, DecisionLog.Kind.FAILURE, "splash heal: no health gain observed",
						"missed, blocked or already at full health", Double.NaN);
				healCheckUntil = -1;
			}
		}
		if (effectCheckUntil >= 0) {
			boolean seen = false;
			for (String id : effectCheckIds) seen |= s.hasEffect(id);
			if (effectCheckIds.isEmpty()) seen = s.absorption() > 0 || s.hasEffect("minecraft:regeneration");
			if (seen) {
				log.add(tick, DecisionLog.Kind.OUTCOME, effectCheckWhat + " effect verified",
						String.format("absorption=%.1f effects=%s", s.absorption(), s.effects().keySet()), Double.NaN);
				effectCheckUntil = -1;
			} else if (tick > effectCheckUntil) {
				log.add(tick, DecisionLog.Kind.FAILURE, effectCheckWhat + ": expected effect not observed", "", Double.NaN);
				effectCheckUntil = -1;
			}
		}
	}

	/**
	 * Before the fight: golden apple for absorption, or a buff potion whose effect is missing, while the opponent
	 * is still far and not closing in fast. Aborted (and blocked for 10 s) if the opponent comes within 7 blocks.
	 */
	private Object[] preFightBuff(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (!config.preFightBuffs || t == null || tick < preFightBlockedUntil) {
			preFightActive = false;
			return null;
		}
		double dist = t.pos().distanceTo(s.pos());
		if (preFightActive && dist < 7) {
			preFightActive = false;
			using = null;
			preFightBlockedUntil = tick + 200;
			log.add(tick, DecisionLog.Kind.INFO, "pre-fight buff aborted: opponent closing in",
					String.format("dist=%.1f", dist), Double.NaN);
			return null;
		}
		ItemRole item = null;
		if (!preFightActive) {
			Vec3d v = tracker == null ? Vec3d.ZERO : tracker.velocity();
			double closing = v.dot(s.pos().sub(t.pos()).horizontal().normalize());
			boolean prepare = riskPrepare() && dist >= RiskGate.PREPARE_DISTANCE;
			if (!prepare && (dist < 12 || dist > 32 || closing > 0.25 || s.healthFraction() < 0.8) || s.usingItem()) return null;
		}
		if (hasRole(s, ItemRole.GOLDEN_APPLE) && s.absorption() <= 0 && !s.hasEffect("minecraft:regeneration")
				&& s.cooldown("minecraft:golden_apple") <= 0) {
			item = ItemRole.GOLDEN_APPLE;
		} else if (config.allowPotions && hasRole(s, ItemRole.BUFF_POTION)) {
			int slot = InventoryPlanner.find(s, ItemRole.BUFF_POTION, false, config.minAttackCharge);
			if (slot >= 0) {
				for (ItemDescriptor.Effect e : s.slot(slot).effects()) if (!s.hasEffect(e.id())) item = ItemRole.BUFF_POTION;
			}
		}
		if (item == null && !(preFightActive && using != null)) {
			preFightActive = false;
			return null;
		}
		if (item == null) item = using;
		if (!preFightActive) {
			log.add(tick, DecisionLog.Kind.ACTION, "pre-fight buff: " + item.name().toLowerCase(),
					String.format("opponent %.0fm away", dist), Double.NaN);
		}
		preFightActive = true;
		if (consume(s, item, b, "pre-fight")) preFightActive = false;
		b.sprint = false;
		b.label("pre-fight: " + item.name().toLowerCase());
		return new Object[] {t.eye(), item};
	}

	/** Rising edges of hurtTime: three hits taken within 3 s without landing one = being comboed. */
	private void updateCombo(SelfView s, EntityView t) {
		if (s.hurtTime() > lastSelfHurtTime) {
			hurtTicks[hurtIdx] = tick;
			hurtIdx = (hurtIdx + 1) % hurtTicks.length;
		}
		lastSelfHurtTime = s.hurtTime();
		int th = t == null ? 0 : t.hurtTime();
		if (th > lastTargetHurtTime) lastLandedHitTick = tick;
		lastTargetHurtTime = th;
		int recent = 0;
		for (long h : hurtTicks) if (tick - h <= 60) recent++;
		boolean was = comboed;
		comboed = recent >= 3 && tick - lastLandedHitTick > 60;
		if (comboed && !was) {
			combosDetected++;
			log.add(tick, DecisionLog.Kind.INFO, "combo detected", recent + " hits taken in 3 s without landing one",
					Double.NaN);
		}
	}

	/**
	 * Placement reflexes in priority order: (1) emergencies — water against the cobweb we are stuck in, water
	 * against fire; (2) taking our own water/lava back when no immediate threat; (3) opportunistic offence —
	 * cobweb at the opponent's feet (also as a combo breaker), lava at the opponent's feet.
	 */
	/** Counts issued world actions, syncs verified failures from the log, and times reactions to triggers. */
	private void updateMetrics(SelfView self, Situation sit, ControlIntent out, boolean hostileAppeared) {
		boolean newBlockAttack = out.attackBlock() != null && !out.attackBlock().equals(lastAttackBlock);
		lastAttackBlock = out.attackBlock();
		if (out.useOnce() || out.useOnBlock() != null || out.useOnFluid() != null || newBlockAttack
				|| (out.inventoryOp() != null && !(out.inventoryOp() instanceof InventoryOp.Select))) {
			metrics.action();
		}
		long f = log.count(DecisionLog.Kind.FAILURE) - failureBase;
		while (metrics.failures() < f) metrics.failure();

		// Cobweb: from the first tick stuck to the first escape action (water, cut, drain, pearl or walking out).
		if (self.inWeb() && !metricsInWeb) metrics.trigger("web", tick);
		if (self.inWeb() && metrics.open("web") && (out.useOnBlock() != null || out.attackBlock() != null
				|| out.useOnFluid() != null || out.useOnce() || out.label().startsWith("recover: step out"))) {
			metrics.respond("web", tick);
		}
		if (!self.inWeb() && metricsInWeb) metrics.lapse("web");
		metricsInWeb = self.inWeb();
		// Dangerous fall: to the clutch use, or to the decision to smash instead.
		if (sit.dangerousFall() && !metricsFall) metrics.trigger("dangerous-fall", tick);
		if (metrics.open("dangerous-fall") && (out.useOnce() || lastMaceSmash != null
				|| (out.useOnBlock() != null && out.label().equals("recover: cobweb clutch")))) metrics.respond("dangerous-fall", tick);
		if ((self.onGround() || self.inWater()) && metrics.open("dangerous-fall")) metrics.lapse("dangerous-fall");
		metricsFall = sit.dangerousFall();
		// Hostile fluid: from the scan that noticed it to the drain use.
		if (hostileAppeared) metrics.trigger("hostile-fluid", tick);
		if (metrics.open("hostile-fluid") && out.useOnFluid() != null && plan != null && plan.recover() != null
				&& sources.hostile(plan.recover())) {
			metrics.respond("hostile-fluid", tick);
		}
	}

	private CobwebEscape.Option lastWebChoice;
	private long lastWebSkipLog = Long.MIN_VALUE / 2;
	private long lastWebSplitTick = Long.MIN_VALUE / 2;
	private long lastWaterDefenceTick = Long.MIN_VALUE / 2;
	private long lastShieldPearlTick = Long.MIN_VALUE / 2;
	private int shieldPearls;
	// Risk gate and death lessons.
	private final DeathMemory deaths = new DeathMemory();
	private DeathMemory.Clues lastClues;
	private boolean deathNoted;
	private RiskGate.Result lastRisk;
	private RiskGate.Verdict riskVerdict = RiskGate.Verdict.GO;
	private long riskHoldUntil = Long.MIN_VALUE;
	private int riskHolds, riskPrepares;
	private int waterDefences;
	private int webSplits;
	private long lastWebChoiceLog = Long.MIN_VALUE / 2;

	private PlacementTactics.Plan reflexPlan(Snapshot snap, EntityView t, Goal g, Situation sit) {
		SelfView s = snap.self();
		if (tick - lastPlaceTick < 5) return null; // vanilla right-click delay is 4 ticks
		PlacementTactics.Plan p = null;
		if (g == Goal.RECOVER) {
			p = placement.webEscape(snap, tick);
			if (p == null && s.inWeb()) p = placement.drainHostile(snap, t, true); // steal water, then wash the web
			if (p != null) {
				// Water-first, unless a fallback is clearly faster (e.g. already at the web's edge).
				CobwebEscape.Choice c = CobwebEscape.choose(webInputs(snap, t, true, CobwebEscape.stepOut(snap.world(), s.box())));
				logWebChoice(c);
				if (c.option() != CobwebEscape.Option.WATER_FLOW) {
					placement.cancelWebWatch();
					p = null;
				}
			}
		}
		if (p == null && s.onFire() && g != Goal.HEAL) p = placement.extinguish(snap, tick);
		if (p == null && t != null && (g == Goal.HEAL || g == Goal.ESCAPE || g == Goal.DEFEND || g == Goal.ENGAGE)) {
			p = placement.waterDefence(snap, t, tick);
			if (p != null && tick - lastWaterDefenceTick > 100) {
				waterDefences++;
				log.add(tick, DecisionLog.Kind.ACTION, "low health: water at feet", String.format(java.util.Locale.ROOT,
						"health %.1f, %s %.1fm away; no crits while they stand in water", s.effectiveHealth(), t.name(),
						t.pos().distanceTo(s.pos())), Double.NaN);
			}
			if (p != null) lastWaterDefenceTick = tick;
		}
		if (p != null) return p;
		boolean threat = t != null && sit.distance() < 2.5 && sit.targetAttackingUs();
		if (g != Goal.RECOVER && g != Goal.ESCAPE && g != Goal.HEAL && g != Goal.DEFEND && !threat) {
			p = placement.retrieve(snap, t, tick);
			if (p == null) p = placement.drainHostile(snap, t, false);
			if (p != null) return p;
		}
		List<Pos> path = follower.hasPath() ? follower.remaining() : List.of();
		if (comboed && t != null && g != Goal.RECOVER && g != Goal.HEAL) {
			p = placement.webOffence(snap, t, tracker, path, tick, true);
			if (p != null) return p;
		}
		if ((g == Goal.ENGAGE || g == Goal.CHASE) && config.outnumberedTactics && t != null) {
			// 1v2 cobweb split: unlike audit W below, trapping the second turns the fight into a 1v1 for seconds,
			// which is worth the swaps. Only for a second that is closing in.
			EntityView second = Outnumbered.second(snap, config, t);
			if (second != null && Outnumbered.closingIn(s.pos(), second)) {
				p = placement.webSplit(snap, second, path, tick);
				if (p != null) {
					if (tick - lastWebSplitTick > 100) {
						webSplits++;
						log.add(tick, DecisionLog.Kind.ACTION, "1v2: cobweb the second", String.format(java.util.Locale.ROOT,
								"%s closing in at %.1fm", second.name(), second.pos().distanceTo(s.pos())), Double.NaN);
					}
					lastWebSplitTick = tick;
					return p;
				}
			}
		}
		if (g == Goal.ENGAGE || g == Goal.CHASE) {
			// Audit W: a plain web costs two hotbar swaps, each resetting the attack charge, and a sword cuts it in
			// ~8 ticks; without a follow-up it lost more than it gained in every variant measured (DuelSim ablation,
			// docs/feature-audit.md), including a "web to buy time to heal" variant (a sword cuts it in ~8 ticks, an
			// apple takes 32). Place it only for the web -> lava combo, when lava is allowed and in the inventory.
			boolean lavaFollowUp = config.allowLava && config.offensiveLava && hasRole(s, ItemRole.LAVA_BUCKET);
			if (lavaFollowUp) {
				p = placement.webOffence(snap, t, tracker, path, tick, false);
			} else if (tick - lastWebSkipLog > 200 && t != null && hasRole(s, ItemRole.COBWEB) && config.offensiveWebs) {
				lastWebSkipLog = tick;
				log.add(tick, DecisionLog.Kind.INFO, "offensive web skipped",
						"no follow-up (lava not allowed or not held); the swaps would reset the attack charge",
						Double.NaN);
			}
			if (p == null) p = placement.lavaOffence(snap, t, tracker, path, tick);
		}
		return p;
	}

	/**
	 * Use the item only when the smoothed crosshair (this tick's rotation) actually hits the planned support face
	 * (placement) or the planned fluid source (pickup), like a player who clicks once the crosshair is there.
	 * Issued uses are registered with {@link PlacedSources} for verification.
	 */
	private void gatePlacement(Snapshot snap, ControlIntent.Builder b, int[] counts, Rotation acting) {
		if (plan == null || (b.useOnBlock == null && b.useOnFluid == null)) return;
		SelfView s = snap.self();
		Rotation r = acting != null ? acting : b.rotation != null ? b.rotation : new Rotation(s.yaw(), s.pitch());
		Vec3d dir = Angles.direction(r.yaw(), r.pitch());
		if (b.useOnBlock != null) {
			PlacementEngine.RayHit h = PlacementEngine.viewRay(snap.world(), s.eye(), dir, config.placementReach + 0.3, false);
			if (h == null || !h.pos().equals(b.useOnBlock) || h.face() != b.useOnFace
					|| !PlacementEngine.insideFace(h.pos(), h.face(), s.eye().add(dir.normalize().scale(h.distance())),
							PlacementEngine.FACE_MARGIN)) {
				b.useOnBlock = null;
			}
		}
		if (b.useOnFluid != null) {
			PlacementEngine.RayHit h = PlacementEngine.viewRay(snap.world(), s.eye(), dir, config.placementReach + 0.3, true);
			if (h == null || !h.pos().equals(b.useOnFluid) || (h.distance() > 0
					&& !PlacementEngine.insideFace(h.pos(), h.face(), s.eye().add(dir.normalize().scale(h.distance())),
							PlacementEngine.FACE_MARGIN))) {
				b.useOnFluid = null;
			}
		}
		if (b.useOnBlock == null && b.useOnFluid == null) return;
		lastPlaceTick = tick;
		int k = plan.kind().ordinal();
		if (plan.recover() != null) {
			sources.recovering(plan.recover(), tick, counts[k]);
			log.add(tick, DecisionLog.Kind.ACTION, (sources.hostile(plan.recover()) ? "drain hostile " : "pick up own ")
					+ plan.kind().name().toLowerCase(), plan.label(), Double.NaN);
		} else {
			sources.expect(plan.kind(), plan.target(), plan.purpose(), tick, plan.ttl(), counts[k]);
			placement.onPlaced(plan.kind(), tick);
			log.add(tick, DecisionLog.Kind.ACTION, "place " + plan.kind().name().toLowerCase() + " for " + plan.purpose(),
					String.format("target %d,%d,%d via face %d of %d,%d,%d", plan.target().x(), plan.target().y(),
							plan.target().z(), plan.face(), plan.useOnBlock().x(), plan.useOnBlock().y(), plan.useOnBlock().z()),
					Double.NaN);
		}
	}

	private Vec3d reposition(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		Object[] r = chase(snap, t, b);
		b.label("reposition for line of sight");
		return (Vec3d) r[0];
	}

	private Object[] escape(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return new Object[] {null, null};
		Pos threat = Pos.of(t.pos());
		boolean needPlan = !follower.hasPath() || follower.stuck() || tick - lastPlanTick > 60;
		if (needPlan && tick - lastPlanTick >= 10) {
			AStarPathfinder pf = new AStarPathfinder(config.pathNodeBudget, 3, 3, 0.6);
			AStarPathfinder.Result r = pf.find(snap.world(), Pos.of(s.pos()), AStarPathfinder.Goal.awayFrom(threat, 24));
			lastPlanTick = tick;
			replans++;
			if (r.found()) follower.setPath(r.path());
		}
		PathFollower.Step st = follower.tick(s.pos(), s.onGround(), s.horizontalCollision());
		Vec3d dir = st.finished() ? s.pos().sub(t.pos()).horizontal().normalize() : st.direction();
		Movement.steer(b, s.yaw(), dir);
		b.jump = st.jump() || (s.horizontalCollision() && s.onGround());
		b.sprint = b.forward && s.food() > 6;
		// Ender pearl away from the threat when allowed and the threat is close.
		if (t.pos().distanceTo(s.pos()) < 6) {
			Object[] r = pearlAway(snap, t, b, "pearl away from threat");
			if (r != null) return r;
		}
		b.label(String.format("escape (%.1fm from %s)", t.pos().distanceTo(s.pos()), t.name()));
		return new Object[] {s.eye().add(dir.scale(6)), bestMeleeRole(s)};
	}

	private Vec3d defend(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return null;
		b.holdUse = ItemClassifier.roles(s.offHand()).contains(ItemRole.SHIELD);
		Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
		if (t.pos().distanceTo(s.pos()) < 2.5 && safeStep(snap, away)) Movement.steer(b, s.yaw(), away);
		b.label("defend: shield up");
		return t.eye();
	}

	private Vec3d counter(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return null;
		Vec3d aimPoint = hitboxAimPoint(s, t);
		double dist = t.box().distanceTo(s.eye());
		if (dist > s.entityReach() - 0.3) Movement.steer(b, s.yaw(), t.pos().sub(s.pos()));
		boolean axe = ItemClassifier.roles(s.mainHand()).contains(ItemRole.AXE);
		// 26.3 (probe 16): a blocked hit that deals any damage disables the shield when the weapon has
		// disable_blocking_for_seconds > 0; attack charge does not matter. Waiting for a full axe charge (about 18 t
		// after the swap) let most shield windows pass. Invulnerability frames still waste the hit.
		if (axe && dist <= s.entityReach() && t.hurtTime() <= 2) b.attackEntity = t.id();
		b.label("counter: axe vs shield");
		return aimPoint;
	}

	/** Inputs for {@link CobwebEscape} from the current snapshot. */
	private CobwebEscape.Inputs webInputs(Snapshot snap, EntityView t, boolean waterPlan, CobwebEscape.StepOut out) {
		SelfView s = snap.self();
		double swordDur = 1;
		for (int i = 0; i <= 40; i++) {
			ItemDescriptor d = s.slot(i);
			if (ItemClassifier.roles(d).contains(ItemRole.SWORD)) swordDur = Math.min(swordDur, d.durabilityFraction());
		}
		boolean threat = t != null && t.pos().distanceTo(s.pos()) < 6;
		return new CobwebEscape.Inputs(Math.max(1, CobwebEscape.webCells(snap.world(), s.box()).size()), s.onGround(),
				config.allowBlockBreaking, hasRole(s, ItemRole.SHEARS), hasRole(s, ItemRole.SWORD), swordDur, waterPlan,
				placement.webWaterReason(), out == null ? Double.NaN : out.distance(), config.allowPearls,
				hasRole(s, ItemRole.ENDER_PEARL) && s.cooldown("minecraft:ender_pearl") <= 0, threat);
	}

	private void logWebChoice(CobwebEscape.Choice c) {
		if (c.option() == lastWebChoice && tick - lastWebChoiceLog < 60) return;
		lastWebChoice = c.option();
		lastWebChoiceLog = tick;
		log.add(tick, DecisionLog.Kind.ACTION, "cobweb escape: " + c.option().name().toLowerCase(java.util.Locale.ROOT),
				c.explain(), c.etaTicks());
	}

	/**
	 * Executes the best non-water cobweb escape (shears, sword, stepping out, pearl under threat). Returns null
	 * when nothing works so the generic leave-hazard walk takes over.
	 */
	private Object[] webFallback(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (placement.webWaterInFlight()) {
			b.label("recover: waiting for the water to wash the web away");
			return new Object[] {null, null};
		}
		CobwebEscape.StepOut out = CobwebEscape.stepOut(w, s.box());
		// Progress check of the committed option; a failed option is suppressed for a while and the rest re-ranked.
		if (webPlan != null) {
			String failure = null;
			switch (webPlan) {
				case STEP_OUT -> {
					if (out != null && out.distance() < webPlanBest - 0.05) {
						webPlanBest = out.distance();
						webPlanBestTick = tick;
					}
					if (tick - webPlanBestTick > 12) {
						failure = String.format(java.util.Locale.ROOT,
								"stepping out made no progress in 12 t (%.2f blocks left; knockback?)",
								out == null ? Double.NaN : out.distance());
					}
				}
				case SHEARS, SWORD -> {
					if (tick - webPlanSince > 2L * webPlanEta + 10) failure = "web not cut within " + (2 * webPlanEta + 10) + " t";
				}
				default -> {
					if (tick - webPlanSince > 30) failure = "no effect within 30 t";
				}
			}
			if (failure != null) {
				webSuppressed.put(webPlan, tick + 40);
				log.add(tick, DecisionLog.Kind.FAILURE, "cobweb escape: " + webPlan.name().toLowerCase(java.util.Locale.ROOT)
						+ " failed", failure + "; suppressed for 40 t", Double.NaN);
				webPlan = null;
			}
		}
		webSuppressed.values().removeIf(until -> until <= tick);
		CobwebEscape.Choice c = CobwebEscape.choose(webInputs(snap, t, false, out), webSuppressed.keySet());
		CobwebEscape.Option opt = c.option();
		boolean committedAvailable = false;
		for (CobwebEscape.Scored sc : c.ranked()) if (sc.option() == webPlan) committedAvailable = true;
		if (committedAvailable) {
			opt = webPlan; // commitment: brief changes (a hit lifting us off the ground) do not restart the plan
		} else if (opt != CobwebEscape.Option.NONE) {
			webPlan = opt;
			webPlanSince = tick;
			webPlanEta = Math.max(1, c.etaTicks());
			webPlanBest = out == null ? Double.MAX_VALUE : out.distance();
			webPlanBestTick = tick;
			logWebChoice(c);
		}
		boolean targetInReach = t != null && t.box().distanceTo(s.eye()) <= s.entityReach()
				&& w.lineOfSight(s.eye(), t.eye());
		boolean chargeReady = MeleeRules.strength(s.attackTicker(), s.attackSpeed()) >= config.minAttackCharge;
		switch (opt) {
			case SHEARS, SWORD -> {
				List<Pos> webs = CobwebEscape.webCells(w, s.box());
				if (webs.isEmpty()) return null;
				Pos web = webs.get(0);
				for (Pos p : webs) if (p.y() < web.y()) web = p; // feet first: the body is free soonest
				ItemRole tool = opt == CobwebEscape.Option.SHEARS ? ItemRole.SHEARS : ItemRole.SWORD;
				// Audit A: hit back when it costs (almost) no cutting progress: the cut just started, or it cannot
				// finish soon anyway (airborne mining is 5x slower). The cut restarts after the swing.
				boolean cheap = tick - webPlanSince < 3 || !s.onGround();
				if (targetInReach && chargeReady && cheap && tool == ItemRole.SWORD) {
					b.attackEntity = t.id();
					webPlanSince = tick + 1;
					b.label("recover: hit back from the cobweb, then cut it (sword)");
					return new Object[] {hitboxAimPoint(s, t), ItemRole.SWORD};
				}
				b.attackBlock = web;
				b.label("recover: cut cobweb (" + tool.name().toLowerCase(java.util.Locale.ROOT) + ")");
				return new Object[] {new Vec3d(web.x() + 0.5, web.y() + 0.5, web.z() + 0.5), tool};
			}
			case PEARL -> {
				Object[] r = pearlAway(snap, t, b, "pearl out of cobweb");
				if (r != null) return r;
				if (out == null) return null;
				Movement.steer(b, s.yaw(), out.direction());
				b.label("recover: step out of cobweb (pearl landing unsafe)");
				return new Object[] {s.eye().add(out.direction().scale(4)), null};
			}
			case STEP_OUT -> {
				if (out == null) return null;
				Movement.steer(b, s.yaw(), out.direction());
				b.jump = false; // jumping in a web wastes time (vertical speed x0.05)
				b.sprint = false;
				// Audit A: walking keys and the attack are independent, so fight an opponent in reach meanwhile.
				if (targetInReach) {
					if (chargeReady) b.attackEntity = t.id();
					b.label(String.format(java.util.Locale.ROOT, "recover: step out of cobweb (%.2f blocks), hitting back",
							out.distance()));
					return new Object[] {hitboxAimPoint(s, t), bestMeleeRole(s)};
				}
				b.label(String.format("recover: step out of cobweb (%.2f blocks)", out.distance()));
				return new Object[] {s.eye().add(out.direction().scale(4)), null};
			}
			default -> {
				return null;
			}
		}
	}

	/** Ender pearl thrown away from the threat onto safe ground within 6 blocks of height; null if not possible. */
	private Object[] pearlAway(Snapshot snap, EntityView t, ControlIntent.Builder b, String why) {
		SelfView s = snap.self();
		if (t == null || !config.allowPearls || !hasRole(s, ItemRole.ENDER_PEARL) || s.cooldown("minecraft:ender_pearl") > 0
				|| tick - lastUseOnceTick <= 40) {
			return null;
		}
		Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
		double yaw = Math.toDegrees(Math.atan2(-away.x(), away.z()));
		Pos landing = Pos.of(s.pos().add(away.scale(18)));
		double ground = snap.world().groundBelow(landing.x() + 0.5, s.pos().y() + 6, landing.z() + 0.5, 16);
		BlockTraits lt = Double.isNaN(ground) ? BlockTraits.AIR
				: snap.world().traitsAt(landing.x(), (int) Math.floor(ground) - 1, landing.z());
		if (Double.isNaN(ground) || lt.hazardous() || s.pos().y() - ground >= 6) return null;
		b.rotation = new Rotation(yaw, -25.0);
		boolean aimed = Math.abs(Angles.wrap(yaw - s.yaw())) < 8 && Math.abs(s.pitch() + 25) < 6;
		// Shield + pearl (user clutch list #46): while turning away, keep the shield up. Use with a pearl in the main
		// hand would throw it instead of blocking, so the pearl is only selected once the aim has settled.
		boolean shield = ItemClassifier.roles(s.offHand()).contains(ItemRole.SHIELD) && s.cooldown("minecraft:shield") <= 0
				&& t.pos().distanceTo(s.pos()) < 4.5;
		if (!aimed && shield) {
			b.holdUse = true;
			if (tick - lastShieldPearlTick > 100) {
				shieldPearls++;
				log.add(tick, DecisionLog.Kind.ACTION, "shield up while turning to pearl", why, Double.NaN);
			}
			lastShieldPearlTick = tick;
			b.label("escape: shield up, turning to pearl");
			ItemRole melee = bestMeleeRole(s);
			return new Object[] {null, melee};
		}
		if (aimed && ItemClassifier.roles(s.mainHand()).contains(ItemRole.ENDER_PEARL)) {
			b.useOnce = true;
			log.add(tick, DecisionLog.Kind.ACTION, why, "landing≈" + landing, Double.NaN);
		}
		b.label("escape: pearl");
		return new Object[] {null, ItemRole.ENDER_PEARL};
	}

	/** Height of the ground below and the block the fall would end on, for {@link FallClutch}. */
	private FallClutch.Inputs fallInputs(Snapshot snap) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		double ground = s.onGround() ? s.pos().y() : w.groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 40);
		BlockTraits landing = null;
		if (!Double.isNaN(ground)) {
			int x = (int) Math.floor(s.pos().x()), z = (int) Math.floor(s.pos().z()), gy = (int) Math.floor(ground);
			BlockTraits above = w.traitsAt(x, gy, z); // water or a web resting on the ground takes the fall
			landing = above.water() || above.negatesFallDamage() ? above : w.traitsAt(x, gy - 1, z);
		}
		return new FallClutch.Inputs(s.onGround(), s.inWater(), s.gliding(), s.fallDistance(), s.velocity().y(),
				Double.isNaN(ground) ? Double.NaN : s.pos().y() - ground, landing, config.allowWater,
				hasRole(s, ItemRole.WATER_BUCKET), PlacementTactics.waterEvaporates(snap),
				config.allowWebs && config.allowBlockPlacement, hasRole(s, ItemRole.COBWEB));
	}

	private FallClutch.Choice fallClutch(Snapshot snap) {
		FallClutch.Choice c = FallClutch.choose(fallInputs(snap));
		SelfView s = snap.self();
		// Explain a skipped water clutch where water evaporates, whether or not a web clutch replaces it (the agent
		// only enters RECOVER when some clutch is possible, so this cannot live in recover()).
		if (!s.onGround() && s.fallDistance() > FallClutch.MIN_FALL && hasRole(s, ItemRole.WATER_BUCKET)
				&& PlacementTactics.waterEvaporates(snap) && tick - evaporationNotedTick > 100) {
			evaporationNotedTick = tick;
			log.add(tick, DecisionLog.Kind.INFO, "no water clutch: water evaporates here", "dimension " + s.dimension() + "; "
					+ (c.method() == FallClutch.Method.COBWEB ? "using a cobweb instead"
							: "the bucket would be emptied for nothing (" + c.reason() + ")"), Double.NaN);
		}
		return c;
	}

	/**
	 * This tick's block-clutch plan (cached): a catch/wall while a fall or knockback is predicted to end in the void
	 * or in fall damage, or a bridge step while stranded on a lone block. NONE when switched off, placement is not
	 * allowed, or no building block is in the hotbar.
	 */
	private EdgeClutch.Plan edgeClutch(Snapshot snap) {
		if (edgePlanTick == tick) return edgePlan;
		edgePlanTick = tick;
		edgePlan = EdgeClutch.Plan.NONE;
		edgeVoid = false;
		SelfView s = snap.self();
		if (!config.useBlockClutch || !config.allowBlockPlacement || !inHotbar(s, ItemRole.BUILDING_BLOCK)) return edgePlan;
		if (s.inWater() || s.inLava() || s.inWeb() || s.gliding() || s.passenger() || s.onClimbable()) return edgePlan;
		WorldView w = snap.world();
		double hspeed = s.velocity().horizontal().length();
		if (!s.onGround() || hspeed > 0.3) {
			// Leave ordinary fall damage on solid ground to the tested water/web clutch when that one applies.
			EdgeClutch.Landing l = EdgeClutch.predict(w, s.pos(), s.velocity(), s.onGround(), s.fallDistance());
			edgeVoid = l.voidBelow();
			if (!edgeVoid && FallClutch.choose(fallInputs(snap)).method() != FallClutch.Method.NONE) return edgePlan;
			// A save that cancels all fall damage (slime, ladder, boat, elytra, wind charge) beats a partial catch.
			if (!edgeVoid && fallSave(snap).method() != FallSave.Method.NONE && fallSave(snap).damageAfter() == 0)
				return edgePlan;
			edgePlan = EdgeClutch.plan(w, s, config.placementReach, MIN_EDGE_DAMAGE, MAX_EDGE_CHAIN);
		} else if (EdgeClutch.stranded(w, s, (int) FallClutch.SAFE_FALL)) {
			Pos land = EdgeClutch.nearestLand(w, s, 8);
			if (land != null) edgePlan = EdgeClutch.bridgeStep(w, s, land, config.placementReach);
		}
		return edgePlan;
	}

	/** Predicted fall damage from which a block catch is wanted (the void always counts). */
	static final int MIN_EDGE_DAMAGE = 2;
	/** Aim gain while catching (see {@link AimController#setGainForNextStep}); default aims use 0.5. */
	static final double EDGE_AIM_GAIN = 0.8;
	/** Most blocks one catch may need ("quad extension"). */
	static final int MAX_EDGE_CHAIN = 4;

	private Object[] edgeRecover(Snapshot snap, EdgeClutch.Plan p, ControlIntent.Builder b) {
		SelfView s = snap.self();
		b.sneak = true; // never open a clicked container; on the ground sneaking also stops walking off the edge
		b.sprint = false;
		Vec3d aim = null;
		if (p.first() != null) {
			aim = p.first().hit();
			if (tick - lastEdgePlaceTick >= EdgeClutch.PLACE_INTERVAL
					&& ItemClassifier.roles(s.mainHand()).contains(ItemRole.BUILDING_BLOCK)) {
				b.useOnBlock = p.first().support();
				b.useOnFace = p.first().face();
				edgeGate = true;
			}
		} else if (!p.chain().isEmpty()) {
			Pos c = p.chain().get(0);
			aim = new Vec3d(c.x() + 0.5, c.y() + 0.5, c.z() + 0.5);
		}
		Pos goal = p.kind() == EdgeClutch.Kind.BRIDGE
				? (p.chain().isEmpty() ? null : p.chain().get(0))
				: p.chain().get(p.chain().size() - 1);
		if (p.kind() == EdgeClutch.Kind.BRIDGE) {
			// Walk (sneaking) toward the next bridge cell, or onto the floor ahead, until it is placed.
			Vec3d dir;
			if (goal != null) {
				dir = new Vec3d(goal.x() + 0.5, s.pos().y(), goal.z() + 0.5).sub(s.pos()).horizontal().normalize();
			} else {
				dir = Angles.direction(s.yaw(), 0);
			}
			Movement.steer(b, s.yaw(), dir);
			if (aim == null) aim = s.eye().add(dir.scale(3)).add(0, -2.5, 0);
		} else if (p.kind() == EdgeClutch.Kind.CATCH) {
			// Air control toward the cell that will carry us (small, but it never hurts the catch).
			Vec3d dir = new Vec3d(goal.x() + 0.5, s.pos().y(), goal.z() + 0.5).sub(s.pos()).horizontal();
			if (dir.length() > 0.2) Movement.steer(b, s.yaw(), dir.normalize());
		}
		if (!edgeClutchActive && p.kind() != EdgeClutch.Kind.BRIDGE) {
			edgeClutchActive = true;
			blockClutches++;
			log.add(tick, DecisionLog.Kind.ACTION, "block clutch: " + p.kind().name().toLowerCase(), p.reason(), Double.NaN);
		}
		if (p.kind() != EdgeClutch.Kind.BRIDGE) this.aim.setGainForNextStep(EDGE_AIM_GAIN);
		if (p.first() != null && p.aimEye() != null && p.aimEye().distanceTo(s.eye()) > 0.05) {
			// The face only becomes visible from where the eye will be in a few ticks: pre-aim as seen from there
			// (looking from now would point at the back of the block and swing the view around).
			b.rotation = new Rotation(Angles.yawTo(p.aimEye(), aim), Angles.pitchTo(p.aimEye(), aim));
		}
		// No lead here: AimController's feed-forward already makes this tick's rotation match the next tick's
		// desired angle, which is when (and from the eye position where) the click is checked.
		b.label("recover: block " + p.kind().name().toLowerCase());
		return new Object[] {aim, ItemRole.BUILDING_BLOCK};
	}

	/** Like {@link #gatePlacement}: click only when this tick's crosshair is really on the planned face. */
	private void gateEdge(Snapshot snap, ControlIntent.Builder b, Rotation acting) {
		if (!edgeGate) return;
		edgeGate = false;
		if (b.useOnBlock == null || edgePlan.first() == null) return;
		SelfView s = snap.self();
		Rotation r = acting != null ? acting : b.rotation != null ? b.rotation : new Rotation(s.yaw(), s.pitch());
		Vec3d dir = Angles.direction(r.yaw(), r.pitch());
		PlacementEngine.RayHit h = PlacementEngine.viewRay(snap.world(), s.eye(), dir, config.placementReach + 0.3, false);
		if (h == null || !h.pos().equals(b.useOnBlock) || h.face() != b.useOnFace
				|| !PlacementEngine.insideFace(h.pos(), h.face(), s.eye().add(dir.normalize().scale(h.distance())),
						PlacementEngine.FACE_MARGIN)) {
			b.useOnBlock = null;
			return;
		}
		lastEdgePlaceTick = tick;
		Pos target = edgePlan.first().target();
		if (edgePlan.kind() == EdgeClutch.Kind.BRIDGE) bridgeBlocks++;
		else blockClutchBlocks++;
		log.add(tick, DecisionLog.Kind.ACTION, "place block (" + edgePlan.kind().name().toLowerCase() + ")",
				String.format("target %d,%d,%d via face %d of %d,%d,%d; %s", target.x(), target.y(), target.z(),
						b.useOnFace, b.useOnBlock.x(), b.useOnBlock.y(), b.useOnBlock.z(), edgePlan.reason()), Double.NaN);
	}

	// ------------------------------------------------------------------ knockback cancel (KnockbackCancel)

	/** This tick's knockback-cancel plan (cached): only without a block-clutch plan (blocks stop us for good). */
	private KnockbackCancel.Plan kbCancel(Snapshot snap) {
		if (kbPlanTick == tick) return kbPlan;
		kbPlanTick = tick;
		kbPlan = null;
		if (!config.useKnockbackCancel || !config.allowBlockPlacement) return null;
		if (edgeClutch(snap).kind() != EdgeClutch.Kind.NONE) return null;
		SelfView s = snap.self();
		WorldView w = snap.world();
		boolean web = config.allowWebs && inHotbar(s, ItemRole.COBWEB);
		int x = (int) Math.floor(s.pos().x()), y = (int) Math.floor(s.pos().y()), z = (int) Math.floor(s.pos().z());
		boolean water = config.allowWater && inHotbar(s, ItemRole.WATER_BUCKET) && !w.waterEvaporates(x, y, z);
		kbPlan = KnockbackCancel.plan(w, s, Math.min(config.placementReach, 4.3), web, water);
		return kbPlan;
	}

	private Object[] kbRecover(Snapshot snap, KnockbackCancel.Plan p, ControlIntent.Builder b) {
		SelfView s = snap.self();
		b.sneak = true; // never open a clicked container
		b.sprint = false;
		// Look straight down, keeping the yaw: the crosshair is then on the floor under our own feet, and the body
		// overlaps that cell. Turning round toward the edge (usually behind us, we face the hitter) is too slow.
		b.rotation = new Rotation(s.yaw(), 90.0);
		this.aim.setGainForNextStep(EDGE_AIM_GAIN);
		// The click is decided at the end of the tick, against the rotation that is really sent (see gateKb).
		kbGate = ItemClassifier.roles(s.mainHand()).contains(p.item()) ? p : null;
		b.label("recover: knockback cancel (" + (p.item() == ItemRole.COBWEB ? "cobweb" : "water") + ")");
		return new Object[] {null, p.item()};
	}

	/** Like {@link #gateEdge}: use the item only when this tick's crosshair is on the top face of a planned cell's floor. */
	private void gateKb(Snapshot snap, ControlIntent.Builder b, Rotation acting) {
		KnockbackCancel.Plan p = kbGate;
		kbGate = null;
		if (p == null) return;
		SelfView s = snap.self();
		Rotation r = acting != null ? acting : b.rotation != null ? b.rotation : new Rotation(s.yaw(), s.pitch());
		Vec3d dir = Angles.direction(r.yaw(), r.pitch());
		PlacementEngine.RayHit h = PlacementEngine.viewRay(snap.world(), s.eye(), dir, config.placementReach + 0.3, false);
		if (h == null || !p.accepts(h.pos(), h.face())) return;
		boolean web = p.item() == ItemRole.COBWEB;
		if (web) {
			b.useOnBlock = h.pos();
			b.useOnFace = 1;
		} else {
			b.useOnce = true;
		}
		if (tick - lastKbTick > 10) {
			kbCancels++;
			Pos cell = new Pos(h.pos().x(), h.pos().y() + 1, h.pos().z());
			if (!web) {
				sources.expect(PlacedSources.Kind.WATER, cell, "knockback cancel", tick, 400,
						PlacementTactics.counts(s)[PlacedSources.Kind.WATER.ordinal()]);
			}
			log.add(tick, DecisionLog.Kind.ACTION, "knockback cancel: " + (web ? "cobweb" : "water"),
					p.reason() + "; placed at " + cell.x() + "," + cell.y() + "," + cell.z(), Double.NaN);
		}
		lastKbTick = tick;
	}

	// ------------------------------------------------------------------ other fall saves (FallSave)

	/** Best landing block in the hotbar (slime / powder snow before hay / honey), or null. */
	private static String hotbarLandingBlock(SelfView s) {
		String best = null;
		for (int i = 0; i <= 8; i++) {
			ItemDescriptor d = s.slot(i);
			if (!ItemClassifier.roles(d).contains(ItemRole.LANDING_BLOCK)) continue;
			if (best == null || FallSave.landingBlockFactor(d.id()) < FallSave.landingBlockFactor(best)) best = d.id();
		}
		return best;
	}

	private static boolean readyInHotbar(SelfView s, ItemRole r, String cooldownId) {
		return inHotbar(s, r) && s.cooldown(cooldownId) <= 0;
	}

	/** This tick's fall-save choice (cached). Only when the water/web clutch and the block clutch have nothing. */
	private FallSave.Choice fallSave(Snapshot snap) {
		if (saveChoiceTick == tick) return saveChoice;
		saveChoiceTick = tick;
		saveChoice = FallSave.Choice.NONE;
		if (!config.useFallSaves) return saveChoice;
		SelfView s = snap.self();
		WorldView w = snap.world();
		if (!s.gliding() && FallClutch.choose(fallInputs(snap)).method() != FallClutch.Method.NONE) return saveChoice;
		FallClutch.Inputs fi = fallInputs(snap);
		double h = fi.heightAboveGround();
		boolean place = config.allowBlockPlacement;
		String landingBlock = place ? hotbarLandingBlock(s) : null;
		boolean ladder = false, boat = false;
		if (!Double.isNaN(h)) {
			int gy = (int) Math.floor(s.pos().y() - h + 1e-6);
			ladder = place && inHotbar(s, ItemRole.LADDER) && FallSave.ladderSpot(w, s.pos(), gy) != null;
			int x = (int) Math.floor(s.pos().x()), z = (int) Math.floor(s.pos().z());
			boat = (saveActive == FallSave.Method.BOAT && saveUsed
					|| inHotbar(s, ItemRole.BOAT) && FallSave.boatInTime(h, s.velocity().y()))
					&& w.traitsAt(x, gy, z).passable() && w.traitsAt(x, gy + 1, z).passable()
					&& !w.traitsAt(x, gy - 1, z).water();
		}
		ItemDescriptor chest = s.slot(SelfView.ARMOR_CHEST);
		boolean elytra = ItemClassifier.roles(chest).contains(ItemRole.ELYTRA)
				&& (chest.durabilityFraction() > 0.02 || Double.isNaN(chest.durabilityFraction()));
		boolean pearl = config.allowPearls && readyInHotbar(s, ItemRole.ENDER_PEARL, "minecraft:ender_pearl");
		boolean wind = readyInHotbar(s, ItemRole.WIND_CHARGE, "minecraft:wind_charge");
		boolean pearlToLand = false;
		if (Double.isNaN(h) && pearl && !s.onGround()) {
			// Every tick while the save is on (a solution from 2 ticks ago misses at these speeds), else every 3.
			if (tick - savePearlShotTick >= 3 || saveActive == FallSave.Method.PEARL_TO_LAND) {
				savePearlShotTick = tick;
				// Vanilla spawns the pearl 0.1 below the eye.
				savePearlShot = FallSave.pearlToLand(w, s.eye().add(0, -0.1, 0), s.velocity(), 14, 30);
			}
			pearlToLand = savePearlShot != null;
		}
		saveChoice = FallSave.choose(new FallSave.Inputs(s.onGround(), s.inWater() || s.inLava(), s.inWeb(), s.gliding(),
				s.passenger(), s.onClimbable(), s.fallDistance(), s.velocity().y(), h, fi.landing(), s.effectiveHealth(),
				landingBlock, ladder, boat, elytra, wind, pearl, pearlToLand));
		return saveChoice;
	}

	private static String saveName(FallSave.Method m) {
		return switch (m) {
			case LANDING_BLOCK -> "landing block";
			case LADDER -> "ladder";
			case BOAT -> "boat";
			case ELYTRA -> "elytra";
			case WIND_CHARGE -> "wind charge";
			case PEARL_DOWN -> "pearl down";
			case PEARL_TO_LAND -> "pearl to land";
			case NONE -> "none";
		};
	}

	private void startSave(SelfView s, FallSave.Choice c) {
		if (saveActive == c.method()) return;
		if (saveActive == FallSave.Method.NONE) {
			fallSaves++;
			saveStartHealth = s.effectiveHealth();
		}
		saveActive = c.method();
		saveUsed = false;
		log.add(tick, DecisionLog.Kind.ACTION, "fall save: " + saveName(c.method()), String.format(java.util.Locale.ROOT,
				"fall=%.1f, vy=%.2f; %s; expected damage %s -> %d", s.fallDistance(), s.velocity().y(), c.reason(),
				c.expectedDamage() < 0 ? "void" : Integer.toString(c.expectedDamage()), c.damageAfter()), Double.NaN);
	}

	/** Blocks that do something when clicked: sneak so the click places instead (as players do). */
	static boolean clickable(String id) {
		return id.contains("chest") || id.contains("barrel") || id.contains("shulker") || id.contains("furnace")
				|| id.contains("smoker") || id.contains("table") || id.contains("door") || id.contains("gate")
				|| id.contains("button") || id.contains("lever") || id.contains("anvil") || id.contains("hopper")
				|| id.contains("dispenser") || id.contains("dropper") || id.endsWith("_bed") || id.contains("crafter")
				|| id.contains("respawn_anchor") || id.contains("stonecutter") || id.contains("loom") || id.contains("grindstone")
				|| id.contains("lectern") || id.contains("note_block") || id.contains("repeater") || id.contains("comparator")
				|| id.contains("bell") || id.contains("cake") || id.contains("beacon") || id.contains("brewing");
	}

	private Object[] saveRecover(Snapshot snap, FallSave.Choice c, ControlIntent.Builder b) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		startSave(s, c);
		b.sprint = false;
		double ground = w.groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 40);
		double h = Double.isNaN(ground) ? Double.NaN : s.pos().y() - ground;
		int x = (int) Math.floor(s.pos().x()), z = (int) Math.floor(s.pos().z());
		int gy = Double.isNaN(ground) ? 0 : (int) Math.floor(ground + 1e-6);
		Set<ItemRole> held = ItemClassifier.roles(s.mainHand());
		switch (c.method()) {
			case LANDING_BLOCK -> {
				// Like the cobweb clutch: look straight down and place the block on top of the ground block, in the
				// air cell the fall ends in.
				b.rotation = new Rotation(s.yaw(), 90.0);
				String id = hotbarLandingBlock(s);
				BlockTraits support = w.traitsAt(x, gy - 1, z);
				BlockTraits cell = w.traitsAt(x, gy, z);
				boolean slime = id != null && FallSave.landingBlockFactor(id) == 0 && !"minecraft:powder_snow_bucket".equals(id);
				// Sneaking on a slime block cancels its bounce (full damage), so only sneak while the support could
				// open a screen, and never once the block is there.
				b.sneak = clickable(support.id()) && !(id != null && cell.id().equals(id));
				if (slime && cell.id().equals(id)) b.sneak = false;
				if (!Double.isNaN(ground) && s.eye().y() - ground <= FallSave.USE_RANGE && s.pitch() > 75
						&& held.contains(ItemRole.LANDING_BLOCK) && cell.replaceable()) {
					b.useOnBlock = new Pos(x, gy - 1, z);
					b.useOnFace = 1;
				}
				b.label("recover: landing block");
				return new Object[] {null, ItemRole.LANDING_BLOCK};
			}
			case LADDER -> {
				// Look straight down and click the top face of the floor under the landing cell, like the cobweb
				// clutch: LadderBlock.getStateForPlacement tries the horizontal directions (nearest to the view first)
				// and hangs the ladder on the first sturdy wall, so it goes in the landing cell. Aiming at the wall
				// face itself needs sub-degree precision at that grazing angle (game test 19c: missed, 11 damage).
				// The save works when the last tick before landing starts inside that cell (see ladderCellY).
				int[] spot = Double.isNaN(ground) ? null : FallSave.ladderSpot(w, s.pos(), gy);
				b.rotation = new Rotation(s.yaw(), 90.0);
				b.sneak = true; // the floor block may be clickable
				BlockTraits cell = w.traitsAt(x, gy, z);
				if (spot != null && held.contains(ItemRole.LADDER) && s.eye().y() - ground <= FallSave.USE_RANGE
						&& s.pitch() > 75 && cell.replaceable() && !cell.climbable()) {
					b.useOnBlock = new Pos(x, gy - 1, z);
					b.useOnFace = 1;
				}
				b.label("recover: ladder");
				return new Object[] {null, ItemRole.LADDER};
			}
			case BOAT -> {
				// Look down; place the boat on the ground once it is in reach (BoatItem.use ray-casts from the view),
				// then right-click it to board before landing (riding resets the fall distance). Mounting fails
				// while sneaking.
				b.rotation = new Rotation(s.yaw(), 90.0);
				b.sneak = false;
				b.useOnEntity = true;
				if (!Double.isNaN(ground) && s.eye().y() - ground <= FallSave.BOAT_RANGE && s.pitch() > 75
						&& held.contains(ItemRole.BOAT) && !saveUsed) {
					b.useOnce = true;
					saveUsed = true;
				}
				b.label("recover: boat");
				return new Object[] {null, saveUsed ? null : ItemRole.BOAT};
			}
			case ELYTRA -> {
				if (!s.gliding()) {
					// Gliding starts on a fresh jump press in the air: press on alternate ticks.
					b.jump = (tick & 1) == 0;
					b.rotation = new Rotation(s.yaw(), 10.0);
					b.label("recover: elytra (open)");
					return new Object[] {null, null};
				}
				Pos land = Double.isNaN(ground) ? EdgeClutch.nearestLand(w, s, 32) : null;
				double yaw = s.yaw();
				if (land != null) yaw = Angles.yawTo(s.eye(), new Vec3d(land.x() + 0.5, land.y() + 1, land.z() + 0.5));
				// Near the ground glide flat (vertical speed above -0.5 keeps the fall distance at 1); higher up keep
				// a gentle dive for speed.
				double pitch = Double.isNaN(h) ? 5.0 : h < 8 ? 0.0 : 20.0;
				ItemRole hold = null;
				if (Double.isNaN(h) && inHotbar(s, ItemRole.FIREWORK_ROCKET) && tick - saveFireworkTick > 30) {
					pitch = -15.0;
					hold = ItemRole.FIREWORK_ROCKET;
					if (held.contains(ItemRole.FIREWORK_ROCKET) && Math.abs(s.pitch() - pitch) < 10) {
						b.useOnce = true;
						saveFireworkTick = tick;
					}
				}
				b.rotation = new Rotation(yaw, pitch);
				b.label("recover: elytra glide");
				return new Object[] {null, hold};
			}
			case WIND_CHARGE -> {
				// Throw when a charge at the current pitch explodes on the ground before we land; aim for the pitch
				// that works on the next tick (straight down when none does yet).
				double vy = s.velocity().y();
				double next = Double.isNaN(h) ? Double.NaN
						: FallSave.windChargePitch(h + vy, (vy - EdgeClutch.GRAVITY) * EdgeClutch.DRAG_Y);
				b.rotation = new Rotation(s.yaw(), Double.isNaN(next) ? 90.0 : next);
				this.aim.setGainForNextStep(EDGE_AIM_GAIN);
				if (!Double.isNaN(h) && held.contains(ItemRole.WIND_CHARGE) && FallSave.windChargeHits(h, vy, s.pitch())) {
					b.useOnce = true;
				}
				b.label("recover: wind charge");
				return new Object[] {null, ItemRole.WIND_CHARGE};
			}
			case PEARL_DOWN -> {
				b.rotation = new Rotation(s.yaw(), 90.0);
				if (s.pitch() > 80 && held.contains(ItemRole.ENDER_PEARL)) b.useOnce = true;
				b.label("recover: pearl down");
				return new Object[] {null, ItemRole.ENDER_PEARL};
			}
			case PEARL_TO_LAND -> {
				FallSave.PearlShot shot = savePearlShot;
				if (shot != null) {
					b.rotation = new Rotation(shot.yaw(), shot.pitch());
					this.aim.setGainForNextStep(EDGE_AIM_GAIN);
					// A steep lob spends 40+ ticks in the air: 1 degree moves its landing by about a block.
					double tol = shot.pitch() < -60 ? 1.0 : 3.0;
					if (held.contains(ItemRole.ENDER_PEARL) && Math.abs(Angles.wrap(s.yaw() - shot.yaw())) < tol
							&& Math.abs(s.pitch() - shot.pitch()) < tol) {
						b.useOnce = true;
					}
				}
				b.label("recover: pearl to land");
				return new Object[] {null, ItemRole.ENDER_PEARL};
			}
			default -> {
				return new Object[] {null, null};
			}
		}
	}

	private Object[] recover(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		FallClutch.Choice clutch = fallClutch(snap);
		if (clutch.method() == FallClutch.Method.COBWEB) {
			double ground = w.groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 40);
			b.rotation = new Rotation(s.yaw(), 90.0);
			// Looking straight down, the crosshair is on the top face of the block below; placing the web on it puts
			// the web in the air cell the fall ends in. ActionApplier only uses the item if the crosshair really is on
			// that block; the outcome is checked when the fall ends (in a web or not, see tick()).
			if (!Double.isNaN(ground) && s.eye().y() - ground <= FallClutch.USE_RANGE && s.pitch() > 75
					&& ItemClassifier.roles(s.mainHand()).contains(ItemRole.COBWEB)) {
				// Repeating the use each tick is harmless: once the web exists, the crosshair is on the web, not on
				// the support block, so ActionApplier skips the use.
				Pos support = new Pos((int) Math.floor(s.pos().x()), (int) Math.floor(ground) - 1, (int) Math.floor(s.pos().z()));
				b.useOnBlock = support;
				b.useOnFace = 1;
				b.sneak = true; // do not open a clicked container
				if (!placedClutchWeb) {
					placedClutchWeb = true;
					webClutches++;
					log.add(tick, DecisionLog.Kind.ACTION, "cobweb clutch", String.format(java.util.Locale.ROOT,
							"fall=%.1f, %.1f above ground, ~%d damage avoided (%s)", s.fallDistance(), s.pos().y() - ground,
							clutch.expectedDamage(), clutch.reason()), Double.NaN);
				}
			}
			b.label("recover: cobweb clutch");
			return new Object[] {null, ItemRole.COBWEB};
		}
		if (clutch.method() == FallClutch.Method.WATER) {
			double ground = w.groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 40);
			b.rotation = new Rotation(s.yaw(), 90.0);
			// The bucket raycasts from the eye with the block-interaction range (4.5 in vanilla): use it once the
			// ground is inside that range, and keep trying each tick until the bucket is emptied (landing ends it).
			if (!Double.isNaN(ground) && s.eye().y() - ground <= 4.3 && s.pitch() > 75
					&& ItemClassifier.roles(s.mainHand()).contains(ItemRole.WATER_BUCKET)) {
				b.useOnce = true;
				if (!placedClutchWater) {
					placedClutchWater = true;
					// Expected where the bucket ray meets the ground; verified (and later picked up) via PlacedSources.
					Pos cell = new Pos((int) Math.floor(s.pos().x()), (int) Math.floor(ground), (int) Math.floor(s.pos().z()));
					sources.expect(PlacedSources.Kind.WATER, cell, "fall clutch", tick, 400,
							PlacementTactics.counts(s)[PlacedSources.Kind.WATER.ordinal()]);
					log.add(tick, DecisionLog.Kind.ACTION, "water bucket clutch",
							String.format("fall=%.1f, %.1f above ground", s.fallDistance(), s.pos().y() - ground), Double.NaN);
				}
			}
			b.label("recover: water clutch");
			return new Object[] {null, ItemRole.WATER_BUCKET};
		}
		EdgeClutch.Plan edge = edgeClutch(snap);
		if (edge.kind() != EdgeClutch.Kind.NONE) return edgeRecover(snap, edge, b);
		KnockbackCancel.Plan kb = kbCancel(snap);
		if (kb != null) return kbRecover(snap, kb, b);
		FallSave.Choice save = fallSave(snap);
		if (save.method() != FallSave.Method.NONE) return saveRecover(snap, save, b);
		// (Picking the clutch water back up is handled by the verified recovery reflex, see PlacementTactics.)
		// Cobweb, when the water reflex did not run (see reflexPlan): ranked fallbacks with a logged reason.
		if (s.inWeb()) {
			Object[] r = webFallback(snap, t, b);
			if (r != null) return r;
		}
		// Leave lava/fire/damaging blocks: walk to the nearest safe standing spot.
		Pos start = Pos.of(s.pos());
		AStarPathfinder pf = new AStarPathfinder(Math.min(1500, config.pathNodeBudget), 3, 3, 0.6);
		AStarPathfinder.Result r = pf.find(w, start, new AStarPathfinder.Goal() {
			@Override
			public boolean isGoal(Pos p) {
				return !p.equals(start) && w.hazardCost(p.x(), p.y(), p.z()) == 0
						&& !w.traitsAt(p.x(), p.y() - 1, p.z()).hazardous();
			}

			@Override
			public double heuristic(Pos p) {
				return 0;
			}
		});
		Vec3d dir;
		if (r.found() && r.path().size() > 1) {
			Pos next = r.path().get(1);
			dir = new Vec3d(next.x() + 0.5, next.y(), next.z() + 0.5).sub(s.pos()).horizontal().normalize();
		} else {
			dir = Angles.direction(s.yaw(), 0); // keep going forward and up
		}
		Movement.steer(b, s.yaw(), dir);
		b.jump = s.inLava() || s.inWater() || (s.horizontalCollision() && s.onGround());
		b.sprint = false;
		b.label("recover: leave hazard");
		return new Object[] {s.eye().add(dir.scale(4)), null};
	}

	// ------------------------------------------------------------------ inventory needs

	private InventoryPlanner.Needs needs(SelfView s, ItemRole hold, EntityView t) {
		ItemRole offhand = null;
		boolean wantTotem = switch (config.totemPolicy) {
			case ALWAYS_OFFHAND -> true;
			case WHEN_LOW -> s.healthFraction() < config.healThreshold || kit == KitMode.CRYSTAL || kit == KitMode.ANCHOR
					|| riskPrepare();
			case NEVER -> false;
		};
		if (wantTotem && hasRole(s, ItemRole.TOTEM)) offhand = ItemRole.TOTEM;
		else if ((kit == KitMode.AXE_SHIELD || kit == KitMode.SWORD || kit == KitMode.MIXED) && hasRole(s, ItemRole.SHIELD))
			offhand = ItemRole.SHIELD;
		List<ItemRole> prio = new ArrayList<>();
		prio.add(ItemRole.MELEE);
		switch (kit) {
			case AXE_SHIELD -> prio.add(ItemRole.AXE);
			case MACE -> {
				prio.add(ItemRole.MACE);
				prio.add(ItemRole.WIND_CHARGE);
			}
			case CRYSTAL -> {
				prio.add(ItemRole.END_CRYSTAL);
				prio.add(ItemRole.OBSIDIAN);
			}
			case ANCHOR -> {
				prio.add(ItemRole.RESPAWN_ANCHOR);
				prio.add(ItemRole.GLOWSTONE);
			}
			case RANGED, MIXED -> prio.add(ItemRole.BOW);
			case POTION -> prio.add(ItemRole.SPLASH_HEAL_POTION);
			default -> {
			}
		}
		prio.add(ItemRole.GOLDEN_APPLE);
		prio.add(ItemRole.FOOD);
		if (config.allowPearls) prio.add(ItemRole.ENDER_PEARL);
		if (config.allowWater) prio.add(ItemRole.WATER_BUCKET);
		if (config.allowPotions) prio.add(ItemRole.SPLASH_HEAL_POTION);
		boolean blocking = t != null && t.blocking() && shield != null && shield.wantAxe();
		// A confidently habitual shielder (pessimistic end of the estimate >= 50 %): keep the axe ready nearby.
		if (t != null && t.pos().distanceTo(s.pos()) < 6 && opponent.entityId() == t.id()
				&& opponent.shieldRate().confidentlyAbove(0.5) && hasRole(s, ItemRole.AXE)) blocking = true;
		if (config.allowLava) prio.add(ItemRole.LAVA_BUCKET);
		if (config.allowWebs) prio.add(ItemRole.COBWEB);
		if (config.recoverBuckets && (config.allowWater || config.allowLava)) prio.add(ItemRole.EMPTY_BUCKET);
		// Sorting into the layout only when nobody is close (never mid-fight).
		boolean safe = t == null || t.pos().distanceTo(s.pos()) > 12;
		return new InventoryPlanner.Needs(offhand, prio, true, hold, blocking, config.minAttackCharge,
				HotbarLayout.parse(config.hotbarLayout), config.sortHotbar && safe);
	}

	/** Roles available anywhere in the inventory (for the HUD). */
	public static Set<ItemRole> availableRoles(SelfView s) {
		java.util.EnumSet<ItemRole> set = java.util.EnumSet.noneOf(ItemRole.class);
		for (int i = 0; i <= 40; i++) {
			ItemDescriptor d = s.slot(i);
			set.addAll(ItemClassifier.roles(d));
		}
		return set;
	}
}
