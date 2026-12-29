package org.open4goods.api.services;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON file keeping the state of a service across restarts of the api: the feed read journal (GOU-4801) and the measure
 * of the offer expiry (GOU-4953). Neither a missing or unreadable file nor a failed write ever throws.
 *
 * @param <T> content of the file
 */
final class JsonStateFile<T> {

	private static final Logger logger = LoggerFactory.getLogger(JsonStateFile.class);

	private static final JsonMapper JSON = JsonMapper.builder()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			// A counter added since the file was written reads as 0
			.disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
			.build();

	private final Path file;
	private final Class<T> type;
	private final String label;
	private final Clock clock;

	/**
	 * @param file  the file, its folder is created when missing
	 * @param type  type of its content
	 * @param label what it holds, for the logs
	 * @param clock dates the unreadable files kept
	 */
	JsonStateFile(Path file, Class<T> type, String label, Clock clock) {
		this.file = Objects.requireNonNull(file, "file");
		this.type = type;
		this.label = label;
		this.clock = Objects.requireNonNull(clock, "clock");
	}

	/**
	 * Reads the file back. An unreadable file is renamed {@code <name>.corrupt-<epoch ms>}, so that it is kept for
	 * analysis and not overwritten.
	 *
	 * @return its content, empty when the file is missing or unreadable
	 */
	Optional<T> read() {
		try (InputStream in = Files.newInputStream(file)) {
			return Optional.ofNullable(JSON.readValue(in, type));
		} catch (NoSuchFileException e) {
			logger.info("No {} at {}: it starts empty", label, file);
		} catch (IOException | JacksonException e) {
			Path corrupt = file.resolveSibling(file.getFileName() + ".corrupt-" + clock.millis());
			try {
				Files.move(file, corrupt, StandardCopyOption.REPLACE_EXISTING);
				logger.error("Cannot read the {} from {}, moved to {}: it starts empty", label, file, corrupt, e);
			} catch (IOException moveFailure) {
				logger.error("Cannot read the {} from {} nor move it: it starts empty", label, file, e);
			}
		}
		return Optional.empty();
	}

	/**
	 * Writes the content through a temporary file renamed over the file: a stop of the api leaves the previous content
	 * or the new one. A failure is logged.
	 *
	 * @return true when the content is written
	 */
	boolean write(T content) {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			Path folder = file.toAbsolutePath().getParent();
			if (folder != null) {
				Files.createDirectories(folder);
			}
			try (OutputStream out = Files.newOutputStream(tmp)) {
				JSON.writeValue(out, content);
			}
			Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (IOException | JacksonException e) {
			logger.error("Cannot write the {} to {}", label, file, e);
			return false;
		}
	}
}
