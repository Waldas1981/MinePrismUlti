package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import io.github.waldas1981.mineprism.core.catalog.MiniJson;
import io.github.waldas1981.mineprism.core.catalog.TechniqueCatalog;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

/**
 * The technique catalogue ({@code docs/techniques/catalogue.json}) must be valid, and every claim of
 * implementation must point at code and tests that exist in this repository.
 */
public class TechniqueCatalogTest {
	static Path repoRoot() {
		Path p = Path.of("").toAbsolutePath();
		for (int i = 0; i < 6 && p != null; i++, p = p.getParent()) {
			if (Files.exists(p.resolve("docs/techniques/catalogue.json"))) return p;
		}
		throw new AssertionError("docs/techniques/catalogue.json not found above " + Path.of("").toAbsolutePath());
	}

	static TechniqueCatalog.SourceTree tree(Path root) {
		return rel -> {
			Path f = root.resolve(rel);
			try {
				return Files.exists(f) ? Files.readString(f, StandardCharsets.UTF_8) : null;
			} catch (IOException e) {
				return null;
			}
		};
	}

	static TechniqueCatalog load() throws IOException {
		return TechniqueCatalog.parse(Files.readString(repoRoot().resolve("docs/techniques/catalogue.json"), StandardCharsets.UTF_8));
	}

	@Test
	public void repositoryCatalogueIsValidAndItsImplementationClaimsAreBackedByCode() throws IOException {
		TechniqueCatalog c = load();
		List<String> problems = c.validate(tree(repoRoot()));
		assertTrue("catalogue problems:\n  " + String.join("\n  ", problems), problems.isEmpty());
		assertTrue(c.size() >= 60);
		// Every entry at implemented or above names code; tested ones name tests (checked by validate too).
		for (TechniqueCatalog.Technique t : c.all()) {
			if (t.status().ordinal() >= TechniqueCatalog.Status.IMPLEMENTED.ordinal()) assertTrue(t.id(), !t.code().isEmpty());
		}
	}

	@Test
	public void lookupSearchAndAmbiguity() throws IOException {
		TechniqueCatalog c = load();
		assertEquals("critical-hit", c.lookup("Jump crit").id());
		assertEquals("w-tap", c.lookup("sprint reset").id());
		assertNull(c.lookup("no such technique"));
		List<TechniqueCatalog.Technique> web = c.search("cobweb water");
		assertEquals("web-escape-water", web.get(0).id());
		TechniqueCatalog.Technique d = c.lookup("D-tap");
		assertNotNull(d);
		assertTrue("D-tap must stay marked ambiguous until the user confirms a meaning", d.ambiguous());
		assertTrue(d.status().ordinal() < TechniqueCatalog.Status.IMPLEMENTED.ordinal());
		assertEquals(TechniqueCatalog.Policy.OUT_OF_SCOPE, c.lookup("attribute swap").policy());
	}

	private static String entry(String extra) {
		return "{\"categories\":[\"x\"],\"techniques\":[{\"id\":\"t\",\"name\":\"T\",\"category\":\"x\",\"summary\":\"s\","
				+ "\"confidence\":\"low\"," + extra + "}]}";
	}

	@Test
	public void validatorRejectsOverclaimsAndBrokenReferences() {
		TechniqueCatalog.SourceTree tree = tree(repoRoot());
		// Implemented without code.
		List<String> p = TechniqueCatalog.parse(entry("\"evidence\":\"code\",\"sources\":[\"probe:9\"],\"status\":\"implemented\""))
				.validate(tree);
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("needs implementation.code")));
		// Unresolved names cannot climb the ladder.
		p = TechniqueCatalog.parse(entry("\"evidence\":\"unresolved\",\"status\":\"researched\"")).validate(tree);
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("unresolved evidence allows only status catalogued")));
		// Code reference to a member that does not exist.
		p = TechniqueCatalog.parse(entry("\"evidence\":\"code\",\"sources\":[\"probe:9\"],\"status\":\"implemented\","
				+ "\"implementation\":{\"code\":[\"core.agent.CobwebEscape#noSuchMember\"]}")).validate(tree);
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("member not found")));
		// Client-tested without a game test step that exists.
		p = TechniqueCatalog.parse(entry("\"evidence\":\"in-game\",\"sources\":[\"probe:9\"],\"status\":\"tested-client\","
				+ "\"implementation\":{\"code\":[\"core.agent.CobwebEscape#choose\"],\"tests\":[\"core.PlacementTest#stepOutFindsTheNearestFreeSideAndAvoidsEdgesAndWebs\"],"
				+ "\"gametests\":[\"99 imaginary scenario\"]}")).validate(tree);
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("not found")));
		// Ambiguous needs two meanings; wiki evidence cannot claim mechanic-verified.
		p = TechniqueCatalog.parse(entry("\"evidence\":\"wiki\",\"sources\":[\"https://minecraft.wiki/w/Cobweb\"],"
				+ "\"status\":\"mechanic-verified\",\"ambiguous\":true,\"meanings\":[\"one\"]")).validate(tree);
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("at least two meanings")));
		assertTrue(p.toString(), p.stream().anyMatch(s -> s.contains("needs evidence code or in-game")));
		// Strict JSON: duplicate keys are errors, not silently overwritten.
		try {
			MiniJson.parse("{\"a\":1,\"a\":2}");
			fail("duplicate key accepted");
		} catch (IllegalArgumentException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("duplicate"));
		}
	}
}
