package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What we have seen the current opponent do in this fight, kept apart from what we only estimate.
 *
 * <p>Every entry is either {@link Source#OBSERVED} (the client was shown it: an entity event, a sound at their
 * position, a projectile spawning next to them, their synced "using item" flag) or {@link Source#ESTIMATED} (derived
 * from observations with an assumption, for example "their shield is probably still on cooldown"). Estimates carry a
 * confidence in [0, 1] and an expiry tick; nothing here claims to know their inventory, exact health or inputs.
 *
 * <p>Attribution: an event the game tied to an entity id is used when the id matches; an unattributed sound or a new
 * projectile is attributed to the opponent only when it happens within {@link #ATTRIBUTION_RADIUS} blocks of them,
 * and its confidence is lowered accordingly.
 */
public final class FightMemory {
	public enum Source {
		OBSERVED, ESTIMATED
	}

	/** One line of the memory for diagnostics and the panel. */
	public record Fact(String key, String text, Source source, double confidence, long since, long expires) {
		public String format(long now) {
			return String.format(Locale.ROOT, "%s %s (%s, conf %.2f, %d t ago%s)", key, text,
					source == Source.OBSERVED ? "observed" : "estimate", confidence, now - since,
					expires == Long.MAX_VALUE ? "" : ", expires in " + Math.max(0, expires - now) + " t");
		}
	}

	/** Blocks from the opponent within which an unattributed sound or projectile is taken as theirs. */
	public static final double ATTRIBUTION_RADIUS = 2.0;
	/**
	 * Default consume time of food and drinks (Consumable.Builder default 1.6 s = 32 ticks, 26.3 source). A server or
	 * data pack can change an item's consume time, so the estimate is used only as an upper bound for windows.
	 */
	public static final int DEFAULT_CONSUME_TICKS = 32;
	/** Axe shield disable: 5 s base (26.3 Items/AxeItem), scaled by the shield's disable_cooldown_scale (default 1). */
	public static final int SHIELD_DISABLE_TICKS_ESTIMATE = 100;
	/** Reach we assume for the opponent when judging a swing as a miss (vanilla survival entity reach 3.0). */
	public static final double OPPONENT_REACH = 3.0;

	private int entityId = -1;

	// observed
	private long lastSwing = Long.MIN_VALUE;
	private double lastSwingDistance = Double.NaN;
	private long lastWhiff = Long.MIN_VALUE;
	private double whiffConfidence;
	private long pendingSwing = Long.MIN_VALUE;
	private int pendingSelfHurt;
	private int swingsSeen, whiffsSeen;
	private long lastTotemPop = Long.MIN_VALUE;
	private int totemsPopped;
	private double healthAtPop = Double.NaN;
	private long shieldDisabledAt = Long.MIN_VALUE;
	private long shieldBrokeAt = Long.MIN_VALUE;
	private int shieldDisables;
	private long useStart = Long.MIN_VALUE, lastUseEnd = Long.MIN_VALUE;
	private ItemRole useRole;
	private int lastUseTicks;
	private int gapplesObserved, drinksObserved;
	private double absorptionBeforeUse;
	private long blockingSince = Long.MIN_VALUE, lastLowered = Long.MIN_VALUE;
	private int blockRaises;
	private long lastLanded = Long.MIN_VALUE, lastJump = Long.MIN_VALUE;
	private long pearlThrownAt = Long.MIN_VALUE, pearlLandedAt = Long.MIN_VALUE;
	private Vec3d pearlPos, pearlVel, pearlLandPos;
	private int pearlsObserved;
	private long potionThrownAt = Long.MIN_VALUE;
	private int potionsObserved;
	private boolean wasUsing, wasBlocking, wasOnGround = true;
	private ItemDescriptor lastOffHand;
	private double lastHealth = Double.NaN, lastAbsorption;
	private Vec3d lastPos;

	public void reset(int id) {
		FightMemory fresh = new FightMemory();
		copyFrom(fresh);
		entityId = id;
	}

	private void copyFrom(FightMemory f) {
		lastSwing = f.lastSwing;
		lastSwingDistance = f.lastSwingDistance;
		lastWhiff = f.lastWhiff;
		whiffConfidence = f.whiffConfidence;
		pendingSwing = f.pendingSwing;
		pendingSelfHurt = f.pendingSelfHurt;
		swingsSeen = f.swingsSeen;
		whiffsSeen = f.whiffsSeen;
		lastTotemPop = f.lastTotemPop;
		totemsPopped = f.totemsPopped;
		healthAtPop = f.healthAtPop;
		shieldDisabledAt = f.shieldDisabledAt;
		shieldBrokeAt = f.shieldBrokeAt;
		shieldDisables = f.shieldDisables;
		useStart = f.useStart;
		lastUseEnd = f.lastUseEnd;
		useRole = f.useRole;
		lastUseTicks = f.lastUseTicks;
		gapplesObserved = f.gapplesObserved;
		drinksObserved = f.drinksObserved;
		absorptionBeforeUse = f.absorptionBeforeUse;
		blockingSince = f.blockingSince;
		lastLowered = f.lastLowered;
		blockRaises = f.blockRaises;
		lastLanded = f.lastLanded;
		lastJump = f.lastJump;
		pearlThrownAt = f.pearlThrownAt;
		pearlLandedAt = f.pearlLandedAt;
		pearlPos = f.pearlPos;
		pearlVel = f.pearlVel;
		pearlLandPos = f.pearlLandPos;
		pearlsObserved = f.pearlsObserved;
		potionThrownAt = f.potionThrownAt;
		potionsObserved = f.potionsObserved;
		wasUsing = f.wasUsing;
		wasBlocking = f.wasBlocking;
		wasOnGround = f.wasOnGround;
		lastOffHand = f.lastOffHand;
		lastHealth = f.lastHealth;
		lastAbsorption = f.lastAbsorption;
		lastPos = f.lastPos;
	}

	public int entityId() {
		return entityId;
	}

	/**
	 * Feeds one event. Events not attributable to the opponent are ignored.
	 *
	 * @param t    the opponent as seen this tick (may be null: the event is then ignored)
	 * @param self our state (for whiff judgement)
	 */
	public void onEvent(CombatEvent e, EntityView t, SelfView self) {
		if (t == null || e == null) return;
		if (t.id() != entityId) reset(t.id());
		boolean byId = e.entityId() == t.id();
		boolean near = e.pos() != null && (e.pos().distanceTo(t.pos()) <= ATTRIBUTION_RADIUS
				|| e.pos().distanceTo(t.eye()) <= ATTRIBUTION_RADIUS);
		switch (e.kind()) {
			case SWING -> {
				if (!byId) return;
				swingsSeen++;
				lastSwing = e.tick();
				lastSwingDistance = self == null ? Double.NaN : self.box().distanceTo(t.eye());
				// Judged after a short wait: a swing that did not hurt us and started out of their reach is a miss.
				pendingSwing = e.tick();
				pendingSelfHurt = self == null ? 0 : self.hurtTime();
			}
			case TOTEM_POP -> {
				if (!byId) return;
				totemsPopped++;
				lastTotemPop = e.tick();
				healthAtPop = t.health();
			}
			case SHIELD_DISABLED -> {
				if (!byId && !near) return;
				shieldDisabledAt = e.tick();
				shieldDisables++;
			}
			case OFFHAND_BROKE -> {
				if (!byId) return;
				if (lastOffHand != null && ItemClassifier.roles(lastOffHand).contains(ItemRole.SHIELD)) shieldBrokeAt = e.tick();
			}
			case PEARL_THROWN -> {
				if (!near) return;
				pearlThrownAt = e.tick();
				pearlPos = e.pos();
				pearlVel = e.velocity();
				pearlLandPos = null;
				pearlsObserved++;
			}
			case PEARL_LANDED -> {
				if (pearlThrownAt == Long.MIN_VALUE || e.tick() - pearlThrownAt > 200) return;
				pearlLandedAt = e.tick();
				pearlLandPos = e.pos();
			}
			case POTION_THROWN -> {
				if (!near) return;
				potionThrownAt = e.tick();
				potionsObserved++;
			}
			default -> {
			}
		}
	}

	/** One observation per tick of the opponent (and us, for whiff checks). */
	public void observe(long tick, EntityView t, SelfView self) {
		if (t == null) return;
		if (t.id() != entityId) reset(t.id());
		// Whiff judgement 3 ticks after a swing: we were not hurt and the swing started beyond their reach.
		if (pendingSwing != Long.MIN_VALUE && tick - pendingSwing >= 3) {
			boolean hurt = self != null && self.hurtTime() > pendingSelfHurt;
			if (!hurt && !Double.isNaN(lastSwingDistance) && lastSwingDistance > OPPONENT_REACH) {
				lastWhiff = pendingSwing;
				whiffsSeen++;
				// Far beyond reach is a clear miss; just beyond it could be latency or a different reach attribute.
				whiffConfidence = lastSwingDistance > OPPONENT_REACH + 0.75 ? 0.85 : 0.55;
			}
			pendingSwing = Long.MIN_VALUE;
		}
		// Item use (eat, drink, block, draw): the synced "using item" flag is observed; the item is the visible one.
		if (t.usingItem() && !wasUsing) {
			useStart = tick;
			useRole = consumableRole(t);
			absorptionBeforeUse = t.absorption();
		} else if (!t.usingItem() && wasUsing) {
			lastUseEnd = tick;
			lastUseTicks = useStart == Long.MIN_VALUE ? 0 : (int) (tick - useStart);
			if (useRole == ItemRole.GOLDEN_APPLE || useRole == ItemRole.ENCHANTED_GOLDEN_APPLE) {
				// Count it only when the use lasted about a full consume time or absorption visibly rose.
				if (lastUseTicks >= DEFAULT_CONSUME_TICKS - 2 || t.absorption() > absorptionBeforeUse + 0.5) gapplesObserved++;
			} else if (useRole == ItemRole.HEAL_POTION || useRole == ItemRole.BUFF_POTION) {
				if (lastUseTicks >= DEFAULT_CONSUME_TICKS - 2) drinksObserved++;
			}
			useStart = Long.MIN_VALUE;
		}
		if (t.blocking() && !wasBlocking) {
			blockingSince = tick;
			blockRaises++;
		} else if (!t.blocking() && wasBlocking) {
			lastLowered = tick;
			blockingSince = Long.MIN_VALUE;
		}
		if (t.onGround() && !wasOnGround) lastLanded = tick;
		if (!t.onGround() && wasOnGround && t.velocity().y() > 0.2) lastJump = tick;
		wasUsing = t.usingItem();
		wasBlocking = t.blocking();
		wasOnGround = t.onGround();
		lastOffHand = t.offHand();
		lastHealth = t.health();
		lastAbsorption = t.absorption();
		lastPos = t.pos();
	}

	private static ItemRole consumableRole(EntityView t) {
		for (ItemDescriptor d : new ItemDescriptor[] {t.mainHand(), t.offHand()}) {
			if (d == null) continue;
			Set<ItemRole> r = ItemClassifier.roles(d);
			for (ItemRole role : new ItemRole[] {ItemRole.ENCHANTED_GOLDEN_APPLE, ItemRole.GOLDEN_APPLE, ItemRole.HEAL_POTION,
					ItemRole.BUFF_POTION, ItemRole.FOOD, ItemRole.SHIELD, ItemRole.BOW, ItemRole.CROSSBOW, ItemRole.TRIDENT}) {
				if (r.contains(role)) return role;
			}
		}
		return null;
	}

	// ------------------------------------------------------------------ queries (all honest about uncertainty)

	public long lastSwing() {
		return lastSwing;
	}

	public long lastWhiff() {
		return lastWhiff;
	}

	public double whiffConfidence() {
		return whiffConfidence;
	}

	public int swingsSeen() {
		return swingsSeen;
	}

	public int whiffsSeen() {
		return whiffsSeen;
	}

	public long lastTotemPop() {
		return lastTotemPop;
	}

	public int totemsPopped() {
		return totemsPopped;
	}

	public long shieldDisabledAt() {
		return shieldDisabledAt;
	}

	public int shieldDisables() {
		return shieldDisables;
	}

	public long shieldBrokeAt() {
		return shieldBrokeAt;
	}

	/**
	 * Estimated probability that their shield is still disabled: 0.7 inside the estimated cooldown (the scale is a
	 * per-item component we cannot see), 0 once they visibly block again or the estimate has run out.
	 */
	public double shieldDisabledConfidence(long tick, boolean blockingNow) {
		if (shieldDisabledAt == Long.MIN_VALUE || blockingNow) return 0;
		long age = tick - shieldDisabledAt;
		return age >= 0 && age < SHIELD_DISABLE_TICKS_ESTIMATE ? 0.7 : 0;
	}

	/** Item role they are using right now (observed flag + visible item), or null. */
	public ItemRole usingRole() {
		return wasUsing ? useRole : null;
	}

	/** Ticks they have been using the current item, or -1. */
	public int useTicks(long tick) {
		return wasUsing && useStart != Long.MIN_VALUE ? (int) (tick - useStart) : -1;
	}

	public int gapplesObserved() {
		return gapplesObserved;
	}

	public int drinksObserved() {
		return drinksObserved;
	}

	public long blockingSince() {
		return blockingSince;
	}

	public long lastLowered() {
		return lastLowered;
	}

	public int blockRaises() {
		return blockRaises;
	}

	public long lastLanded() {
		return lastLanded;
	}

	public long lastJump() {
		return lastJump;
	}

	public long pearlThrownAt() {
		return pearlThrownAt;
	}

	public Vec3d pearlPos() {
		return pearlPos;
	}

	public Vec3d pearlVelocity() {
		return pearlVel;
	}

	public long pearlLandedAt() {
		return pearlLandedAt;
	}

	public Vec3d pearlLandPos() {
		return pearlLandPos;
	}

	public int pearlsObserved() {
		return pearlsObserved;
	}

	public long potionThrownAt() {
		return potionThrownAt;
	}

	public int potionsObserved() {
		return potionsObserved;
	}

	public double healthAtPop() {
		return healthAtPop;
	}

	/** Everything we hold about this opponent, observed facts first, then estimates; expired estimates dropped. */
	/** Compact one-line summary of the current facts (diagnostics). */
	public String summary(long tick) {
		List<Fact> f = facts(tick);
		if (f.isEmpty()) return "nothing observed yet";
		StringBuilder b = new StringBuilder();
		for (Fact x : f) b.append(b.length() == 0 ? "" : "; ").append(x.key()).append(' ').append(x.text())
				.append(x.source() == Source.OBSERVED ? "" : " (est.)");
		return b.toString();
	}

		public List<Fact> facts(long tick) {
		List<Fact> out = new ArrayList<>();
		if (swingsSeen > 0) out.add(new Fact("swings", swingsSeen + " seen, " + whiffsSeen + " judged misses", Source.OBSERVED,
				1.0, lastSwing, Long.MAX_VALUE));
		if (totemsPopped > 0) out.add(new Fact("totems", totemsPopped + " used (remaining unknown)", Source.OBSERVED, 1.0,
				lastTotemPop, Long.MAX_VALUE));
		if (gapplesObserved > 0) out.add(new Fact("gapples", gapplesObserved + " eaten (remaining unknown)", Source.OBSERVED,
				0.9, lastUseEnd, Long.MAX_VALUE));
		if (pearlsObserved > 0) out.add(new Fact("pearls", pearlsObserved + " thrown near them", Source.OBSERVED, 0.8,
				pearlThrownAt, Long.MAX_VALUE));
		if (potionsObserved > 0) out.add(new Fact("potions", potionsObserved + " thrown near them", Source.OBSERVED, 0.8,
				potionThrownAt, Long.MAX_VALUE));
		if (shieldDisables > 0) out.add(new Fact("shield", shieldDisables + " disables heard", Source.OBSERVED, 0.9,
				shieldDisabledAt, Long.MAX_VALUE));
		if (shieldBrokeAt != Long.MIN_VALUE) out.add(new Fact("shield", "broke (durability)", Source.OBSERVED, 1.0, shieldBrokeAt,
				Long.MAX_VALUE));
		double sd = shieldDisabledConfidence(tick, wasBlocking);
		if (sd > 0) out.add(new Fact("shield", "probably still disabled", Source.ESTIMATED, sd, shieldDisabledAt,
				shieldDisabledAt + SHIELD_DISABLE_TICKS_ESTIMATE));
		if (wasUsing && useRole != null) out.add(new Fact("using", useRole.name().toLowerCase(Locale.ROOT) + " for "
				+ useTicks(tick) + " t", Source.OBSERVED, 1.0, useStart, Long.MAX_VALUE));
		if (lastWhiff != Long.MIN_VALUE && tick - lastWhiff < 20) out.add(new Fact("whiff", "their last swing missed",
				Source.ESTIMATED, whiffConfidence, lastWhiff, lastWhiff + 20));
		return out;
	}
}
