package io.github.waldas1981.mineprism.client;

import io.github.waldas1981.mineprism.core.config.AgentConfig;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

/** Persists {@link AgentConfig} as a properties file in the Fabric config directory (atomic replace). */
public final class ConfigStore {
	private final Path file;
	private final Logger log;

	public ConfigStore(Logger log) {
		this.file = FabricLoader.getInstance().getConfigDir().resolve("mineprism-ulti.properties");
		this.log = log;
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
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				c.save(w);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			return true;
		} catch (IOException e) {
			log.warn("Could not save {}: {}", file, e.toString());
			return false;
		}
	}
}
