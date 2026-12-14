package io.github.waldas1981.mineprism.client;

import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.config.ConfigHistory;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

/** Persists {@link AgentConfig} as a properties file in the Fabric config directory (atomic replace, previous version kept for rollback). */
public final class ConfigStore {
	private final Path file;
	private final Logger log;
	private final ConfigHistory history;

	public ConfigStore(Logger log) {
		this.file = FabricLoader.getInstance().getConfigDir().resolve("mineprism-ulti.properties");
		this.log = log;
		this.history = new ConfigHistory(file);
	}

	public Path file() {
		return file;
	}

	public AgentConfig load() {
		if (!Files.isRegularFile(file)) return new AgentConfig();
		try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			return AgentConfig.load(r);
		} catch (IOException | RuntimeException e) {
			log.warn("Could not read {}, using defaults: {}", file, e.toString());
			return new AgentConfig();
		}
	}

	public boolean save(AgentConfig c) {
		try {
			history.save(c.serialize());
			return true;
		} catch (IOException e) {
			log.warn("Could not save {}: {}", file, e.toString());
			return false;
		}
	}

	public boolean hasPrevious() {
		return history.hasPrevious();
	}

	/** Restores the config from before this session's changes into {@code into}; false if there is none. */
	public boolean rollback(AgentConfig into) {
		try {
			String restored = history.rollback();
			if (restored == null) return false;
			AgentConfig loaded = AgentConfig.load(new java.io.StringReader(restored)).validate();
			into.read(loaded.toProperties());
			return true;
		} catch (IOException | RuntimeException e) {
			log.warn("Could not roll back {}: {}", file, e.toString());
			return false;
		}
	}
}
