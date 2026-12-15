package io.github.waldas1981.mineprism.client;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.practice.PracticeSession;
import io.github.waldas1981.mineprism.core.practice.PracticeSetup;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Practice mode ("test the techniques"): sets up a drill on the integrated server (practice mobs, a fall, a sky
 * platform), runs the agent against it, ends it by itself and reports which techniques were used. Singleplayer
 * only: the setup runs as server commands, which a client on a remote server cannot do.
 */
public final class PracticeController {
	private final AgentController ctl;
	private final PracticeSetup setup = new PracticeSetup();
	private PracticeSession session;
	private AgentConfig.TargetMode savedTargetMode;
	private int[] edgeAt;
	private List<String> lastReport = List.of();

	public PracticeController(AgentController ctl) {
		this.ctl = ctl;
	}

	/** The settings the Practice tab edits (kept for the game session, not saved to the config file). */
	public PracticeSetup setup() {
		return setup;
	}

	public boolean running() {
		return session != null && session.running();
	}

	public PracticeSession session() {
		return session;
	}

	/** Report lines of the last finished drill (empty before the first). */
	public List<String> lastReport() {
		return lastReport;
	}

	/** Starts a drill; returns null on success or why it cannot start. */
	public String start(Minecraft mc) {
		if (mc.player == null || mc.level == null) return "Join a world first.";
		MinecraftServer server = mc.getSingleplayerServer();
		if (server == null) return "Practice mode works in singleplayer worlds only (it summons mobs with server commands).";
		if (running()) return "A practice drill is already running.";
		String player = mc.player.getScoreboardName();
		if (!PracticeSetup.validPlayerName(player)) return "Unexpected player name: " + player;
		PracticeSetup s = setup.validate().copy();
		int x = (int) Math.floor(mc.player.getX()), y = (int) Math.floor(mc.player.getY() + 1e-3),
				z = (int) Math.floor(mc.player.getZ());
		List<String> commands;
		switch (s.drill) {
			case MOB_FIGHT -> commands = s.mobFightCommands(player);
			case FALL_CLUTCH -> {
				for (int dy = 2; dy <= PracticeSetup.FALL_HEIGHT + 2; dy++) {
					if (!mc.level.getBlockState(new BlockPos(x, y + dy, z)).isAir()) {
						return "The fall drill needs " + (PracticeSetup.FALL_HEIGHT + 2)
								+ " blocks of open sky above you: go outside.";
					}
				}
				commands = s.fallCommands(player);
			}
			case EDGE_KNOCKBACK -> {
				int[] r = PracticeSetup.edgeRegion(x, y, z);
				// Above the build limit the fill fails; the session then ends as SETUP_FAILED ("not standing on the
				// drill platform") instead of guessing the dimension's height here.
				for (BlockPos p : BlockPos.betweenClosed(r[0], r[1], r[2], r[3], r[4], r[5])) {
					if (!mc.level.getBlockState(p).isAir()) {
						return "The edge drill needs open sky (13x8x13 blocks of air, 30 blocks above you): go outside.";
					}
				}
				commands = s.edgeCommands(player, x, y, z);
				edgeAt = new int[] {x, y, z};
			}
			default -> throw new IllegalStateException();
		}
		// Start first: start() saves the config, and the temporary target mode must not end up in the file.
		String err = null;
		if (ctl.agent().state() == Agent.State.STOPPED) err = ctl.start(mc);
		else if (ctl.agent().state() == Agent.State.PAUSED) ctl.resume();
		if (err != null) {
			edgeAt = null;
			return err;
		}
		if (s.drill == PracticeSetup.Drill.MOB_FIGHT) {
			savedTargetMode = ctl.config().targetMode;
			ctl.config().targetMode = AgentConfig.TargetMode.PRACTICE_DUMMY;
			ctl.agent().applyConfig(ctl.tick());
		}
		run(server, commands);
		// The block y (not getY()) so the session's platform height matches the fill command exactly.
		session = new PracticeSession(s, ctl.tick(), mc.player.getHealth(), y,
				ctl.agent().techniqueCounters(), ctl.log().actionCounts());
		ctl.log().add(ctl.tick(), DecisionLog.Kind.INFO, "practice started", s.describe(), Double.NaN);
		say(mc, "§b[MinePrism] Practice started: " + s.describe() + ". Open the panel to end it early.");
		return null;
	}

