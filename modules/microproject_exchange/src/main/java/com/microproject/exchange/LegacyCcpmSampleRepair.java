// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import com.microproject.util.temporary.TemporaryCleanupQueue;

/** Creates a distinct current-format copy of an explicitly selected, exact published legacy sample. */
public final class LegacyCcpmSampleRepair {
	private LegacyCcpmSampleRepair() { }

	/**
	 * Call in the local project's serial import queue, after the user separately approved the destination.
	 * No live project is published and no source or existing destination is changed by this operation.
	 */
	public static Path saveNewCopy(Path selectedSource, Path verifiedSource,
			LegacyCcpmSampleCatalog.Correction correction, Path selectedTarget) throws Exception {
		Path chosen = selectedTarget.toAbsolutePath().normalize();
		Path target = chosen.getParent().toRealPath().resolve(chosen.getFileName());
		Path originalChoice = selectedSource.toAbsolutePath().normalize();
		if (target.equals(verifiedSource) || target.equals(originalChoice)
				|| chosen.equals(originalChoice) || Files.exists(target, LinkOption.NOFOLLOW_LINKS))
			throw new FileAlreadyExistsException(target.toString());
		if (!target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mpo"))
			throw new IOException("A corrected CCPM copy needs a new MPO filename");
		verifySource(selectedSource, verifiedSource, correction);

		Path stage = Files.createTempFile(target.getParent(), ".ccpm-copy-", ".tmp");
		try {
			var importer = new MpoFileImporter();
			try (var input = correction.openCorrected(); var output = Files.newOutputStream(stage)) {
				var detached = importer.loadProject(input);
				if (!importer.saveProject(detached, output))
					throw new IOException("Could not write a current MPO copy");
			}
			MpoFileImporter.readExternalArchive(stage.toFile());
			try (var channel = FileChannel.open(stage, StandardOpenOption.WRITE)) {
				channel.force(true);
			}
			verifySource(selectedSource, verifiedSource, correction);
			if (Thread.currentThread().isInterrupted())
				throw new IOException("The CCPM copy was cancelled before publication");
			publishNew(stage, target);
			return target;
		} finally {
			TemporaryCleanupQueue.deleteOrEnqueue(stage);
		}
	}

	private static void verifySource(Path selectedSource, Path verifiedSource,
			LegacyCcpmSampleCatalog.Correction expected) throws IOException {
		if (!selectedSource.toRealPath().equals(verifiedSource)
				|| LegacyCcpmSampleCatalog.detect(verifiedSource).orElse(null) != expected)
			throw new IOException("The legacy CCPM file changed after it was selected");
	}

	/** Publish a complete sibling without any move/copy operation that can replace a late target. */
	static void publishNew(Path stage, Path target) throws IOException {
		// A hard link creates a directory entry for the complete file or fails when the name
		// already exists. In contrast, ATOMIC_MOVE may replace an existing name on some platforms.
		// Unsupported filesystems fail closed; do not fall back to a move with weaker guarantees.
		Files.createLink(target, stage);
	}
}
