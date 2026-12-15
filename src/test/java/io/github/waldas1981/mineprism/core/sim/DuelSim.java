package io.github.waldas1981.mineprism.core.sim;

import io.github.waldas1981.mineprism.core.Fixtures;
import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.Movement;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.diag.LatencyProfiler;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A closed-loop 1v1 duel simulator for the decision core. It is <b>not Minecraft</b>: it is a deliberately small
 * model (flat arena at y = 64, no block collisions except cobwebs) that reuses the 26.3 numbers verified in the
 * API probes: ground/air acceleration and drag, jump 0.42 (+0.2 sprint boost), gravity, attack-strength scaling,
 * crits, sprint knockback (+0.5, attacker x0.6), knockback, the 10-tick reduced-damage window, armour, shields
 * (90 deg, axe disables for 5 s), cobwebs (x0.25 / x0.05), water flow washing webs (5 ticks per block), lava
 * (4 damage per hit window), golden apples (32 ticks, Absorption + Regeneration II) and Instant Health II splash.
 * It lets the real {@link Agent} play repeatable matches against scripted opponents so trigger rates, completion
 * and outcomes can be compared before and after a change. Results say how the agent does <i>in this model</i>.
 */
public final class DuelSim {
	public enum Style {
		/** Sprints in, hits at full charge, W-taps, sometimes crits. */
		RUSHER,
		/** Raises a shield when we are charged and close, drops it to hit when its own charge is ready. */
		SHIELDER,
		/** Spaces at 3.3-3.8 blocks while charging, steps in to hit, strafes. */
		KITER,
		/** Rusher that places cobwebs at our feet and pours lava next to us when it can. */
		WEBBER,
		/** Aggressive sprint hits with extra knockback (Knockback I sword), keeps us comboed. */
		COMBOER,
		/** Retreats and eats golden apples when low. */
		HEALER,
		// ---- Opening-matrix opponents (not part of the baseline matrix, see BASELINE) ----
		/** Holds the shield up while its own weapon recharges within 4.5 blocks; drops it to hit when charged. */
		BLOCKER,
		/** Rusher that often swings as soon as it is charged, even up to 1.2 blocks out of reach (whiffs). */
		SPAMMER,
		/** Rusher that throws an ender pearl away from us when low (3 pearls, 20 t cooldown); ballistic flight. */
		PEARLER,
		/** Rusher that heals with potions when low: alternates drinking Instant Health II (32 t, retreating; interrupted when hit) and splashing at its feet. */
		POTTER,
		/** Rusher with a totem visibly in its off hand (2 totems); re-equips the second one 10 t after a pop. */
		TOTEMER;

		/** The original six styles; the 192-match baseline table uses only these so it stays comparable. */
		public static final java.util.List<Style> BASELINE = java.util.List.of(RUSHER, SHIELDER, KITER, WEBBER, COMBOER, HEALER);
		/** Styles built to exercise openings that the baseline opponents never offer (#56, #59, #63, #64, #65, #69). */
		public static final java.util.List<Style> OPENINGS = java.util.List.of(BLOCKER, SPAMMER, PEARLER, POTTER, TOTEMER);
	}

	/** Drinkable Instant Health II potion (the opponent's, visible in its main hand while drinking). */
	static final ItemDescriptor DRINK_HEAL = ItemDescriptor.builder("minecraft:potion").count(1, 1).consumable()
			.effects(new ItemDescriptor.Effect("minecraft:instant_health", 1, 1)).build();

	public enum Kit {
		/** Sword, shield, gapples, food. */
		SWORD,
		/** Sword, axe, shield, water bucket, webs, splash heals, gapples, pearls, empty bucket. */
		UTILITY
	}

	public enum Outcome {
		WIN, LOSS, DRAW
	}

	/** Result of one match. */
	public static final class Result {
		public Outcome outcome;
		public int ticks;
		public double damageDealt, damageTaken, healed;
		public int hitsLanded, hitsTaken, swings, failures;
		public final Map<String, Integer> activations = new TreeMap<>();
		public final Map<String, Integer> outcomes = new TreeMap<>();
		/** Opening episodes per tactic: detected / acted / confirmed (see OpeningStats). */
		public final Map<String, Integer> openings = new TreeMap<>();
		public final LatencyProfiler latency = new LatencyProfiler(4000, 2_000_000);
		public String lastLabels = "";
	}

	static final double REACH = 3.0;
	static final int GROUND_Y = 64;

	/** A body in the simulation (us or the opponent). */
	static final class Body {
		Vec3d pos, vel = Vec3d.ZERO;
		double yaw, pitch;
		boolean onGround = true, sprinting, blocking, usingItem;
		double health = 20, absorption, armor, toughness;
		int hurtTime, damageCooldown;
		double lastHurt;
		int ticker = 100;
		double fallDistance;
		int regenTicks, fireTicks;
		long shieldDisabledUntil = Long.MIN_VALUE;
		int blockingFor;

		Body(Vec3d p) {
			pos = p;
		}

		Box box() {
			return Box.ofCenterFeet(pos, 0.6, 1.8);
		}

		Vec3d eye() {
			return pos.add(0, 1.62, 0);
		}

		double effective() {
			return health + absorption;
		}
	}

