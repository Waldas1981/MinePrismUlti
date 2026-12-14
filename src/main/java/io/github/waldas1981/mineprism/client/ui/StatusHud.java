package io.github.waldas1981.mineprism.client.ui;

import io.github.waldas1981.mineprism.client.AgentController;
import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small status overlay (top-left) shown while the agent is running or paused and the HUD option is on. */
public final class StatusHud {
	private final AgentController controller;

	public StatusHud(AgentController controller) {
		this.controller = controller;
	}

	public void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!controller.config().showHud) return;
		Agent ag = controller.agent();
		if (ag.state() == Agent.State.STOPPED) return;
		Minecraft mc = Minecraft.getInstance();
		var font = mc.font;
		int color = ag.state() == Agent.State.RUNNING ? 0xFF55FF55 : 0xFFFFAA00;
		String l1 = "MinePrism " + ag.state() + " · " + ag.goal() + " · " + ag.kit();
		String l2 = ag.lastLabel();
		String l3 = "";
		Snapshot s = controller.lastSnapshot();
		if (s != null && ag.targetId() >= 0) {
			EntityView t = s.entity(ag.targetId());
			if (t != null) l3 = String.format("%s %.1fm hp≈%.0f", t.name(), t.pos().distanceTo(s.self().pos()), t.effectiveHealth());
		}
		if (ag.state() == Agent.State.PAUSED) {
			l2 = "paused: " + ag.stateReason();
			int left = controller.autoResumeTicksLeft();
			if (left >= 0) l2 += " · taking over in " + ((left + 19) / 20) + "s";
		}
		int w = Math.max(font.width(l1), Math.max(font.width(l2), font.width(l3))) + 6;
		int h = (l3.isEmpty() ? 2 : 3) * (font.lineHeight + 1) + 4;
		g.fill(2, 2, 2 + w, 2 + h, 0x80000000);
		g.text(font, l1, 5, 4, color, true);
		g.text(font, l2, 5, 5 + font.lineHeight, 0xFFFFFFFF, true);
		if (!l3.isEmpty()) g.text(font, l3, 5, 6 + 2 * font.lineHeight, 0xFFFF7777, true);
	}
}
