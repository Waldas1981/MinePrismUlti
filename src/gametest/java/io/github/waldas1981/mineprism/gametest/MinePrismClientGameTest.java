package io.github.waldas1981.mineprism.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.waldas1981.mineprism.client.AgentController;
import io.github.waldas1981.mineprism.client.MinePrismClient;
import io.github.waldas1981.mineprism.client.control.AgentInput;
import io.github.waldas1981.mineprism.client.ui.ControlScreen;
import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * End-to-end scenarios in a real Minecraft 26.3 client with an integrated server (run with
 * {@code ./gradlew runClientGameTest} or {@code runProductionClientGameTest}). Each step throws AssertionError on
 * failure, which fails the Gradle task.
 */
public class MinePrismClientGameTest implements FabricClientGameTest {
	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}

	/** Progress marker; CI requires the final PASSED marker so a test that never ran cannot pass silently. */
	private static void step(String message) {
		System.out.println("[MinePrism gametest] " + message);
	}

	private static AgentController ctl() {
		return MinePrismClient.controller();
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		step("1 key mapping: begin");
		// 1. The key mapping is registered, visible in Controls and bound to '[' by default.
		context.runOnClient(mc -> {
			KeyMapping key = MinePrismClient.openKey();
			check(key != null, "key mapping not registered");
			check(KeyMappingHelper.getBoundKeyOf(key).getValue() == InputConstants.KEY_LBRACKET,
					"default key is not '['");
			check(Arrays.asList(mc.options.keyMappings).contains(key), "key mapping not listed in Controls");
		});

		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			sp.getConnection().waitForChunksRender();
			sp.getServer().runCommand("difficulty easy");
			sp.getServer().runCommand("gamemode survival @a");

			step("2 panel opens: begin");
			// 2. Pressing '[' opens the control panel.
			context.getInput().pressKey(InputConstants.KEY_LBRACKET);
			context.waitForScreen(ControlScreen.class);
			context.takeScreenshot("mineprism_control_panel");
			context.setScreen(() -> null);
			context.waitTick();

			step("3 engage husk: begin");
			// 3. Engage a stationary husk (does not burn in daylight) with a sword and land at least one hit.
			sp.getServer().runCommand("give @a minecraft:diamond_sword");
			sp.getServer().runCommand(
					"execute as @a at @s run summon minecraft:husk ~ ~ ~4 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
			context.waitTicks(10);
			context.runOnClient(mc -> {
				AgentConfig c = ctl().config();
				c.targetMode = AgentConfig.TargetMode.NEAREST_LIVING;
				c.pauseOnManualInput = false;
				c.allowExplosives = false;
				c.seed = 12345L;
				String err = ctl().start(mc);
				check(err == null, "start failed: " + err);
			});
			// The input is installed by the controller on the next client tick, not synchronously by start().
			context.waitTicks(2);
			context.runOnClient(mc -> {
				check(ctl().agent().state() == Agent.State.RUNNING,
						"agent not running: " + ctl().agent().stateReason());
				check(mc.player.input instanceof AgentInput, "agent input not installed");
			});
			context.waitFor(mc -> ctl().agent().attacksIssued() > 0, 600);
			context.waitFor(mc -> huskHealth(mc) < 20f, 200);
			context.runOnClient(mc -> step("3 husk health now " + huskHealth(mc) + ", attacks issued "
					+ ctl().agent().attacksIssued()));
			context.takeScreenshot("mineprism_engaging");

			step("4 stop releases inputs: begin");
			// 4. Stop releases every input immediately.
			context.runOnClient(mc -> {
				ctl().stop("game test");
				check(ctl().agent().state() == Agent.State.STOPPED, "not stopped");
				check(!(mc.player.input instanceof AgentInput), "agent input still installed after stop");
				check(!mc.options.keyUse.isDown(), "use key still held after stop");
			});

			step("5 screen pause: begin");
			// 5. A foreign screen makes the running agent hold still without stopping.
			context.runOnClient(mc -> check(ctl().start(mc) == null, "restart failed"));
			context.getInput().pressKey(options -> options.keyInventory);
			context.waitTicks(5);
			context.runOnClient(mc -> {
				check(ctl().agent().state() == Agent.State.RUNNING, "agent should keep running behind a screen");
				check(ctl().agent().lastLabel().contains("screen"), "agent should be waiting for the screen");
			});
			context.setScreen(() -> null);
			context.waitTicks(2);

			step("5a attack button held at resume is ignored: begin");
			// 5a. Reproduces a user report: the click on our own Start/Resume button reached the game as
			// "attack held" and paused the agent immediately. Keys already down at start/resume must be ignored
			// until released; a fresh press must pause; idling must hand control back.
			context.getInput().holdKey(options -> options.keyAttack);
			context.waitTick();
			context.runOnClient(mc -> {
				ctl().config().pauseOnManualInput = true;
				ctl().config().autoResumeSeconds = 2;
				ctl().applyConfig();
				ctl().pause("test");
				ctl().resume();
			});
			context.waitTicks(10);
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING,
					"held-over attack button paused the agent: " + ctl().agent().stateReason()));
			context.getInput().releaseKey(options -> options.keyAttack);
			context.waitTicks(3);
			context.getInput().holdKey(options -> options.keyAttack);
			context.waitFor(mc -> ctl().agent().state() == Agent.State.PAUSED, 20);
			context.runOnClient(mc -> check(ctl().agent().stateReason().contains("attack button"),
					"wrong reason: " + ctl().agent().stateReason()));
			context.getInput().releaseKey(options -> options.keyAttack);
			context.waitFor(mc -> ctl().agent().state() == Agent.State.RUNNING, 80);
			context.runOnClient(mc -> step("5a fresh click paused, idle took over again"));

			step("5b manual input pauses, then takes over again: begin");
			// 5b. Holding a movement key pauses the agent and hands control back. While the player keeps
			// giving input the countdown restarts; once idle for autoResumeSeconds the agent takes over.
			context.runOnClient(mc -> {
				ctl().config().pauseOnManualInput = true;
				ctl().config().autoResumeSeconds = 2; // 40 ticks, shorter than the 5 s default to keep the test fast
				ctl().applyConfig();
			});
			context.getInput().holdKey(options -> options.keyUp);
			context.waitFor(mc -> ctl().agent().state() == Agent.State.PAUSED, 40);
			context.runOnClient(mc -> check(!(mc.player.input instanceof AgentInput),
					"agent input still installed while paused"));
			context.waitTicks(60); // still holding the key: must stay paused past the 40-tick delay
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.PAUSED,
					"took over while the player was still pressing a key"));
			context.getInput().releaseKey(options -> options.keyUp);
			context.waitTicks(25);
			context.runOnClient(mc -> {
				check(ctl().agent().state() == Agent.State.PAUSED, "took over before the idle delay");
				check(ctl().autoResumeTicksLeft() > 0, "no take-over countdown pending");
			});
			context.waitFor(mc -> ctl().agent().state() == Agent.State.RUNNING, 60);
			context.runOnClient(mc -> {
				step("5b took over again after idle");
				ctl().config().pauseOnManualInput = false;
				ctl().applyConfig();
			});
			context.waitTicks(2);
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING,
					"resume failed: " + ctl().agent().stateReason()));

			step("5c mouse look: begin");
			// 5c. Key detection must not react to view changes; with "pause on mouse look" on, small jitter
			// is ignored but sustained turning pauses with a "mouse look" reason.
			context.runOnClient(mc -> {
				ctl().config().pauseOnManualInput = true;
				ctl().config().pauseOnMouseLook = false;
				ctl().config().autoResumeSeconds = 0; // this scenario checks the pause itself
				ctl().applyConfig();
			});
			for (int i = 0; i < 10; i++) {
				context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 15f));
				context.waitTick();
			}
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING,
					"view change paused although mouse-look detection is off: " + ctl().agent().stateReason()));
			context.runOnClient(mc -> {
				ctl().config().pauseOnMouseLook = true;
				ctl().applyConfig();
				ctl().pause("test");
				ctl().resume(); // restarts the grace period
			});
			context.waitTicks(25);
			for (int i = 0; i < 10; i++) {
				context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 1f));
				context.waitTick();
			}
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING,
					"small view jitter paused the agent: " + ctl().agent().stateReason()));
			for (int i = 0; i < 8; i++) {
				context.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 12f));
				context.waitTick();
			}
			context.runOnClient(mc -> {
				check(ctl().agent().state() == Agent.State.PAUSED, "sustained mouse look did not pause");
				check(ctl().agent().stateReason().contains("mouse look"), "wrong reason: " + ctl().agent().stateReason());
				step("5c reason shown: " + ctl().agent().stateReason());
				ctl().config().pauseOnManualInput = false;
				ctl().config().pauseOnMouseLook = false;
				ctl().applyConfig();
				ctl().resume();
			});
			context.waitTicks(2);
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING, "resume after 5c failed"));

			step("6 death stops agent: begin");
			// 6. Death stops the agent (default stopOnDeath) and releases inputs.
			sp.getServer().runCommand("kill @a");
			context.waitFor(mc -> ctl().agent().state() == Agent.State.STOPPED, 100);
			context.runOnClient(mc -> check(!(mc.player.input instanceof AgentInput), "input not released on death"));
			context.runOnClient(mc -> mc.player.respawn());
			context.waitFor(mc -> mc.player != null && mc.player.isAlive(), 200);
			context.setScreen(() -> null);
			context.waitTicks(2);

			// Restart so the world closes under a RUNNING agent (scenario 7).
			context.runOnClient(mc -> check(ctl().start(mc) == null, "restart after respawn failed"));
			context.waitTicks(2);
			context.runOnClient(mc -> check(ctl().agent().state() == Agent.State.RUNNING, "not running before leaving"));
		}

		step("7 left world: begin");
		// 7. Leaving the world leaves the agent stopped.
		context.waitTicks(2);
		context.runOnClient(mc -> {
			check(ctl().agent().state() == Agent.State.STOPPED, "running agent not stopped after leaving the world");
			check(!mc.options.keyUse.isDown(), "use key held after leaving the world");
		});
		step("MINEPRISM_GAMETEST_PASSED all 10 scenarios");
	}

	private static float huskHealth(Minecraft mc) {
		float best = Float.MAX_VALUE;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof LivingEntity le && !(e instanceof Player) && e.getType().toString().contains("husk")) {
				best = Math.min(best, le.getHealth());
			}
		}
		return best;
	}
}
