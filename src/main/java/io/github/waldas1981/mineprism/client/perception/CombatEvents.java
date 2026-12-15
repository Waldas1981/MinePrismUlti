package io.github.waldas1981.mineprism.client.perception;

import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.CombatEvent;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.Vec3;

/**
 * Collects what the client is told about other entities' combat actions, exactly as vanilla delivers it to every
 * nearby player: main-hand swing animations, entity events (totem = 35, item break = 47/48, death = 3), sounds
 * (shield block / disable, player teleport after an ender pearl) and newly appearing projectiles (pearl, potion, wind
 * charge). Nothing here is hidden information: these are the same packets vanilla uses for particles and sounds.
 *
 * <p>Packet hooks run on the client thread only (vanilla re-schedules packet handlers onto it; the first, off-thread
 * attempt is ignored here). Events are buffered and handed to the agent at the start of the next agent tick.
 */
public final class CombatEvents {
	private static final int MAX_QUEUE = 256;
	private static final double PROJECTILE_RANGE_SQ = 64 * 64;

	private static volatile Thread clientThread;
	private static long tick;
	private static final ArrayDeque<CombatEvent> queue = new ArrayDeque<>();
	private static final EnumMap<CombatEvent.Kind, Long> counts = new EnumMap<>(CombatEvent.Kind.class);
	private static final Set<Integer> seenProjectiles = new HashSet<>();

	private CombatEvents() {
	}

	/** Called at the start of every client tick on the client thread. */
	public static void beginTick(long clientTick) {
		clientThread = Thread.currentThread();
		tick = clientTick;
	}

	/** True on the client thread (packet hooks must not touch the level from the network thread). */
	public static boolean onClientThread() {
		return Thread.currentThread() == clientThread;
	}

	/** Entity event packet (before vanilla handles it). */
	public static void onEntityEvent(Entity e, byte id) {
		if (e == null || !onClientThread() || isSelf(e)) return;
		CombatEvent.Kind k = switch (id) {
			case EntityEvent.PROTECTED_FROM_DEATH -> CombatEvent.Kind.TOTEM_POP;
			case EntityEvent.MAINHAND_BREAK -> CombatEvent.Kind.MAINHAND_BROKE;
			case EntityEvent.OFFHAND_BREAK -> CombatEvent.Kind.OFFHAND_BROKE;
			case EntityEvent.DEATH -> CombatEvent.Kind.DEATH;
			default -> null;
		};
		if (k != null) add(CombatEvent.of(tick, k, e.getId(), v(e.position())));
	}

	/** Positioned sound packet. The source entity is not part of the packet, so it is attributed later by distance. */
	public static void onSound(SoundEvent s, double x, double y, double z) {
		if (s == null || !onClientThread()) return;
		CombatEvent.Kind k = soundKind(s);
		if (k != null) add(CombatEvent.of(tick, k, -1, new Vec3d(x, y, z)));
	}

	/** Entity-attached sound packet. */
	public static void onEntitySound(SoundEvent s, Entity e) {
		if (s == null || e == null || !onClientThread() || isSelf(e)) return;
		CombatEvent.Kind k = soundKind(s);
		if (k != null) add(CombatEvent.of(tick, k, e.getId(), v(e.position())));
	}

	/** A main-hand swing animation of another entity (ClientboundSwingAnimationPacket). */
	public static void onSwing(Entity e) {
		if (e == null || !onClientThread() || isSelf(e)) return;
		add(CombatEvent.of(tick, CombatEvent.Kind.SWING, e.getId(), v(e.position())));
	}

	/**
	 * Reports projectiles that appeared since the last scan (pearl, splash/lingering potion, wind charge) with their
	 * spawn position and velocity. The owner is not used: the decision core attributes by distance.
	 */
	public static void scanProjectiles(ClientLevel level, LocalPlayer self) {
		if (level == null || self == null) return;
		Set<Integer> present = new HashSet<>();
		for (Entity e : level.entitiesForRendering()) {
			CombatEvent.Kind k = e instanceof ThrownEnderpearl ? CombatEvent.Kind.PEARL_THROWN
					: e instanceof AbstractThrownPotion ? CombatEvent.Kind.POTION_THROWN
					: e instanceof WindCharge ? CombatEvent.Kind.WIND_CHARGE_THROWN : null;
			if (k == null || e.distanceToSqr(self) > PROJECTILE_RANGE_SQ) continue;
			present.add(e.getId());
			if (seenProjectiles.add(e.getId())) {
				Vec3 dv = e.getDeltaMovement();
				add(new CombatEvent(tick, k, -1, v(e.position()), new Vec3d(dv.x, dv.y, dv.z)));
			}
		}
		seenProjectiles.retainAll(present);
	}

	/** Moves buffered events to {@code sink} (the agent). */
	public static void drain(Consumer<CombatEvent> sink) {
		for (CombatEvent e; (e = queue.poll()) != null;) sink.accept(e);
	}

	/** Drops buffered events (agent not running). */
	public static void clear() {
		queue.clear();
	}

	/** Events captured per kind since the game started (diagnostics and client game tests). */
	public static Map<CombatEvent.Kind, Long> counts() {
		return new EnumMap<>(counts);
	}

	static CombatEvent.Kind soundKind(SoundEvent s) {
		if (s.equals(SoundEvents.SHIELD_BREAK.value())) return CombatEvent.Kind.SHIELD_DISABLED;
		if (s.equals(SoundEvents.SHIELD_BLOCK.value())) return CombatEvent.Kind.SHIELD_BLOCKED;
		if (s.equals(SoundEvents.PLAYER_TELEPORT)) return CombatEvent.Kind.PEARL_LANDED;
		return null;
	}

	private static void add(CombatEvent e) {
		counts.merge(e.kind(), 1L, Long::sum);
		if (queue.size() < MAX_QUEUE) queue.add(e);
	}

	private static boolean isSelf(Entity e) {
		var mc = net.minecraft.client.Minecraft.getInstance();
		return mc.player != null && e.getId() == mc.player.getId();
	}

	private static Vec3d v(Vec3 p) {
		return new Vec3d(p.x, p.y, p.z);
	}
}
