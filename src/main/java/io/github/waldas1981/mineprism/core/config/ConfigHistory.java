package io.github.waldas1981.mineprism.core.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Keeps the previous configuration so any change can be rolled back.
 * <p>
 * The first save of a session copies the file as it was on disk to {@code <file>.prev}. Later saves in the same
 * session leave that snapshot alone, so the snapshot is "the config before this session's changes", not just the
 * last toggle. {@link #rollback()} restores it (and keeps the replaced version as the new snapshot, so a
 * rollback can itself be undone). Writes are atomic (temp file + move).
 */
public final class ConfigHistory {
	private final Path file;
	private final Path prev;
	private boolean snapshotTaken;

	public ConfigHistory(Path file) {
		this.file = file;
		this.prev = file.resolveSibling(file.getFileName() + ".prev");
	}

	public Path previousFile() {
		return prev;
	}

	public boolean hasPrevious() {
		return Files.isRegularFile(prev);
	}

	/** Writes {@code content}; takes the session snapshot first if the content actually changes. */
	public void save(String content) throws IOException {
		Files.createDirectories(file.toAbsolutePath().getParent());
		String old = Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
		if (content.equals(old)) return;
		if (!snapshotTaken && old != null) {
			atomicWrite(prev, old);
			snapshotTaken = true;
		}
		atomicWrite(file, content);
	}

	/**
	 * Restores the snapshot. Returns the restored content, or null if there is none. The replaced content becomes
	 * the new snapshot.
	 */
	public String rollback() throws IOException {
		if (!hasPrevious()) return null;
		String restored = Files.readString(prev, StandardCharsets.UTF_8);
		String current = Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
		atomicWrite(file, restored);
		if (current != null) atomicWrite(prev, current);
		snapshotTaken = true;
		return restored;
	}

	private static void atomicWrite(Path target, String content) throws IOException {
		Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
		Files.writeString(tmp, content, StandardCharsets.UTF_8);
		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
