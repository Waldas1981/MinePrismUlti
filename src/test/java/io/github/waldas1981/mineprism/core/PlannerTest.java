package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.planner.Goal;
import io.github.waldas1981.mineprism.core.planner.Situation;
import io.github.waldas1981.mineprism.core.planner.UtilityPlanner;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PlannerTest {
	static Situation sit(double dist, double hp, boolean canHeal, boolean hazard) {
		return new Situation(true, dist, true, 3.0, hp, 1.0, canHeal, true, hazard, false, false, false, false, true, false,
				false, false, false, false, 1, false, true, 0.3, 0.45, 0.5);
	}

	@Test
	public void basicGoalChoices() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		assertEquals(Goal.CHASE, p.decide(0, sit(15, 1.0, true, false), 0));
		p.reset(100);
		assertEquals(Goal.ENGAGE, p.decide(100, sit(2.5, 1.0, true, false), 0));
		p.reset(200);
		assertEquals(Goal.HEAL, p.decide(200, sit(10, 0.35, true, false), 0));
		p.reset(300);
		assertEquals("critical and cannot heal → escape", Goal.ESCAPE, p.decide(300, sit(3, 0.2, false, false), 0));
		p.reset(400);
		assertEquals(Goal.RECOVER, p.decide(400, sit(3, 1.0, true, true), 0));
	}

	@Test
	public void emergencyPreemptsCommitment() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		p.decide(0, sit(15, 1.0, true, false), 0); // CHASE, minCommit 10
		assertEquals(Goal.RECOVER, p.decide(1, sit(15, 1.0, true, true), 0));
	}

	@Test
	public void hysteresisPreventsFlipFlopAtReachBoundary() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		List<Goal> goals = new ArrayList<>();
		// Distance oscillates around the engage threshold (reach + 0.5 = 3.5) every tick.
		for (int t = 0; t < 200; t++) {
			double d = (t % 2 == 0) ? 3.45 : 3.55;
			goals.add(p.decide(t, sit(d, 1.0, true, false), -d));
		}
		int switches = 0;
		for (int i = 1; i < goals.size(); i++) if (goals.get(i) != goals.get(i - 1)) switches++;
		// Raw scores alone would switch every tick (~199 times); commitment + hysteresis keep it bounded.
		assertEquals(true, switches < 30);
	}

	@Test
	public void timeoutSuppressesGoalWithoutProgress() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		// Target 20 blocks away and never getting closer; inventory work is available as an alternative.
		Situation far = new Situation(true, 20, true, 3.0, 1.0, 1.0, true, true, false, false, false, false, false, true,
				false, false, false, false, false, 1, true, true, 0.3, 0.45, 0.5);
		Goal g = null;
		int t;
		for (t = 0; t < 400; t++) {
			g = p.decide(t, far, -20); // never gets closer
			if (g != Goal.CHASE) break;
		}
		assertNotEquals("chase must time out", Goal.CHASE, g);
		assertEquals(Goal.RESTOCK, g);
		assertEquals(true, t >= Goal.CHASE.timeout);
	}

	@Test
	public void sameSeedSameDecisions() {
		List<Goal> a = run(42), b = run(42);
		assertEquals(a, b);
	}

	private static List<Goal> run(long seed) {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(seed), 0.3);
		SeededRandom env = new SeededRandom(7);
		List<Goal> out = new ArrayList<>();
		for (int t = 0; t < 300; t++) {
			out.add(p.decide(t, sit(env.range(1, 20), env.range(0.2, 1), env.chance(0.5), false), env.range(-20, 0)));
		}
		return out;
	}
}
