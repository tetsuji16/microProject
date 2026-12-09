/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/** A verified local path captured for the lifetime of an open project, not a persisted ID or an inode. */
public record OpenProjectFileIdentity(Path path) {
	public OpenProjectFileIdentity {
		Objects.requireNonNull(path, "path");
	}

	/** Missing or unresolvable paths cannot identify an open document. */
	public static OpenProjectFileIdentity capture(String fileName) {
		if (fileName == null || fileName.isBlank())
			return null;
		try {
			return new OpenProjectFileIdentity(Path.of(fileName).toRealPath());
		} catch (IOException | InvalidPathException | SecurityException unavailable) {
			return null;
		}
	}
}
