package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog;
import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog.Technique;
import io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches;
import io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches.Shown;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.tactics.Openings;
import java.io.IOException;
import org.junit.Test;

/** The Techniques tab: honest status, switches wired to real config, persisted, no dead controls. */
public class TechniqueSwitchesTest {
	@Test
	public void everyOpeningHasACatalogueEntryWithItsOwnSwitch() throws IOException {
		TechniqueCatalog c = TechniqueCatalogTest.load();
		for (int id = Openings.WHIFF; id <= Openings.FORCE_TOTEM; id++) {
			String cid = Openings.catalogId(id);
			Technique t = c.get(cid);
			if (t == null) throw new AssertionError("no catalogue entry for opening #" + id + " (" + cid + ")");
			if (id == Openings.FORCE_CRYSTAL) {
				assertEquals(Shown.UNAVAILABLE, TechniqueSwitches.shown(t));
				assertFalse("no detector, so no switch", TechniqueSwitches.switchable(t));
			} else {
				assertTrue(cid, TechniqueSwitches.switchable(t));
				assertTrue(cid, t.perTechniqueToggle());
			}
		}
	}

	@Test
	public void switchesChangeTheRealConfigAndPersist() throws IOException {
		TechniqueCatalog c = TechniqueCatalogTest.load();
		AgentConfig cfg = new AgentConfig();
		Technique whiff = c.get("whiff-punish");
		Technique jump = c.get("jump-reset");
		assertTrue(TechniqueSwitches.enabled(whiff, cfg));
		assertTrue(TechniqueSwitches.setEnabled(whiff, cfg, false));
		assertFalse(cfg.techniqueEnabled("whiff-punish"));
		assertTrue(TechniqueSwitches.setEnabled(jump, cfg, false));
		assertFalse(cfg.useJumpReset);
		AgentConfig back = new AgentConfig();
		back.read(cfg.toProperties());
		assertFalse(TechniqueSwitches.enabled(whiff, back));
		assertFalse(TechniqueSwitches.enabled(jump, back));
		// master switch off shows every opening as off
		back.useOpenings = false;
		assertFalse(TechniqueSwitches.enabled(c.get("totem-follow-up"), back));
	}

	@Test
	public void noDeadControlsAndHonestStatus() throws IOException {
		TechniqueCatalog c = TechniqueCatalogTest.load();
		AgentConfig cfg = new AgentConfig();
		int switchable = 0;
		for (Technique t : c.all()) {
			Shown s = TechniqueSwitches.shown(t);
			if (TechniqueSwitches.switchable(t)) {
				switchable++;
				assertTrue(t.id() + " switch on an unimplemented entry", s == Shown.TESTED || s == Shown.UNTESTED);
				boolean before = TechniqueSwitches.enabled(t, cfg);
				TechniqueSwitches.setEnabled(t, cfg, !before);
				assertEquals(t.id() + " switch has no effect", !before, TechniqueSwitches.enabled(t, cfg));
				TechniqueSwitches.setEnabled(t, cfg, before);
			} else {
				assertFalse(TechniqueSwitches.setEnabled(t, cfg, false));
			}
			if (t.ambiguous()) assertEquals(Shown.BLOCKED, s);
			assertFalse(TechniqueSwitches.combos(t).isBlank());
		}
		assertTrue(switchable >= 30);
		assertEquals(Shown.BLOCKED, TechniqueSwitches.shown(c.get("force-wc")));
		assertEquals(Shown.BLOCKED, TechniqueSwitches.shown(c.get("attribute-swapping")));
	}
}
