package io.github.waldas1981.mineprism.client;

import io.github.waldas1981.mineprism.client.control.ActionApplier;
import io.github.waldas1981.mineprism.client.perception.BlockRegistryScan;
import io.github.waldas1981.mineprism.client.perception.ClientWorldView;
import io.github.waldas1981.mineprism.client.perception.Perception;
import io.github.waldas1981.mineprism.core.diag.LatencyProfiler;
import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.blocks.BlockKnowledge;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.diag.MatchRecord;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

/**
 * Owns the agent and runs the perception → decision → action loop once per client tick (at the start of the
 * tick, i.e. where vanilla processes key bindings). Handles every lifecycle edge: menus, game pause, death,
 * respawn, dimension/world change, disconnect, manual player input and unexpected exceptions – each one either
 * pauses or stops the agent and releases all inputs immediately.
 */
public final class AgentController {
	private final Logger logger;
	private final ConfigStore store;
	private final AgentConfig config;
	private final DecisionLog log = new DecisionLog(400);
	private final Agent agent;
	private final BlockKnowledge knowledge = new BlockKnowledge();
	private final ClientWorldView world = new ClientWorldView(knowledge);
	private final Perception perception = new Perception();
	private final ActionApplier applier = new ActionApplier();
	private long tick;
	private Snapshot lastSnapshot;
	private BlockRegistryScan.Report scanReport;
	private Object lastLevel;
	private float lastSetYaw = Float.NaN, lastSetPitch = Float.NaN;
	/** No mouse-look detection before this tick (after start/resume/screens/respawn the cursor may jump). */
	private long mouseGraceUntil;
	/** Decaying sum of view rotation the agent did not make (degrees). */
	private float mouseAccum;
	private static final int MOUSE_GRACE_TICKS = 20;
	private static final float MOUSE_PAUSE_DEGREES = 20f;
	/** Tick at which a manual-input pause ends by itself (-1 = no automatic take-over pending). */
	private long autoResumeAt = -1;
	private float idleYaw = Float.NaN, idlePitch = Float.NaN;
	private int idleSlot = -1;
	/**
	 * Keys already held when the agent started/resumed or a screen closed (e.g. the mouse click on our own
	 * Start button reaches the game as "attack held"). They only count as manual input after being released.
	 */
	private final boolean[] staleKeys = new boolean[8];
	private double avgTickMicros;
	/** Client-thread cost per running tick: perception (snapshot), decision (agent.tick), apply (inputs). */
	private final LatencyProfiler perceiveProf = new LatencyProfiler(1200, 1_000_000);
	private final LatencyProfiler decideProf = new LatencyProfiler(1200, 1_000_000);
	private final LatencyProfiler applyProf = new LatencyProfiler(1200, 1_000_000);
	/** Wall time between client ticks while running (50 ms nominal), and the frame rate. */
	private final LatencyProfiler intervalProf = new LatencyProfiler(1200, 60_000_000);
	private long lastTickNanos, lastProcessedTick = Long.MIN_VALUE;
	private int fps;
	private String lastError = "";

