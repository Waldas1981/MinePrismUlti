package io.github.waldas1981.mineprism.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.waldas1981.mineprism.client.ui.ControlScreen;
import io.github.waldas1981.mineprism.client.ui.StatusHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client entrypoint: key mapping, tick loop, HUD and lifecycle hooks. */
public final class MinePrismClient implements ClientModInitializer {
	public static final String MOD_ID = "mineprism";
	public static final Logger LOGGER = LoggerFactory.getLogger("MinePrism");
	private static AgentController controller;
	private static PracticeController practice;
	private static KeyMapping openKey;

	public static AgentController controller() {
		return controller;
	}

	public static PracticeController practice() {
		return practice;
	}

	public static KeyMapping openKey() {
		return openKey;
	}

	/** Called once per rendered frame from {@code MouseHandlerMixin}; must stay cheap and never throw. */
	public static void onFrame() {
		AgentController c = controller;
		if (c == null) return;
		try {
			c.onFrame(Minecraft.getInstance());
		} catch (RuntimeException e) {
			LOGGER.error("MinePrism frame update failed; stopping the agent", e);
			c.stop("internal error in frame update: " + e.getClass().getSimpleName());
		}
	}

	@Override
	public void onInitializeClient() {
		controller = new AgentController(LOGGER, new ConfigStore(LOGGER));
		practice = new PracticeController(controller);
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.mineprism.open_panel",
				InputConstants.Type.KEYBOARD, InputConstants.KEY_LBRACKET, category));

		ClientTickEvents.START_CLIENT_TICK.register(mc -> controller.onClientTick(mc));
		ClientTickEvents.END_CLIENT_TICK.register(MinePrismClient::handleKeys);
		ClientTickEvents.END_CLIENT_TICK.register(MinePrismClient::practiceTick);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> {
			practice.abandon(mc, "disconnected");
			controller.onDisconnect();
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> controller.onDisconnect());

		StatusHud hud = new StatusHud(controller);
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath(MOD_ID, "status"),
				hud::extract);
		LOGGER.info("MinePrism Ulti initialised; press the 'Open MinePrism control panel' key (default '[') in game.");
	}

	private static void practiceTick(Minecraft mc) {
		try {
			practice.tick(mc);
		} catch (RuntimeException e) {
			LOGGER.error("MinePrism practice update failed; ending the drill", e);
			try {
				practice.end(mc, "internal error: " + e.getClass().getSimpleName());
			} catch (RuntimeException ignored) {
				// already reported above
			}
		}
	}

	private static void handleKeys(Minecraft mc) {
		while (openKey.consumeClick()) {
			if (mc.player == null) continue;
			if (mc.gui.screen() == null) mc.gui.setScreen(new ControlScreen(controller, null));
		}
	}
}
