// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.application;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ServiceLoader;

import com.microproject.port.LegacySampleProvider;
import com.microproject.port.LegacySampleProvider.Repair;
import com.microproject.port.LegacySampleProvider.Snapshot;

public final class LegacySampleWorkflow {
	private LegacySampleWorkflow() { }

	public sealed interface Inspection permits Ordinary, Archive, Repairable { }
	public record Ordinary() implements Inspection { }
	public record Archive(Snapshot snapshot) implements Inspection { }
	public record Repairable(Path verified, Repair repair) implements Inspection {
		/** Run on the local session queue, retaining the identity checked before the chooser opened. */
		public Path saveNewCopy(Path selected, Path target) throws IOException {
			return repair.saveNewCopy(selected, verified, target);
		}
	}

	public static Inspection inspect(Path verified) throws IOException {
		var provider = ServiceLoader.load(LegacySampleProvider.class).findFirst()
				.orElseThrow(() -> new IllegalStateException("Missing legacy sample provider"));
		var archive = provider.archive(verified);
		if (archive.isPresent()) return new Archive(archive.get());
		return provider.detectRepair(verified).<Inspection>map(repair -> new Repairable(verified, repair))
				.orElseGet(Ordinary::new);
	}
}
