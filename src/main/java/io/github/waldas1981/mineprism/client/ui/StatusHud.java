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
		java.util.List<String> lines = new java.util.ArrayList<>(java.util.List.of(l1, l2));
		if (!l3.isEmpty()) lines.add(l3);
		if (controller.config().showProfiler) {
			lines.add(String.format("decide p95 %.2f ms · perceive p95 %.2f ms · %d fps",
					controller.decideProfiler().stats().p95Ms(), controller.perceiveProfiler().stats().p95Ms(), controller.fps()));
			var src = ag.sources();
			lines.add(String.format("placed ✔%d ✘%d recovered %d · shields broken %d", src.confirmedCount(),
					src.failedCount(), src.recoveredCount(), ag.shieldBreaker() == null ? 0 : ag.shieldBreaker().disables()));
		}
		int w = 0;
		for (String line : lines) w = Math.max(w, font.width(line));
		w += 6;
		int h = lines.size() * (font.lineHeight + 1) + 4;
		g.fill(2, 2, 2 + w, 2 + h, 0x80000000);
		int y = 4;
		for (int i = 0; i < lines.size(); i++) {
			int c = i == 0 ? color : (i == 2 && !l3.isEmpty() ? 0xFFFF7777 : (i >= 2 ? 0xFFAAAAFF : 0xFFFFFFFF));
			g.text(font, lines.get(i), 5, y, c, true);
			y += font.lineHeight + 1;
		}
	}
}