	final AgentConfig config;
	final Style style;
	final Kit kit;
	final SeededRandom rnd;
	final Fixtures.FakeWorld world = new Fixtures.FakeWorld();
	/** Optional shared profiler that receives every agent.tick duration. */
	public LatencyProfiler latencySink;
	/** Optional per-tick trace sink (debugging). */
	public java.util.function.Consumer<String> trace;
	/** Optional sink for every decision-log entry (debugging). */
	public java.util.function.Consumer<DecisionLog.Entry> logSink;
	final Body me, foe;
	final List<ItemDescriptor> inv = new ArrayList<>();
	int selected;
	int useTicks;
	String usingId;
	final Map<Pos, Long> webWash = new HashMap<>();
	final Map<Pos, Long> lavaPlaced = new HashMap<>();
	Pos mining;
	int miningProgress;
	final Map<String, Double> cooldowns = new HashMap<>();
	// opponent resources
	int foeGapples = 4, foeWebs, foeLava, foeEating;
	int foeTotems, foePearls, foePotions, foeDrinking;
	boolean foeTotemInHand;
	long foePearlReady, foeTotemBackAt = Long.MAX_VALUE, foeSplashHealAt = -1, foePotionNext;
	Vec3d foePearlPos, foePearlVel;
	long foeNextWeb = 200, foeWtapUntil, foeShieldUntil, foeStuckSince = -1;
	final double foeSwordDamage, foeKnockbackBonus;
	final int foeId = 2;
	private Agent currentAgent;
	long tick;

	public DuelSim(AgentConfig config, Style style, Kit kit, long seed) {
		this.config = config;
		this.style = style;
		this.kit = kit;
		this.rnd = new SeededRandom(seed);
		me = new Body(new Vec3d(0.5, GROUND_Y, 0.5));
		double startDist = 8 + rnd.rangeInt(0, 4);
		foe = new Body(new Vec3d(0.5, GROUND_Y, 0.5 + startDist));
		foe.yaw = 180;
		me.armor = 20;
		me.toughness = 8;
		foe.armor = 20;
		foe.toughness = 8;
		foeSwordDamage = 7;
		foeKnockbackBonus = style == Style.COMBOER ? 0.5 : 0; // Knockback I: +0.5 knockback strength
		if (style == Style.WEBBER) {
			foeWebs = 6;
			foeLava = 1;
		}
		if (style == Style.TOTEMER) {
			foeTotems = 2;
			foeTotemInHand = true;
		}
		if (style == Style.PEARLER) foePearls = 3;
		if (style == Style.POTTER) foePotions = 4;
		for (int i = 0; i < 42; i++) inv.add(ItemDescriptor.EMPTY);
		inv.set(0, Fixtures.sword("diamond", 7));
		inv.set(40, Fixtures.SHIELD);
		inv.set(5, Fixtures.GAPPLE);
		inv.set(8, Fixtures.STEAK);
		if (kit == Kit.UTILITY) {
			inv.set(1, Fixtures.axe("diamond", 9));
			inv.set(2, Fixtures.WATER_BUCKET);
			inv.set(3, Fixtures.COBWEBS);
			inv.set(4, withCount(Fixtures.SPLASH_HEAL, 3));
			inv.set(7, ItemDescriptor.builder("minecraft:ender_pearl").count(4, 16).build());
			inv.set(9, Fixtures.BUCKET);
		}
	}

	// ------------------------------------------------------------------ views

