/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.collaboration;

import java.io.IOException;
import java.nio.file.Path;

/** Reservation identity only; it never changes the pathname used to store collaboration metadata. */
public record SelectedSidecarIdentity(Path spelling, Path verifiedParentAndName) {
	/** Resolve the existing directory, not the current data alias or the replaceable sidecar. */
	public static SelectedSidecarIdentity capture(String name) {
		if (name == null) return null;
		Path path = Path.of(name).toAbsolutePath();
		try {
			Path parent = path.getParent();
			return new SelectedSidecarIdentity(path, parent == null ? null : parent.toRealPath().resolve(path.getFileName()));
		} catch (IOException | SecurityException unavailable) {
			return new SelectedSidecarIdentity(path, null);
		}
	}

	/** No I/O: publication can use the identity already captured when a file was selected. */
	public boolean matches(SelectedSidecarIdentity other) {
		if (other == null) return false;
		if (spelling.equals(other.spelling)) return true;
		if (verifiedParentAndName != null && other.verifiedParentAndName != null)
			return verifiedParentAndName.equals(other.verifiedParentAndName);
		// Never weaken the prior lexical guard just because a parent became unavailable.
		return spelling.normalize().equals(other.spelling.normalize());
	}
}
