package io.github.waldas1981.mineprism.core.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small, strict JSON reader (RFC 8259 subset: objects, arrays, strings with escapes, numbers, booleans, null).
 * The core module has no third-party dependencies and must run in plain JUnit, so the technique catalogue is read
 * with this instead of Gson. Objects keep their key order. Errors report the character offset.
 */
public final class MiniJson {
	private final String s;
	private int i;

	private MiniJson(String s) {
		this.s = s;
	}

	/** Parses a complete JSON document; returns Map, List, String, Double, Boolean or null. */
	public static Object parse(String text) {
		MiniJson p = new MiniJson(text);
		p.ws();
		Object v = p.value();
		p.ws();
		if (p.i != p.s.length()) throw p.err("trailing content");
		return v;
	}

	private IllegalArgumentException err(String what) {
		int line = 1;
		for (int k = 0; k < Math.min(i, s.length()); k++) if (s.charAt(k) == '\n') line++;
		return new IllegalArgumentException("JSON " + what + " at offset " + i + " (line " + line + ")");
	}

	private void ws() {
		while (i < s.length()) {
			char c = s.charAt(i);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r') i++;
			else break;
		}
	}

	private Object value() {
		if (i >= s.length()) throw err("unexpected end");
		char c = s.charAt(i);
		switch (c) {
			case '{':
				return object();
			case '[':
				return array();
			case '"':
				return string();
			case 't':
				return literal("true", Boolean.TRUE);
			case 'f':
				return literal("false", Boolean.FALSE);
			case 'n':
				return literal("null", null);
			default:
				if (c == '-' || (c >= '0' && c <= '9')) return number();
				throw err("unexpected character '" + c + "'");
		}
	}

	private Object literal(String word, Object v) {
		if (!s.startsWith(word, i)) throw err("expected " + word);
		i += word.length();
		return v;
	}

	private Map<String, Object> object() {
		Map<String, Object> m = new LinkedHashMap<>();
		i++;
		ws();
		if (peek() == '}') {
			i++;
			return m;
		}
		while (true) {
			ws();
			if (peek() != '"') throw err("expected key");
			String k = string();
			ws();
			if (peek() != ':') throw err("expected ':'");
			i++;
			ws();
			if (m.containsKey(k)) throw err("duplicate key '" + k + "'");
			m.put(k, value());
			ws();
			char c = peek();
			i++;
			if (c == '}') return m;
			if (c != ',') throw err("expected ',' or '}'");
		}
	}

	private List<Object> array() {
		List<Object> l = new ArrayList<>();
		i++;
		ws();
		if (peek() == ']') {
			i++;
			return l;
		}
		while (true) {
			ws();
			l.add(value());
			ws();
			char c = peek();
			i++;
			if (c == ']') return l;
			if (c != ',') throw err("expected ',' or ']'");
		}
	}

	private char peek() {
		if (i >= s.length()) throw err("unexpected end");
		return s.charAt(i);
	}

	private String string() {
		StringBuilder b = new StringBuilder();
		i++;
		while (true) {
			char c = peek();
			i++;
			if (c == '"') return b.toString();
			if (c < 0x20) throw err("control character in string");
			if (c != '\\') {
				b.append(c);
				continue;
			}
			char e = peek();
			i++;
			switch (e) {
				case '"', '\\', '/' -> b.append(e);
				case 'b' -> b.append('\b');
				case 'f' -> b.append('\f');
				case 'n' -> b.append('\n');
				case 'r' -> b.append('\r');
				case 't' -> b.append('\t');
				case 'u' -> {
					if (i + 4 > s.length()) throw err("bad \\u escape");
					b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
					i += 4;
				}
				default -> throw err("bad escape");
			}
		}
	}

	private Double number() {
		int st = i;
		if (peek() == '-') i++;
		while (i < s.length() && "0123456789.eE+-".indexOf(s.charAt(i)) >= 0) i++;
		try {
			return Double.parseDouble(s.substring(st, i));
		} catch (NumberFormatException ex) {
			throw err("bad number");
		}
	}
}
