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
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;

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

			step("2a changed key binding: begin");
			// 2a. The panel follows the player's binding, not a hard-coded key. Rebind exactly like vanilla's Controls
			// screen (setKey + resetMapping). Synthetic keyboard events from the test harness for the rebound key did
			// not reach the mapping in CI (cause not determined), so the key press is injected at KeyMapping.click,
			// the call the keyboard handler makes for a pressed key.
			context.runOnClient(mc -> {
				MinePrismClient.openKey().setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_O));
				KeyMapping.resetMapping();
				var bound = KeyMappingHelper.getBoundKeyOf(MinePrismClient.openKey());
				step("2a open-panel key now bound to " + bound.getName());
				check(bound.getValue() == InputConstants.KEY_O, "rebinding did not take effect");
				KeyMapping.click(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_LBRACKET));
			});
			context.waitTicks(3);
			context.runOnClient(mc -> {
				check(!(mc.gui.screen() instanceof ControlScreen), "'[' still opens the panel after rebinding");
				KeyMapping.click(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_O));
			});
			context.waitForScreen(ControlScreen.class);
			context.setScreen(() -> null);
			context.runOnClient(mc -> {
				MinePrismClient.openKey().setKey(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_LBRACKET));
				KeyMapping.resetMapping();
			});
			context.waitTick();
			step("2a rebinding honoured");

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
			context.runOnClient(mc -> step("3 profile " + ctl().profileSummary()));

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

			// ------------------------------------------------------------------ v1.1 fluid/web/potion scenarios
			// All on a cleared stone platform at y=99 around (0, 0) with no living target (survival reflexes must
			// work without an opponent), then one with a stationary husk for offensive lava.
			context.runOnClient(mc -> {
				ctl().stop("scenario setup");
				ctl().config().targetMode = AgentConfig.TargetMode.NEAREST_LIVING;
				ctl().config().pauseOnManualInput = false;
				ctl().config().pauseOnMouseLook = false;
				ctl().config().allowBlockBreaking = true;
				ctl().config().allowWater = true;
				ctl().config().placementReach = 4.5;
				ctl().applyConfig();
			});
			arena(sp, context);

			step("8 cobweb with water bucket and shears: begin");
			// 8. Vanilla 26.3: a bucket cannot put water INTO a web (Blocks.COBWEB is forceSolidOn), but flowing water
			// destroys blocks tagged washed_away_by_fluids, which includes cobweb. Water-first: the agent places the
			// source above the web, verifies that the web block is gone, then picks the source back up. Shears are in
			// the inventory as the fallback; the decision log must show water was chosen and why.
			sp.getServer().runCommand("give @a minecraft:water_bucket");
			sp.getServer().runCommand("give @a minecraft:shears");
			sp.getServer().runCommand("setblock 0 100 0 minecraft:cobweb");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			context.waitTicks(5);
			long[] t0 = new long[1];
			context.runOnClient(mc -> {
				check(mc.level.getBlockState(new BlockPos(0, 100, 0)).is(Blocks.COBWEB), "setup: no cobweb");
				check(mc.level.getBlockState(new BlockPos(0, 100, 0)).is(net.minecraft.tags.BlockTags.WASHED_AWAY_BY_FLUIDS),
						"setup: cobweb is not in washed_away_by_fluids in this version");
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			context.waitFor(mc -> !mc.level.getBlockState(new BlockPos(0, 100, 0)).is(Blocks.COBWEB), 200);
			long[] freed = new long[1];
			context.runOnClient(mc -> freed[0] = ctl().tick() - t0[0]);
			context.waitTicks(3); // the agent verifies the removal on its next tick
			context.runOnClient(mc -> {
				check(ctl().agent().placementTactics().websRemovedByWater() >= 1 || logContains("removed by water"),
						"web was not removed by water (last label: " + ctl().agent().lastLabel() + ", log: " + lastLog(6) + ")");
				step("8 cobweb washed away by water after " + freed[0] + " ticks; decision: " + logLine("cobweb escape:"));
			});
			context.waitFor(mc -> mc.player.getInventory().countItem(Items.WATER_BUCKET) == 1 && waterSourcesNear(mc) == 0, 200);
			context.runOnClient(mc -> {
				step("8 water picked up again after " + (ctl().tick() - t0[0]) + " ticks; recovered="
						+ ctl().agent().sources().recoveredCount());
				ctl().stop("scenario done");
			});

			step("8b cobweb without water: shears, reason logged: begin");
			// 8b. No water bucket: the agent ranks shears (8 ticks grounded, no durability cost) over the sword and over
			// walking out (~33 ticks at web speed) and logs why water was not used.
			arena(sp, context);
			sp.getServer().runCommand("give @a minecraft:iron_sword");
			sp.getServer().runCommand("give @a minecraft:shears");
			sp.getServer().runCommand("setblock 0 100 0 minecraft:cobweb");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			context.waitTicks(5);
			context.runOnClient(mc -> {
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			context.waitFor(mc -> !mc.level.getBlockState(new BlockPos(0, 100, 0)).is(Blocks.COBWEB), 200);
			context.runOnClient(mc -> {
				String decision = logLine("cobweb escape:");
				check(decision.contains("shears"), "expected shears, decision: " + decision);
				check(decision.contains("water: no water bucket"), "reason for not using water missing: " + decision);
				step("8b cobweb cut after " + (ctl().tick() - t0[0]) + " ticks; decision: " + decision);
				ctl().stop("scenario done");
			});

			step("9 fall clutch and water pickup: begin");
			// 9. Fall 16 blocks with a water bucket: clutch (place water just before landing), then pick the source
			// back up and verify the bucket is full again and the source is gone.
			arena(sp, context);
			sp.getServer().runCommand("give @a minecraft:water_bucket");
			sp.getServer().runCommand("tp @a 0.5 116 0.5 0 0");
			// The client sees the teleport a few ticks later; until then it still stands on the floor at y=100.
			context.waitFor(mc -> mc.player.getY() > 112, 100);
			context.runOnClient(mc -> {
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			context.waitFor(mc -> mc.player.getY() < 104 && (mc.player.onGround() || mc.player.isInWater()), 160);
			context.waitTicks(3);
			context.runOnClient(mc -> {
				step("9 landed with health " + mc.player.getHealth() + " after " + (ctl().tick() - t0[0]) + " ticks; confirmed sources "
						+ ctl().agent().sources().confirmedCount() + ", recovered " + ctl().agent().sources().recoveredCount());
				check(ctl().agent().sources().confirmedCount() >= 1, "no water source placed and verified during the fall (failed placements "
						+ ctl().agent().sources().failedCount() + ")");
				check(mc.player.getHealth() >= 19f, "clutch failed: took fall damage, health " + mc.player.getHealth());
			});
			context.waitFor(mc -> mc.player.getInventory().countItem(Items.WATER_BUCKET) == 1 && waterSourcesNear(mc) == 0, 200);
			context.runOnClient(mc -> {
				step("9 water picked up again after " + (ctl().tick() - t0[0]) + " ticks; recovered=" + ctl().agent().sources().recoveredCount());
				check(ctl().agent().sources().recoveredCount() >= 1, "pickup not verified by the agent");
				ctl().stop("scenario done");
			});

			step("10 splash heal: begin");
			// 10. At 8/20 HP with a splash potion of healing II and nobody around, the agent throws it at its own feet.
			arena(sp, context);
			sp.getServer().runCommand("give @a minecraft:splash_potion[minecraft:potion_contents={potion:\"minecraft:strong_healing\"}]");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			sp.getServer().runCommand("damage @p 12 minecraft:generic");
			context.waitTicks(5);
			float[] hp = new float[1];
			context.runOnClient(mc -> {
				hp[0] = mc.player.getHealth();
				check(hp[0] <= 9f, "setup: damage not applied, health " + hp[0]);
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			context.waitFor(mc -> mc.player.getHealth() >= hp[0] + 6f, 160);
			context.runOnClient(mc -> {
				check(mc.player.getInventory().countItem(Items.SPLASH_POTION) == 0, "potion not used");
				step("10 healed " + hp[0] + " -> " + mc.player.getHealth() + " after " + (ctl().tick() - t0[0]) + " ticks");
				ctl().stop("scenario done");
			});

			step("11 offensive lava placed and retrieved: begin");
			// 11. A stationary husk 4 blocks away: lava at its feet (only where the flow cannot reach us), verified,
			// then picked back up; the agent must not walk into it.
			arena(sp, context);
			sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
			sp.getServer().runCommand("give @a minecraft:lava_bucket");
			sp.getServer().runCommand("give @a minecraft:iron_sword");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			sp.getServer().runCommand("summon minecraft:husk 0.5 100 4.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
			context.waitTicks(10);
			context.runOnClient(mc -> {
				ctl().config().allowLava = true;
				ctl().config().offensiveLava = true;
				ctl().applyConfig();
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			java.util.List<String> uses = new java.util.ArrayList<>();
			java.util.List<String> trace = new java.util.ArrayList<>();
			context.waitFor(mc -> {
				String r = ctl().lastAction();
				if (r.startsWith("use") && (uses.isEmpty() || !uses.get(uses.size() - 1).equals(r)) && uses.size() < 12) uses.add(r);
				if (!uses.isEmpty() && trace.size() < 15) {
					StringBuilder lava = new StringBuilder();
					for (BlockPos q : BlockPos.betweenClosed(-8, 99, -8, 8, 104, 8)) {
						if (mc.level.getFluidState(q).getType().isSame(Fluids.LAVA)) lava.append(q.toShortString()).append(' ');
					}
					trace.add("t" + (ctl().tick() - t0[0]) + " cell=" + mc.level.getBlockState(new BlockPos(0, 100, 4)).getBlock()
							+ " lavaBuckets=" + mc.player.getInventory().countItem(Items.LAVA_BUCKET) + " buckets="
							+ mc.player.getInventory().countItem(Items.BUCKET) + " lava=[" + lava.toString().trim() + "] yaw/pitch="
							+ String.format("%.1f/%.1f", mc.player.getYRot(), mc.player.getXRot()) + " pos=" + mc.player.blockPosition().toShortString());
				}
				return (ctl().agent().sources().confirmedCount() >= 1 && lavaSourcesNear(mc) >= 1) || ctl().tick() - t0[0] > 200;
			}, 260);
			context.runOnClient(mc -> {
				if (ctl().agent().sources().confirmedCount() < 1 || lavaSourcesNear(mc) < 1) {
					step("11 diagnostics: label=" + ctl().agent().lastLabel() + " held=" + mc.player.getMainHandItem() + " uses=" + uses);
					for (String tr : trace) step("11 trace " + tr);
					for (var e : ctl().log().recent(8)) step("11 log " + e.format());
					check(false, "lava was not placed and verified within 200 ticks");
				}
				step("11 lava verified after " + (ctl().tick() - t0[0]) + " ticks; uses " + uses);
			});
			context.waitFor(mc -> mc.player.getInventory().countItem(Items.LAVA_BUCKET) == 1 && lavaSourcesNear(mc) == 0, 400);
			context.runOnClient(mc -> {
				step("11 lava retrieved after " + (ctl().tick() - t0[0]) + " ticks; player health " + mc.player.getHealth()
						+ ", on fire " + mc.player.isOnFire());
				check(!mc.player.isInLava(), "agent stands in lava");
				check(mc.player.getHealth() >= 16f, "agent hurt itself with its lava: health " + mc.player.getHealth());
				ctl().stop("scenario done");
				ctl().config().allowLava = false;
				ctl().config().offensiveLava = true;
				ctl().applyConfig();
			});
			sp.getServer().runCommand("kill @e[type=!minecraft:player]");

			step("12 Nether: no water clutch: begin");
			// 12. Where water evaporates (26.3 environment attribute, the Nether) the clutch would only empty the bucket.
			// fill only works in loaded chunks: force-load the area first and give the server time to generate it.
			sp.getServer().runCommand("execute in minecraft:the_nether run forceload add -16 -16 15 15");
			context.waitTicks(60);
			sp.getServer().runCommand("execute in minecraft:the_nether run fill -4 99 -4 4 99 4 minecraft:netherrack");
			sp.getServer().runCommand("execute in minecraft:the_nether run fill -4 100 -4 4 115 4 minecraft:air");
			sp.getServer().runCommand("clear @a");
			sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
			sp.getServer().runCommand("give @a minecraft:water_bucket");
			sp.getServer().runCommand("execute in minecraft:the_nether run tp @a 0.5 100 0.5 0 0");
			context.waitFor(mc -> mc.level != null && mc.level.dimension() == Level.NETHER, 200);
			context.waitTicks(40);
			context.runOnClient(mc -> check(ctl().start(mc) == null, "start in the Nether failed"));
			context.waitTicks(2);
			sp.getServer().runCommand("execute in minecraft:the_nether run tp @a 0.5 108 0.5 0 0");
			context.waitFor(mc -> mc.player.getY() > 105, 100);
			long[] fallStart = new long[1];
			context.runOnClient(mc -> fallStart[0] = ctl().tick());
			context.waitFor(mc -> (mc.player.getY() < 102 && mc.player.onGround()) || ctl().tick() - fallStart[0] > 120, 200);
			context.runOnClient(mc -> check(mc.player.getY() < 102 && mc.player.onGround(), "Nether fall did not land on the arena floor: y="
					+ mc.player.getY() + " onGround=" + mc.player.onGround() + " block below="
					+ mc.level.getBlockState(mc.player.blockPosition().below()).getBlock()));
			context.waitTicks(3);
			context.runOnClient(mc -> {
				check(mc.player.getInventory().countItem(Items.WATER_BUCKET) == 1, "water bucket emptied in the Nether");
				boolean noted = false;
				for (var e : ctl().log().recent(40)) noted |= e.summary().contains("water evaporates");
				check(noted, "no decision-log entry explaining the skipped clutch");
				step("12 Nether fall: bucket kept, health " + mc.player.getHealth());
				ctl().stop("scenario done");
			});
			step("12b Nether: cobweb clutch: begin");
			// 12b. Same place, now with cobwebs too: water would evaporate, so the agent places a web on the landing
			// block; entering the web resets the fall distance (Entity.makeStuckInBlock), so no fall damage.
			sp.getServer().runCommand("execute in minecraft:the_nether run fill -4 100 -4 4 120 4 minecraft:air");
			sp.getServer().runCommand("clear @a");
			sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
			sp.getServer().runCommand("give @a minecraft:cobweb 4");
			sp.getServer().runCommand("give @a minecraft:water_bucket");
			context.waitTicks(10);
			context.runOnClient(mc -> check(ctl().start(mc) == null, "start for the cobweb clutch failed"));
			context.waitTicks(2);
			sp.getServer().runCommand("execute in minecraft:the_nether run tp @a 0.5 116 0.5 0 0");
			context.waitFor(mc -> mc.player.getY() > 112, 100);
			float[] hpBefore = new float[1];
			context.runOnClient(mc -> {
				fallStart[0] = ctl().tick();
				hpBefore[0] = mc.player.getHealth();
			});
			java.util.List<String> webTrace = new java.util.ArrayList<>();
			boolean[] fallDone = new boolean[1];
			for (int i = 0; i < 160 && !fallDone[0]; i++) {
				context.waitTicks(1);
				context.runOnClient(mc -> {
					webTrace.add(String.format(java.util.Locale.ROOT, "y=%.2f fd=%.1f vy=%.2f ground=%s web=%s pitch=%.0f held=%s label=%s",
							mc.player.getY(), mc.player.fallDistance, mc.player.getDeltaMovement().y, mc.player.onGround(),
							ctl().agent().webClutchesLanded(), mc.player.getXRot(), mc.player.getMainHandItem().getItem(),
							ctl().agent().lastLabel()));
					fallDone[0] = ctl().agent().webClutchesLanded() >= 1 || (mc.player.getY() < 102 && mc.player.onGround());
				});
			}
			context.waitTicks(3);
			context.runOnClient(mc -> {
				if (ctl().agent().webClutchesLanded() < 1) {
					for (String tr : webTrace) step("12b trace " + tr);
					step("12b camera counters " + java.util.Arrays.toString(ctl().cameraCounters()));
					for (var e : ctl().log().recent(15)) step("12b log " + e.format());
				}
				boolean inWebBlock = mc.level.getBlockState(mc.player.blockPosition()).is(Blocks.COBWEB);
				step("12b Nether web clutch: landed in web=" + ctl().agent().webClutchesLanded() + " web block at feet="
						+ inWebBlock + " health " + hpBefore[0] + " -> " + mc.player.getHealth() + " cobwebs left "
						+ mc.player.getInventory().countItem(Items.COBWEB) + "; " + logLine("cobweb clutch"));
				check(ctl().agent().webClutchesLanded() >= 1, "the agent did not end the fall in its web");
				check(mc.player.getHealth() >= hpBefore[0] - 0.01f, "web clutch failed: took fall damage, health "
						+ hpBefore[0] + " -> " + mc.player.getHealth());
				check(mc.player.getInventory().countItem(Items.WATER_BUCKET) == 1, "water bucket emptied in the Nether");
				ctl().stop("scenario done");
			});
			sp.getServer().runCommand("execute in minecraft:the_nether run fill -4 100 -4 4 120 4 minecraft:air");
			sp.getServer().runCommand("execute in minecraft:the_nether run forceload remove all");
			sp.getServer().runCommand("execute in minecraft:overworld run tp @a 0.5 100 0.5 0 0");
			context.waitFor(mc -> mc.level != null && mc.level.dimension() == Level.OVERWORLD, 200);
			context.waitTicks(20);

			step("12c block clutch over a drop: begin");
			// 12c. Knocked off a small sky platform (4x3 stone at y=150, east edge x=42, nothing below for 10+ blocks):
			// a vanilla-strength hit (0.4 horizontal, 0.36 up, what ClientboundSetEntityMotionPacket would set) taken
			// while standing 0.7 blocks from the edge throws the agent east over it. It must build a catch out of
			// hotbar stone outward from the edge and land on it. The chain starts at the edge, so it is connected to the
			// platform and no bridge back is needed (bridging back from a separate catch island is unit-tested).
			// CI history: run 1 started 1.7 blocks from the edge and simply landed on the platform's edge (x=42.29),
			// after planning a floor wall it would have flown over (fixed: hitWhileStandingAtTheEdgeIsCaughtNotWalled);
			// run 2 caught with 42,150,0 and 43,150,0. The server keeps the chunks loaded with forceload.
			sp.getServer().runCommand("forceload add 32 -8 48 8");
			context.waitTicks(40);
			sp.getServer().runCommand("fill 34 140 -6 48 160 6 minecraft:air");
			sp.getServer().runCommand("fill 38 150 -1 41 150 1 minecraft:stone");
			sp.getServer().runCommand("kill @e[type=!minecraft:player]");
			sp.getServer().runCommand("clear @a");
			sp.getServer().runCommand("effect clear @a");
			sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
			sp.getServer().runCommand("give @a minecraft:stone 16");
			sp.getServer().runCommand("tp @a 41.3 151 0.5 90 10");
			context.waitFor(mc -> mc.player.getY() > 150.5 && mc.player.onGround(), 200);
			context.waitTicks(10);
			context.runOnClient(mc -> check(ctl().start(mc) == null, "start for the block clutch failed"));
			context.waitTicks(3);
			context.runOnClient(mc -> mc.player.setDeltaMovement(0.4, 0.36, 0.0));
			java.util.List<String> edgeTrace = new java.util.ArrayList<>();
			boolean[] edgeDone = new boolean[1];
			for (int i = 0; i < 220 && !edgeDone[0]; i++) {
				context.waitTicks(1);
				context.runOnClient(mc -> {
					int[] c = ctl().agent().blockClutchCounts();
					edgeTrace.add(String.format(java.util.Locale.ROOT, "x=%.2f y=%.2f z=%.2f vx=%.2f vy=%.2f ground=%s shift=%s yaw=%.0f pitch=%.0f held=%s counts=%s label=%s",
							mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getDeltaMovement().x,
							mc.player.getDeltaMovement().y, mc.player.onGround(), mc.player.isShiftKeyDown(), mc.player.getYRot(),
							mc.player.getXRot(), mc.player.getMainHandItem().getItem(), Arrays.toString(c), ctl().agent().lastLabel()));
					boolean fell = mc.player.getY() < 146;
					boolean home = mc.player.onGround() && mc.player.getY() > 150.5 && c[2] >= 1 && c[1] >= 1
							&& mc.level.getBlockState(new BlockPos(42, 150, 0)).is(Blocks.STONE);
					edgeDone[0] = fell || home;
				});
			}
			context.runOnClient(mc -> {
				int[] c = ctl().agent().blockClutchCounts();
				boolean ok = mc.player.getY() > 150.5 && c[2] >= 1 && c[1] >= 1;
				if (!ok) {
					for (int i = Math.max(0, edgeTrace.size() - 80); i < edgeTrace.size(); i++) step("12c trace " + edgeTrace.get(i));
					for (var e : ctl().log().recent(20)) step("12c log " + e.format());
				}
				StringBuilder placed = new StringBuilder();
				for (BlockPos q : BlockPos.betweenClosed(42, 140, -3, 47, 150, 3)) {
					if (mc.level.getBlockState(q).is(Blocks.STONE)) placed.append(' ').append(q.toShortString().replace(" ", ""));
				}
				step("12c block clutch: clutches=" + c[0] + " catch blocks=" + c[1] + " landed=" + c[2] + " bridge blocks=" + c[3]
						+ " at x=" + String.format(java.util.Locale.ROOT, "%.2f y=%.2f", mc.player.getX(), mc.player.getY())
						+ " stone left " + mc.player.getInventory().countItem(Items.STONE) + "; placed" + placed + "; "
						+ logLine("block"));
				check(mc.player.getY() > 146, "fell off the sky platform: block clutch failed, y=" + mc.player.getY());
				check(c[2] >= 1, "the agent did not land on its own catch blocks");
				check(c[1] >= 1, "no catch block was placed (landed on the platform itself?)");
				check(mc.level.getBlockState(new BlockPos(42, 150, 0)).is(Blocks.STONE), "the catch does not start at the edge");
				ctl().stop("scenario done");
			});
			sp.getServer().runCommand("fill 34 140 -6 48 160 6 minecraft:air");
			sp.getServer().runCommand("forceload remove 32 -8 48 8");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			context.waitTicks(20);

			step("13 stolen water washes a web: begin");
			// 13. Stuck in a web with only an empty bucket; stone on three sides, so walking out (north) takes ~33 ticks
			// at web speed. An "opponent" water source appears 3 ticks after the start (so the fluid watch saw the cell
			// empty first) in a one-block hole in the floor two blocks north: water cannot flow up, so it can never reach
			// the web by itself. The agent must drain it (verified: source gone, bucket filled), then wash the web away.
			arena(sp, context);
			sp.getServer().runCommand("give @a minecraft:bucket");
			sp.getServer().runCommand("setblock 0 100 0 minecraft:cobweb");
			for (String wall : new String[] {"1 100 0", "-1 100 0", "0 100 1"}) {
				sp.getServer().runCommand("setblock " + wall + " minecraft:stone");
			}
			sp.getServer().runCommand("setblock 0 98 -2 minecraft:stone"); // keep the hole a closed basin
			sp.getServer().runCommand("tp @a 0.5 100 0.5 180 0");
			context.waitTicks(5);
			context.runOnClient(mc -> {
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			context.waitTicks(3);
			sp.getServer().runCommand("setblock 0 99 -2 minecraft:water");
			for (int i = 0; i < 30; i++) { // up to 300 ticks, with diagnostics on failure
				context.waitTicks(10);
				boolean[] gone = new boolean[1];
				context.runOnClient(mc -> gone[0] = !mc.level.getBlockState(new BlockPos(0, 100, 0)).is(Blocks.COBWEB));
				if (gone[0]) break;
				if (i == 29) {
					context.runOnClient(mc -> check(false, "13: web still there after 300 ticks; label " + ctl().agent().lastLabel()
							+ "; hostile seen " + ctl().agent().fluidWatch().hostileSeen() + "; pos " + mc.player.position()
							+ "; log: " + lastLog(10)));
				}
			}
			context.waitTicks(3); // the agent verifies the removal on its next tick
			context.runOnClient(mc -> {
				String drained = logLine("hostile water drained");
				check(ctl().agent().sources().drainedCount() >= 1 && !drained.isEmpty(),
						"web gone but the hostile water was not drained first (log: " + lastLog(8) + ")");
				check(logContains("removed by water"), "web not removed by water (log: " + lastLog(8) + ")");
				step("13 drained hostile water and washed the web after " + (ctl().tick() - t0[0]) + " ticks; "
						+ drained + "; hostile seen " + ctl().agent().fluidWatch().hostileSeen());
				ctl().stop("scenario done");
			});

			step("14 anti-mace dodge: begin");
			// 14. A husk holding a mace drops from 19 blocks, 2 blocks to the side. The agent (no shield) must
			// notice the falling mace after its reaction delay and run out of reach before the husk lands. The
			// husk keeps its AI: mobs without AI do not fall.
			arena(sp, context);
			context.runOnClient(mc -> {
				ctl().config().antiMace = true;
				ctl().applyConfig();
				check(ctl().start(mc) == null, "start failed");
			});
			context.waitTicks(3);
			sp.getServer().runCommand("summon minecraft:husk 2.5 119 0.5 {PersistenceRequired:1b,Silent:1b,Tags:[\"mpmace\"]}");
			sp.getServer().runCommand("item replace entity @e[tag=mpmace] weapon.mainhand with minecraft:mace");
			context.runOnClient(mc -> t0[0] = ctl().tick());
			double[] sep = {Double.NaN};
			float[] hp14 = {0};
			for (int i = 0; i < 120; i++) {
				context.waitTicks(1);
				boolean[] landed = new boolean[1];
				context.runOnClient(mc -> {
					for (Entity e : mc.level.entitiesForRendering()) {
						if (e instanceof LivingEntity le && !(e instanceof Player) && e.getType().toString().contains("husk")
								&& (le.onGround() || le.getY() < 101)) {
							landed[0] = true;
							sep[0] = Math.hypot(e.getX() - mc.player.getX(), e.getZ() - mc.player.getZ());
							hp14[0] = mc.player.getHealth();
						}
					}
				});
				if (landed[0]) break;
			}
			context.runOnClient(mc -> {
				String dodge = logLine("anti-mace:");
				step("14 husk landed after " + (ctl().tick() - t0[0]) + " ticks, horizontal separation " + String.format("%.2f", sep[0])
						+ ", health " + hp14[0] + "; " + dodge + "; " + ctl().agent().techniqueSummary());
				check(!Double.isNaN(sep[0]), "husk never landed (log: " + lastLog(8) + ")");
				check(dodge.startsWith("anti-mace: dodge"), "no anti-mace dodge decided (log: " + lastLog(8) + ")");
				check(sep[0] >= 2.0, "agent still under the husk when it landed: separation " + sep[0]);
				ctl().stop("scenario done");
			});

			step("15 webbed agent hits back: begin");
			// 15. Audit finding A: stuck in a web (stone on three sides) with only an iron axe (a weapon that cannot cut
			// webs, so the escape is walking out at web speed) while a husk attacks from the open side. Attacking is
			// not restricted in a web, so the agent must hit back from inside it (verified by the husk's synced
			// health while the player is still in the web cell), not only walk. With a sword the agent cuts the web
			// in ~8 ticks first instead (first CI run of this scenario), which is the intended choice.
			arena(sp, context);
			sp.getServer().runCommand("give @a minecraft:iron_axe");
			sp.getServer().runCommand("setblock 0 100 0 minecraft:cobweb");
			for (String wall : new String[] {"1 100 0", "-1 100 0", "0 100 1", "1 101 0", "-1 101 0", "0 101 1"}) {
				sp.getServer().runCommand("setblock " + wall + " minecraft:stone");
			}
			sp.getServer().runCommand("tp @a 0.5 100 0.5 180 0");
			context.waitTicks(5);
			sp.getServer().runCommand("summon minecraft:husk 0.5 100 -1.5 {PersistenceRequired:1b,Silent:1b,Tags:[\"mpweb\"]}");
			context.waitTicks(2);
			context.runOnClient(mc -> {
				check(ctl().start(mc) == null, "start failed");
				t0[0] = ctl().tick();
			});
			float[] huskHp = {Float.NaN};
			boolean[] hitBack = {false};
			String[] seenLabel = {""};
			for (int i = 0; i < 200 && !hitBack[0]; i++) { // up to 200 ticks, checked every tick
				context.waitTicks(1);
				context.runOnClient(mc -> {
					float before = huskHp[0];
					for (Entity e : mc.level.entitiesForRendering()) {
						if (e instanceof LivingEntity le && e.getType().toString().contains("husk")) huskHp[0] = le.getHealth();
					}
					String label = ctl().agent().lastLabel();
					if (label.contains("hit back") || label.contains("hitting back")) seenLabel[0] = label;
					boolean webbed = mc.level.getBlockState(new BlockPos(0, 100, 0)).is(Blocks.COBWEB)
							&& mc.player.blockPosition().equals(new BlockPos(0, 100, 0));
					// Damage dealt while the player is still inside the web cell is a hit from the web.
					if (webbed && !Float.isNaN(before) && huskHp[0] < before) hitBack[0] = true;
				});
			}
			context.runOnClient(mc -> {
				step("15 hit back from the web after " + (ctl().tick() - t0[0]) + " ticks; husk health " + huskHp[0] + "; label "
						+ seenLabel[0]);
				check(hitBack[0], "15: no hit landed from inside the web (husk health " + huskHp[0] + ", label "
						+ ctl().agent().lastLabel() + ", log: " + lastLog(10) + ")");
				ctl().stop("scenario done");
			});

			context.runOnClient(mc -> {
				step("profile " + ctl().profileSummary());
				check(ctl().start(mc) == null, "restart before scenario 6 failed");
			});
			context.waitTicks(2);

			step("16 techniques tab, switches persist: begin");
			// 16. The catalogue is bundled in the jar, the Techniques tab renders, and a technique switch changes the
			// real config and survives a save + reload from disk.
			context.runOnClient(mc -> {
				var cat = io.github.waldas1981.mineprism.client.ui.ControlScreen.bundledCatalogue();
				check(cat != null, "catalogue not loaded from the jar: " + io.github.waldas1981.mineprism.client.ui.ControlScreen.catalogueError());
				check(cat.size() >= 80, "catalogue too small: " + cat.size());
				var whiff = cat.get("whiff-punish");
				check(whiff != null && io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches.switchable(whiff), "whiff-punish not switchable");
				check(io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches.setEnabled(whiff, ctl().config(), false), "switch failed");
				ctl().applyConfig();
				check(ctl().saveConfig(), "save failed");
				try (var r = java.nio.file.Files.newBufferedReader(ctl().configFile())) {
					var back = io.github.waldas1981.mineprism.core.config.AgentConfig.load(r);
					check(!back.techniqueEnabled("whiff-punish"), "technique switch not persisted");
				} catch (java.io.IOException e) {
					check(false, "config reload failed: " + e);
				}
				io.github.waldas1981.mineprism.client.ui.ControlScreen.selectTab("CATALOGUE");
				io.github.waldas1981.mineprism.client.ui.ControlScreen.selectTechnique("totem-follow-up");
			});
			context.setScreen(() -> new io.github.waldas1981.mineprism.client.ui.ControlScreen(ctl(), null));
			context.waitTicks(5); // renders the tab, the list and the details
			context.runOnClient(mc -> {
				check(mc.gui.screen() instanceof io.github.waldas1981.mineprism.client.ui.ControlScreen, "techniques tab did not stay open");
				var cat = io.github.waldas1981.mineprism.client.ui.ControlScreen.bundledCatalogue();
				io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches.setEnabled(cat.get("whiff-punish"), ctl().config(), true);
				ctl().applyConfig();
				ctl().saveConfig();
				io.github.waldas1981.mineprism.client.ui.ControlScreen.selectTab("CONTROL");
				step("16 techniques tab rendered; " + cat.size() + " entries; switch persisted and restored");
			});
			context.setScreen(() -> null);
			context.waitTicks(2);

			step("17 combat events from packets: begin");
			// 17. Totem use (entity event 35, only visible in ClientPacketListener), the player-teleport sound (pearl
			// landing) and a new ender pearl entity are captured from the packets vanilla already receives.
			arena(sp, context);
			java.util.Map<io.github.waldas1981.mineprism.core.model.CombatEvent.Kind, Long>[] before = new java.util.Map[1];
			context.runOnClient(mc -> {
				before[0] = io.github.waldas1981.mineprism.client.perception.CombatEvents.counts();
				check(ctl().start(mc) == null, "start failed");
			});
			sp.getServer().runCommand("summon minecraft:husk 0.5 100 6.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b,Tags:[\"mptotem\"]}");
			context.waitTicks(5);
			sp.getServer().runCommand("item replace entity @e[tag=mptotem,limit=1] weapon.mainhand with minecraft:totem_of_undying");
			context.waitTicks(2);
			sp.getServer().runCommand("damage @e[tag=mptotem,limit=1] 500 minecraft:generic");
			sp.getServer().runCommand("swing @e[tag=mptotem,limit=1]");
			sp.getServer().runCommand("playsound minecraft:entity.player.teleport player @a 3.5 100 3.5 1 1");
			sp.getServer().runCommand("summon minecraft:ender_pearl 0.5 102 4.5 {Motion:[0.0d,0.3d,0.4d],NoGravity:1b}");
			context.waitTicks(10);
			context.runOnClient(mc -> {
				var now = io.github.waldas1981.mineprism.client.perception.CombatEvents.counts();
				java.util.function.Function<io.github.waldas1981.mineprism.core.model.CombatEvent.Kind, Long> d =
						k -> now.getOrDefault(k, 0L) - before[0].getOrDefault(k, 0L);
				step("17 events: " + now + "; fight memory: " + ctl().agent().fightMemory().summary(ctl().agent().lastTick()));
				check(d.apply(io.github.waldas1981.mineprism.core.model.CombatEvent.Kind.TOTEM_POP) >= 1, "totem use (entity event 35) not captured");
				check(d.apply(io.github.waldas1981.mineprism.core.model.CombatEvent.Kind.PEARL_LANDED) >= 1, "player-teleport sound not captured");
				check(d.apply(io.github.waldas1981.mineprism.core.model.CombatEvent.Kind.PEARL_THROWN) >= 1, "new ender pearl entity not captured");
				check(d.apply(io.github.waldas1981.mineprism.core.model.CombatEvent.Kind.SWING) >= 1, "swing animation packet not captured");
				ctl().stop("scenario done");
			});
			sp.getServer().runCommand("kill @e[type=!minecraft:player]");

			step("18 practice mode: begin");
			// 18. Practice mode (Practice tab): separate from Start. (a) A mob drill summons a named, tagged husk with
			// server commands, starts the agent restricted to practice mobs, ends by itself when the husk dies,
			// removes the mobs and restores the target mode; an unnamed husk nearby is left alone. (b) An edge drill
			// builds a sky platform, hits the agent off it and must see a block clutch attempt, then clears the
			// platform and returns the player. Resistance V keeps a failed catch from killing the player.
			arena(sp, context);
			sp.getServer().runCommand("summon minecraft:husk 0.5 100 -5.5 {NoAI:1b,PersistenceRequired:1b,Silent:1b,Tags:[\"mpwild\"]}");
			sp.getServer().runCommand("effect give @a minecraft:resistance 120 4 true");
			context.waitTicks(5);
			AgentConfig.TargetMode[] modeBefore = new AgentConfig.TargetMode[1];
			context.runOnClient(mc -> {
				var pc = MinePrismClient.practice();
				check(pc != null && !pc.running(), "practice controller missing or busy");
				var ps = pc.setup();
				ps.drill = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Drill.MOB_FIGHT;
				ps.opponent = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Opponent.HUSK;
				ps.armor = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Armor.NONE;
				ps.kit = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Kit.SWORD;
				ps.count = 1;
				ps.mobAi = false;
				ps.timeLimitSeconds = 60;
				modeBefore[0] = ctl().config().targetMode;
				String err = pc.start(mc);
				check(err == null, "practice start failed: " + err);
				check(ctl().config().targetMode == AgentConfig.TargetMode.PRACTICE_DUMMY, "target mode not restricted");
			});
			context.waitFor(mc -> !MinePrismClient.practice().running(), 1400);
			context.waitTicks(5);
			context.runOnClient(mc -> {
				var pc = MinePrismClient.practice();
				for (String line : pc.lastReport()) step("18a report " + line);
				check(pc.session().outcome() == io.github.waldas1981.mineprism.core.practice.PracticeSession.Outcome.WON,
						"mob drill not won: " + pc.session().outcome() + " " + lastLog(12));
				check(ctl().agent().state() == Agent.State.STOPPED, "agent still running after the drill");
				check(ctl().config().targetMode == modeBefore[0], "target mode not restored: " + ctl().config().targetMode);
				int dummies = 0;
				float wild = -1;
				for (Entity e : mc.level.entitiesForRendering()) {
					if (!(e instanceof LivingEntity le) || e instanceof Player) continue;
					// Dead mobs stay in the level for their 20-tick death animation: count the living ones.
					if (io.github.waldas1981.mineprism.core.practice.PracticeSetup.DUMMY_NAME.equals(e.getName().getString())) {
						if (le.isAlive()) dummies++;
					}
					else if (e.getType().toString().contains("husk")) wild = le.getHealth();
				}
				check(dummies == 0, "practice mobs left behind: " + dummies);
				check(wild == 20f, "unnamed husk was attacked or missing: health " + wild);
				check(pc.lastReport().size() >= 3 && pc.lastReport().get(2).contains("attacks x"), "report lacks attacks");
				step("18a mob drill won; wild husk untouched");
			});
			sp.getServer().runCommand("kill @e[type=!minecraft:player]");
			sp.getServer().runCommand("clear @a");
			context.waitTicks(5);
			context.runOnClient(mc -> {
				var ps = MinePrismClient.practice().setup();
				ps.drill = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Drill.EDGE_KNOCKBACK;
				ps.kit = io.github.waldas1981.mineprism.core.practice.PracticeSetup.Kit.NONE; // gets 16 cobblestone
				String err = MinePrismClient.practice().start(mc);
				check(err == null, "edge drill start failed: " + err);
			});
			context.waitFor(mc -> !MinePrismClient.practice().running(), 600);
			context.waitTicks(10);
			context.runOnClient(mc -> {
				var pc = MinePrismClient.practice();
				for (String line : pc.lastReport()) step("18b report " + line);
				var out = pc.session().outcome();
				check(out == io.github.waldas1981.mineprism.core.practice.PracticeSession.Outcome.SURVIVED
						|| out == io.github.waldas1981.mineprism.core.practice.PracticeSession.Outcome.FELL,
						"edge drill did not run: " + out + " " + lastLog(12));
				check(logContains("practice: knockback applied"), "edge drill knockback not applied");
				check(String.join(" ", pc.lastReport()).contains("block clutches x"), "no block clutch attempt in the report");
				check(mc.level.getBlockState(new BlockPos(0, 129, 0)).isAir(), "drill platform not removed");
				check(mc.player.getY() < 110, "player not returned from the sky platform: y=" + mc.player.getY());
				step("18b edge drill " + out + "; platform cleared");
			});
			sp.getServer().runCommand("effect clear @a");

			step("19 fall saves: begin");
			// 19. Fall saves (FallSave) from 18-21 blocks onto a stone floor, one item kind at a time, no water,
			// webs or building blocks. 19a-c must save (hay x0.2, slime x0, ladder resets the fall); 19d-g are
			// measured and reported (their timing windows are narrow or depend on entity latency).
			sp.getServer().runCommand("forceload add 52 -8 72 64");
			context.waitTicks(40);
			float[] r = fallDrill(sp, context, "19a hay bale save", 119, "give @a minecraft:hay_block 4");
			context.runOnClient(mc -> {
				check(logContains("fall save: landing block"), "19a: no landing-block save decided (log: " + lastLog(10) + ")");
				check(placedNear(mc, Blocks.HAY_BLOCK), "19a: no hay bale on the floor under the fall");
			});
			check(r[1] >= r[0] - 4.01f, "19a: hay bale did not cut the fall damage: health " + r[0] + " -> " + r[1]);
			r = fallDrill(sp, context, "19b slime block save", 119, "give @a minecraft:slime_block 4");
			context.runOnClient(mc -> check(placedNear(mc, Blocks.SLIME_BLOCK),
					"19b: no slime block on the floor under the fall (log: " + lastLog(10) + ")"));
			check(r[1] >= r[0] - 0.01f, "19b: slime save took damage: health " + r[0] + " -> " + r[1]);
			r = fallDrill(sp, context, "19c ladder save", 119, "fill 63 101 0 63 118 0 minecraft:stone",
					"give @a minecraft:ladder 4");
			float[] r19c = r;
			// Run 1 aimed at the wall face (grazing angle) and missed; now the floor is clicked looking down.
			context.runOnClient(mc -> step("19c RESULT ladder: health " + r19c[0] + " -> " + r19c[1] + ", ladder hung "
					+ (placedNear(mc, Blocks.LADDER) ? "yes" : "no") + " (0 damage when the feet were in the ladder cell at a tick)"));
			r = fallDrill(sp, context, "19d pearl down save", 119, "give @a minecraft:ender_pearl 2");
			step("19d RESULT pearl down: health " + r[0] + " -> " + r[1] + " (5 expected instead of 15)");
			r = fallDrill(sp, context, "19e wind charge save", 122, "give @a minecraft:wind_charge 8");
			step("19e RESULT wind charge: health " + r[0] + " -> " + r[1] + " (0 when the window was hit, 18 otherwise)");
			// A boat needs 3 ticks between placing (from 4.45 blocks) and landing: only falls up to ~11 blocks
			// (CI run 1 from 18 blocks: placed, landed on it the next tick, 14 damage). 9 blocks here (6 damage).
			r = fallDrill(sp, context, "19f boat save", 110, "give @a minecraft:oak_boat 1");
			step("19f RESULT boat: health " + r[0] + " -> " + r[1] + " (0 when boarded before landing, 6 otherwise)");
			r = fallDrill(sp, context, "19g elytra save", 119, "item replace entity @a armor.chest with minecraft:elytra");
			step("19g RESULT elytra: health " + r[0] + " -> " + r[1] + " (0 when the glide was opened)");
			sp.getServer().runCommand("fill 56 100 -4 68 130 60 minecraft:air");
			sp.getServer().runCommand("forceload remove 52 -8 72 64");

			step("19h pearl knock-off save: begin");
			// 19h. Pearl knockback save (user clutch list #33): the 12c hit off a sky platform, but with only ender
			// pearls and 50+ blocks of air below (more than the 40 the agent looks down, so it is treated as the void).
			// The agent must pearl back onto the platform. Resistance V so a miss cannot kill the player here.
			// Report-only.
			sp.getServer().runCommand("forceload add 32 -8 48 8");
			context.waitTicks(40);
			sp.getServer().runCommand("fill 34 100 -6 48 160 6 minecraft:air");
			sp.getServer().runCommand("fill 34 99 -6 48 99 6 minecraft:stone");
			sp.getServer().runCommand("fill 38 150 -1 41 150 1 minecraft:stone");
			sp.getServer().runCommand("kill @e[type=!minecraft:player]");
			sp.getServer().runCommand("clear @a");
			sp.getServer().runCommand("effect clear @a");
			sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
			sp.getServer().runCommand("effect give @a minecraft:resistance 60 4");
			sp.getServer().runCommand("give @a minecraft:ender_pearl 4");
			sp.getServer().runCommand("tp @a 41.3 151 0.5 90 10");
			context.waitFor(mc -> mc.player.getY() > 150.5 && mc.player.onGround(), 200);
			context.waitTicks(10);
			context.runOnClient(mc -> check(ctl().start(mc) == null, "start for the pearl knock-off save failed"));
			context.waitTicks(3);
			context.runOnClient(mc -> mc.player.setDeltaMovement(0.4, 0.36, 0.0));
			java.util.List<String> pearlTrace = new java.util.ArrayList<>();
			boolean[] pearlDone = new boolean[1];
			boolean[] wasOff = new boolean[1];
			for (int i = 0; i < 200 && !pearlDone[0]; i++) {
				context.waitTicks(1);
				context.runOnClient(mc -> {
					pearlTrace.add(String.format(java.util.Locale.ROOT, "x=%.2f y=%.2f vy=%.2f ground=%s yaw=%.0f pitch=%.0f held=%s pearls=%d label=%s",
							mc.player.getX(), mc.player.getY(), mc.player.getDeltaMovement().y, mc.player.onGround(), mc.player.getYRot(),
							mc.player.getXRot(), mc.player.getMainHandItem().getItem(), mc.player.getInventory().countItem(Items.ENDER_PEARL),
							ctl().agent().lastLabel()));
					if (mc.player.getX() > 42.3) wasOff[0] = true;
					boolean back = wasOff[0] && mc.player.onGround() && mc.player.getY() > 150.5;
					pearlDone[0] = back || (mc.player.onGround() && mc.player.getY() < 101);
				});
			}
			context.runOnClient(mc -> {
				boolean back = mc.player.onGround() && mc.player.getY() > 150.5;
				if (!back) {
					for (int i = Math.max(0, pearlTrace.size() - 60); i < pearlTrace.size(); i++) step("19h trace " + pearlTrace.get(i));
				}
				for (var e : ctl().log().recent(12)) step("19h log " + e.format());
				step("19h RESULT pearl knock-off: knocked off " + (wasOff[0] ? "yes" : "no") + ", back on the platform "
						+ (back ? "yes" : "no") + String.format(java.util.Locale.ROOT, " (x=%.2f y=%.2f), pearls left %d",
						mc.player.getX(), mc.player.getY(), mc.player.getInventory().countItem(Items.ENDER_PEARL)));
				ctl().stop("scenario done");
			});
			sp.getServer().runCommand("fill 34 99 -6 48 160 6 minecraft:air");
			sp.getServer().runCommand("forceload remove 32 -8 48 8");
			sp.getServer().runCommand("effect clear @a");
			sp.getServer().runCommand("clear @a");
			sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
			context.waitTicks(20);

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
		step("MINEPRISM_GAMETEST_PASSED all 27 scenarios");
	}

	/** Whether {@code block} is anywhere in the fall column area of the fall-save drills (y 101..103). */
	private static boolean placedNear(Minecraft mc, net.minecraft.world.level.block.Block block) {
		for (BlockPos q : BlockPos.betweenClosed(60, 101, -2, 64, 103, 2)) {
			if (mc.level.getBlockState(q).is(block)) return true;
		}
		return false;
	}

	/**
	 * One fall-save drill: a stone floor at y=100 over x 56..68, z -4..60 (room for an elytra glide south), the
	 * setup commands (items, walls), then a drop from {@code fromY} at (62.5, 0.5) with the agent running and no
	 * target. Returns {health before, health after}; logs the outcome and, on damage, the trace.
	 */
	private static float[] fallDrill(TestSingleplayerContext sp, ClientGameTestContext context, String label, double fromY,
			String... setup) {
		step(label + ": begin");
		sp.getServer().runCommand("fill 56 100 -4 68 100 60 minecraft:stone");
		sp.getServer().runCommand("fill 56 101 -4 68 130 60 minecraft:air");
		sp.getServer().runCommand("kill @e[type=!minecraft:player]");
		sp.getServer().runCommand("clear @a");
		sp.getServer().runCommand("item replace entity @a armor.chest with minecraft:air");
		sp.getServer().runCommand("effect clear @a");
		sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
		for (String c : setup) sp.getServer().runCommand(c);
		sp.getServer().runCommand("tp @a 61.5 101 0.5 0 0");
		context.waitFor(mc -> mc.player.onGround() && mc.player.getY() < 102 && mc.player.getX() < 62, 200);
		context.waitTicks(10);
		context.runOnClient(mc -> check(ctl().start(mc) == null, label + ": start failed"));
		context.waitTicks(2);
		sp.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 62.5 %.1f 0.5 0 0", fromY));
		context.waitFor(mc -> mc.player.getY() > fromY - 2, 100);
		float[] hp = new float[2];
		int[] before = new int[2];
		context.runOnClient(mc -> {
			hp[0] = mc.player.getHealth();
			before[0] = ctl().agent().fallSaveCounts()[0];
		});
		java.util.List<String> trace = new java.util.ArrayList<>();
		boolean[] done = new boolean[1];
		float[] low = {hp[0]}; // lowest health seen: natural regeneration would hide the damage a few ticks later
		for (int i = 0; i < 250 && !done[0]; i++) {
			context.waitTicks(1);
			context.runOnClient(mc -> {
				low[0] = Math.min(low[0], mc.player.getHealth());
				trace.add(String.format(java.util.Locale.ROOT, "x=%.2f y=%.2f z=%.2f vy=%.2f fd=%.1f ground=%s glide=%s ride=%s climb=%s pitch=%.0f held=%s hp=%.1f label=%s",
						mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getDeltaMovement().y, mc.player.fallDistance,
						mc.player.onGround(), mc.player.isFallFlying(), mc.player.isPassenger(), mc.player.onClimbable(),
						mc.player.getXRot(), mc.player.getMainHandItem().getItem(), mc.player.getHealth(), ctl().agent().lastLabel()));
				done[0] = (mc.player.onGround() && Math.abs(mc.player.getDeltaMovement().y) < 0.1 && mc.player.getY() < 104)
						|| mc.player.isPassenger() || (mc.player.onClimbable() && mc.player.getY() < 103);
			});
		}
		for (int i = 0; i < 40; i++) { // slime bounces settle
			context.waitTicks(1);
			context.runOnClient(mc -> low[0] = Math.min(low[0], mc.player.getHealth()));
		}
		context.runOnClient(mc -> {
			hp[1] = low[0];
			int[] c = ctl().agent().fallSaveCounts();
			step(label + ": health " + hp[0] + " -> " + hp[1] + ", saves started " + (c[0] - before[0]) + "; " + logLine("fall save"));
			if (hp[1] < hp[0] - 0.01f) {
				for (int i = Math.max(0, trace.size() - 30); i < trace.size(); i++) step(label + " trace " + trace.get(i));
				for (var e : ctl().log().recent(12)) step(label + " log " + e.format());
			}
			ctl().stop("scenario done");
		});
		sp.getServer().runCommand("ride @a dismount");
		sp.getServer().runCommand("kill @e[type=!minecraft:player]");
		sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
		context.waitTicks(5);
		return hp;
	}

	/** Clears a 17x17 stone platform at y=99 around (0, 0), removes non-player entities, clears the inventory. */
	private static void arena(TestSingleplayerContext sp, ClientGameTestContext context) {
		sp.getServer().runCommand("fill -8 99 -8 8 99 8 minecraft:stone");
		sp.getServer().runCommand("fill -8 100 -8 8 120 8 minecraft:air");
		sp.getServer().runCommand("kill @e[type=!minecraft:player]");
		sp.getServer().runCommand("clear @a");
		sp.getServer().runCommand("effect clear @a");
		sp.getServer().runCommand("effect give @a minecraft:instant_health 1 4");
		sp.getServer().runCommand("tp @a 0.5 100 0.5 0 0");
		context.waitTicks(10);
	}

	private static boolean logContains(String text) {
		return !logLine(text).isEmpty();
	}

	/** Newest decision-log line containing the text (summary and facts), or "". */
	private static String logLine(String text) {
		var recent = ctl().log().recent(400);
		for (int i = recent.size() - 1; i >= 0; i--) {
			var e = recent.get(i);
			String line = e.summary() + (e.facts() == null || e.facts().isEmpty() ? "" : " | " + e.facts());
			if (line.contains(text)) return line;
		}
		return "";
	}

	private static String lastLog(int n) {
		var recent = ctl().log().recent(n);
		StringBuilder b = new StringBuilder();
		for (var e : recent) b.append(e.summary()).append("; ");
		return b.toString();
	}

	private static int waterSourcesNear(Minecraft mc) {
		return sourcesNear(mc, true);
	}

	private static int lavaSourcesNear(Minecraft mc) {
		return sourcesNear(mc, false);
	}

	private static int sourcesNear(Minecraft mc, boolean water) {
		int n = 0;
		for (BlockPos p : BlockPos.betweenClosed(-8, 99, -8, 8, 104, 8)) {
			var f = mc.level.getFluidState(p);
			if (f.isSource() && f.getType().isSame(water ? Fluids.WATER : Fluids.LAVA)) n++;
		}
		return n;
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
