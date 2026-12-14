package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.aim.AimController;
import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.Ballistics;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.config.AgentConfig.KitMode;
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
	private int critPhase; // 0 none, 1 stop sprint, 2 jump issued, 3 airborne waiting
	private long critStarted;

	// Item use state
	private ItemRole using;
	private long useStarted;
	private boolean sawUsing;
	private long lastUseOnceTick = Long.MIN_VALUE / 2;
	private boolean placedClutchWater;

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

	public void start(long tick, long seed) {
		config.validate();
		this.rnd = new SeededRandom(seed);
		this.aim = new AimController(aimSettings(), rnd);
		this.planner = new UtilityPlanner(rnd, config.mistakeChance);
		this.inventory = new InventoryExecutor(rnd);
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
		log.add(tick, DecisionLog.Kind.SAFETY, "stopped: " + reason);
	}

	private void resetTransient(long tick) {
		this.tick = tick;
		targetId = -1;
		tracker = null;
		targetLostSince = -1;
		follower.clear();
		critPhase = 0;
		wtapTicks = 0;
		using = null;
		sawUsing = false;
		placedClutchWater = false;
		if (aim != null) aim.reset();
		if (planner != null) planner.reset(tick);
		if (inventory != null) inventory.reset();
	}

	private AimController.Settings aimSettings() {
		return new AimController.Settings(config.aimMaxSpeed, config.aimMaxAccel, config.aimGain, config.aimNoise, 0.15,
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

	// ------------------------------------------------------------------ main tick

	public ControlIntent tick(Snapshot snap) {
		this.tick = snap.tick();
		if (state != State.RUNNING) return ControlIntent.NEUTRAL;
		SelfView self = snap.self();

		// Lifecycle safety.
		if (self.spectator()) {
			pause(tick, "spectator mode");
			return ControlIntent.NEUTRAL;
		}
		if (self.health() <= 0) {
			if (config.stopOnDeath) {
				stop(tick, "died");
				return ControlIntent.NEUTRAL;
			}
			ControlIntent.Builder b = ControlIntent.builder().label("dead");
			b.respawn = config.autoRespawn;
			resetTransient(tick);
			return b.build();
		}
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

		kit = config.kitMode == KitMode.AUTO ? KitDetector.detect(self, config.allowExplosives) : config.kitMode;

		// Situation and goal.
		Situation sit = situation(snap, target);
		lastSituation = sit;
		double progress = target == null ? 0 : -target.pos().distanceTo(self.pos());
		if (planner.current() == Goal.HEAL || planner.current() == Goal.RECOVER) progress = self.effectiveHealth() * 2;
		if (planner.current() == Goal.ESCAPE && target != null) progress = target.pos().distanceTo(self.pos());
		Goal g = planner.decide(tick, sit, progress);
		if (g != lastGoal) {
			goalSwitches++;
			log.add(tick, DecisionLog.Kind.GOAL, "goal " + lastGoal + " -> " + g, planner.lastReason(),
					planner.lastScores().getOrDefault(g, Double.NaN));
			lastGoal = g;
			if (using != null && g != Goal.HEAL && g != Goal.DEFEND) using = null;
			critPhase = 0;
		}

		// Tactics.
		ControlIntent.Builder b = ControlIntent.builder();
		Vec3d aimPoint = null;
		ItemRole hold = null;
		switch (g) {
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
				Object[] r = recover(snap, b);
				aimPoint = (Vec3d) r[0];
				hold = (ItemRole) r[1];
			}
			case IDLE -> b.label("no target");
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
		}
		// Only act with the item we intended: if the needed item is not in hand yet, do not use/attack with another.
		if (hold != null && !ItemClassifier.roles(self.mainHand()).contains(hold) && hold != ItemRole.SHIELD
				&& hold != ItemRole.TOTEM) {
			b.holdUse = false;
			b.useOnce = false;
			b.useOnBlock = null;
			if (hold != ItemRole.MELEE && hold != ItemRole.SWORD && hold != ItemRole.AXE && hold != ItemRole.MACE) {
				b.attackEntity = -1;
			}
		}

		// Aim smoothing.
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
			Rotation r = b.rotation != null ? b.rotation : new Rotation(self.yaw(), self.pitch());
			if (victim == null || victim.box().inflate(0.05).rayIntersect(self.eye(), Angles.direction(r.yaw(), r.pitch()),
					self.entityReach()) < 0) {
				b.attackEntity = -1;
			} else if (tick - lastAttackTick < Math.ceil(20.0 / config.maxAttacksPerSecond)) {
				b.attackEntity = -1;
			} else {
				lastAttackTick = tick;
				attacksIssued++;
				if (self.sprinting() && config.useSprintHits) wtapTicks = rnd.rangeInt(1, 3);
				if (critPhase != 0) critPhase = 0;
			}
		}
		if (b.useOnce || b.useOnBlock != null) lastUseOnceTick = tick;

		ControlIntent out = b.build();
		lastLabel = out.label();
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
		boolean hazard = s.inLava() || feetHazard(snap) || (s.inWeb() && hasTarget);
		boolean fall = !s.onGround() && s.fallDistance() > 5 && s.velocity().y() < -0.6
				&& !s.inWater() && !s.gliding() && (config.allowWater && hasRole(s, ItemRole.WATER_BUCKET));
		boolean ranged = (hasRole(s, ItemRole.BOW) || hasRole(s, ItemRole.CROSSBOW)) && hasRole(s, ItemRole.ARROW);
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		boolean ready = strength >= config.minAttackCharge;
		boolean blocking = hasTarget && t.blocking();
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
		return new Situation(hasTarget, dist, visible, s.entityReach(), hp, hasTarget ? Math.min(1, t.healthFraction()) : 0,
				canHeal, healReady, hazard, s.inLava() || feetHazard(snap), fall, s.food() <= 6, ranged, ready,
				s.hurtTime() > 0, blocking, breaker, shield, attacking, enemies, invWork, true, config.retreatThreshold,
				config.healThreshold, aggression);
	}

	private static boolean feetHazard(Snapshot snap) {
		SelfView s = snap.self();
		Pos p = Pos.of(s.pos());
		BlockTraits t = snap.world().traitsAt(p.x(), p.y(), p.z());
		BlockTraits below = snap.world().traitsAt(p.x(), p.y() - 1, p.z());
		return t.lava() || t.fire() || (t.damagePerTick() >= 1.0) || (below.damagePerTick() >= 1.0 && s.onGround()
				&& !s.sneaking());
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

	private ItemRole bestMeleeRole(SelfView s) {
		if (kit == KitMode.MACE && hasRole(s, ItemRole.MACE)) return ItemRole.MACE;
		if (kit == KitMode.AXE_SHIELD && hasRole(s, ItemRole.AXE)) return ItemRole.AXE;
		return ItemRole.MELEE;
	}

	/** Point on the target to aim at: inside the hitbox, biased toward the upper body, with prediction lead. */
	private Vec3d hitboxAimPoint(SelfView s, EntityView t) {
		Vec3d lead = tracker != null && tracker.predict(1) != null ? tracker.predict(1).sub(t.pos()) : Vec3d.ZERO;
		Box b = t.box().move(lead);
		double w = (b.maxX() - b.minX());
		Box inner = new Box(b.minX() + w * 0.2, b.minY() + (b.maxY() - b.minY()) * 0.45, b.minZ() + w * 0.2,
				b.maxX() - w * 0.2, b.maxY() - 0.15, b.maxZ() - w * 0.2);
		return inner.closestPoint(s.eye());
	}

	private Object[] engage(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return new Object[] {null, null};
		// Explosive kits get first chance when allowed.
		if (config.allowExplosives && (kit == KitMode.CRYSTAL || kit == KitMode.ANCHOR)) {
			Object[] r = explosive(snap, t, b);
			if (r != null) return r;
		}
		ItemRole weapon = bestMeleeRole(s);
		Vec3d aimPoint = hitboxAimPoint(s, t);
		double dist = t.box().distanceTo(s.eye());
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		int readyIn = Math.max(0, MeleeRules.ticksUntilStrength(config.minAttackCharge, s.attackSpeed()) - s.attackTicker());
		boolean ready = strength >= config.minAttackCharge;
		double reach = s.entityReach();

		// Spacing: close in when our hit is (nearly) ready, hover just outside reach otherwise.
		double desired = readyIn <= 3 ? reach - 0.5 : reach + 0.3;
		Vec3d toTarget = t.pos().sub(s.pos()).horizontal().normalize();
		Vec3d move = Vec3d.ZERO;
		if (dist > desired + 0.25) move = toTarget;
		else if (dist < desired - 0.7) move = toTarget.scale(-1);

		// Strafing around the opponent.
		if (config.useStrafing) {
			if (tick >= strafeUntil || s.horizontalCollision()) {
				strafeDir = rnd.chance(0.5) ? 1 : -1;
				strafeUntil = tick + rnd.rangeInt(8, 25);
			}
			Vec3d side = new Vec3d(-toTarget.z(), 0, toTarget.x()).scale(strafeDir);
			move = move.add(side.scale(0.8));
		}
		Movement.steer(b, s.yaw(), move);
		b.sprint = b.forward && config.useSprintHits && dist > 1.2 && s.food() > 6;

		// W-tap: release forward briefly after a sprint hit to re-arm sprint knockback.
		if (wtapTicks > 0) {
			wtapTicks--;
			b.forward = false;
			b.sprint = false;
		}

		// Critical hits: stop sprinting, jump, strike while falling.
		boolean maceSmash = weapon == ItemRole.MACE && s.fallDistance() > MeleeRules.MACE_SMASH_MIN_FALL;
		if (config.useCrits && weapon != ItemRole.MACE && !s.inWater() && !s.onClimbable() && !s.inWeb()
				&& !s.hasEffect("minecraft:blindness")) {
			switch (critPhase) {
				case 0 -> {
					if (s.onGround() && readyIn <= 6 && readyIn >= 2 && dist <= reach + 0.6) {
						critPhase = s.sprinting() ? 1 : 2;
						critStarted = tick;
						if (critPhase == 2) b.jump = true;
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
		boolean waitForCrit = critPhase != 0 && !critWindow;
		// Do not waste a charged hit into invulnerability frames.
		boolean targetInvulnerable = t.hurtTime() > 2;
		if (ready && dist <= reach && !waitForCrit && !targetInvulnerable) {
			b.attackEntity = t.id();
		}
		if (maceSmash && dist <= reach) b.attackEntity = t.id();

		// Mace kit: launch with a wind charge when close and on the ground.
		if (kit == KitMode.MACE && s.onGround() && dist < 3.0 && hasRole(s, ItemRole.WIND_CHARGE)
				&& s.cooldown("minecraft:wind_charge") <= 0 && rnd.chance(0.15) && tick - lastUseOnceTick > 30) {
			b.rotation = new Rotation(s.yaw(), 89.0);
			b.useOnce = true;
			b.jump = true;
			b.label("wind-charge launch");
			return new Object[] {null, ItemRole.WIND_CHARGE};
		}
		b.label(String.format("engage %s (%.1fm, charge %.0f%%%s)", t.name(), dist, strength * 100,
				critWindow ? ", crit" : ""));
		return new Object[] {aimPoint, weapon};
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

	private Object[] chase(Snapshot snap, EntityView t, ControlIntent.Builder b) {
		SelfView s = snap.self();
		if (t == null) return new Object[] {null, null};
		double dist = t.pos().distanceTo(s.pos());
		boolean visible = snap.world().lineOfSight(s.eye(), t.eye());

		// Ranged option at medium range.
		boolean rangedKit = kit == KitMode.RANGED || kit == KitMode.MIXED;
		if (rangedKit && visible && dist >= 10 && dist <= 45 && hasRole(s, ItemRole.ARROW)
				&& (hasRole(s, ItemRole.BOW) || hasRole(s, ItemRole.CROSSBOW))) {
			return ranged(snap, t, b);
		}
		using = null;

		Pos goal = Pos.of(t.pos());
		boolean direct = visible && dist < 8 && Math.abs(t.pos().y() - s.pos().y()) < 1.5;
		Vec3d dir;
		boolean jump = false;
		if (direct) {
			follower.clear();
			dir = t.pos().sub(s.pos()).horizontal().normalize();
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
			dir = st.finished() ? t.pos().sub(s.pos()).horizontal().normalize() : st.direction();
			jump = st.jump();
		}
		Movement.steer(b, s.yaw(), dir);
		b.jump = jump;
		b.sprint = b.forward && s.food() > 6;
		b.label(String.format("chase %s (%.1fm%s)", t.name(), dist, follower.hasPath() ? ", path" : ""));
		// Look where we go when the target is not visible; otherwise watch the target.
		Vec3d look = visible ? t.eye() : s.eye().add(dir.scale(5));
		return new Object[] {look, bestMeleeRole(s)};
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
		Vec3d p = snap.self().pos().add(h.normalize().scale(1.0));
		Pos q = Pos.of(p);
		WorldView w = snap.world();
		if (!w.isLoaded(q.x(), q.z())) return false;
		BlockTraits t = w.traitsAt(q.x(), q.y(), q.z());
		if (t.hazardous()) return false;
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
		// Keep distance while healing.
		if (t != null) {
			Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
			if (t.pos().distanceTo(s.pos()) < 8 && safeStep(snap, away)) Movement.steer(b, s.yaw(), away);
			b.jump = s.horizontalCollision() && s.onGround();
		}
		if (splash) {
			if (inHand && tick - lastUseOnceTick > 12) {
				b.rotation = new Rotation(s.yaw(), 88.0);
				if (Math.abs(s.pitch() - 88.0) < 6) {
					b.useOnce = true;
					log.add(tick, DecisionLog.Kind.ACTION, "throw splash healing potion",
							String.format("hp=%.1f", s.effectiveHealth()), Double.NaN);
				}
			} else if (inHand) {
				b.rotation = new Rotation(s.yaw(), 88.0);
			}
			b.label("heal: splash potion");
			return new Object[] {null, item};
		}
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
			log.add(tick, DecisionLog.Kind.OUTCOME, "consumed " + item, String.format("hp=%.1f food=%d", s.effectiveHealth(),
					s.food()), Double.NaN);
		} else {
			b.holdUse = inHand;
		}
		b.sprint = false;
		b.label("heal: " + item.name().toLowerCase());
		return new Object[] {t == null ? null : t.eye(), item};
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
		if (config.allowPearls && hasRole(s, ItemRole.ENDER_PEARL) && s.cooldown("minecraft:ender_pearl") <= 0
				&& t.pos().distanceTo(s.pos()) < 6 && tick - lastUseOnceTick > 40) {
			Vec3d away = s.pos().sub(t.pos()).horizontal().normalize();
			double yaw = Math.toDegrees(Math.atan2(-away.x(), away.z()));
			Pos landing = Pos.of(s.pos().add(away.scale(18)));
			double ground = snap.world().groundBelow(landing.x() + 0.5, s.pos().y() + 6, landing.z() + 0.5, 16);
			BlockTraits lt = Double.isNaN(ground) ? BlockTraits.AIR
					: snap.world().traitsAt(landing.x(), (int) Math.floor(ground) - 1, landing.z());
			if (!Double.isNaN(ground) && !lt.hazardous() && s.pos().y() - ground < 6) {
				b.rotation = new Rotation(yaw, -25.0);
				if (Math.abs(Angles.wrap(yaw - s.yaw())) < 8 && Math.abs(s.pitch() + 25) < 6) {
					b.useOnce = true;
					log.add(tick, DecisionLog.Kind.ACTION, "pearl away from threat", "landing≈" + landing, Double.NaN);
				}
				b.label("escape: pearl");
				return new Object[] {null, ItemRole.ENDER_PEARL};
			}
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
		double strength = MeleeRules.strength(s.attackTicker(), s.attackSpeed());
		if (axe && strength >= config.minAttackCharge && dist <= s.entityReach()) b.attackEntity = t.id();
		b.label("counter: axe vs shield");
		return aimPoint;
	}

	private Object[] recover(Snapshot snap, ControlIntent.Builder b) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		// Water-bucket clutch.
		if (!s.onGround() && s.fallDistance() > 5 && config.allowWater && hasRole(s, ItemRole.WATER_BUCKET)) {
			double ground = w.groundBelow(s.pos().x(), s.pos().y(), s.pos().z(), 40);
			b.rotation = new Rotation(s.yaw(), 90.0);
			if (!Double.isNaN(ground) && s.pos().y() - ground < 3.5 && s.pitch() > 75
					&& ItemClassifier.roles(s.mainHand()).contains(ItemRole.WATER_BUCKET)) {
				b.useOnce = true;
				placedClutchWater = true;
				log.add(tick, DecisionLog.Kind.ACTION, "water bucket clutch", String.format("fall=%.1f", s.fallDistance()),
						Double.NaN);
			}
			b.label("recover: water clutch");
			return new Object[] {null, ItemRole.WATER_BUCKET};
		}
		if (placedClutchWater && s.onGround() && hasRole(s, ItemRole.EMPTY_BUCKET)) {
			b.rotation = new Rotation(s.yaw(), 90.0);
			if (s.pitch() > 75 && ItemClassifier.roles(s.mainHand()).contains(ItemRole.EMPTY_BUCKET)
					&& tick - lastUseOnceTick > 4) {
				b.useOnce = true;
				placedClutchWater = false;
			}
			b.label("recover: pick up water");
			return new Object[] {null, ItemRole.EMPTY_BUCKET};
		}
		// Cobweb: cut it with a sword if allowed, otherwise walk out.
		if (s.inWeb()) {
			Pos feet = Pos.of(s.pos());
			Pos web = w.traitsAt(feet.x(), feet.y(), feet.z()).id().equals("minecraft:cobweb") ? feet : feet.offset(0, 1, 0);
			if (config.allowBlockBreaking && hasRole(s, ItemRole.SWORD)) {
				b.attackBlock = web;
				b.label("recover: cut cobweb");
				return new Object[] {new Vec3d(web.x() + 0.5, web.y() + 0.5, web.z() + 0.5), ItemRole.SWORD};
			}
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
			case WHEN_LOW -> s.healthFraction() < config.healThreshold || kit == KitMode.CRYSTAL || kit == KitMode.ANCHOR;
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
		boolean blocking = t != null && t.blocking();
		return new InventoryPlanner.Needs(offhand, prio, true, hold, blocking, config.minAttackCharge);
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
