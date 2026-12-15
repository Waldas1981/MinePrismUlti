package io.github.waldas1981.mineprism.mixin;

import io.github.waldas1981.mineprism.client.perception.CombatEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSwingAnimationPacket;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes the entity-event and sound packets vanilla already receives (read-only; vanilla handling is unchanged).
 * Totem use (entity event 35) is consumed inside {@code ClientPacketListener.handleEntityEvent} and never reaches the
 * entity, so it can only be seen here. Each handler is first called on the network thread, where vanilla re-schedules
 * it; {@link CombatEvents} ignores calls that are not on the client thread, so every packet is counted once.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleEntityEvent", at = @At("HEAD"))
	private void mineprism$entityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
		if (!CombatEvents.onClientThread()) return;
		var level = Minecraft.getInstance().level;
		if (level != null) CombatEvents.onEntityEvent(packet.getEntity(level), packet.getEventId());
	}

	/** Arm swings of other entities (26.3 sends them as ClientboundSwingAnimationPacket). Main hand only. */
	@Inject(method = "handleSwingAnimation", at = @At("HEAD"))
	private void mineprism$swing(ClientboundSwingAnimationPacket packet, CallbackInfo ci) {
		if (!CombatEvents.onClientThread() || packet.hand() != InteractionHand.MAIN_HAND) return;
		var level = Minecraft.getInstance().level;
		if (level != null) CombatEvents.onSwing(level.getEntity(packet.entityId()));
	}

	@Inject(method = "handleSoundEvent", at = @At("HEAD"))
	private void mineprism$sound(ClientboundSoundPacket packet, CallbackInfo ci) {
		if (!CombatEvents.onClientThread()) return;
		CombatEvents.onSound(packet.getSound().value(), packet.getX(), packet.getY(), packet.getZ());
	}

	@Inject(method = "handleSoundEntityEvent", at = @At("HEAD"))
	private void mineprism$entitySound(ClientboundSoundEntityPacket packet, CallbackInfo ci) {
		if (!CombatEvents.onClientThread()) return;
		var level = Minecraft.getInstance().level;
		if (level != null) CombatEvents.onEntitySound(packet.getSound().value(), level.getEntity(packet.getId()));
	}
}
