package io.github.waldas1981.mineprism.client.ui;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

/** Slider bound to one numeric config field, with a fixed step and a translated label. */
public final class ConfigSlider extends AbstractSliderButton {
	private final String labelKey;
	private final double min, max, step;
	private final DoubleConsumer setter;
	private final String format;

	public ConfigSlider(int x, int y, int w, int h, String labelKey, double min, double max, double step,
			DoubleSupplier getter, DoubleConsumer setter, String format) {
		super(x, y, w, h, Component.empty(), toSlider(getter.getAsDouble(), min, max));
		this.labelKey = labelKey;
		this.min = min;
		this.max = max;
		this.step = step;
		this.setter = setter;
		this.format = format;
		updateMessage();
	}

	private static double toSlider(double v, double min, double max) {
		return Math.max(0, Math.min(1, (v - min) / (max - min)));
	}

	private double current() {
		double v = min + value * (max - min);
		if (step > 0) v = Math.round(v / step) * step;
		return Math.max(min, Math.min(max, v));
	}

	@Override
	protected void updateMessage() {
		setMessage(Component.translatable(labelKey).append(": " + String.format(format, current())));
	}

	@Override
	protected void applyValue() {
		setter.accept(current());
	}
}
