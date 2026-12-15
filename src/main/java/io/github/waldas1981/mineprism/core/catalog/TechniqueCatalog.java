package io.github.waldas1981.mineprism.core.catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The searchable technique catalogue ({@code docs/techniques/catalogue.json}). An entry describes a PvP technique:
 * what it means, how it works in 26.3, which kit it belongs to, its benefits, risks and counters, where the
 * information came from and how sure we are. It is <b>not</b> a feature list: the {@link Status} ladder only
 * reaches {@code IMPLEMENTED} when named code exists, and the {@code TESTED_*} levels only when named tests exist.
 * {@link #validate} enforces that against the source tree, so the catalogue cannot claim more than the repository
 * contains.
 */
public final class TechniqueCatalog {
	/** How far an entry has come. Each level requires everything the previous one requires. */
	public enum Status {
		/** Name recorded; meaning may be unresolved. */
		CATALOGUED,
		/** Meaning and mechanics researched with sources (wiki, patch notes, guides). */
		RESEARCHED,
		/** The underlying game mechanic was read from the 26.3 code (API probe) or reproduced in-game. */
		MECHANIC_VERIFIED,
		/** Agent code exists that performs or counters it (named in {@code code}). */
		IMPLEMENTED,
		/** ... and unit tests exercise it (named in {@code tests}). */
		TESTED_UNIT,
		/** ... and a real-client game test scenario exercises it (named in {@code gametests}). */
		TESTED_CLIENT;

		public static Status parse(String s) {
			return valueOf(s.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
		}

		public String key() {
			return name().toLowerCase(Locale.ROOT).replace('_', '-');
		}
	}

	/** Where the information comes from, strongest first. */
	public enum Evidence {
		/** Reproduced in a running 26.3 client/server (game test). */
		IN_GAME,
		/** Read from the decompiled 26.3 code via the API probe. */
		CODE,
		/** Official patch notes or the Minecraft Wiki. */
		WIKI,
		/** Community guides, videos, forum posts: describes practice, may be wrong or version-specific. */
		COMMUNITY,
		/** Our own reasoning, not yet checked. */
		HYPOTHESIS,
		/** Depends on server plugins/configuration, not vanilla. */
		SERVER_SPECIFIC,
		/** Name only; meaning not established. */
		UNRESOLVED;

		public static Evidence parse(String s) {
			return valueOf(s.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
		}
	}

	/** Why an entry is or is not something the agent should do. */
	public enum Policy {
		/** Fair, vanilla-intended play the agent may use. */
		ALLOWED,
		/** Known exploit / bug abuse or commonly banned: catalogued for awareness and countering only. */
		COUNTER_ONLY,
		/** Not attempted: outside what a client-side agent can or should do (e.g. needs a teammate). */
		OUT_OF_SCOPE;

		public static Policy parse(String s) {
			return valueOf(s.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
		}
	}

	public record Technique(String id, String name, List<String> aliases, String category, List<String> kits,
			String summary, List<String> prerequisites, List<String> steps, String timing, String version,
			String benefits, String risks, List<String> counters, Evidence evidence, String confidence,
			List<String> sources, Status status, Policy policy, List<String> code, List<String> tests,
			List<String> gametests, boolean ambiguous, List<String> meanings, String notes, List<String> combos,
			String noComboReason, String toggle, String kind, String verdict) {

		/** Entry kinds: a technique the agent may use or counter, or a fact check of a claim (not a feature). */
		public static final List<String> KINDS = List.of("technique", "claim");
		/** Verdicts a fact check can reach. */
		public static final List<String> VERDICTS = List.of("true", "false", "partly", "unverified");

		public boolean claim() {
			return kind.equals("claim");
		}

		/**
		 * Kind of runtime switch: {@code "technique:<id>"} = the per-technique toggle stored in
		 * {@code AgentConfig.disabledTechniques}; any other non-empty value = a boolean {@code AgentConfig} key (which may be
		 * shared with other entries); empty = no separate switch.
		 */
		public boolean hasToggle() {
			return !toggle.isEmpty();
		}

		public boolean perTechniqueToggle() {
			return toggle.startsWith("technique:");
		}

		/** All searchable text, lower case. */
		String haystack() {
			StringBuilder b = new StringBuilder();
			b.append(id).append(' ').append(name).append(' ').append(category).append(' ');
			for (String a : aliases) b.append(a).append(' ');
			for (String k : kits) b.append(k).append(' ');
			b.append(summary).append(' ').append(notes);
			return b.toString().toLowerCase(Locale.ROOT);
		}
	}

	/** Read access to the repository, so validation can check that named code and tests exist. */
	public interface SourceTree {
		/** Content of a repository-relative file, or null if it does not exist. */
		String read(String relativePath);
	}

	/** Boolean config keys a catalogue entry may name as its switch. */
	static final Set<String> CONFIG_KEYS = booleanConfigKeys();

	private static Set<String> booleanConfigKeys() {
		Set<String> out = new HashSet<>();
		java.util.Properties p = new io.github.waldas1981.mineprism.core.config.AgentConfig().toProperties();
		for (String k : p.stringPropertyNames()) {
			String v = p.getProperty(k);
			if (v.equals("true") || v.equals("false")) out.add(k);
		}
		return out;
	}

	private final Map<String, Technique> byId = new LinkedHashMap<>();
	private final Map<String, String> aliasToId = new HashMap<>();
	private final List<String> categories = new ArrayList<>();
	private final List<String> loadProblems = new ArrayList<>();

	private TechniqueCatalog() {
	}

	@SuppressWarnings("unchecked")
	public static TechniqueCatalog parse(String json) {
		Object root = MiniJson.parse(json);
		if (!(root instanceof Map)) throw new IllegalArgumentException("catalogue root must be an object");
		Map<String, Object> m = (Map<String, Object>) root;
		TechniqueCatalog c = new TechniqueCatalog();
		for (Object cat : list(m.get("categories"))) c.categories.add(String.valueOf(cat));
		for (Object o : list(m.get("techniques"))) {
			if (!(o instanceof Map)) {
				c.loadProblems.add("technique entry is not an object: " + o);
				continue;
			}
			Map<String, Object> t = (Map<String, Object>) o;
			String id = str(t.get("id"));
			try {
				Map<String, Object> impl = t.get("implementation") instanceof Map ? (Map<String, Object>) t.get("implementation") : Map.of();
				Technique tech = new Technique(id, str(t.get("name")), strings(t.get("aliases")), str(t.get("category")),
						strings(t.get("kits")), str(t.get("summary")), strings(t.get("prerequisites")),
						strings(t.get("steps")), str(t.get("timing")), str(t.get("version")), str(t.get("benefits")),
						str(t.get("risks")), strings(t.get("counters")), Evidence.parse(str(t.get("evidence"))),
						str(t.get("confidence")), strings(t.get("sources")), Status.parse(str(t.get("status"))),
						Policy.parse(t.get("policy") == null ? "allowed" : str(t.get("policy"))),
						strings(impl.get("code")), strings(impl.get("tests")), strings(impl.get("gametests")),
						Boolean.TRUE.equals(t.get("ambiguous")), strings(t.get("meanings")), str(t.get("notes")),
						strings(t.get("combos")), str(t.get("noComboReason")), str(t.get("toggle")),
						t.get("kind") == null ? "technique" : str(t.get("kind")), str(t.get("verdict")));
				if (c.byId.containsKey(id)) c.loadProblems.add("duplicate id " + id);
				c.byId.put(id, tech);
			} catch (IllegalArgumentException ex) {
				c.loadProblems.add(id + ": " + ex.getMessage());
			}
		}
		for (Technique t : c.byId.values()) {
			for (String a : t.aliases()) {
				String key = norm(a);
				String prev = c.aliasToId.putIfAbsent(key, t.id());
				if (prev != null && !prev.equals(t.id()) && !c.byId.get(prev).ambiguous() && !t.ambiguous())
					c.loadProblems.add("alias '" + a + "' used by both " + prev + " and " + t.id());
			}
		}
		return c;
	}

	@SuppressWarnings("unchecked")
	private static List<Object> list(Object o) {
		return o instanceof List ? (List<Object>) o : List.of();
	}

	private static String str(Object o) {
		return o == null ? "" : String.valueOf(o);
	}

	private static List<String> strings(Object o) {
		List<String> out = new ArrayList<>();
		for (Object x : list(o)) out.add(String.valueOf(x));
		return out;
	}

	static String norm(String s) {
		return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
	}

	public int size() {
		return byId.size();
	}

	public Technique get(String id) {
		return byId.get(id);
	}

	public List<Technique> all() {
		return new ArrayList<>(byId.values());
	}

	public List<String> categories() {
		return List.copyOf(categories);
	}

	/** Exact lookup by id, name or alias (case and punctuation insensitive). */
	public Technique lookup(String nameOrAlias) {
		String k = norm(nameOrAlias);
		for (Technique t : byId.values()) if (norm(t.id()).equals(k) || norm(t.name()).equals(k)) return t;
		String id = aliasToId.get(k);
		return id == null ? null : byId.get(id);
	}

	/**
	 * Ranked search: every query word must occur somewhere in the entry; matches in the id, name or an alias rank
	 * above matches in the description.
	 */
	public List<Technique> search(String query) {
		String[] words = norm(query).split(" ");
		List<Technique> hits = new ArrayList<>();
		Map<String, Integer> score = new HashMap<>();
		for (Technique t : byId.values()) {
			String hay = norm(t.haystack());
			String head = norm(t.id() + " " + t.name() + " " + String.join(" ", t.aliases()));
			int sc = 0;
			boolean all = true;
			for (String w : words) {
				if (w.isEmpty()) continue;
				if (head.contains(w)) sc += 3;
				else if (hay.contains(w)) sc += 1;
				else all = false;
			}
			if (all && sc > 0) {
				hits.add(t);
				score.put(t.id(), sc);
			}
		}
		hits.sort(Comparator.comparingInt((Technique t) -> -score.get(t.id())).thenComparing(Technique::id));
		return hits;
	}

	public List<Technique> byStatus(Status s) {
		List<Technique> out = new ArrayList<>();
		for (Technique t : byId.values()) if (t.status() == s) out.add(t);
		return out;
	}

	/** Count per status, in ladder order. */
	public Map<Status, Integer> statusCounts() {
		Map<Status, Integer> m = new LinkedHashMap<>();
		for (Status s : Status.values()) m.put(s, 0);
		for (Technique t : byId.values()) m.merge(t.status(), 1, Integer::sum);
		return m;
	}

	/**
	 * Checks every entry against the rules and, for code/test references, against the source tree. References
	 * have the form {@code path/To/File.java#member} (repository-relative, under {@code src/}); the file must
	 * exist and contain the member name. Game tests are referenced by a step label that must occur in the game
	 * test source. Returns human-readable problems (empty = valid).
	 */
	public List<String> validate(SourceTree tree) {
		List<String> p = new ArrayList<>(loadProblems);
		Set<String> cats = new HashSet<>(categories);
		for (Technique t : byId.values()) {
			String w = t.id() + ": ";
			if (!t.id().matches("[a-z0-9][a-z0-9-]*")) p.add(w + "id must be lower-case-kebab");
			if (t.name().isBlank()) p.add(w + "missing name");
			if (!cats.contains(t.category())) p.add(w + "unknown category '" + t.category() + "'");
			if (t.summary().isBlank()) p.add(w + "missing summary");
			if (!List.of("high", "medium", "low", "none").contains(t.confidence()))
				p.add(w + "confidence must be high/medium/low/none");
			if (t.ambiguous() && t.meanings().size() < 2) p.add(w + "ambiguous entries must list at least two meanings");
			if (t.evidence() == Evidence.UNRESOLVED) {
				if (t.status() != Status.CATALOGUED) p.add(w + "unresolved evidence allows only status catalogued");
				if (!t.confidence().equals("none") && !t.confidence().equals("low"))
					p.add(w + "unresolved entries cannot have medium/high confidence");
			} else if (t.sources().isEmpty()) {
				p.add(w + "researched entries need at least one source");
			}
			int lvl = t.status().ordinal();
			if (lvl >= Status.RESEARCHED.ordinal() && t.evidence() == Evidence.UNRESOLVED)
				p.add(w + "status " + t.status().key() + " needs evidence");
			if (lvl >= Status.MECHANIC_VERIFIED.ordinal() && t.evidence() != Evidence.CODE && t.evidence() != Evidence.IN_GAME)
				p.add(w + "status " + t.status().key() + " needs evidence code or in-game");
			if (lvl >= Status.IMPLEMENTED.ordinal()) {
				if (t.code().isEmpty()) p.add(w + "status " + t.status().key() + " needs implementation.code");
				if (t.policy() == Policy.OUT_OF_SCOPE) p.add(w + "out-of-scope entries cannot be implemented");
			}
			if (lvl >= Status.TESTED_UNIT.ordinal() && t.tests().isEmpty())
				p.add(w + "status " + t.status().key() + " needs implementation.tests");
			if (lvl >= Status.TESTED_CLIENT.ordinal() && t.gametests().isEmpty())
				p.add(w + "status tested-client needs implementation.gametests");
			if (lvl < Status.IMPLEMENTED.ordinal() && !t.code().isEmpty())
				p.add(w + "lists code but status is only " + t.status().key() + " (raise it or remove the reference)");
			for (String ref : t.code()) checkRef(tree, w, "code", ref, "src/main/java/", p);
			for (String ref : t.tests()) checkRef(tree, w, "test", ref, "src/test/java/", p);
			if (!t.gametests().isEmpty()) {
				String gt = tree.read("src/gametest/java/io/github/waldas1981/mineprism/gametest/MinePrismClientGameTest.java");
				for (String label : t.gametests()) {
					if (gt == null || !gt.contains(label)) p.add(w + "game test step '" + label + "' not found");
				}
			}
			if (t.combos().isEmpty() && t.noComboReason().isBlank())
				p.add(w + "needs at least one combo or a noComboReason");
			if (lvl >= Status.IMPLEMENTED.ordinal() && t.combos().isEmpty() && !t.noComboReason().equals("standalone behaviour"))
				p.add(w + "implemented entries need a combo (or noComboReason 'standalone behaviour')");
			if (!Technique.KINDS.contains(t.kind())) p.add(w + "kind must be technique or claim");
			if (t.claim()) {
				if (!Technique.VERDICTS.contains(t.verdict())) p.add(w + "a claim needs verdict true/false/partly/unverified");
				if (t.hasToggle()) p.add(w + "a claim is not a feature and cannot have a switch");
				if (lvl >= Status.IMPLEMENTED.ordinal()) p.add(w + "a claim cannot be implemented; implement the technique it is about");
			} else if (!t.verdict().isEmpty()) {
				p.add(w + "only claims carry a verdict");
			}
			if (t.perTechniqueToggle()) {
				if (!t.toggle().equals("technique:" + t.id())) p.add(w + "per-technique toggle must be technique:" + t.id());
				if (lvl < Status.IMPLEMENTED.ordinal()) p.add(w + "a toggle on an unimplemented entry would be a dead control");
			} else if (t.hasToggle() && !CONFIG_KEYS.contains(t.toggle())) {
				p.add(w + "toggle '" + t.toggle() + "' is not a boolean AgentConfig key");
			}
			for (String src : t.sources()) {
				if (!(src.startsWith("https://") || src.startsWith("probe:") || src.startsWith("docs/")))
					p.add(w + "source must be an https URL, probe:<round> or a docs/ path: " + src);
			}
		}
		return p;
	}

	private static void checkRef(SourceTree tree, String w, String kind, String ref, String root, List<String> p) {
		int hash = ref.indexOf('#');
		String cls = hash < 0 ? ref : ref.substring(0, hash);
		String member = hash < 0 ? null : ref.substring(hash + 1);
		if (!cls.startsWith("io.")) cls = "io.github.waldas1981.mineprism." + cls; // short form: core.agent.Agent
		String path = root + cls.replace('.', '/') + ".java";
		String text = tree.read(path);
		if (text == null) {
			p.add(w + kind + " reference " + ref + ": " + path + " does not exist");
			return;
		}
		if (member != null && !text.contains(member)) p.add(w + kind + " reference " + ref + ": member not found");
	}
}
