// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.task.NormalTask;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;

class LegacyCcpmAggregatePreviewTest {
	@TempDir Path directory;

	@ParameterizedTest @ValueSource(strings = {"English", "Japanese"})
	void identifiesExactPublisherBytesAndRetainsOriginalValuesWithoutStartingImport(String edition) throws Exception {
		boolean jp = "Japanese".equals(edition);
		Path original = copyFixture(edition, "renamed.mpo");
		byte[] before = Files.readAllBytes(original);
		var beforeTime = Files.getLastModifiedTime(original);
		try {
			var view = LegacyCcpmAggregatePreview.inspect(original).orElseThrow();
			byte[] input = before.clone();
			assertEquals(view, LegacyCcpmAggregatePreview.inspect(input).orElseThrow());
			assertArrayEquals(before, input);
			input[input.length - 1] ^= 1;
			byte[] modified = input.clone();
			assertTrue(LegacyCcpmAggregatePreview.inspect(input).isEmpty(),
				"same-length change to the publisher archive must fail the full-archive identity check");
			assertArrayEquals(modified, input);
			assertTrue(LegacyCcpmAggregatePreview.inspect(java.util.Arrays.copyOf(before, before.length + 1)).isEmpty());
			assertEquals(11, view.assignments().size());
			assertEquals(java.util.stream.IntStream.rangeClosed(1,11).mapToObj(Integer::toString).toList(),
				view.assignments().stream().map(LegacyCcpmAggregatePreview.AssignmentRow::id).toList());
			var row = view.assignments().stream().filter(a -> a.id().equals("4")).findFirst().orElseThrow();
			assertEquals("4", row.taskId());
			assertEquals(jp ? "-65535" : "1", row.resourceId());
			assertEquals(jp ? "0" : "1", row.units());
			assertEquals("8", row.contourCode());
			assertEquals(Duration.ofHours(jp ? 648 : 216), row.work());
			assertEquals(Duration.ofHours(jp ? 486 : 162), row.actual());
			assertEquals(Duration.ofHours(jp ? 162 : 54), row.remaining());
			assertNull(view.assignments().getFirst().actual(), "omitted actual must not be shown as zero");
			assertEquals("2", view.projectCalendarId());
			assertTrue(view.calendars().stream().anyMatch(c -> c.id().equals("2") && c.day().equals("2")
				&& c.from().equals("17:00:00") && c.until().equals("21:00:00")));
			assertTrue(view.calendars().stream().anyMatch(c -> c.id().equals("2") && c.day().equals("2")
				&& c.from().equals("22:00:00") && c.until().equals("02:00:00")));
			// The regular importer now accepts these legacy MPO samples (issue #2313).
			// They are imported with a flat contour, preserving scalar work/actual/remaining values.
			var importer = new MpoFileImporter();
			importer.setFileName(original.toString());
			importer.importFile();
			assertNotNull(importer.getProject());
			Project project = importer.getProject();
			assertEquals(11, project.getTaskList().size());
			int assignmentCount = 0;
			for (var task : project.getTaskList()) {
				if (task instanceof NormalTask normalTask) {
					for (var assignment : normalTask.getAssignments()) {
						Assignment a = (Assignment) assignment;
						assertTrue(a.getWork(null) >= 0);
						assertTrue(a.getActualWork(null) >= 0);
						assertTrue(a.getRemainingWork() >= 0);
						assignmentCount++;
					}
				}
			}
			assertEquals(11, assignmentCount, "Should have 11 assignments");
		} finally {
			assertArrayEquals(before, Files.readAllBytes(original));
			assertEquals(beforeTime, Files.getLastModifiedTime(original));
		}
	}

	@Test void changingOneByteOrUsingOrdinaryMpoDoesNotGetAReadOnlyPreview() throws Exception {
		Path source = copyFixture("English", "CCPM path comparison English.mpo");
		var bytes = Files.readAllBytes(source);
		bytes[bytes.length - 1] ^= 1;
		Files.write(source, bytes);
		assertTrue(LegacyCcpmAggregatePreview.inspect(source).isEmpty(), "length and name are insufficient");
		Path ordinary = directory.resolve("ordinary.mpo");
		try (var input = getClass().getResourceAsStream("/old-ccpm-samples/path-comparison-en.mpo")) {
			Files.copy(java.util.Objects.requireNonNull(input), ordinary);
		}
		assertTrue(LegacyCcpmAggregatePreview.inspect(ordinary).isEmpty());
		assertTrue(LegacyCcpmAggregatePreview.inspect(Files.readAllBytes(ordinary)).isEmpty());
		assertTrue(LegacyCcpmSampleCatalog.detect(ordinary).isPresent(), "previous repair route is unchanged");
	}

	private Path copyFixture(String edition, String chosenName) throws Exception {
		Path original = directory.resolve(chosenName);
		try (var input = getClass().getResourceAsStream("/legacy-aggregate-work/" + edition + ".mpo")) {
			Files.copy(java.util.Objects.requireNonNull(input), original);
			return original;
		}
	}
}
