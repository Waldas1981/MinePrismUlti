package io.github.waldas1981.mineprism.core.catalog;

import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog.Policy;
import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog.Status;
import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog.Technique;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * What the Techniques tab shows and switches for a catalogue entry. The status shown is derived from the catalogue
 * status (which {@link TechniqueCatalog#validate} checks against the source tree), never from the presence of a switch.
 * A switch is only offered when it changes real behaviour: the per-technique toggle of an opening, or the boolean
 * config key the behaviour reads (possibly shared with other entries, which the tab says).
 */
public final class TechniqueSwitches {
	private TechniqueSwitches() {
	}

	/** The four honest states the tab distinguishes. */
	public enum Shown {
		TESTED("implemented and tested"), UNTESTED("implemented, untested"), UNAVAILABLE("unavailable (not implemented)"),
		BLOCKED("blocked"), FACT_CHECK("fact check");

		public final String label;

		Shown(String label) {
			this.label = label;
		}
	}

	public static Shown shown(Technique t) {
		if (t.claim()) return Shown.FACT_CHECK;
		if (t.policy() == Policy.OUT_OF_SCOPE || t.ambiguous()) return Shown.BLOCKED;
		return switch (t.status()) {
			case TESTED_CLIENT, TESTED_UNIT -> Shown.TESTED;
			case IMPLEMENTED -> Shown.UNTESTED;
			default -> Shown.UNAVAILABLE;
		};
	}

	/** One-line status with the reason (test level, block reason). */
	public static String statusLine(Technique t) {
		Shown s = shown(t);
		String why = switch (s) {
			case TESTED -> t.status() == Status.TESTED_CLIENT ? "unit + real-client game test" : "unit tests only (no real-client test)";
			case UNTESTED -> "code exists, no test exercises it";
			case UNAVAILABLE -> "not built yet (catalogue status " + t.status().key() + ")";
			case FACT_CHECK -> "verdict: " + t.verdict() + " (a claim, not a feature)";
			case BLOCKED -> t.policy() == Policy.OUT_OF_SCOPE ? "out of scope (" + t.policy().name().toLowerCase() + ")"
					: "meaning unresolved";
		};
		return s.label + " - " + why;
	}

	/** Whether the tab offers a working switch for this entry. */
	public static boolean switchable(Technique t) {
		return t.hasToggle() && (shown(t) == Shown.TESTED || shown(t) == Shown.UNTESTED);
	}

	public static boolean enabled(Technique t, AgentConfig c) {
		if (!t.hasToggle()) return true;
		if (t.perTechniqueToggle()) return c.useOpenings && c.techniqueEnabled(t.id());
		return Boolean.parseBoolean(c.toProperties().getProperty(t.toggle(), "true"));
	}

	/** Switches the entry; returns false if it has no switch. Persisting is the caller's normal config save. */
	public static boolean setEnabled(Technique t, AgentConfig c, boolean on) {
		if (!switchable(t)) return false;
		if (t.perTechniqueToggle()) {
			c.setTechniqueEnabled(t.id(), on);
			if (on) c.useOpenings = true;
			return true;
		}
		Properties p = c.toProperties();
		p.setProperty(t.toggle(), Boolean.toString(on));
		c.read(p);
		return true;
	}

	/** Explains the switch: per-technique, shared key, or why there is none. */
	public static String switchLine(Technique t, TechniqueCatalog all) {
		if (!t.hasToggle()) {
			return switch (shown(t)) {
				case TESTED, UNTESTED -> "Always on: part of the agent's behaviour, no separate switch";
				case FACT_CHECK -> "No switch: a fact check, not a feature";
				case BLOCKED -> "No switch: blocked";
				case UNAVAILABLE -> "No switch: not built yet";
			};
		}
		if (!switchable(t)) return "No switch: " + shown(t).label;
		if (t.perTechniqueToggle()) return "Own switch (needs 'Timing/resource openings' on)";
		List<String> sharing = new ArrayList<>();
		for (Technique o : all.all()) if (o != t && o.toggle().equals(t.toggle())) sharing.add(o.name());
		return "Setting '" + t.toggle() + "'" + (sharing.isEmpty() ? "" : " (shared with " + String.join(", ", sharing) + ")");
	}

	/** Prerequisites and timing, for the "conditions" line. */
	public static String conditions(Technique t) {
		StringBuilder b = new StringBuilder();
		if (!t.prerequisites().isEmpty()) b.append(String.join("; ", t.prerequisites()));
		if (!t.timing().isBlank()) b.append(b.length() > 0 ? " | " : "").append(t.timing());
		return b.length() == 0 ? "-" : b.toString();
	}

	public static String combos(Technique t) {
		return t.combos().isEmpty() ? "none: " + t.noComboReason() : String.join(" || ", t.combos());
	}

	/** Short text for the switch column: on/off for a real switch, "always" for always-on behaviour, "-" otherwise. */
	public static String switchColumn(Technique t, AgentConfig c) {
		if (switchable(t)) return enabled(t, c) ? "on" : "off";
		return shown(t) == Shown.TESTED || shown(t) == Shown.UNTESTED ? "always" : "-";
	}
}