	/** Ends the running drill from the panel. */
	public void end(Minecraft mc, String why) {
		if (session == null || !session.running()) return;
		session.abort(ctl.tick(), why);
		finish(mc, true);
	}

	/** Leaving the world: end the drill without sending commands to a server that is shutting down. */
	public void abandon(Minecraft mc, String why) {
		if (session == null || !session.running()) return;
		session.abort(ctl.tick(), why);
		finish(mc, false);
	}

	/** Called at the end of every client tick. */
	public void tick(Minecraft mc) {
		if (session == null || !session.running()) return;
		if (mc.player == null || mc.level == null) {
			session.abort(ctl.tick(), "left the world");
			finish(mc, false);
			return;
		}
		int alive = 0;
		if (session.setup().drill == PracticeSetup.Drill.MOB_FIGHT) {
			for (Entity e : mc.level.entitiesForRendering()) {
				if (e instanceof LivingEntity le && !(e instanceof Player) && le.isAlive() && le.getHealth() > 0
						&& PracticeSetup.DUMMY_NAME.equals(e.getName().getString())) alive++;
			}
		}
		session.update(new PracticeSession.Observation(ctl.tick(), mc.player.getHealth(), mc.player.isDeadOrDying(),
				mc.player.getY(), mc.player.onGround(), mc.player.isInWater(), alive));
		if (session.takeKnockback()) {
			mc.player.setDeltaMovement(PracticeSetup.EDGE_KB_X, PracticeSetup.EDGE_KB_Y, 0.0); // as a hit from the west
			ctl.log().add(ctl.tick(), DecisionLog.Kind.INFO, "practice: knockback applied", "0.4 east, 0.36 up", Double.NaN);
		}
		if (session.running() && ctl.agent().state() == Agent.State.STOPPED) {
			session.abort(ctl.tick(), "the agent stopped (" + ctl.agent().stateReason() + ")");
		}
		if (!session.running()) finish(mc, true);
	}

	private void finish(Minecraft mc, boolean cleanUp) {
		lastReport = session.report(ctl.agent().techniqueCounters(), ctl.log().actionCounts());
		if (ctl.agent().state() != Agent.State.STOPPED) ctl.stop("practice ended: " + session.outcome().name());
		restoreTargetMode();
		MinecraftServer server = cleanUp ? mc.getSingleplayerServer() : null;
		if (server != null) {
			List<String> cleanup = new ArrayList<>();
			if (session.setup().drill == PracticeSetup.Drill.MOB_FIGHT) cleanup.add(PracticeSetup.removeMobsCommand());
			if (edgeAt != null) cleanup.add(PracticeSetup.edgeCleanupCommand(edgeAt[0], edgeAt[1], edgeAt[2]));
			// After the edge drill the player stands on the platform that is about to be removed: back down first.
			if (edgeAt != null && mc.player != null && mc.player.isAlive()) {
				cleanup.add(0, String.format(java.util.Locale.ROOT, "tp %s %d.5 %d %d.5", mc.player.getScoreboardName(),
						edgeAt[0], edgeAt[1], edgeAt[2]));
			}
			run(server, cleanup);
		}
		edgeAt = null;
		for (String line : lastReport) {
			ctl.log().add(ctl.tick(), DecisionLog.Kind.INFO, line);
			say(mc, "§b[MinePrism] §f" + line);
		}
	}

	private void restoreTargetMode() {
		if (savedTargetMode != null) {
			ctl.config().targetMode = savedTargetMode;
			ctl.agent().applyConfig(ctl.tick());
			savedTargetMode = null;
		}
	}

	/** Runs the commands on the integrated server's thread with server permissions, in order. */
	private static void run(MinecraftServer server, List<String> commands) {
		if (commands.isEmpty()) return;
		List<String> copy = List.copyOf(commands);
		server.execute(() -> {
			var source = server.createCommandSourceStack().withSuppressedOutput();
			for (String c : copy) server.getCommands().performPrefixedCommand(source, c);
		});
	}

	private static void say(Minecraft mc, String text) {
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text));
	}
}
