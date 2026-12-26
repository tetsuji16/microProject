// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.port;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Read-only sample data and the operation for writing a separately approved copy. */
public interface LegacySampleProvider {
	record AssignmentRow(String id, String taskId, String resourceId, String units, String contourCode,
			String actualStart, String actualFinish, Duration work, Duration actual, Duration remaining) { }
	record CalendarRow(String id, String name, String day, String from, String until) { }
	record Snapshot(String projectName, String projectCalendarId, List<AssignmentRow> assignments,
			List<CalendarRow> calendars) {
		public Snapshot {
			assignments = List.copyOf(assignments);
			calendars = List.copyOf(calendars);
		}
	}

	@FunctionalInterface
	interface Repair {
		Path saveNewCopy(Path selected, Path verified, Path target) throws IOException;
	}

	Optional<Snapshot> archive(Path source) throws IOException;
	Optional<Repair> detectRepair(Path source) throws IOException;
}
