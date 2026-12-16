package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.combat.ExplosionModel;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * The risk gate: before walking into a fight, compare the worst damage the next {@link #HORIZON_TICKS} ticks can
 * bring with what we can absorb, and do not walk into a burst that kills.
 * <ul>
 * <li>Worst case = the target and every other enemy close enough hitting with full-charge crits at its weapon's rate (capped by the
 * 10-tick hurt cooldown), after our armour, plus the biggest end crystal / primed TNT blast at our feet.</li>
 * <li>Buffer = health + absorption. A totem in either hand turns one lethal hit into 1 health.</li>
 * <li>{@link Verdict#GO}: buffer ≥ worst × {@link #MARGIN} (more after deaths, see {@link DeathMemory}), or no exit (cornered: fighting is the best option).</li>
 * <li>{@link Verdict#PREPARE}: short of the margin, the threat still {@link #PREPARE_DISTANCE} away and something
 * fixes it now: a totem to put in hand, a golden apple for absorption.</li>
 * <li>{@link Verdict#RETREAT}: the worst case kills (no totem in hand) and nothing can be fixed in time; or short
 * of the margin with two or more stacked risks (armour under 20 %, food 6 or less, two or more enemies).</li>
 * </ul>
 * Estimates from client-visible data: enemy effects (Strength) and enchantments are not visible, so a weapon's
 * listed damage is used.
 */
public final class RiskGate {
	private RiskGate() {
	}

	/** 3 s. */
	public static final int HORIZON_TICKS = 60;
	public static final double MARGIN = 1.5;
	/** Threats farther than this can be prepared for (pre-fight buffs abort under 7). */
	public static final double PREPARE_DISTANCE = 8.0;
	/** Other melee threats are counted fully within this distance, half up to {@link #FAR} (the target always fully). */
	public static final double NEAR = 6.0, FAR = 12.0;

	public enum Verdict {
		GO, PREPARE, RETREAT
	}

	public record Result(Verdict verdict, double worstCase, double buffer, boolean totemInHand, double nearest,
			List<String> reasons) {
		public String summary() {
			return String.format(java.util.Locale.ROOT, "worst %.1f in 3 s vs %.1f health%s; %s", worstCase, buffer,
					totemInHand ? " + totem" : "", String.join(", ", reasons));
		}
	}

	/** Damage one enemy can deal us in the horizon with melee, after our armour. */
	public static double meleeBurst(EntityView e, SelfView s, DamageModel.Difficulty difficulty) {
		ItemDescriptor w = e.mainHand();
		double dmg = w == null || Double.isNaN(w.attackDamage()) ? (e.kind() == EntityView.Kind.PLAYER ? 1.0 : 3.0)
				: w.attackDamage();
		double speed = w == null || Double.isNaN(w.attackSpeed()) ? (e.kind() == EntityView.Kind.PLAYER ? 4.0 : 1.0)
				: w.attackSpeed();
		double interval = Math.max(10, 20.0 / Math.max(0.1, speed)); // hurt cooldown: at most one hit per 10 ticks
		int hits = (int) Math.floor(HORIZON_TICKS / interval);
		double perHit = dmg * (e.kind() == EntityView.Kind.PLAYER ? 1.5 : 1.0); // players can crit
		if (e.kind() != EntityView.Kind.PLAYER) perHit = DamageModel.difficultyScaled(perHit, difficulty);
		perHit = DamageModel.afterArmor(perHit, s.armor(), s.toughness());
		perHit = DamageModel.afterResistance(perHit, s.effectAmplifier("minecraft:resistance"));
		return perHit * hits;
	}

	/** Damage we can deal {@code target} in the horizon with our best melee weapon (full-charge crits). */
	public static double ourBurst(SelfView s, EntityView target) {
		double best = burst(1.0, 4.0, target.armor()); // fist
		for (ItemDescriptor d : s.inventory()) {
			if (d == null || d.isEmpty() || d.isBroken() || Double.isNaN(d.attackDamage()) || Double.isNaN(d.attackSpeed())) continue;
			best = Math.max(best, burst(d.attackDamage(), d.attackSpeed(), target.armor()));
		}
		return best;
	}

	/** Full-charge crits at the weapon's rate (at most one per 10-tick hurt cooldown) over the horizon, after armour. */
	static double burst(double damage, double speed, double armor) {
		double interval = Math.max(10, 20.0 / Math.max(0.1, speed));
		return DamageModel.afterArmor(damage * 1.5, armor, 0) * Math.floor(HORIZON_TICKS / interval);
	}

	static boolean hostile(EntityView e) {
		return !e.sameTeam() && (e.kind() == EntityView.Kind.PLAYER || e.kind() == EntityView.Kind.HOSTILE);
	}

	static boolean totemInHand(SelfView s) {
		return s.mainHand().deathProtection() || s.offHand().deathProtection();
	}

	/**
	 * @param target the opponent we are about to fight (always counted while within {@link #FAR})
	 * @param exit   whether there is a way out right now (open ground away from the threat, or a ready pearl)
	 */
	public static Result assess(Snapshot snap, EntityView target, boolean exit) {
		return assess(snap, target, exit, null);
	}

	/** As {@link #assess(Snapshot, EntityView, boolean)}, tightened by what earlier deaths taught ({@code null}: none). */
	public static Result assess(Snapshot snap, EntityView target, boolean exit, DeathMemory lessons) {
		SelfView s = snap.self();
		double margin = lessons == null ? MARGIN : lessons.margin();
		List<String> why = new ArrayList<>();
		double worst = 0, nearest = Double.POSITIVE_INFINITY;
		int enemies = 0;
		for (EntityView e : snap.entities()) {
			double d = e.pos().distanceTo(s.pos());
			boolean isTarget = target != null && e.id() == target.id();
			if ((isTarget || hostile(e)) && d <= FAR && e.kind() != EntityView.Kind.END_CRYSTAL
					&& e.kind() != EntityView.Kind.TNT) {
				if (e.health() <= 0) continue;
				enemies++;
				nearest = Math.min(nearest, d);
				// The opponent we walk up to counts fully; others fully within NEAR, half up to FAR.
				worst += meleeBurst(e, s, snap.difficulty()) * (isTarget || d <= NEAR ? 1.0 : 0.5);
			}
		}
		double blast = 0;
		for (EntityView e : snap.entities()) {
			double power = e.kind() == EntityView.Kind.END_CRYSTAL ? 6 : e.kind() == EntityView.Kind.TNT ? 4 : 0;
			if (power == 0) continue;
			double toUs = e.pos().distanceTo(s.pos());
			if (toUs > 8) continue;
			// Our own crystals go down next to the opponent; one closer to us than to them was put there for us.
			if (e.kind() == EntityView.Kind.END_CRYSTAL && target != null && e.pos().distanceTo(target.pos()) < toUs) continue;
			double b = ExplosionModel.playerDamage(power, e.pos(), s.pos(), 1.0, s.armor(), s.toughness(), 0,
					s.effectAmplifier("minecraft:resistance"), snap.difficulty());
			if (b > blast) blast = b;
			nearest = Math.min(nearest, e.pos().distanceTo(s.pos()));
		}
		if (blast > 0) {
			blast *= lessons == null ? 1.0 : lessons.blastWeight();
			worst += blast;
			why.add(String.format(java.util.Locale.ROOT, "explosive in range (%.1f)", blast));
		}
		double buffer = s.health() + s.absorption();
		boolean totem = totemInHand(s);
		if (worst <= 0) return new Result(Verdict.GO, 0, buffer, totem, nearest, List.of("no threat in range"));

		boolean lethal = worst >= buffer;
		boolean marginOk = buffer >= worst * margin;
		// Stacked risks.
		int stacked = 0;
		if (enemies >= 2) {
			stacked++;
			why.add(enemies + " enemies");
		}
		if (s.food() <= 6) {
			stacked++;
			why.add("food " + s.food() + " (cannot sprint)");
		}
		for (int slot = SelfView.ARMOR_FEET; slot <= SelfView.ARMOR_HEAD; slot++) {
			double f = s.slot(slot).durabilityFraction();
			if (!s.slot(slot).isEmpty() && !Double.isNaN(f) && f < 0.2) {
				stacked++;
				why.add("armour under 20 %");
				break;
			}
		}
		if (marginOk) {
			why.add(0, "margin ok");
			return new Result(Verdict.GO, worst, buffer, totem, nearest, why);
		}
		// The damage race: if they die first, a burst that could kill us never finishes.
		if (target != null && blast <= 0) {
			double ours = ourBurst(s, target);
			double theirBuffer = target.health() + target.absorption();
			if (ours > 0 && theirBuffer / ours <= buffer / worst) {
				why.add(0, String.format(java.util.Locale.ROOT, "we win the damage race (%.1f vs their %.1f)", ours,
						theirBuffer));
				return new Result(Verdict.GO, worst, buffer, totem, nearest, why);
			}
		}
		if (!exit) {
			why.add(0, "no exit: fight");
			return new Result(Verdict.GO, worst, buffer, totem, nearest, why);
		}
		// What can be fixed before they arrive.
		boolean totemToEquip = !totem && hasRole(s, ItemRole.TOTEM);
		boolean gapple = s.absorption() <= 0 && hasRole(s, ItemRole.GOLDEN_APPLE) && s.cooldown("minecraft:golden_apple") <= 0;
		boolean time = nearest >= PREPARE_DISTANCE;
		if (time && (totemToEquip || gapple)) {
			why.add(0, totemToEquip ? "put a totem in hand first" : "eat a golden apple first");
			return new Result(Verdict.PREPARE, worst, buffer, totem, nearest, why);
		}
		if (lethal && !totem) {
			why.add(0, "the worst case kills");
			return new Result(Verdict.RETREAT, worst, buffer, totem, nearest, why);
		}
		if (enemies >= 2 && lessons != null && lessons.retreatWhenOutnumbered()) {
			why.add(0, "short of the margin and outnumbered (died outnumbered before)");
			return new Result(Verdict.RETREAT, worst, buffer, totem, nearest, why);
		}
		if (stacked >= 2) {
			why.add(0, "short of the margin with stacked risks");
			return new Result(Verdict.RETREAT, worst, buffer, totem, nearest, why);
		}
		why.add(0, totem ? "short of the margin, totem in hand" : "short of the margin");
		return new Result(Verdict.GO, worst, buffer, totem, nearest, why);
	}

	static boolean hasRole(SelfView s, ItemRole r) {
		for (ItemDescriptor d : s.inventory()) if (ItemClassifier.roles(d).contains(r)) return true;
		return false;
	}
}
