package io.github.waldas1981.mineprism.client.ui;

import io.github.waldas1981.mineprism.client.AgentController;
import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog;
import io.github.waldas1981.mineprism.core.catalog.TechniqueSwitches;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Control panel opened with the "Open MinePrism control panel" key (default {@code [}). Every widget is wired
 * to a real config field or controller command; changes are validated, applied to the running agent and saved.
 */
public final class ControlScreen extends Screen {
	private enum Tab {
		CONTROL, PRACTICE, COMBAT, TECHNIQUE, TACTICS, CATALOGUE, HUMAN, LIMITS, DIAGNOSTICS
	}

	/** Which entries the catalogue tab lists. */
	private enum Filter {
		ALL, TESTED, UNTESTED, UNAVAILABLE, BLOCKED, FACT_CHECK
	}

	private static final int CAT_ROWS = 6;
	private static TechniqueCatalog catalogue;
	private static String catalogueError = "";
	private static int catPage;
	private static Filter catFilter = Filter.ALL;
	/** Category shown in the Techniques tab ("" = every category). */
	private static String catCategory = "";
	private static String catSelected = "";

	private static Tab lastTab = Tab.CONTROL;
	private final AgentController controller;
	private final Screen parent;
	private Tab tab = lastTab;
	private String message = "";
	private int msgColor = 0xFFFFFFFF;

	public ControlScreen(AgentController controller, Screen parent) {
		super(Component.translatable("screen.mineprism.title"));
		this.controller = controller;
		this.parent = parent;
	}

	/** Makes the next opened panel show the named tab (e.g. "CATALOGUE"); unknown names are ignored. */
	public static void selectTab(String name) {
		for (Tab t : Tab.values()) if (t.name().equalsIgnoreCase(name)) lastTab = t;
	}

	/** Loads the bundled technique catalogue; returns null and sets {@link #catalogueError()} on failure. */
	public static TechniqueCatalog bundledCatalogue() {
		return catalogue();
	}

	public static String catalogueError() {
		return catalogueError;
	}

	/** Selects a catalogue entry for the details view. */
	public static void selectTechnique(String id) {
		catSelected = id == null ? "" : id;
	}

		private AgentConfig cfg() {
		return controller.config();
	}

	@Override
	protected void init() {
		int w = Math.min(420, this.width - 20);
		int left = (this.width - w) / 2;
		int y = 22;
		Tab[] tabs = Tab.values();
		int tw = w / tabs.length;
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			Button b = Button.builder(Component.translatable("screen.mineprism.tab." + t.name().toLowerCase()), btn -> {
				tab = t;
				lastTab = t;
				rebuildWidgets();
			}).bounds(left + i * tw, y, tw - 2, 20).build();
			b.active = t != tab;
			addRenderableWidget(b);
		}
		y += 26;
		Layout l = new Layout(left, y, w);
		switch (tab) {
			case CONTROL -> initControl(l);
			case PRACTICE -> initPractice(l);
			case COMBAT -> initCombat(l);
			case TECHNIQUE -> initTechnique(l);
			case TACTICS -> initTactics(l);
			case CATALOGUE -> initCatalogue(l);
			case HUMAN -> initHuman(l);
			case LIMITS -> initLimits(l);
			case DIAGNOSTICS -> initDiagnostics(l);
		}
		addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
				.bounds(this.width / 2 - 50, this.height - 26, 100, 20).build());
	}

	/** Simple two-column grid helper. */
	private static final class Layout {
		final int left, w;
		int y, col;

		Layout(int left, int y, int w) {
			this.left = left;
			this.y = y;
			this.w = w;
		}

		int x() {
			return left + col * (w / 2);
		}

		int cw() {
			return w / 2 - 4;
		}

		void next() {
			col++;
			if (col == 2) {
				col = 0;
				y += 24;
			}
		}

		void row() {
			if (col != 0) {
				col = 0;
				y += 24;
			}
		}
	}

	private void toggle(Layout l, String key, boolean value, Consumer<Boolean> set) {
		addRenderableWidget(CycleButton.onOffBuilder(value).create(l.x(), l.y, l.cw(), 20,
				Component.translatable(key), (btn, v) -> {
					set.accept(v);
					changed();
				}));
		l.next();
	}

	private <E extends Enum<E>> void cycle(Layout l, String key, E value, E[] values, Consumer<E> set) {
		addRenderableWidget(CycleButton.builder((E v) -> Component.translatable(key + "." + v.name().toLowerCase()), value)
				.withValues(Arrays.asList(values)).create(l.x(), l.y, l.cw(), 20, Component.translatable(key), (btn, v) -> {
					set.accept(v);
					changed();
				}));
		l.next();
	}

	private void slider(Layout l, String key, double min, double max, double step, double value,
			java.util.function.DoubleConsumer set, String fmt) {
		addRenderableWidget(new ConfigSlider(l.x(), l.y, l.cw(), 20, key, min, max, step, () -> value, v -> {
			set.accept(v);
			changed();
		}, fmt));
		l.next();
	}

	private void changed() {
		if (tab == Tab.PRACTICE) return; // drill settings are not agent config (and a drill's target mode must not be saved)
		controller.applyConfig();
	}

	// ------------------------------------------------------------------------------------------- tabs

	private void initControl(Layout l) {
		Agent.State st = controller.agent().state();
		Button start = Button.builder(Component.translatable("screen.mineprism.start"), b -> {
			String err = controller.start(this.minecraft);
			if (err != null) {
				setMessage(err, 0xFFFF5555);
			} else {
				onClose(); // closing the screen lets the agent act
			}
		}).bounds(l.left, l.y, l.w / 3 - 2, 20).build();
		start.active = st == Agent.State.STOPPED;
		addRenderableWidget(start);
		Button pr = Button.builder(Component.translatable(st == Agent.State.PAUSED ? "screen.mineprism.resume"
				: "screen.mineprism.pause"), b -> {
					if (controller.agent().state() == Agent.State.PAUSED) {
						controller.resume();
						onClose();
					} else {
						controller.pause("paused by user");
						rebuildWidgets();
					}
				}).bounds(l.left + l.w / 3, l.y, l.w / 3 - 2, 20).build();
		pr.active = st != Agent.State.STOPPED;
		addRenderableWidget(pr);
		Button stop = Button.builder(Component.translatable("screen.mineprism.stop"), b -> {
			controller.stop("stopped by user");
			rebuildWidgets();
		}).bounds(l.left + 2 * l.w / 3, l.y, l.w / 3 - 2, 20).build();
		stop.active = st != Agent.State.STOPPED;
		addRenderableWidget(stop);
		l.y += 26;

		cycle(l, "option.mineprism.targetMode", cfg().targetMode, AgentConfig.TargetMode.values(), v -> cfg().targetMode = v);
		EditBox name = new EditBox(this.font, l.x(), l.y, l.cw(), 20, Component.translatable("option.mineprism.targetName"));
		name.setMaxLength(16);
		name.setValue(cfg().targetName);
		name.setHint(Component.translatable("option.mineprism.targetName"));
		name.setResponder(s -> {
			cfg().targetName = s;
			changed();
		});
		addRenderableWidget(name);
		l.next();
		cycle(l, "option.mineprism.kitMode", cfg().kitMode, AgentConfig.KitMode.values(), v -> cfg().kitMode = v);
		cycle(l, "option.mineprism.strategy", cfg().strategy, AgentConfig.Strategy.values(), v -> cfg().strategy = v);
		toggle(l, "option.mineprism.respectTeams", cfg().respectTeams, v -> cfg().respectTeams = v);
		slider(l, "option.mineprism.maxEngageRange", 3, 128, 1, cfg().maxEngageRange, v -> cfg().maxEngageRange = v, "%.0f");
		slider(l, "option.mineprism.maxChaseRange", 8, 256, 1, cfg().maxChaseRange, v -> cfg().maxChaseRange = v, "%.0f");
		l.row();
		Button practice = Button.builder(Component.translatable("screen.mineprism.openPractice"), b -> {
			tab = Tab.PRACTICE;
			lastTab = Tab.PRACTICE;
			rebuildWidgets();
		}).bounds(l.left, l.y, l.w, 20).build();
		practice.setTooltip(Tooltip.create(Component.translatable("screen.mineprism.openPractice.tooltip")));
		addRenderableWidget(practice);
		l.y += 24;
	}

	private static io.github.waldas1981.mineprism.client.PracticeController practice() {
		return io.github.waldas1981.mineprism.client.MinePrismClient.practice();
	}

	private int practiceTextY;

	/**
	 * Practice tab: a test mode separate from Start. It sets up a drill in a singleplayer world (named practice mobs,
	 * a fall, a sky platform with a knockback hit), runs the agent, ends by itself and reports the techniques used.
	 */
	private void initPractice(Layout l) {
		var pc = practice();
		if (pc == null) return;
		var ps = pc.setup();
		boolean running = pc.running();
		cycle(l, "option.mineprism.practiceDrill", ps.drill,
				io.github.waldas1981.mineprism.core.practice.PracticeSetup.Drill.values(), v -> {
					ps.drill = v;
					rebuildWidgets();
				});
		cycle(l, "option.mineprism.practiceKit", ps.kit, io.github.waldas1981.mineprism.core.practice.PracticeSetup.Kit.values(),
				v -> ps.kit = v);
		if (ps.drill == io.github.waldas1981.mineprism.core.practice.PracticeSetup.Drill.MOB_FIGHT) {
			cycle(l, "option.mineprism.practiceOpponent", ps.opponent,
					io.github.waldas1981.mineprism.core.practice.PracticeSetup.Opponent.values(), v -> ps.opponent = v);
			cycle(l, "option.mineprism.practiceArmor", ps.armor,
					io.github.waldas1981.mineprism.core.practice.PracticeSetup.Armor.values(), v -> ps.armor = v);
			addRenderableWidget(Button.builder(Component.translatable("option.mineprism.practiceCount", ps.count), b -> {
				ps.count = ps.count % 3 + 1;
				rebuildWidgets();
			}).bounds(l.x(), l.y, l.cw(), 20).build());
			l.next();
			toggle(l, "option.mineprism.practiceMobAi", ps.mobAi, v -> ps.mobAi = v);
		}
		slider(l, "option.mineprism.practiceTimeLimit", 10, 600, 10, ps.timeLimitSeconds, v -> ps.timeLimitSeconds = (int) v,
				"%.0f s");
		l.row();
		Button start = Button.builder(Component.translatable("screen.mineprism.practiceStart"), b -> {
			String err = practice().start(this.minecraft);
			if (err != null) {
				setMessage(err, 0xFFFF5555);
			} else {
				onClose(); // the drill runs with the panel closed
			}
		}).bounds(l.left, l.y, l.w / 2 - 2, 20).build();
		start.active = !running;
		start.setTooltip(Tooltip.create(Component.translatable("screen.mineprism.practiceStart.tooltip")));
		addRenderableWidget(start);
		Button end = Button.builder(Component.translatable("screen.mineprism.practiceEnd"), b -> {
			practice().end(this.minecraft, "ended from the panel");
			rebuildWidgets();
		}).bounds(l.left + l.w / 2, l.y, l.w / 2 - 2, 20).build();
		end.active = running;
		addRenderableWidget(end);
		l.y += 26;
		practiceTextY = l.y;
	}

	private List<String> practiceLines() {
		var pc = practice();
		java.util.ArrayList<String> out = new java.util.ArrayList<>();
		if (pc == null) return out;
		out.add("Singleplayer only. Summons/teleports with server commands and ADDS the kit to your inventory.");
		out.add("Drills can hurt or kill you in survival. The agent fights only the practice mobs.");
		out.add("Use the Techniques tab to switch techniques on or off before a drill.");
		if (pc.running()) {
			out.add("Running: " + pc.session().setup().describe());
		} else if (!pc.lastReport().isEmpty()) {
			out.add("Last drill:");
			out.addAll(pc.lastReport());
		} else {
			out.add("Next: " + pc.setup().describe());
		}
		return out;
	}

	private void initCombat(Layout l) {
		toggle(l, "option.mineprism.useCrits", cfg().useCrits, v -> cfg().useCrits = v);
		toggle(l, "option.mineprism.useSprintHits", cfg().useSprintHits, v -> cfg().useSprintHits = v);
		toggle(l, "option.mineprism.useStrafing", cfg().useStrafing, v -> cfg().useStrafing = v);
		cycle(l, "option.mineprism.totemPolicy", cfg().totemPolicy, AgentConfig.TotemPolicy.values(),
				v -> cfg().totemPolicy = v);
		slider(l, "option.mineprism.minAttackCharge", 0.1, 1.0, 0.01, cfg().minAttackCharge,
				v -> cfg().minAttackCharge = v, "%.2f");
		slider(l, "option.mineprism.maxAttacksPerSecond", 1, 20, 0.5, cfg().maxAttacksPerSecond,
				v -> cfg().maxAttacksPerSecond = v, "%.1f");
		slider(l, "option.mineprism.healThreshold", 0.05, 0.95, 0.05, cfg().healThreshold, v -> cfg().healThreshold = v,
				"%.2f");
		slider(l, "option.mineprism.retreatThreshold", 0, 0.95, 0.05, cfg().retreatThreshold,
				v -> cfg().retreatThreshold = v, "%.2f");
		toggle(l, "option.mineprism.allowExplosives", cfg().allowExplosives, v -> cfg().allowExplosives = v);
		toggle(l, "option.mineprism.allowPearls", cfg().allowPearls, v -> cfg().allowPearls = v);
		toggle(l, "option.mineprism.allowPotions", cfg().allowPotions, v -> cfg().allowPotions = v);
		toggle(l, "option.mineprism.allowInventoryMoves", cfg().allowInventoryMoves, v -> cfg().allowInventoryMoves = v);
		l.row();
	}

	private void initTechnique(Layout l) {
		toggle(l, "option.mineprism.useJumpReset", cfg().useJumpReset, v -> cfg().useJumpReset = v);
		slider(l, "option.mineprism.jumpResetChance", 0, 1, 0.05, cfg().jumpResetChance, v -> cfg().jumpResetChance = v,
				"%.2f");
		toggle(l, "option.mineprism.useSTap", cfg().useSTap, v -> cfg().useSTap = v);
		toggle(l, "option.mineprism.useTridentThrow", cfg().useTridentThrow, v -> cfg().useTridentThrow = v);
		toggle(l, "option.mineprism.useBlockClutch", cfg().useBlockClutch, v -> cfg().useBlockClutch = v);
		toggle(l, "option.mineprism.useFallSaves", cfg().useFallSaves, v -> cfg().useFallSaves = v);
		toggle(l, "option.mineprism.critSpam", cfg().critSpam, v -> cfg().critSpam = v);
		toggle(l, "option.mineprism.useRod", cfg().useRod, v -> cfg().useRod = v);
		toggle(l, "option.mineprism.useSnowballs", cfg().useSnowballs, v -> cfg().useSnowballs = v);
		toggle(l, "option.mineprism.useBedBombs", cfg().useBedBombs, v -> cfg().useBedBombs = v);
		toggle(l, "option.mineprism.doubleHandTotems", cfg().doubleHandTotems, v -> cfg().doubleHandTotems = v);
		toggle(l, "option.mineprism.useKnockbackCancel", cfg().useKnockbackCancel, v -> cfg().useKnockbackCancel = v);
		toggle(l, "option.mineprism.outnumberedTactics", cfg().outnumberedTactics, v -> cfg().outnumberedTactics = v);
		toggle(l, "option.mineprism.useHitSelect", cfg().useHitSelect, v -> cfg().useHitSelect = v);
		toggle(l, "option.mineprism.allowHalfSwing", cfg().allowHalfSwing, v -> cfg().allowHalfSwing = v);
		toggle(l, "option.mineprism.antiMace", cfg().antiMace, v -> cfg().antiMace = v);
		toggle(l, "option.mineprism.useStunSlam", cfg().useStunSlam, v -> cfg().useStunSlam = v);
		l.row();
	}

	private void initTactics(Layout l) {
		toggle(l, "option.mineprism.waterEscapesWebs", cfg().waterEscapesWebs, v -> cfg().waterEscapesWebs = v);
		toggle(l, "option.mineprism.recoverBuckets", cfg().recoverBuckets, v -> cfg().recoverBuckets = v);
		toggle(l, "option.mineprism.drainHostileFluids", cfg().drainHostileFluids, v -> cfg().drainHostileFluids = v);
		toggle(l, "option.mineprism.offensiveWebs", cfg().offensiveWebs, v -> cfg().offensiveWebs = v);
		slider(l, "option.mineprism.webCooldownTicks", 10, 400, 5, cfg().webCooldownTicks,
				v -> cfg().webCooldownTicks = (int) v, "%.0f t");
		toggle(l, "option.mineprism.offensiveLava", cfg().offensiveLava, v -> cfg().offensiveLava = v);
		slider(l, "option.mineprism.lavaRetrieveTicks", 10, 400, 5, cfg().lavaRetrieveTicks,
				v -> cfg().lavaRetrieveTicks = (int) v, "%.0f t");
		toggle(l, "option.mineprism.preFightBuffs", cfg().preFightBuffs, v -> cfg().preFightBuffs = v);
		toggle(l, "option.mineprism.riskGate", cfg().riskGate, v -> cfg().riskGate = v);
		toggle(l, "option.mineprism.deathLessons", cfg().deathLessons, v -> cfg().deathLessons = v);
		toggle(l, "option.mineprism.shieldBaitGuard", cfg().shieldBaitGuard, v -> cfg().shieldBaitGuard = v);
		slider(l, "option.mineprism.shieldBreakMaxDelay", 0, 20, 1, cfg().shieldBreakMaxDelay,
				v -> cfg().shieldBreakMaxDelay = (int) v, "%.0f t");
		slider(l, "option.mineprism.placementReach", 2, 4.5, 0.1, cfg().placementReach, v -> cfg().placementReach = v,
				"%.1f");
		toggle(l, "option.mineprism.sortHotbar", cfg().sortHotbar, v -> cfg().sortHotbar = v);
		l.row();
		EditBox layout = new EditBox(this.font, l.x(), l.y, l.w - 4, 20, Component.translatable("option.mineprism.hotbarLayout"));
		layout.setMaxLength(200);
		layout.setValue(cfg().hotbarLayout);
		layout.setHint(Component.translatable("option.mineprism.hotbarLayout"));
		layout.setTooltip(Tooltip.create(Component.translatable("option.mineprism.hotbarLayout.tooltip")));
		layout.setResponder(v -> {
			cfg().hotbarLayout = v;
			changed();
		});
		addRenderableWidget(layout);
		l.y += 24;
	}

	private static TechniqueCatalog catalogue() {
		if (catalogue == null && catalogueError.isEmpty()) {
			try (java.io.InputStream in = ControlScreen.class.getResourceAsStream("/assets/mineprism/catalogue.json")) {
				if (in == null) throw new java.io.IOException("catalogue.json missing from the mod jar");
				catalogue = TechniqueCatalog.parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
			} catch (java.io.IOException | RuntimeException e) {
				catalogueError = e.getMessage() == null ? e.toString() : e.getMessage();
			}
		}
		return catalogue;
	}

	private List<TechniqueCatalog.Technique> catalogueEntries() {
		TechniqueCatalog c = catalogue();
		if (c == null) return List.of();
		java.util.ArrayList<TechniqueCatalog.Technique> out = new java.util.ArrayList<>();
		for (TechniqueCatalog.Technique t : c.all()) {
			TechniqueSwitches.Shown s = TechniqueSwitches.shown(t);
			if ((catFilter == Filter.ALL || s.name().equals(catFilter.name()))
					&& (catCategory.isEmpty() || t.category().equals(catCategory))) out.add(t);
		}
		return out;
	}

	/**
	 * Technique catalogue: every entry with its honest status; a switch only where it changes real behaviour (the
	 * per-technique toggle of an opening, or the config key the behaviour reads). Details of the selected entry are
	 * drawn below the list.
	 */
	private void initCatalogue(Layout l) {
		toggle(l, "option.mineprism.useOpenings", cfg().useOpenings, v -> {
			cfg().useOpenings = v;
			rebuildWidgets();
		});
		cycle(l, "option.mineprism.catalogueFilter", catFilter, Filter.values(), v -> {
			catFilter = v;
			catPage = 0;
			rebuildWidgets();
		});
		List<TechniqueCatalog.Technique> list = catalogueEntries();
		int pages = Math.max(1, (list.size() + CAT_ROWS - 1) / CAT_ROWS);
		catPage = Math.max(0, Math.min(catPage, pages - 1));
		int sw = 60;
		for (int i = catPage * CAT_ROWS; i < Math.min(list.size(), (catPage + 1) * CAT_ROWS); i++) {
			TechniqueCatalog.Technique t = list.get(i);
			String label = trim(t.name(), 40) + "  [" + TechniqueSwitches.shown(t).label + "]";
			Button row = Button.builder(Component.literal(label), b -> {
				catSelected = t.id();
				rebuildWidgets();
			}).bounds(l.left, l.y, l.w - sw - 4, 20).build();
			row.active = !t.id().equals(catSelected);
			addRenderableWidget(row);
			if (TechniqueSwitches.switchable(t)) {
				boolean on = TechniqueSwitches.enabled(t, cfg());
				Button sb = Button.builder(Component.translatable(on ? "options.on" : "options.off"), btn -> {
					TechniqueSwitches.setEnabled(t, cfg(), !TechniqueSwitches.enabled(t, cfg()));
					changed();
					rebuildWidgets();
				}).bounds(l.left + l.w - sw, l.y, sw, 20).build();
				sb.setTooltip(Tooltip.create(Component.literal(TechniqueSwitches.switchLine(t, catalogue()))));
				addRenderableWidget(sb);
			} else {
				// "always" = working behaviour without its own switch; "-" = nothing to switch (not built, blocked,
				// fact check). Inactive either way, so there is no dead control.
				Button none = Button.builder(Component.literal(TechniqueSwitches.switchColumn(t, cfg())), b -> {
				}).bounds(l.left + l.w - sw, l.y, sw, 20).build();
				none.active = false;
				none.setTooltip(Tooltip.create(Component.literal(TechniqueSwitches.switchLine(t, catalogue()))));
				addRenderableWidget(none);
			}
			l.y += 22;
		}
		Button prev = Button.builder(Component.literal("<"), b -> {
			catPage--;
			rebuildWidgets();
		}).bounds(l.left, l.y, 40, 20).build();
		prev.active = catPage > 0;
		addRenderableWidget(prev);
		Button next = Button.builder(Component.literal(">"), b -> {
			catPage++;
			rebuildWidgets();
		}).bounds(l.left + 44, l.y, 40, 20).build();
		next.active = catPage < pages - 1;
		addRenderableWidget(next);
		List<String> cats = catalogue() == null ? List.of() : catalogue().categories();
		Button catBtn = Button.builder(Component.literal("Category: " + (catCategory.isEmpty() ? "all" : catCategory)), b -> {
			int i = cats.indexOf(catCategory);
			catCategory = i + 1 >= cats.size() ? "" : cats.get(i + 1);
			catPage = 0;
			rebuildWidgets();
		}).bounds(l.left + l.w - 170, l.y, 170, 20).build();
		addRenderableWidget(catBtn);
		catPageLabel = (catPage + 1) + "/" + pages + " (" + list.size() + " entries)";
		catPageLabelX = l.left + 90;
		catPageLabelY = l.y + 6;
		catDetailY = l.y + 26;
		catDetailX = l.left;
		catDetailW = l.w;
		l.y += 24;
	}

	private String catPageLabel = "";
	private int catPageLabelX, catPageLabelY, catDetailX, catDetailY, catDetailW;

	private List<String> catalogueDetails() {
		java.util.ArrayList<String> out = new java.util.ArrayList<>();
		TechniqueCatalog c = catalogue();
		if (c == null) {
			out.add("Catalogue could not be loaded: " + catalogueError);
			return out;
		}
		TechniqueCatalog.Technique t = c.get(catSelected);
		if (t == null) {
			out.add("Select a technique to see its description, conditions, combos and status.");
			return out;
		}
		out.add(t.name() + " - " + TechniqueSwitches.statusLine(t));
		out.add(t.summary());
		out.add("Conditions: " + TechniqueSwitches.conditions(t));
		out.add("Combos: " + TechniqueSwitches.combos(t));
		out.add("Switch: " + TechniqueSwitches.switchLine(t, c));
		if (!t.notes().isBlank()) out.add("Note: " + t.notes());
		var stats = controller.agent().openingStats();
		for (int id = io.github.waldas1981.mineprism.core.tactics.Openings.WHIFF; id <= io.github.waldas1981.mineprism.core.tactics.Openings.FORCE_TOTEM; id++) {
			if (t.id().equals(io.github.waldas1981.mineprism.core.tactics.Openings.catalogId(id)) && stats.get(id) != null) {
				var k = stats.get(id);
				out.add(String.format("This session: detected %d, acted %d, confirmed %d, mean latency %.1f t", k.episodes,
						k.actedEpisodes, k.confirmed, k.meanLatency()));
			}
		}
		return out;
	}

	/** Greedy word wrap to {@code width} pixels. */
	private List<String> wrap(String s, int width) {
		java.util.ArrayList<String> out = new java.util.ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : s.split(" ")) {
			String cand = line.length() == 0 ? word : line + " " + word;
			if (this.font.width(cand) > width && line.length() > 0) {
				out.add(line.toString());
				line = new StringBuilder(word);
			} else {
				line = new StringBuilder(cand);
			}
		}
		if (line.length() > 0) out.add(line.toString());
		return out;
	}

	private void initHuman(Layout l) {
		slider(l, "option.mineprism.aimMaxSpeed", 2, 180, 1, cfg().aimMaxSpeed, v -> cfg().aimMaxSpeed = v, "%.0f°/t");
		slider(l, "option.mineprism.aimMaxAccel", 0.5, 60, 0.5, cfg().aimMaxAccel, v -> cfg().aimMaxAccel = v, "%.1f");
		slider(l, "option.mineprism.aimGain", 0.05, 1, 0.01, cfg().aimGain, v -> cfg().aimGain = v, "%.2f");
		slider(l, "option.mineprism.aimNoise", 0, 5, 0.05, cfg().aimNoise, v -> cfg().aimNoise = v, "%.2f°");
		slider(l, "option.mineprism.aimOvershoot", 0, 1, 0.01, cfg().aimOvershoot, v -> cfg().aimOvershoot = v, "%.2f");
		toggle(l, "option.mineprism.frameAim", cfg().frameAim, v -> cfg().frameAim = v);
		slider(l, "option.mineprism.reactionTicksMin", 0, 40, 1, cfg().reactionTicksMin,
				v -> cfg().reactionTicksMin = (int) v, "%.0f");
		slider(l, "option.mineprism.reactionTicksMax", 0, 60, 1, cfg().reactionTicksMax,
				v -> cfg().reactionTicksMax = (int) v, "%.0f");
		slider(l, "option.mineprism.mistakeChance", 0, 0.5, 0.01, cfg().mistakeChance, v -> cfg().mistakeChance = v,
				"%.2f");
		EditBox seed = new EditBox(this.font, l.x(), l.y, l.cw(), 20, Component.translatable("option.mineprism.seed"));
		seed.setMaxLength(20);
		seed.setValue(Long.toString(cfg().seed));
		seed.setTooltip(Tooltip.create(Component.translatable("option.mineprism.seed.tooltip")));
		seed.setResponder(s -> {
			try {
				cfg().seed = s.isBlank() ? 0 : Long.parseLong(s.strip());
				changed();
			} catch (NumberFormatException e) {
				// keep the previous value until the text is a valid number
			}
		});
		addRenderableWidget(seed);
		l.next();
		l.row();
	}

	private void initLimits(Layout l) {
		toggle(l, "option.mineprism.allowBlockPlacement", cfg().allowBlockPlacement, v -> cfg().allowBlockPlacement = v);
		toggle(l, "option.mineprism.allowBlockBreaking", cfg().allowBlockBreaking, v -> cfg().allowBlockBreaking = v);
		toggle(l, "option.mineprism.allowWebs", cfg().allowWebs, v -> cfg().allowWebs = v);
		toggle(l, "option.mineprism.allowWater", cfg().allowWater, v -> cfg().allowWater = v);
		toggle(l, "option.mineprism.allowLava", cfg().allowLava, v -> cfg().allowLava = v);
		slider(l, "option.mineprism.pathNodeBudget", 200, 20000, 100, cfg().pathNodeBudget,
				v -> cfg().pathNodeBudget = (int) v, "%.0f");
		toggle(l, "option.mineprism.pauseOnManualInput", cfg().pauseOnManualInput, v -> cfg().pauseOnManualInput = v);
		toggle(l, "option.mineprism.pauseOnMouseLook", cfg().pauseOnMouseLook, v -> cfg().pauseOnMouseLook = v);
		slider(l, "option.mineprism.autoResumeSeconds", 0, 30, 1, cfg().autoResumeSeconds,
				v -> cfg().autoResumeSeconds = (int) Math.round(v), "%.0f");
		toggle(l, "option.mineprism.stopOnDeath", cfg().stopOnDeath, v -> cfg().stopOnDeath = v);
		toggle(l, "option.mineprism.autoRespawn", cfg().autoRespawn, v -> cfg().autoRespawn = v);
		l.row();
		addRenderableWidget(CycleButton.onOffBuilder(cfg().multiplayerPermissionConfirmed).create(l.left, l.y, l.w, 20,
				Component.translatable("option.mineprism.multiplayerPermissionConfirmed"), (btn, v) -> {
					cfg().multiplayerPermissionConfirmed = v;
					changed();
				}));
		l.y += 24;
	}

	private void initDiagnostics(Layout l) {
		toggle(l, "option.mineprism.showHud", cfg().showHud, v -> cfg().showHud = v);
		toggle(l, "option.mineprism.explainInChat", cfg().explainInChat, v -> cfg().explainInChat = v);
		toggle(l, "option.mineprism.verboseLog", cfg().verboseLog, v -> cfg().verboseLog = v);
		toggle(l, "option.mineprism.showProfiler", cfg().showProfiler, v -> cfg().showProfiler = v);
		toggle(l, "option.mineprism.recordMatchLogs", cfg().recordMatchLogs, v -> cfg().recordMatchLogs = v);
		addRenderableWidget(Button.builder(Component.translatable("screen.mineprism.exportLog"), b -> {
			try {
				setMessage("Saved " + controller.exportLog(), 0xFF55FF55);
			} catch (java.io.IOException e) {
				setMessage("Export failed: " + e.getMessage(), 0xFFFF5555);
			}
		}).bounds(l.x(), l.y, l.cw(), 20).build());
		l.next();
		addRenderableWidget(Button.builder(Component.translatable("screen.mineprism.clearLog"), b -> controller.log().clear())
				.bounds(l.x(), l.y, l.cw(), 20).build());
		l.next();
		addRenderableWidget(Button.builder(Component.translatable("screen.mineprism.resetDefaults"), b -> {
			AgentConfig d = new AgentConfig();
			boolean confirmed = cfg().multiplayerPermissionConfirmed;
			cfg().read(d.toProperties());
			cfg().multiplayerPermissionConfirmed = confirmed;
			changed();
			rebuildWidgets();
			setMessage("Defaults restored", 0xFF55FF55);
		}).bounds(l.x(), l.y, l.cw(), 20).build());
		l.next();
		Button rollback = Button.builder(Component.translatable("screen.mineprism.rollbackConfig"), b -> {
			if (controller.rollbackConfig()) {
				rebuildWidgets();
				setMessage("Previous settings restored (press again to undo)", 0xFF55FF55);
			} else {
				setMessage("No previous settings saved yet", 0xFFFF5555);
			}
		}).bounds(l.x(), l.y, l.cw(), 20).build();
		rollback.active = controller.hasConfigBackup();
		addRenderableWidget(rollback);
		l.next();
		l.row();
	}

	private void setMessage(String m, int color) {
		this.message = m;
		this.msgColor = color;
	}

	// ----------------------------------------------------------------------------------------- render

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);
		g.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
		List<String> lines = statusLines();
		int y = this.height - 30 - lines.size() * (this.font.lineHeight + 1);
		int x = Math.max(6, (this.width - Math.min(420, this.width - 20)) / 2);
		if (tab == Tab.CONTROL || tab == Tab.DIAGNOSTICS) {
			for (String s : lines) {
				g.text(this.font, s, x, y, 0xFFE0E0E0, true);
				y += this.font.lineHeight + 1;
			}
		}
		if (tab == Tab.PRACTICE) {
			int yy = practiceTextY;
			int w = Math.min(420, this.width - 20);
			for (String para : practiceLines()) {
				for (String ln : wrap(para, w)) {
					if (yy + this.font.lineHeight > this.height - 44) break;
					g.text(this.font, ln, x, yy, 0xFFE0E0E0, true);
					yy += this.font.lineHeight + 1;
				}
			}
		}
		if (tab == Tab.CATALOGUE) {
			g.text(this.font, catPageLabel, catPageLabelX, catPageLabelY, 0xFFE0E0E0, true);
			int yy = catDetailY;
			int maxY = this.height - 32;
			for (String para : catalogueDetails()) {
				for (String ln : wrap(para, catDetailW)) {
					if (yy + this.font.lineHeight > maxY) break;
					g.text(this.font, ln, catDetailX, yy, 0xFFE0E0E0, true);
					yy += this.font.lineHeight + 1;
				}
			}
		}
		if (!message.isEmpty()) g.centeredText(this.font, message, this.width / 2, this.height - 40, msgColor);
	}

	private List<String> statusLines() {
		Agent ag = controller.agent();
		java.util.ArrayList<String> out = new java.util.ArrayList<>();
		out.add("State: " + ag.state() + " (" + ag.stateReason() + ")  goal: " + ag.goal() + "  kit: " + ag.kit());
		Snapshot s = controller.lastSnapshot();
		if (s != null && ag.targetId() >= 0) {
			EntityView t = s.entity(ag.targetId());
			if (t != null) {
				out.add(String.format("Target: %s  %.1f m  hp≈%.1f  armour≈%.0f (estimates)", t.name(),
						t.pos().distanceTo(s.self().pos()), t.effectiveHealth(), t.armor()));
			}
		}
		out.add(String.format("Attacks: %d  goal switches: %d  replans: %d  tick cost: %.0f µs", ag.attacksIssued(),
				ag.goalSwitches(), ag.replans(), controller.avgTickMicros()));
		if (tab == Tab.DIAGNOSTICS) {
			if (controller.scanReport() != null) out.add("Block scan: " + controller.scanReport().summary());
			out.add("Last action: " + controller.lastAction());
			long[] cam = controller.cameraCounters();
			out.add(String.format("Camera: %s, %d frames over %d ticks (%d ticks without a frame, %d finished at tick start)",
					controller.config().frameAim ? "per-frame" : "per-tick", cam[0], cam[1], cam[2], cam[3]));
			if (!controller.lastError().isEmpty()) out.add("Last error: " + controller.lastError());
			out.add(trim("Profile: " + controller.profileSummary(), 110));
			out.add(String.format("Placements verified %d, failed %d, recovered %d · shields disabled %d (observed) · combos %d",
					ag.sources().confirmedCount(), ag.sources().failedCount(), ag.sources().recoveredCount(),
					ag.shieldBreaker() == null ? 0 : ag.shieldBreaker().disables(), ag.combosDetected()));
			out.add(trim("Techniques: " + ag.techniqueSummary(), 110));
			out.add(trim("Openings: " + ag.openingStats().summary(), 110));
			out.add(trim("Fight memory: " + ag.fightMemory().summary(controller.agent().lastTick()), 110));
			out.add(trim("Events seen: " + io.github.waldas1981.mineprism.client.perception.CombatEvents.counts(), 110));
			if (ag.targetId() >= 0 && ag.opponentModel().entityId() == ag.targetId()) {
				out.add(trim(ag.opponentModel().summary() + " (estimates, 95% interval)", 110));
			}
			for (DecisionLog.Entry e : controller.log().recent(6)) out.add(trim(e.format(), 90));
		}
		return out;
	}

	private static String trim(String s, int n) {
		return s.length() <= n ? s : s.substring(0, n - 1) + "…";
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		controller.saveConfig();
		Minecraft.getInstance().gui.setScreen(parent);
	}
}
