// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import com.microproject.port.LegacySampleProvider;

public final class ExchangeLegacySampleProvider implements LegacySampleProvider {
	@Override
	public Optional<Snapshot> archive(Path source) throws IOException {
		return LegacyCcpmAggregatePreview.inspect(source).map(value -> new Snapshot(
				value.projectName(), value.projectCalendarId(),
				value.assignments().stream().map(row -> new AssignmentRow(row.id(), row.taskId(),
						row.resourceId(), row.units(), row.contourCode(), row.actualStart(), row.actualFinish(),
						row.work(), row.actual(), row.remaining())).toList(),
				value.calendars().stream().map(row -> new CalendarRow(row.id(), row.name(),
						row.day(), row.from(), row.until())).toList()));
	}

	@Override
	public Optional<Repair> detectRepair(Path source) throws IOException {
		return LegacyCcpmSampleCatalog.detect(source).map(correction -> (selected, verified, target) -> {
			try {
				return LegacyCcpmSampleRepair.saveNewCopy(selected, verified, correction, target);
			} catch (IOException | RuntimeException failure) {
				throw failure;
			} catch (Exception failure) {
				if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
				throw new IOException(failure.getMessage(), failure);
			}
		});
	}
}