	public AgentController(Logger logger, ConfigStore store) {
		this.logger = logger;
		this.store = store;
		this.config = store.load().validate();
		this.agent = new Agent(config, log);
		log.setSink(e -> {
			if (config.verboseLog) logger.info("[agent] {}", e.format());
			if (config.explainInChat && e.kind() != DecisionLog.Kind.ACTION) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§7[MinePrism] " + e.format()));
			}
		});
	}

	// ----------------------------------------------------------------------------------------- accessors

	public AgentConfig config() {
		return config;
	}

	public Agent agent() {
		return agent;
	}

	public DecisionLog log() {
		return log;
	}

	public Snapshot lastSnapshot() {
		return lastSnapshot;
	}

	public BlockRegistryScan.Report scanReport() {
		return scanReport;
	}

	public double avgTickMicros() {
		return avgTickMicros;
	}

	public LatencyProfiler perceiveProfiler() {
		return perceiveProf;
	}

	public LatencyProfiler decideProfiler() {
		return decideProf;
	}

	public LatencyProfiler applyProfiler() {
		return applyProf;
	}

	public LatencyProfiler tickIntervalProfiler() {
		return intervalProf;
	}

	public int fps() {
		return fps;
	}

	/** One-line profiling summary for the HUD, diagnostics and the game-test report (measured, not estimated). */
	public String profileSummary() {
		return String.format("perceive p95 %.3f ms | decide p95 %.3f (max %.3f) ms | apply p95 %.3f ms | tick interval p50 %.1f / p95 %.1f ms | %d fps",
				perceiveProf.stats().p95Ms(), decideProf.stats().p95Ms(), decideProf.stats().maxMs(), applyProf.stats().p95Ms(),
				intervalProf.stats().p50Ms(), intervalProf.stats().p95Ms(), fps)
				+ " | " + agent.metrics().summary()
				+ String.format(" | fluid watch %d cells, last scan %.3f ms", agent.fluidWatch().cachedCells(),
						agent.fluidWatch().lastScanNanos() / 1e6);
	}

	public String lastError() {
		return lastError;
	}

	public String lastAction() {
		return applier.lastResult();
	}

	public long tick() {
		return tick;
	}

	// ---------------------------------------------------------------------------------------- user commands

	/** Returns null on success or a human-readable reason why the agent cannot start. */
	public String start(Minecraft mc) {
		if (mc.player == null || mc.level == null) return "Join a world first.";
		if (!mc.hasSingleplayerServer() && !config.multiplayerPermissionConfirmed) {
			return "On multiplayer servers, confirm on the Limits tab that the server allows automation.";
		}
		long seed = config.seed != 0 ? config.seed : new SecureRandom().nextLong();
		if (seed == 0) seed = 1;
		agent.start(tick, seed);
		resetMouseDetection();
		autoResumeAt = -1;
		markKeysStale(mc);
		saveConfig();
		return null;
	}

	public void pause(String reason) {
		autoResumeAt = -1;
		agent.pause(tick, reason);
		applier.release(Minecraft.getInstance());
	}

	public void resume() {
		autoResumeAt = -1;
		agent.resume(tick);
		resetMouseDetection();
		markKeysStale(Minecraft.getInstance());
	}

	public void stop(String reason) {
		autoResumeAt = -1;
		stopAgent(reason);
		applier.release(Minecraft.getInstance());
	}

	public void applyConfig() {
		agent.applyConfig(tick);
		saveConfig();
	}

	/** The config file on disk (settings, including technique switches, persist here). */
	public java.nio.file.Path configFile() {
		return store.file();
	}

		public boolean saveConfig() {
		return store.save(config);
	}

	public boolean hasConfigBackup() {
		return store.hasPrevious();
	}

	/**
	 * Restores the configuration from before this session's changes (the replaced settings become the new backup,
	 * so this can be undone by rolling back again).
	 */
	public boolean rollbackConfig() {
		boolean ok = store.rollback(config);
		if (ok) agent.applyConfig(tick);
		return ok;
	}

	// ------------------------------------------------------------------------------------- match log (opt-in)

	private static final java.util.concurrent.ExecutorService MATCH_LOG_WRITER =
			java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
				Thread t = new Thread(r, "MinePrism match log");
				t.setDaemon(true);
				return t;
			});
	private static final long MATCH_LOG_MAX_BYTES = 4L << 20;

	private void stopAgent(String reason) {
		boolean wasActive = agent.state() != Agent.State.STOPPED;
		agent.stop(tick, reason);
		if (wasActive && config.recordMatchLogs) {
			// Built on the client thread (cheap), written on a background thread: the game loop never waits on disk.
			String line = MatchRecord.json(version("mineprism"), version("minecraft"), agent.startedAt(), tick, reason,
					String.valueOf(config.kitMode), config.serialize().hashCode(), log, agent.metrics());
			Path file = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("mineprism-matches.jsonl");
			MATCH_LOG_WRITER.execute(() -> appendMatchLine(file, line));
		}
	}

	private void appendMatchLine(Path file, String line) {
		try {
			Files.createDirectories(file.getParent());
			if (Files.isRegularFile(file) && Files.size(file) > MATCH_LOG_MAX_BYTES) {
				Files.move(file, file.resolveSibling("mineprism-matches.1.jsonl"),
						java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			Files.writeString(file, line + "\n", StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
					java.nio.file.StandardOpenOption.APPEND);
		} catch (IOException e) {
			logger.warn("Could not write match log {}: {}", file, e.toString());
		}
	}

	private static String version(String modId) {
		return FabricLoader.getInstance().getModContainer(modId)
				.map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	public Path exportLog() throws IOException {
		Path out = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("mineprism-decisions.txt");
		Files.createDirectories(out.getParent());
		try (Writer w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
			w.write("# MinePrism Ulti decision log, seed=" + (agent.state() == Agent.State.STOPPED ? "-" : agent.seed())
					+ "\n");
			if (scanReport != null) w.write("# block scan: " + scanReport.summary() + "\n");
			for (DecisionLog.Entry e : log.recent(log.size())) w.write(e.format() + "\n");
		}
		return out;
	}

	// ----------------------------------------------------------------------------------------- lifecycle

	public void onDisconnect() {
		if (agent.state() != Agent.State.STOPPED) stopAgent("disconnected");
		applier.release(Minecraft.getInstance());
		world.clear();
		lastSnapshot = null;
		lastLevel = null;
	}

	public void onLevelChange(Minecraft mc) {
		if (agent.state() == Agent.State.RUNNING) agent.pause(tick, "world or dimension changed");
		applier.release(mc);
		world.clear();
		if (mc.level != null) {
			try {
				scanReport = BlockRegistryScan.scan(knowledge, mc.level);
				log.add(tick, DecisionLog.Kind.INFO, "block registry scanned", scanReport.summary(), Double.NaN);
			} catch (RuntimeException e) {
				logger.warn("Block registry scan failed", e);
			}
		}
	}

	/** Called every rendered frame (after vanilla mouse turning): smooth camera motion while running. */
	public void onFrame(Minecraft mc) {
		if (agent.state() != Agent.State.RUNNING || mc.player == null) return;
		applier.camera().onFrame(mc);
	}

	/** Frame-aim counters {frames driven, ticks, ticks with no frame} for diagnostics. */
	public long[] cameraCounters() {
		return applier.camera().counters();
	}

	/** Called from {@code ClientTickEvents.START_CLIENT_TICK}. */
	public void onClientTick(Minecraft mc) {
		tick++;
		io.github.waldas1981.mineprism.client.perception.CombatEvents.beginTick(tick);
		if (agent.state() != Agent.State.RUNNING) io.github.waldas1981.mineprism.client.perception.CombatEvents.clear();
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			onLevelChange(mc);
		}
		Agent.State st = agent.state();
		if (st == Agent.State.STOPPED) {
			if (applier.installed(mc)) applier.release(mc);
			return;
		}
		if (mc.player == null || mc.level == null) {
			stop("no player or world");
			return;
		}
		if (mc.isPaused()) {
			// Singleplayer pause menu: nothing ticks; keep inputs released.
			if (autoResumeAt >= 0) autoResumeAt = tick + autoResumeDelayTicks();
			applier.release(mc);
			return;
		}
		if (st == Agent.State.RUNNING && config.pauseOnManualInput) {
			String why = manualInput(mc);
			if (why != null) {
				pause("manual input detected (" + why + ")");
				if (config.autoResumeSeconds > 0) {
					autoResumeAt = tick + autoResumeDelayTicks();
					idleYaw = mc.player.getYRot();
					idlePitch = mc.player.getXRot();
					idleSlot = mc.player.getInventory().getSelectedSlot();
				}
				return;
			}
		}
		if (st == Agent.State.PAUSED && autoResumeAt >= 0) {
			String active = playerActive(mc);
			if (active != null || config.autoResumeSeconds <= 0) {
				autoResumeAt = config.autoResumeSeconds <= 0 ? -1 : tick + autoResumeDelayTicks();
			} else if (tick >= autoResumeAt) {
				log.add(tick, DecisionLog.Kind.INFO, "taking over again",
						"no manual input for " + config.autoResumeSeconds + " s", Double.NaN);
				resume();
				st = agent.state();
			}
		}
		if (!mc.hasSingleplayerServer() && !config.multiplayerPermissionConfirmed) {
			stop("multiplayer permission not confirmed");
			return;
		}
		long t0 = System.nanoTime();
		fps = mc.getFps();
		if (lastProcessedTick == tick - 1) intervalProf.record(t0 - lastTickNanos); // consecutive running ticks only
		lastTickNanos = t0;
		lastProcessedTick = tick;
		try {
			world.bind(mc.level, mc.player, config.allowWater, config.allowWebs);
			if (config.frameAim) applier.camera().catchUp(mc.player); // view = last tick's chosen rotation
			Snapshot snap = perception.capture(mc, tick, world);
			long t1 = System.nanoTime();
			perceiveProf.record(t1 - t0);
			lastSnapshot = snap;
			if (config.useOpenings) {
				io.github.waldas1981.mineprism.client.perception.CombatEvents.scanProjectiles(mc.level, mc.player);
				io.github.waldas1981.mineprism.client.perception.CombatEvents.drain(agent::observe);
			} else {
				io.github.waldas1981.mineprism.client.perception.CombatEvents.clear();
			}
			ControlIntent intent = agent.tick(snap);
			long t2 = System.nanoTime();
			decideProf.record(t2 - t1);
			if (agent.state() == Agent.State.RUNNING) {
				applier.setFrameAim(config.frameAim);
				applier.apply(mc, intent);
				applyProf.record(System.nanoTime() - t2);
				// Remember the view we left so a later difference can only come from the mouse (or the server).
				lastSetYaw = intent.respawn() || mc.player == null ? Float.NaN : mc.player.getYRot();
				lastSetPitch = mc.player == null ? Float.NaN : mc.player.getXRot();
			} else {
				applier.release(mc);
			}
		} catch (RuntimeException e) {
			lastError = e.toString();
			logger.error("MinePrism agent tick failed; stopping", e);
			stopAgent("internal error: " + e.getClass().getSimpleName());
			applier.release(mc);
		}
		double us = (System.nanoTime() - t0) / 1000.0;
		avgTickMicros = avgTickMicros == 0 ? us : avgTickMicros * 0.95 + us * 0.05;
	}

	private int autoResumeDelayTicks() {
		return Math.max(1, config.autoResumeSeconds) * 20;
	}

	/** Ticks until the agent takes over again after a manual-input pause, or -1 if none is pending. */
	public int autoResumeTicksLeft() {
		return autoResumeAt < 0 || agent.state() != Agent.State.PAUSED ? -1 : (int) Math.max(0, autoResumeAt - tick);
	}

	/**
	 * While paused after manual input: what the player is doing right now, or null when idle. Any gameplay key,
	 * mouse button, hotbar change, open screen or real view turning (more than 2 degrees per tick, so sensor
	 * jitter does not count) restarts the take-over countdown.
	 */
	private String playerActive(Minecraft mc) {
		// Sprint and sneak are left out on purpose: with the vanilla "toggle" options they report down permanently.
		if (mc.gui.screen() != null) {
			markKeysStale(mc);
			return "screen open";
		}
		KeyMapping[] k = watchedKeys(mc);
		for (int i = 0; i < 5; i++) {
			if (freshlyDown(k, i)) return "movement key";
		}
		for (int i = 5; i < k.length; i++) {
			if (freshlyDown(k, i)) return "mouse button";
		}
		if (mc.player.isDeadOrDying()) return "dead";
		int slot = mc.player.getInventory().getSelectedSlot();
		float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
		boolean turned = !Float.isNaN(idleYaw)
				&& (Math.abs(wrapDegrees(yaw - idleYaw)) > 2f || Math.abs(pitch - idlePitch) > 2f);
		boolean slotChanged = idleSlot >= 0 && slot != idleSlot;
		idleYaw = yaw;
		idlePitch = pitch;
		idleSlot = slot;
		if (slotChanged) return "hotbar";
		if (turned) return "mouse look";
		return null;
	}

	private static KeyMapping[] watchedKeys(Minecraft mc) {
		var o = mc.options;
		return new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyAttack, o.keyUse, o.keyPickItem};
	}

	private void markKeysStale(Minecraft mc) {
		if (mc == null || mc.options == null) return;
		KeyMapping[] k = watchedKeys(mc);
		for (int i = 0; i < k.length; i++) staleKeys[i] = k[i].isDown();
	}

	/** True if key {@code i} is down and has been released at least once since it was marked stale. */
	private boolean freshlyDown(KeyMapping[] k, int i) {
		if (!k[i].isDown()) {
			staleKeys[i] = false;
			return false;
		}
		return !staleKeys[i];
	}

	private void resetMouseDetection() {
		lastSetYaw = Float.NaN;
		lastSetPitch = Float.NaN;
		mouseAccum = 0f;
		mouseGraceUntil = tick + MOUSE_GRACE_TICKS;
		applier.camera().consumeForeignDegrees();
	}

	private static float wrapDegrees(float d) {
		d %= 360f;
		if (d >= 180f) d -= 360f;
		if (d < -180f) d += 360f;
		return d;
	}

	/**
	 * Returns what the player did by hand (for the pause reason), or null. Movement, jump and attack keys always
	 * count. Mouse look only counts when {@code pauseOnMouseLook} is on, and only when the view keeps turning
	 * without the agent: small bumps, the cursor jump after closing a screen and one-off server corrections do
	 * not pause.
	 */
	private String manualInput(Minecraft mc) {
		if (mc.gui.screen() != null || mc.player.isDeadOrDying()) {
			resetMouseDetection();
			markKeysStale(mc);
			return null;
		}
		KeyMapping[] k = watchedKeys(mc);
		String[] names = {"forward key", "back key", "left key", "right key", "jump key", "attack button"};
		for (int i = 0; i < names.length; i++) {
			if (freshlyDown(k, i)) return names[i];
		}
		if (!config.pauseOnMouseLook || Float.isNaN(lastSetYaw) || tick < mouseGraceUntil) {
			mouseAccum = 0f;
			applier.camera().consumeForeignDegrees();
			return null;
		}
		// With per-frame aim the view legitimately moves between ticks; the camera driver reports only rotation it
		// did not make itself (mouse or server).
		float d = config.frameAim ? (float) applier.camera().consumeForeignDegrees()
				: Math.abs(wrapDegrees(mc.player.getYRot() - lastSetYaw)) + Math.abs(mc.player.getXRot() - lastSetPitch);
		mouseAccum = mouseAccum * 0.8f + d;
		return mouseAccum > MOUSE_PAUSE_DEGREES ? "mouse look" : null;
	}
}
