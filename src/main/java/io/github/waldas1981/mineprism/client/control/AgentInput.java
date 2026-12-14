package io.github.waldas1981.mineprism.client.control;

import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * Movement input source installed as {@code LocalPlayer.input} while the agent runs. It is the same object type
 * vanilla's {@code KeyboardInput} is: {@code LocalPlayer.aiStep()} calls {@link #tick()} and then reads
 * {@code keyPresses} and the move vector, so sprinting, sneaking, jumping and the server input packet all go
 * through the unmodified vanilla code paths.
 */
public final class AgentInput extends ClientInput {
	private ControlIntent intent = ControlIntent.NEUTRAL;

	public void set(ControlIntent intent) {
		this.intent = intent == null ? ControlIntent.NEUTRAL : intent;
	}

	@Override
	public void tick() {
		ControlIntent i = intent;
		this.keyPresses = new Input(i.forward(), i.back(), i.left(), i.right(), i.jump(), i.sneak(), i.sprint());
		float forward = impulse(i.forward(), i.back());
		float left = impulse(i.left(), i.right());
		this.moveVector = new Vec2(left, forward).normalized();
	}

	private static float impulse(boolean positive, boolean negative) {
		if (positive == negative) return 0f;
		return positive ? 1f : -1f;
	}
}
