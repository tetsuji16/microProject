/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util.temporary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Deletes a temporary file and, when the deletion fails, leaves a
 * {@code <name>.delete} marker next to it so that the next startup scan retries.
 *
 * <p>The marker name and its {@code retryAt=<Instant>} content are the contract
 * read by the temporary-directory sweeps; change them only together with those.</p>
 */
public final class DeleteRetryMarker {
	/** Suffix appended to the name of a path whose deletion must be retried. */
	public static final String SUFFIX = ".delete";

	private static final Logger LOGGER = Logger.getLogger(DeleteRetryMarker.class.getName());

	private DeleteRetryMarker() {
	}

	/** Returns the marker path for {@code path}. */
	public static Path markerFor(Path path) {
		return path.resolveSibling(path.getFileName() + SUFFIX);
	}

	/**
	 * Deletes {@code path} if it exists and removes any stale marker. When the
	 * deletion fails, the failure is logged at FINE and a marker is written unless
	 * {@code path} itself is a marker. A failure to write the marker is logged and
	 * otherwise ignored.
	 */
	public static void deleteOrMark(Path path, String description) {
		if (path == null) return;
		Path marker = markerFor(path);
		try {
			Files.deleteIfExists(path);
			Files.deleteIfExists(marker);
		} catch (IOException ex) {
			LOGGER.log(Level.FINE, "Unable to delete " + description + " " + path, ex);
			if (path.getFileName().toString().endsWith(SUFFIX)) return;
			try {
				Files.writeString(marker, "retryAt=" + Instant.now() + '\n', StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
			} catch (IOException markerFailure) {
				LOGGER.log(Level.FINE, "Unable to persist cleanup retry marker " + marker, markerFailure);
			}
		}
	}
}