	Fixtures.SelfBuilder selfBuilder() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.pos = me.pos;
		sb.vel = me.vel;
		sb.yaw = me.yaw;
		sb.pitch = me.pitch;
		sb.onGround = me.onGround;
		sb.sprinting = me.sprinting;
		sb.health = Math.max(0, me.health);
		sb.absorption = me.absorption;
		sb.armor = me.armor;
		sb.toughness = me.toughness;
		sb.fallDistance = me.fallDistance;
		sb.attackTicker = me.ticker;
		sb.selected = selected;
		sb.hurtTime = me.hurtTime;
		sb.inWeb = inWeb(me);
		sb.inLava = inLava(me);
		sb.onFire = me.fireTicks > 0;
		sb.usingItem = usingId != null;
		sb.useTicks = useTicks;
		ItemDescriptor held = inv.get(selected);
		sb.attackDamage = Double.isNaN(held.attackDamage()) ? 1 : held.attackDamage();
		sb.attackSpeed = Double.isNaN(held.attackSpeed()) ? 4 : held.attackSpeed();
		for (int i = 0; i < 42; i++) sb.slot(i, inv.get(i));
		sb.cooldowns.putAll(cooldowns);
		if (me.regenTicks > 0) sb.effects.put("minecraft:regeneration", me.regenTicks);
		if (me.absorption > 0) sb.effects.put("minecraft:absorption", 2400);
		return sb;
	}

	EntityView foeView() {
		ItemDescriptor sword = Fixtures.sword("diamond", (int) foeSwordDamage);
		ItemDescriptor main = foeEating > 0 ? Fixtures.GAPPLE : foeDrinking > 0 ? DRINK_HEAL : sword;
		ItemDescriptor off = style == Style.TOTEMER ? (foeTotemInHand ? Fixtures.TOTEM : ItemDescriptor.EMPTY) : Fixtures.SHIELD;
		return new EntityView(foeId, "Opponent", EntityView.Kind.PLAYER, foe.pos, foe.vel, foe.box(), 1.62,
				Math.max(0, foe.health), 20, foe.absorption, foe.armor, foe.onGround, foe.sprinting, false, foe.blocking,
				foe.blocking || foeEating > 0 || foeDrinking > 0, foe.hurtTime, false, false, main, off, foe.yaw, foe.pitch);
	}

	// ------------------------------------------------------------------ world helpers

	boolean cellIs(Pos p, String id) {
		return world.traitsAt(p.x(), p.y(), p.z()).id().equals(id);
	}

	boolean boxTouches(Body b, String id) {
		Box bx = b.box();
		for (int x = (int) Math.floor(bx.minX()); x <= (int) Math.floor(bx.maxX()); x++)
			for (int y = (int) Math.floor(bx.minY()); y <= (int) Math.floor(bx.maxY() - 1e-6); y++)
				for (int z = (int) Math.floor(bx.minZ()); z <= (int) Math.floor(bx.maxZ()); z++)
					if (cellIs(new Pos(x, y, z), id)) return true;
		return false;
	}

	boolean inWeb(Body b) {
		return boxTouches(b, "minecraft:cobweb");
	}

	boolean inLava(Body b) {
		return boxTouches(b, "minecraft:lava");
	}

	void placeWater(Pos p) {
		world.source(p.x(), p.y(), p.z(), Fixtures.FakeWorld.WATER);
		// Flow reaches neighbours after 5 ticks per block (and falls straight down); webs in its path are washed.
		for (int dx = -2; dx <= 2; dx++)
			for (int dz = -2; dz <= 2; dz++)
				for (int dy = -1; dy <= 0; dy++) {
					int d = Math.abs(dx) + Math.abs(dz);
					if (d > 2) continue;
					Pos q = new Pos(p.x() + dx, p.y() + dy, p.z() + dz);
					if (cellIs(q, "minecraft:cobweb")) webWash.put(q, tick + 5L * Math.max(1, d));
				}
	}

	void placeLava(Pos p) {
		world.source(p.x(), p.y(), p.z(), Fixtures.FakeWorld.LAVA);
		lavaPlaced.put(p, tick);
	}

	// ------------------------------------------------------------------ physics

	/**
	 * Vanilla order (LivingEntity#travel): add input acceleration (ground 0.1, air 0.02; sprint x1.3, sneak x0.3,
	 * using an item x0.2), move by the velocity (scaled by 0.25/0.05/0.25 inside a cobweb, after which the velocity
	 * is zeroed), then apply friction (0.546 on the ground, 0.91 in the air) and gravity ((vy - 0.08) x 0.98).
	 */
	void move(Body b, Vec3d dir, boolean sprint, boolean jump, boolean sneak) {
		boolean web = inWeb(b);
		double accel = b.onGround ? 0.1 : 0.02;
		if (sprint && dir.lengthSq() > 0) accel *= 1.3;
		if (sneak) accel *= 0.3;
		if (b.blocking || b.usingItem) accel *= 0.2; // using an item (shield, eating) slows to 20 %
		double vx = b.vel.x() + dir.x() * accel, vz = b.vel.z() + dir.z() * accel;
		double vy = b.vel.y();
		if (jump && b.onGround) {
			vy = 0.42;
			if (sprint) {
				double r = Math.toRadians(b.yaw);
				vx += -Math.sin(r) * 0.2;
				vz += Math.cos(r) * 0.2;
			}
			b.onGround = false;
		}
		Vec3d step = web ? new Vec3d(vx * 0.25, vy * 0.05, vz * 0.25) : new Vec3d(vx, vy, vz);
		if (web) {
			vx = vz = vy = 0;
		}
		Vec3d np = b.pos.add(step);
		boolean wasGround = b.onGround;
		if (np.y() <= GROUND_Y) {
			if (!wasGround && b.fallDistance > 3 && !web) hurt(b, Math.ceil(b.fallDistance - 3), null, true);
			np = new Vec3d(np.x(), GROUND_Y, np.z());
			vy = 0;
			b.onGround = true;
			b.fallDistance = 0;
		} else {
			b.onGround = false;
			if (step.y() < 0) b.fallDistance -= step.y();
			vy = (vy - 0.08) * 0.98;
		}
		if (web) b.fallDistance = 0;
		double friction = b.onGround ? 0.546 : 0.91;
		vx *= friction;
		vz *= friction;
		np = new Vec3d(Math.max(-30, Math.min(30, np.x())), np.y(), Math.max(-30, Math.min(30, np.z())));
		b.pos = np;
		b.vel = new Vec3d(vx, vy, vz);
	}

	/** Applies damage with the 26.3 invulnerability rules; returns the damage actually applied. */
	double hurt(Body b, double amount, Body attacker, boolean bypassArmor) {
		double dmg = bypassArmor ? amount : DamageModel.afterArmor(amount, b.armor, b.toughness);
		if (b.damageCooldown > DamageModel.REDUCED_WINDOW_THRESHOLD) {
			if (dmg <= b.lastHurt) return 0;
			double extra = dmg - b.lastHurt;
			b.lastHurt = dmg;
			dmg = extra;
		} else {
			b.lastHurt = dmg;
			b.damageCooldown = 20;
			b.hurtTime = 10;
		}
		double fromAbs = Math.min(b.absorption, dmg);
		b.absorption -= fromAbs;
		b.health -= dmg - fromAbs;
		if (b == foe && foeEating > 0) foeEating = 0; // taking damage does not cancel eating in vanilla; the bot flinches
		if (b == foe && foeDrinking > 0) foeDrinking = 0;
		if (b == foe && b.health <= 0 && foeTotemInHand) {
			// Totem of Undying (wiki): health 1, effects cleared, Absorption II 5 s (8 HP), Regeneration II 45 s.
			b.health = 1;
			b.absorption = 8;
			b.regenTicks = 900;
			foeTotems--;
			foeTotemInHand = false;
			foeTotemBackAt = foeTotems > 0 ? tick + 10 : Long.MAX_VALUE;
			count("foe:totem popped", result.outcomes);
			emit("TOTEM_POP", foeId, foe.pos); // entity event 35, broadcast to every nearby client
		}
		return dmg;
	}

	/** Melee hit from a to t; returns damage applied (0 when blocked or missed). */
	double melee(Body a, Body t, double baseDamage, double attackSpeed, boolean axe, double kbBonus) {
		double s = MeleeRules.strength(a.ticker, attackSpeed);
		a.ticker = 0;
		if (t.box().distanceTo(a.eye()) > REACH) return -1;
		// Shield: blocks everything within 90 deg of the defender's view.
		if (t.blocking) {
			double yawToA = Angles.yawTo(t.eye(), a.eye());
			if (Math.abs(Angles.wrap(yawToA - t.yaw)) <= 90) {
				if (axe) {
					t.blocking = false;
					t.blockingFor = 0;
					t.shieldDisabledUntil = tick + 100;
					// Every nearby client hears the shield's disable sound at the holder's position.
					if (t == foe) emit("SHIELD_DISABLED", -1, foe.pos);
					return 0.0001; // shield disabled; no damage
				}
				return 0;
			}
		}
		boolean crit = s > MeleeRules.FULL_STRENGTH && !a.onGround && a.fallDistance > 0 && !a.sprinting;
		double dmg = baseDamage * (0.2 + 0.8 * s * s) * (crit ? MeleeRules.CRIT_MULTIPLIER : 1);
		double applied = hurt(t, dmg, a, false);
		if (applied > 0 || t.hurtTime == 10) {
			double kb = 0.4 + kbBonus;
			boolean sprintHit = a.sprinting && s > MeleeRules.FULL_STRENGTH;
			if (sprintHit) {
				kb += 0.5;
				a.vel = new Vec3d(a.vel.x() * 0.6, a.vel.y(), a.vel.z() * 0.6);
				a.sprinting = false;
			}
			double[] v = DamageModel.knockback(t.vel.x(), t.vel.y(), t.vel.z(), t.onGround, kb * 0.5 + 0.2, a.pos.x() - t.pos.x(),
					a.pos.z() - t.pos.z(), 0.1); // netherite-like resistance 0.1 in total
			t.vel = new Vec3d(v[0], v[1], v[2]);
			if (v[1] > 0) t.onGround = false;
		}
		return applied;
	}

	void tickBody(Body b) {
		if (b.hurtTime > 0) b.hurtTime--;
		if (b.damageCooldown > 0) b.damageCooldown--;
		b.ticker++;
		if (b.regenTicks > 0) {
			b.regenTicks--;
			if (b.regenTicks % 25 == 0 && b.health < 20) {
				double before = b.health;
				b.health = Math.min(20, b.health + 1);
				if (b == me) result.healed += b.health - before;
			}
		}
		if (inLava(b)) {
			hurt(b, 4, null, true);
			b.fireTicks = 160;
		} else if (b.fireTicks > 0) {
			b.fireTicks--;
			if (b.fireTicks % 20 == 0) hurt(b, 1, null, true);
		}
	}

	// ------------------------------------------------------------------ our actions

	Result result;

	void applyIntent(ControlIntent in) {
		if (in.rotation() != null) {
			me.yaw = in.rotation().yaw();
			me.pitch = in.rotation().pitch();
		}
		if (in.inventoryOp() instanceof InventoryOp.Select s) {
			if (s.hotbar() != selected && !inv.get(s.hotbar()).id().equals(inv.get(selected).id())) me.ticker = 0;
			selected = s.hotbar();
		} else if (in.inventoryOp() instanceof InventoryOp.Swap sw) {
			ItemDescriptor a = inv.get(sw.from()), b2 = inv.get(sw.hotbarOr40());
			inv.set(sw.from(), b2);
			inv.set(sw.hotbarOr40(), a);
		} else if (in.inventoryOp() instanceof InventoryOp.Exchange ex) {
			ItemDescriptor a = inv.get(ex.a());
			inv.set(ex.a(), inv.get(ex.b()));
			inv.set(ex.b(), a);
		}
		ItemDescriptor held = inv.get(selected);
		Vec3d dir = Movement.keysToDirection(me.yaw, in.forward(), in.back(), in.left(), in.right());
		// use (hold): eat, or raise the offhand shield
		boolean shieldUse = false;
		if (in.holdUse()) {
			if (ItemClassifier.roles(held).contains(ItemRole.GOLDEN_APPLE) || ItemClassifier.roles(held).contains(ItemRole.FOOD)) {
				if (usingId == null || !usingId.equals(held.id())) {
					usingId = held.id();
					useTicks = 0;
				}
				useTicks++;
				if (useTicks >= 32) {
					consume(selected);
					if (held.id().equals("minecraft:golden_apple")) {
						me.absorption = Math.max(me.absorption, 4);
						me.regenTicks = 100;
					}
					count("outcome:ate " + held.id().replace("minecraft:", ""), result.outcomes);
					usingId = null;
					useTicks = 0;
				}
			} else if (ItemClassifier.roles(inv.get(40)).contains(ItemRole.SHIELD) && tick >= me.shieldDisabledUntil) {
				shieldUse = true;
			}
		} else {
			usingId = null;
			useTicks = 0;
		}
		me.usingItem = usingId != null;
		me.blockingFor = shieldUse ? me.blockingFor + 1 : 0;
		me.blocking = me.blockingFor >= 5;
		if (in.useOnce()) {
			if (held.id().equals("minecraft:splash_potion")) {
				consume(selected);
				double gain = Math.min(20 - me.health, me.pitch > 50 ? 8 : 4);
				me.health += gain;
				result.healed += gain;
				count("outcome:splash heal", result.outcomes);
			} else if (held.id().equals("minecraft:ender_pearl") && cooldowns.getOrDefault(held.id(), 0.0) <= 0) {
				consume(selected);
				Vec3d look = Angles.direction(me.yaw, Math.min(me.pitch, -10)).horizontal().normalize();
				me.pos = new Vec3d(me.pos.x() + look.x() * 12, GROUND_Y, me.pos.z() + look.z() * 12);
				hurt(me, 5, null, true);
				cooldowns.put(held.id(), 20.0);
				count("outcome:pearl", result.outcomes);
			}
		}
		if (in.useOnBlock() != null) {
			Pos target = relative(in.useOnBlock(), in.useOnFace());
			BlockTraits there = world.traitsAt(target.x(), target.y(), target.z());
			boolean free = there.collision() == 0 && !there.id().equals("minecraft:cobweb");
			if (held.id().equals("minecraft:water_bucket") && free) {
				placeWater(target);
				inv.set(selected, Fixtures.BUCKET);
				count("outcome:water placed", result.outcomes);
			} else if (held.id().equals("minecraft:lava_bucket") && free) {
				placeLava(target);
				inv.set(selected, Fixtures.BUCKET);
				count("outcome:lava placed", result.outcomes);
			} else if (held.id().equals("minecraft:cobweb") && free && there.id().equals("minecraft:air")) {
				world.set(target.x(), target.y(), target.z(), Fixtures.FakeWorld.WEB);
				consume(selected);
				count("outcome:web placed", result.outcomes);
			}
		}
		if (in.useOnFluid() != null && held.id().equals("minecraft:bucket")) {
			Pos p = in.useOnFluid();
			if (world.fluidSource(p.x(), p.y(), p.z())) {
				boolean water = world.traitsAt(p.x(), p.y(), p.z()).water();
				world.clear(p.x(), p.y(), p.z());
				lavaPlaced.remove(p);
				inv.set(selected, water ? Fixtures.WATER_BUCKET : Fixtures.LAVA_BUCKET);
				count("outcome:" + (water ? "water" : "lava") + " picked up", result.outcomes);
			}
		}
		if (in.attackBlock() != null && cellIs(in.attackBlock(), "minecraft:cobweb")) {
			if (!in.attackBlock().equals(mining)) {
				mining = in.attackBlock();
				miningProgress = 0;
			}
			boolean tool = ItemClassifier.roles(held).contains(ItemRole.SWORD) || held.id().equals("minecraft:shears");
			miningProgress += me.onGround ? 5 : 1;
			if (miningProgress >= (tool ? 40 : 2000)) {
				world.clear(mining.x(), mining.y(), mining.z());
				count("outcome:web cut", result.outcomes);
				mining = null;
			}
		} else {
			mining = null;
		}
		if (in.attackEntity() == foeId) {
			result.swings++;
			ItemRoleBundle w = weapon(held);
			double d = melee(me, foe, w.damage, w.speed, w.axe, 0);
			if (d > 0.001) {
				result.hitsLanded++;
				result.damageDealt += d;
			} else if (d > 0) {
				count("outcome:shield disabled by axe", result.outcomes);
			}
		}
		me.sprinting = in.sprint() && dir.lengthSq() > 0 && in.forward();
		move(me, dir, me.sprinting, in.jump(), in.sneak());
	}

	record ItemRoleBundle(double damage, double speed, boolean axe) {
	}

	static ItemRoleBundle weapon(ItemDescriptor d) {
		if (Double.isNaN(d.attackDamage())) return new ItemRoleBundle(1, 4, false);
		return new ItemRoleBundle(d.attackDamage(), d.attackSpeed(), ItemClassifier.roles(d).contains(ItemRole.AXE));
	}

	void consume(int slot) {
		ItemDescriptor d = inv.get(slot);
		inv.set(slot, withCount(d, d.count() - 1));
	}

	static ItemDescriptor withCount(ItemDescriptor d, int n) {
		if (n <= 0) return ItemDescriptor.EMPTY;
		return new ItemDescriptor(d.id(), n, d.maxCount(), d.damage(), d.maxDamage(), d.tags(), d.attackDamage(),
				d.attackSpeed(), d.equipSlot(), d.armor(), d.toughness(), d.blocksAttacks(), d.disableBlockingSeconds(),
				d.deathProtection(), d.food(), d.saturation(), d.consumable(), d.throwablePotion(), d.effects(),
				d.enchantments(), d.glider(), d.placeableBlock(), d.useCooldownTicks());
	}

	static Pos relative(Pos p, int face) {
		return switch (face) {
			case 0 -> new Pos(p.x(), p.y() - 1, p.z());
			case 1 -> new Pos(p.x(), p.y() + 1, p.z());
			case 2 -> new Pos(p.x(), p.y(), p.z() - 1);
			case 3 -> new Pos(p.x(), p.y(), p.z() + 1);
			case 4 -> new Pos(p.x() - 1, p.y(), p.z());
			default -> new Pos(p.x() + 1, p.y(), p.z());
		};
	}

	// ------------------------------------------------------------------ opponent bot

	void foeTick() {
		Vec3d to = me.pos.sub(foe.pos).horizontal();
		double dist = me.box().distanceTo(foe.eye());
		foe.yaw = Angles.yawTo(foe.eye(), me.eye());
		Vec3d dir = to.normalize();
		boolean sprint = true, jump = false;
		double s = MeleeRules.strength(foe.ticker, 1.6);
		boolean ready = s >= 0.95;
		foeResources(to, dist);
		// stuck in our web: cut it with the sword (8 ticks on the ground)
		if (inWeb(foe)) {
			if (foeStuckSince < 0) foeStuckSince = tick;
			if (tick - foeStuckSince >= 8 + (foe.onGround ? 0 : 32)) {
				Box bx = foe.box();
				for (int x = (int) Math.floor(bx.minX()); x <= (int) Math.floor(bx.maxX()); x++)
					for (int y = (int) Math.floor(bx.minY()); y <= (int) Math.floor(bx.maxY()); y++)
						for (int z = (int) Math.floor(bx.minZ()); z <= (int) Math.floor(bx.maxZ()); z++)
							if (cellIs(new Pos(x, y, z), "minecraft:cobweb")) {
								world.clear(x, y, z);
								count("foe:cut web", result.outcomes);
							}
				foeStuckSince = -1;
			}
		} else {
			foeStuckSince = -1;
		}
		// potter: drink at range (32 t, retreating), splash at its feet up close
		if (style == Style.POTTER && foePotions > 0 && foe.health < 10 && tick >= foePotionNext) {
			if (dist >= 4 || foeDrinking > 0 || foePotions % 2 == 0) { // alternates drinking and splashing
				foeDrinking++;
				if (foeDrinking >= 32) {
					foePotions--;
					foe.health = Math.min(20, foe.health + 8);
					foeDrinking = 0;
					foePotionNext = tick + 20;
					count("foe:drank heal", result.outcomes);
				}
				foe.usingItem = true;
				move(foe, dir.scale(-1), false, false, false);
				return;
			}
			foePotions--;
			foePotionNext = tick + 20;
			foeSplashHealAt = tick + 4;
			emit("SWING", foeId, foe.pos);
			emit("POTION_THROWN", -1, foe.eye());
			count("foe:threw splash heal", result.outcomes);
		} else {
			foeDrinking = 0;
		}
		// healer: retreat and eat when low
		if (style == Style.HEALER && foe.health < 9 && foeGapples > 0) {
			dir = dir.scale(-1);
			foeEating++;
			if (foeEating >= 32) {
				foeGapples--;
				foe.absorption = 4;
				foe.regenTicks = 100;
				foeEating = 0;
				count("foe:ate gapple", result.outcomes);
			}
			foe.usingItem = true;
			move(foe, dir, true, false, false);
			return;
		}
		if (foe.health < 6 && foeGapples > 0 && dist > 5) { // everyone heals when safe
			foeEating++;
			if (foeEating >= 32) {
				foeGapples--;
				foe.absorption = 4;
				foe.regenTicks = 100;
				foeEating = 0;
				count("foe:ate gapple", result.outcomes);
			}
			foe.usingItem = true;
			move(foe, dir.scale(-1), true, false, false);
			return;
		}
		foeEating = 0;
		foe.usingItem = false;
		switch (style) {
			case KITER -> {
				Vec3d side = new Vec3d(-dir.z(), 0, dir.x()).scale((tick / 30) % 2 == 0 ? 1 : -1);
				if (!ready && dist < 3.3) dir = dir.scale(-1).add(side.scale(0.7)).normalize();
				else if (!ready && dist < 3.8) dir = side;
			}
			case SHIELDER -> {
				boolean ourThreat = MeleeRules.strength(me.ticker, 1.6) > 0.8 && dist < 4.0;
				if (ourThreat && !ready && tick >= foe.shieldDisabledUntil && rnd.chance(0.9)) foeShieldUntil = tick + 6;
			}
			case BLOCKER -> {
				if (!ready && dist < 4.5 && tick >= foe.shieldDisabledUntil) foeShieldUntil = tick + 2;
			}
			case SPAMMER -> {
				if (ready && dist > REACH && dist <= REACH + 1.2 && !foe.blocking && rnd.chance(0.5)) {
					emit("SWING", foeId, foe.pos);
					melee(foe, me, foeSwordDamage, 1.6, false, 0); // out of reach: misses, still resets its charge
					count("foe:whiffed", result.outcomes);
					ready = false;
				}
			}
			case WEBBER -> {
				if (foeWebs > 0 && tick >= foeNextWeb && dist < 4.0 && me.onGround && !inWeb(me)) {
					Pos feet = Pos.of(me.pos);
					if (world.traitsAt(feet.x(), feet.y(), feet.z()).id().equals("minecraft:air")) {
						world.set(feet.x(), feet.y(), feet.z(), Fixtures.FakeWorld.WEB);
						foeWebs--;
						foeNextWeb = tick + 200;
						count("foe:webbed us", result.outcomes);
						if (foeLava > 0 && rnd.chance(0.6)) {
							Pos side = new Pos(feet.x() + 2, feet.y(), feet.z());
							if (world.traitsAt(side.x(), side.y(), side.z()).id().equals("minecraft:air")) {
								placeLava(side);
								foeLava--;
								count("foe:lava near us", result.outcomes);
							}
						}
					}
				}
			}
			default -> {
			}
		}
		boolean shieldUp = tick < foeShieldUntil && tick >= foe.shieldDisabledUntil;
		foe.blockingFor = shieldUp ? foe.blockingFor + 1 : 0;
		foe.blocking = foe.blockingFor >= 5;
		if (tick < foeWtapUntil) sprint = false;
		if (style == Style.RUSHER && ready && dist < 3.6 && foe.onGround && rnd.chance(0.04)) jump = true;
		if (ready && dist <= REACH && !foe.blocking && rnd.chance(0.85)) {
			emit("SWING", foeId, foe.pos);
			double kb = foeKnockbackBonus;
			double d = melee(foe, me, foeSwordDamage, 1.6, false, kb);
			if (d > 0) {
				result.hitsTaken++;
				result.damageTaken += d;
			}
			if (style != Style.SHIELDER && style != Style.KITER && style != Style.HEALER && style != Style.BLOCKER) foeWtapUntil = tick + 3;
		}
		if (dist < 1.2) dir = Vec3d.ZERO;
		move(foe, dir, sprint && !foe.blocking, jump, false);
	}

	/** Pearls in flight, splash heals landing and totem re-equips (run every tick before the opponent decides). */
	void foeResources(Vec3d to, double dist) {
		if (foeSplashHealAt >= 0 && tick >= foeSplashHealAt) {
			foe.health = Math.min(20, foe.health + 8); // Instant Health II at full splash intensity
			foeSplashHealAt = -1;
			count("foe:splash healed", result.outcomes);
		}
		if (!foeTotemInHand && foeTotems > 0 && tick >= foeTotemBackAt) {
			foeTotemInHand = true;
			count("foe:re-equipped totem", result.outcomes);
		}
		if (foePearlPos != null) {
			// Vanilla throwable order: move, then drag 0.99 and gravity 0.03.
			foePearlPos = foePearlPos.add(foePearlVel);
			foePearlVel = new Vec3d(foePearlVel.x() * 0.99, foePearlVel.y() * 0.99 - 0.03, foePearlVel.z() * 0.99);
			if (foePearlVel.y() < 0 && foePearlPos.y() <= GROUND_Y) {
				Vec3d land = new Vec3d(Math.max(-30, Math.min(30, foePearlPos.x())), GROUND_Y,
						Math.max(-30, Math.min(30, foePearlPos.z())));
				foe.pos = land;
				foe.vel = Vec3d.ZERO;
				foe.fallDistance = 0;
				foePearlPos = null;
				emit("PEARL_LANDED", -1, land); // player-teleport sound at the landing spot
				hurt(foe, 5, null, true); // ender pearl teleport damage
				count("foe:pearl landed", result.outcomes);
			}
		} else if (style == Style.PEARLER && foePearls > 0 && tick >= foePearlReady && foe.health < 8 && dist < 6) {
			Vec3d away = to.scale(-1).normalize();
			foePearlPos = foe.eye();
			// Like a player aiming at a spot: the highest of a few pitches whose landing stays inside the arena (the
			// arena has no walls; bodies are clamped at +-30). Shoot power 1.5.
			foePearlVel = null;
			for (double pitch : new double[] {30, 20, 10, 0, -10, -20}) {
				double r = Math.toRadians(pitch);
				Vec3d v = new Vec3d(away.x() * 1.5 * Math.cos(r), 1.5 * Math.sin(r), away.z() * 1.5 * Math.cos(r))
						.add(foe.vel.horizontal());
				Vec3d p = foePearlPos, w = v;
				for (int i = 0; i < 200; i++) {
					p = p.add(w);
					w = new Vec3d(w.x() * 0.99, w.y() * 0.99 - 0.03, w.z() * 0.99);
					if (w.y() < 0 && p.y() <= GROUND_Y) break;
				}
				foePearlVel = v;
				if (Math.abs(p.x()) <= 29 && Math.abs(p.z()) <= 29) break;
			}
			foePearls--;
			foePearlReady = tick + 20;
			emit("SWING", foeId, foe.pos);
			emit("PEARL_THROWN", -1, foePearlPos, foePearlVel);
			count("foe:threw pearl", result.outcomes);
		}
	}

	// ------------------------------------------------------------------ match loop

	static void count(String k, Map<String, Integer> m) {
		m.merge(k, 1, Integer::sum);
	}

	/** Runs one match of up to {@code maxTicks} (20 per second). */
	public Result run(int maxTicks) {
		result = new Result();
		DecisionLog log = new DecisionLog(2048);
		Map<String, Integer> fails = result.outcomes;
		log.setSink(e -> {
			if (logSink != null) logSink.accept(e);
			if (e.kind() == DecisionLog.Kind.FAILURE) {
				result.failures++;
				count("failure:" + firstWords(e.summary(), 3), fails);
			} else if (e.kind() == DecisionLog.Kind.OUTCOME) {
				count("verified:" + firstWords(e.summary(), 3), fails);
			}
		});
		Agent agent = new Agent(config, log);
		currentAgent = agent;
		agent.start(0, rnd.rangeInt(1, 1 << 30));
		String lastClass = "";
		LinkedHashMap<String, Integer> recent = new LinkedHashMap<>();
		for (tick = 1; tick <= maxTicks; tick++) {
			// web washing / lava timing
			webWash.entrySet().removeIf(e -> {
				if (tick >= e.getValue() && cellIs(e.getKey(), "minecraft:cobweb")) {
					world.clear(e.getKey().x(), e.getKey().y(), e.getKey().z());
					count("outcome:web washed by water", result.outcomes);
					return true;
				}
				return tick >= e.getValue();
			});
			for (Map.Entry<String, Double> c : cooldowns.entrySet()) c.setValue(Math.max(0, c.getValue() - 1));
			long t0 = System.nanoTime();
			ControlIntent in = agent.tick(Fixtures.snapshot(tick, selfBuilder().build(), world, foeView()));
			long dt = System.nanoTime() - t0;
			result.latency.record(dt);
			if (latencySink != null) latencySink.record(dt);
			String cls = labelClass(in.label());
			if (!cls.equals(lastClass)) {
				count(cls, result.activations);
				lastClass = cls;
				recent.put(tick + "", 0);
				result.lastLabels = (result.lastLabels + " | " + in.label());
				if (result.lastLabels.length() > 600) result.lastLabels = result.lastLabels.substring(result.lastLabels.length() - 600);
			}
			applyIntent(in);
			if (trace != null) trace.accept(String.format(java.util.Locale.ROOT,
					"t%d me(%.2f,%.2f,%.2f hp%.1f+%.1f sel%d %s web%b) foe(%.2f,%.2f hp%.1f blk%b) d=%.2f | %s",
					tick, me.pos.x(), me.pos.y(), me.pos.z(), me.health, me.absorption, selected,
					inv.get(selected).id().replace("minecraft:", ""), inWeb(me), foe.pos.x(), foe.pos.z(), foe.health, foe.blocking,
					me.box().distanceTo(foe.eye()), in.label()));
			foeTick();
			tickBody(me);
			tickBody(foe);
			if (me.health <= 0) {
				result.outcome = Outcome.LOSS;
				break;
			}
			if (foe.health <= 0) {
				result.outcome = Outcome.WIN;
				break;
			}
		}
		if (result.outcome == null) result.outcome = Outcome.DRAW;
		result.ticks = (int) Math.min(tick, maxTicks);
		agent.stop(tick, "match over");
		collectOpenings(agent, result);
		currentAgent = null;
		return result;
	}

	/*
	 * Events and opening statistics go through reflection so scripts/sim-compare.sh can still run this simulator
	 * against decision cores from before the event input existed (they simply receive no events).
	 */
	@SuppressWarnings({"unchecked", "rawtypes"})
	private void emit(String kind, int entityId, Vec3d pos) {
		emit(kind, entityId, pos, null);
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private void emit(String kind, int entityId, Vec3d pos, Vec3d velocity) {
		if (currentAgent == null) return;
		try {
			Class<?> ce = Class.forName("io.github.waldas1981.mineprism.core.model.CombatEvent");
			Class k = Class.forName("io.github.waldas1981.mineprism.core.model.CombatEvent$Kind");
			Object ev = velocity == null
					? ce.getMethod("of", long.class, k, int.class, Vec3d.class).invoke(null, (long) tick, Enum.valueOf(k, kind), entityId, pos)
					: ce.getConstructor(long.class, k, int.class, Vec3d.class, Vec3d.class).newInstance((long) tick,
							Enum.valueOf(k, kind), entityId, pos, velocity);
			Agent.class.getMethod("observe", ce).invoke(currentAgent, ev);
		} catch (ReflectiveOperationException ignored) {
			// older decision core without event input
		}
	}

	private static void collectOpenings(Agent agent, Result result) {
		try {
			Object stats = Agent.class.getMethod("openingStats").invoke(agent);
			Map<?, ?> all = (Map<?, ?>) stats.getClass().getMethod("all").invoke(stats);
			for (Map.Entry<?, ?> e : all.entrySet()) {
				Object c = e.getValue();
				for (String f : new String[] {"episodes", "actedEpisodes", "confirmed"}) {
					long v = c.getClass().getField(f).getLong(c);
					result.openings.merge("#" + e.getKey() + " " + f, (int) v, Integer::sum);
				}
			}
		} catch (ReflectiveOperationException ignored) {
			// older decision core without openings
		}
	}

	static String firstWords(String s, int n) {
		String[] w = s.replaceAll("-?\\d+(\\.\\d+)?", "#").split("[ :(,)]+");
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < Math.min(n, w.length); i++) b.append(i == 0 ? "" : " ").append(w[i]);
		return b.toString();
	}

	/** Groups labels by their technique (text before the first ':' or '('), e.g. "engage", "anti-mace". */
	static String labelClass(String label) {
		if (label == null) return "none";
		int i = label.length();
		for (char c : new char[] {':', '(', '['}) {
			int k = label.indexOf(c);
			if (k > 0) i = Math.min(i, k);
		}
		String s = label.substring(0, i).trim();
		if (s.startsWith("engage ")) s = "engage";
		if (s.startsWith("chase ")) s = "chase";
		return s;
	}
}
