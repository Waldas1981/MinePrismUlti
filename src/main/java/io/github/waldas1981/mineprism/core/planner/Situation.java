package io.github.waldas1981.mineprism.core.planner;

/**
 * Features extracted from a snapshot for goal scoring. Fractions are 0..1; distances in blocks.
 * Opponent-related values are estimates from client-visible data.
 */
public record Situation(boolean hasTarget, double distance, boolean targetVisible, double reach, double selfHealth,
		double targetHealth, boolean canHeal, boolean healReady, boolean inHazard, boolean onFireOrBurning,
		boolean dangerousFall, boolean lowFood, boolean hasRanged, boolean attackReady, boolean recentlyHurt,
		boolean targetBlocking, boolean haveShieldBreaker, boolean haveShield, boolean targetAttackingUs,
		int nearbyEnemies, boolean inventoryNeedsWork, boolean canEscape, double retreatThreshold, double healThreshold,
		double aggression) {
}
