package io.github.waldas1981.mineprism.mixin;

import io.github.waldas1981.mineprism.client.MinePrismClient;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Per-frame hook for smooth agent camera motion: runs right after vanilla applies the accumulated mouse movement for
 * the frame, i.e. at the point where a player's own mouse turns the view. Only calls into the mod; changes nothing in
 * vanilla's behaviour.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
	@Inject(method = "handleAccumulatedMovement", at = @At("TAIL"))
	private void mineprism$afterMouseMovement(CallbackInfo ci) {
		MinePrismClient.onFrame();
	}
}
