package io.github.waldas1981.mineprism.core.tactics;

import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.FightMemory;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Timing tactics (user list #56-#65) and resource-pressure tactics (#66-#69) as detectors of <em>possible</em>
 * openings. Each detector follows detect, verify, act, confirm:
 * <ol>
 * <li><b>detect</b> an observation in {@link FightMemory} or the opponent's visible state;</li>
 * <li><b>verify</b> the opening is still plausible right now (distance, our readiness, their visible state);
 * the confidence says how sure we are, never 1 for an estimate;</li>
 * <li><b>act</b>: an {@link Act} the agent applies for this tick only (re-evaluated every tick);</li>
 * <li><b>confirm</b>: the agent counts an opening as successful only when the outcome is observed (our hit landed
 * while it was active; for #59, that we reached their landing spot).</li>
 * </ol>
 * No detector assumes a fixed timing window, hidden inventory or exact health.
 */
public final class Openings {
	private Openings() {
	}

	/** What to do this tick when the opening is taken. */
	public enum Act {
		/** Close to just inside our reach and keep attacking when charged. */
		PRESS,
		/** Swing as soon as the normal charge threshold is met (do not hold for a hit-select). */
		STRIKE_READY,
		/** Move toward {@link Opening#moveTo} (predicted intercept or landing point). */
		INTERCEPT,
		/** Stay just outside their reach without swinging into a raised shield. */
		BAIT,
		/** Prefer the highest-damage weapon (their shield is down) and press. */
		SWITCH_DPS,
		/** Back off to a safe distance and recover. */
		RESET
	}

	public record Opening(int id, String name, Act act, double confidence, Vec3d moveTo, String reason, long expires) {
		public String format() {
			return String.format(Locale.ROOT, "#%d %s -> %s (conf %.2f): %s", id, name, act.name().toLowerCase(Locale.ROOT),
					confidence, reason);
		}
	}

	/**
	 * Everything the detectors read.
	 *
	 * @param readyIn         ticks until our charge threshold is met (0 = ready)
	 * @param theirReadyIn    estimated ticks until their weapon is charged (uncertain; 0 = assume ready)
	 * @param strafeRate      fraction of recent ticks the opponent moved sideways relative to us (0-1)
	 * @param expectedHit     expected damage of our next full hit on them (estimate)
	 * @param crystalKit      whether we are fighting with crystals (for #67 tracking only)
	 */
	public record Inputs(long tick, SelfView self, EntityView target, FightMemory memory, double reach, int readyIn,
			int theirReadyIn, double strafeRate, Vec3d targetVelocity, double expectedHit, boolean crystalKit) {
	}

	public static final int WHIFF = 56, LAND = 57, GAPPLE = 58, PEARL = 59, BLOCK = 60, STRAFE = 61, COOLDOWN = 62,
			SHIELD_DISABLE = 63, TOTEM = 64, POTION = 65, FORCE_PEARL = 66, FORCE_CRYSTAL = 67, FORCE_GAPPLE = 68,
			FORCE_TOTEM = 69;

	/** Technique catalogue id for a user-list number (used for the enable toggles), or null. */
	public static String catalogId(int id) {
		return switch (id) {
			case WHIFF -> "whiff-punish";
			case LAND -> "land-timing";
			case GAPPLE -> "gapple-punish";
			case PEARL -> "pearl-follow";
			case BLOCK -> "block-timing";
			case STRAFE -> "strafe-intercept";
			case COOLDOWN -> "cooldown-read";
			case SHIELD_DISABLE -> "shield-disable-follow-up";
			case TOTEM -> "totem-follow-up";
			case POTION -> "potion-punish";
			case FORCE_PEARL -> "force-pearl";
			case FORCE_CRYSTAL -> "force-crystal";
			case FORCE_GAPPLE -> "force-gapple";
			case FORCE_TOTEM -> "force-totem";
			default -> null;
		};
	}

	/** All plausible openings now, best first (by confidence; ties by id). */
	public static List<Opening> evaluate(Inputs in) {
		List<Opening> out = new ArrayList<>();
		EntityView t = in.target();
		SelfView s = in.self();
		FightMemory m = in.memory();
		if (t == null || s == null || m == null) return out;
		long now = in.tick();
		double dist = t.box().distanceTo(s.eye());
		double selfHp = s.health() / Math.max(1, s.maxHealth());

		// #56 whiff punish: their swing started beyond their reach and did not hurt us.
		if (m.lastWhiff() != Long.MIN_VALUE && now - m.lastWhiff() <= 10 && in.readyIn() <= 4 && dist <= in.reach() + 2.5) {
			out.add(new Opening(WHIFF, "whiff punish", Act.PRESS, m.whiffConfidence(), null,
					String.format(Locale.ROOT, "their swing %d t ago missed (no hurt on us, started beyond %.1f blocks)",
							now - m.lastWhiff(), FightMemory.OPPONENT_REACH), m.lastWhiff() + 10));
		}
		// #57 land: they just touched down; a knockback hit now comes before any jump reset of theirs.
		if (m.lastLanded() != Long.MIN_VALUE && now - m.lastLanded() <= 1 && t.onGround() && in.readyIn() == 0
				&& dist <= in.reach() + 0.3) {
			out.add(new Opening(LAND, "land the hit", Act.STRIKE_READY, 0.55, null,
					"they landed " + (now - m.lastLanded()) + " t ago and we are charged", now + 1));
		}
		// #58 gapple: they are eating a golden apple (synced use flag + visible item), for at least 3 ticks.
		ItemRole using = m.usingRole();
		int useTicks = m.useTicks(now);
		if ((using == ItemRole.GOLDEN_APPLE || using == ItemRole.ENCHANTED_GOLDEN_APPLE) && useTicks >= 3) {
			int left = Math.max(0, FightMemory.DEFAULT_CONSUME_TICKS - useTicks);
			if (left > 2) out.add(new Opening(GAPPLE, "gapple punish", Act.PRESS, 0.7, null, String.format(Locale.ROOT,
					"eating for %d t (default consume 32 t; may differ on this server), slowed and not blocking", useTicks),
					now + left));
		}
		// #65 potion: drinking (use flag + potion visible) or a splash potion appeared next to them.
		if ((using == ItemRole.HEAL_POTION || using == ItemRole.BUFF_POTION) && useTicks >= 3) {
			out.add(new Opening(POTION, "potion punish", Act.PRESS, 0.6, null,
					"drinking for " + useTicks + " t; no universal window, re-checked every tick", now + 2));
		} else if (m.potionThrownAt() != Long.MIN_VALUE && now - m.potionThrownAt() <= 6) {
			out.add(new Opening(POTION, "potion punish", Act.PRESS, 0.45, null,
					"a splash potion appeared next to them " + (now - m.potionThrownAt()) + " t ago (heal may already apply)",
					m.potionThrownAt() + 6));
		}
		// #59 pearl: a pearl spawned next to them; head for where it landed (observed) or will land (predicted).
		boolean landedLongAgo = m.pearlLandPos() != null && m.pearlLandedAt() != Long.MIN_VALUE && now - m.pearlLandedAt() > 10;
		if (m.pearlThrownAt() != Long.MIN_VALUE && now - m.pearlThrownAt() <= 60 && !landedLongAgo) {
			Vec3d land = m.pearlLandPos();
			double conf = 0.8;
			String why = "pearl landed (teleport sound) " + (land == null ? "" : String.format(Locale.ROOT, "at %.0f %.0f %.0f", land.x(), land.y(), land.z()));
			if (land == null && m.pearlPos() != null && m.pearlVelocity() != null) {
				land = predictLanding(m.pearlPos(), m.pearlVelocity(), t.pos().y(), (int) (now - m.pearlThrownAt()));
				conf = 0.45;
				why = "pearl in flight, landing predicted at their height (no block collision model)";
			}
			if (land != null && land.horizontalDistanceTo(s.pos()) > 1.5) {
				out.add(new Opening(PEARL, "pearl follow", Act.INTERCEPT, conf, land, why, now + 20));
			}
		}
		// #63 shield disabled: the disable sound at them; distinct from lowering (no sound) and breaking (item event).
		double sd = m.shieldDisabledConfidence(now, t.blocking());
		if (sd > 0) {
			out.add(new Opening(SHIELD_DISABLE, "shield-disable follow-up", Act.SWITCH_DPS, sd, null,
					String.format(Locale.ROOT, "disable heard %d t ago; cooldown estimated at %d t (item scale not visible)",
							now - m.shieldDisabledAt(), FightMemory.SHIELD_DISABLE_TICKS_ESTIMATE),
					m.shieldDisabledAt() + FightMemory.SHIELD_DISABLE_TICKS_ESTIMATE));
		}
		// #60 block: shield up -> bait at the edge of reach; just lowered or raised less than the block delay ago -> hit.
		if (t.blocking()) {
			long up = m.blockingSince() == Long.MIN_VALUE ? 99 : now - m.blockingSince();
			if (up < 5 && in.readyIn() == 0 && dist <= in.reach()) {
				out.add(new Opening(BLOCK, "block timing", Act.STRIKE_READY, 0.5, null,
						"shield raised " + up + " t ago; vanilla shield needs 0.25 s before it blocks (server may differ)", now + 1));
			} else if (sd == 0) {
				out.add(new Opening(BLOCK, "shield bait", Act.BAIT, 0.5, null,
						"shield up for " + up + " t: wait outside reach for it to drop instead of hitting it", now + 1));
			}
		} else if (m.lastLowered() != Long.MIN_VALUE && now - m.lastLowered() <= 4 && sd == 0 && in.readyIn() <= 1) {
			out.add(new Opening(BLOCK, "block timing", Act.PRESS, 0.6, null,
					"they lowered the shield " + (now - m.lastLowered()) + " t ago (no disable sound)", m.lastLowered() + 4));
		}
		// #61 strafe: they strafe a lot and are out of reach -> run to the intercept point instead of their position.
		if (in.strafeRate() > 0.45 && dist > in.reach() + 0.5 && in.targetVelocity() != null) {
			int lead = (int) Math.min(12, Math.ceil(dist / 0.28));
			Vec3d aim = t.pos().add(in.targetVelocity().horizontal().scale(lead));
			out.add(new Opening(STRAFE, "strafe intercept", Act.INTERCEPT, 0.45, aim,
					String.format(Locale.ROOT, "strafe rate %.2f; intercept %d t ahead", in.strafeRate(), lead), now + 1));
		}
		// #62 cooldown: their weapon is estimated not to be charged (from observed swings/hits and visible weapon).
		if (in.theirReadyIn() > 3 && dist <= in.reach() + 1.5 && in.readyIn() <= 2) {
			out.add(new Opening(COOLDOWN, "their cooldown", Act.PRESS, 0.4, null,
					"their weapon estimated " + in.theirReadyIn() + " t from charged (estimate from observed swing timing)",
					now + in.theirReadyIn()));
		}
		// #64 totem: a totem was used; reassess from what is visible now, never assume 1 HP.
		if (m.lastTotemPop() != Long.MIN_VALUE && now - m.lastTotemPop() <= 60) {
			double theirs = t.effectiveHealth();
			boolean follow = selfHp >= 0.5 && theirs <= 14;
			out.add(new Opening(TOTEM, "totem follow-up", follow ? Act.PRESS : Act.RESET, 0.6, null,
					String.format(Locale.ROOT, "totem used %d t ago; visible health+absorption now %.1f, ours %.0f%% -> %s",
							now - m.lastTotemPop(), theirs, selfHp * 100, follow ? "follow up" : "reset"), m.lastTotemPop() + 60));
		}
		// Resource pressure (#66-#69): make them spend something, and count it only when we observe it.
		double theirFrac = t.healthFraction();
		boolean retreating = in.targetVelocity() != null
				&& in.targetVelocity().horizontal().dot(t.pos().sub(s.pos()).horizontal().normalize()) > 0.1;
		if (theirFrac <= 0.4 && selfHp >= 0.5 && retreating && dist <= 8) {
			out.add(new Opening(FORCE_PEARL, "force pearl", Act.PRESS, 0.35, null,
					"they are low and running: pressing forces an escape (pearl only counted when observed)", now + 1));
		}
		if (theirFrac > 0.3 && theirFrac <= 0.6 && using == null && selfHp >= 0.6 && dist <= in.reach() + 2) {
			out.add(new Opening(FORCE_GAPPLE, "force gapple", Act.PRESS, 0.3, null,
					"mid health and not eating: pressure pushes a heal (gapples counted only when observed)", now + 1));
		}
		boolean totemVisible = t.offHand() != null && ItemClassifier.roles(t.offHand()).contains(ItemRole.TOTEM)
				|| t.mainHand() != null && ItemClassifier.roles(t.mainHand()).contains(ItemRole.TOTEM);
		if (totemVisible && in.expectedHit() >= t.effectiveHealth() && in.readyIn() == 0 && dist <= in.reach()) {
			out.add(new Opening(FORCE_TOTEM, "force totem", Act.STRIKE_READY, 0.5, null, String.format(Locale.ROOT,
					"totem visible; expected hit %.1f >= visible %.1f: pops a totem rather than kills (counted when observed)",
					in.expectedHit(), t.effectiveHealth()), now + 1));
		}
		out.sort(Comparator.comparingDouble((Opening o) -> -o.confidence()).thenComparingInt(Opening::id));
		return out;
	}

	/**
	 * Ballistic landing estimate for a thrown pearl (gravity 0.03 b/t², drag 0.99 per tick as for thrown items), stopped
	 * at height {@code groundY}. Blocks in the way are not modelled, so this is only a hint.
	 */
	public static Vec3d predictLanding(Vec3d pos, Vec3d vel, double groundY, int alreadyFlown) {
		Vec3d p = pos, v = vel;
		for (int i = 0; i < alreadyFlown + 200; i++) {
			p = p.add(v);
			v = new Vec3d(v.x() * 0.99, v.y() * 0.99 - 0.03, v.z() * 0.99);
			if (v.y() < 0 && p.y() <= groundY) return new Vec3d(p.x(), groundY, p.z());
		}
		return p;
	}
}
