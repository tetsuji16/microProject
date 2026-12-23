// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;

/** Provenance of the three pre-history archives, plus their real native copy/reopen path. */
class LegacyCcpmPreHistorySampleTest {
	private static final String HISTORY = "ccpm/history.jsonl";
	@TempDir Path directory;
	private CalendarOption previous;

	@BeforeEach void rememberOptions() { previous = CalendarOption.getInstance(); }
	@AfterEach void restoreOptions() { CalendarOption.setInstance(previous); }

	@ParameterizedTest
	@CsvSource({
		"pre-history-path-en, path-comparison-en, 11",
		"pre-history-path-ja, path-comparison-ja, 11",
		"pre-history-standard-ja, standard-20-ja, 20"
	})
	void onlyDifferenceFromApprovedOriginalIsMissingEmptyHistory(String early, String later, int taskCount)
			throws Exception {
		byte[] raw = fixture(early);
		Map<String, byte[]> before = entries(raw);
		Map<String, byte[]> after = entries(fixture(later));
		assertFalse(before.containsKey(HISTORY));
		assertArrayEquals(new byte[0], after.remove(HISTORY));
		assertEquals(before.keySet(), after.keySet());
		before.forEach((name, bytes) -> assertArrayEquals(bytes, after.get(name), name));

		Path original = Files.write(directory.resolve("renamed-download.mpo"), raw);
		var originalTime = Files.getLastModifiedTime(original);
		assertTrue(MidnightCrossingCalendars.isPresentIn(original.toString()));
		Project unchanged = open(original);
		assertEquals(LocalTime.of(17, 0), unchanged.getDefaultStartTime());
		assertEquals(LocalTime.of(2, 0), unchanged.getDefaultFinishTime());

		var correction = LegacyCcpmSampleCatalog.detect(original).orElseThrow();
		Path target = directory.resolve("corrected.mpo");
		LegacyCcpmSampleRepair.saveNewCopy(original, original.toRealPath(), correction, target);
		assertTrue(LegacyCcpmSampleCatalog.detect(target).isEmpty(), "do not offer the copy again");
		assertFalse(MidnightCrossingCalendars.isPresentIn(target.toString()));
		Project reopened = open(target);
		assertEquals(unchanged.getName(), reopened.getName());
		assertEquals(LocalTime.of(8, 0), reopened.getDefaultStartTime());
		assertEquals(LocalTime.of(17, 0), reopened.getDefaultFinishTime());
		var originalTasks = tasks(unchanged);
		var savedTasks = tasks(reopened);
		assertEquals(taskCount, originalTasks.size());
		assertEquals(originalTasks.keySet(), savedTasks.keySet());
		originalTasks.forEach((id, task) -> assertEquals(task.name(), savedTasks.get(id).name()));
		// Compare against the already-supported publisher copy, not against the old shifted dates.
		Path recognized = Files.write(directory.resolve("published-later.mpo"), fixture(later));
		var laterCorrection = LegacyCcpmSampleCatalog.detect(recognized).orElseThrow();
		Path reference = directory.resolve("publisher-corrected.mpo");
		try (var fixed = laterCorrection.openCorrected()) {
			Files.copy(fixed, reference);
		}
		assertEquals(tasks(open(reference)), savedTasks, "each task's dates and progress on reload");
		var calendar = reopened.getWorkCalendar();
		assertEquals(4 * 3_600_000L, calendar.compare(at(12), at(8), false));
		assertEquals(0, calendar.compare(at(13), at(12), false));
		assertEquals(4 * 3_600_000L, calendar.compare(at(17), at(13), false));
		Map<String, byte[]> saved = entries(Files.readAllBytes(target));
		assertEquals(0, saved.getOrDefault(HISTORY, new byte[0]).length);
		assertArrayEquals(raw, Files.readAllBytes(original));
		assertEquals(originalTime, Files.getLastModifiedTime(original));
	}

	@ParameterizedTest
	@CsvSource({
		"one-observation-path-en, path-comparison-en, 11",
		"one-observation-path-ja, path-comparison-ja, 11",
		"one-observation-standard-ja, standard-20-ja, 20"
	})
	void exactObservationEditionKeepsItsHistoryDuringCalendarRepair(String historical,
			String approvedWithoutHistory, int taskCount) throws Exception {
		byte[] raw = fixture(historical);
		var recorded = entries(raw);
		byte[] oldHistory = recorded.get(HISTORY);
		assertTrue(oldHistory.length > 0);
		var noHistory = entries(fixture(approvedWithoutHistory));
		assertEquals(0, noHistory.get(HISTORY).length);
		recorded.forEach((name, bytes) -> {
			if (!name.equals(HISTORY)) assertArrayEquals(bytes, noHistory.get(name), name);
		});

		Path original = Files.write(directory.resolve("original.mpo"), raw);
		var modified = Files.getLastModifiedTime(original);
		var correction = LegacyCcpmSampleCatalog.detect(original).orElseThrow();
		try (var fixed = correction.openCorrected()) {
			assertArrayEquals(oldHistory, entries(fixed.readAllBytes()).get(HISTORY),
				"corrected source archive preserves the publisher's history bytes");
		}
		Path copy = directory.resolve("copy.mpo");
		LegacyCcpmSampleRepair.saveNewCopy(original, original.toRealPath(), correction, copy);
		Project reopened = open(copy);
		assertEquals(taskCount, tasks(reopened).size());
		Path sourceWithoutHistory = Files.write(directory.resolve("approved-without-history.mpo"), fixture(approvedWithoutHistory));
		Path fixedWithoutHistory = directory.resolve("fixed-without-history.mpo");
		try (var fixed = LegacyCcpmSampleCatalog.detect(sourceWithoutHistory).orElseThrow().openCorrected()) {
			Files.copy(fixed, fixedWithoutHistory);
		}
		assertEquals(tasks(open(fixedWithoutHistory)), tasks(reopened), "all tasks keep the publisher-corrected dates and progress");
		assertEquals(LocalTime.of(8, 0), reopened.getDefaultStartTime());
		assertEquals(LocalTime.of(17, 0), reopened.getDefaultFinishTime());
		assertEquals(4 * 3_600_000L, reopened.getWorkCalendar().compare(at(12), at(8), false));
		assertEquals(0, reopened.getWorkCalendar().compare(at(13), at(12), false));
		assertEquals(4 * 3_600_000L, reopened.getWorkCalendar().compare(at(17), at(13), false));
		var history = reopened.findTransientDocumentState(com.microproject.schedule.ccpm.CriticalChainBufferHistory.class);
		assertNotNull(history);
		assertEquals(1, history.points().size());
		var point = history.points().getFirst();
		assertEquals(java.time.Instant.parse("2026-08-31T00:00:00Z"), point.observedAt());
		assertEquals("sample", point.actorId());
		assertEquals("Sample", point.actorName());
		assertEquals(0D, point.progressPercent());
		assertEquals(0D, point.consumptionPercent());
		assertEquals("GREEN", point.zone());
		assertTrue(history.retractions().isEmpty());
		assertFalse(LegacyCcpmSampleCatalog.detect(copy).isPresent());
		assertArrayEquals(raw, Files.readAllBytes(original));
		assertEquals(modified, Files.getLastModifiedTime(original));
	}

	@Test void sameXmlWithARealObservationMustNotSelectAnEmptyHistoryCorrection() throws Exception {
		var historical = fixture("one-observation-path-en");
		var old = entries(historical);
		assertArrayEquals(entries(fixture("pre-history-path-en")).get("content.xml"), old.get("content.xml"));
		assertTrue(old.get(HISTORY).length > 0);
		Path selected = Files.write(directory.resolve("CCPM path comparison English.mpo"), historical);
		// This edition has its own correction (#2168), which keeps the recorded observation.
		try (var fixed = LegacyCcpmSampleCatalog.detect(selected).orElseThrow().openCorrected()) {
			assertArrayEquals(old.get(HISTORY), entries(fixed.readAllBytes()).get(HISTORY));
		}
	}

	/** Their calendar was shifted twice and their task times unevenly, so no rule can correct them. */
	@Test void unevenlyShiftedCcpmSampleEditionIsNotOffered() throws Exception {
		Path selected = Files.write(directory.resolve("CCPM sample English.mpo"), fixture("sample-en"));
		assertTrue(LegacyCcpmSampleCatalog.detect(selected).isEmpty());
	}

	@Test void approvalForOneEditionCannotAuthorizeAnotherEvenWithTheSameCorrectedResource() throws Exception {
		Path selected = Files.write(directory.resolve("download.mpo"), fixture("pre-history-path-en"));
		var first = LegacyCcpmSampleCatalog.detect(selected).orElseThrow();
		byte[] replacement = fixture("path-comparison-en");
		Files.write(selected, replacement);
		var second = LegacyCcpmSampleCatalog.detect(selected).orElseThrow();
		assertNotSame(first, second, "the source must be rechecked after the user chooses a new copy name");
		Path target = directory.resolve("not-published.mpo");
		assertThrows(IOException.class, () -> LegacyCcpmSampleRepair.saveNewCopy(selected, selected.toRealPath(), first, target));
		assertFalse(Files.exists(target));
		assertArrayEquals(replacement, Files.readAllBytes(selected));
	}

	private record TaskState(String name, long start, long finish, long duration, double progress) {}

	private static Map<Long, TaskState> tasks(Project p) {
		Map<Long, TaskState> result = new LinkedHashMap<>();
		for (var iterator = p.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			assertNull(result.put(task.getUniqueId(), new TaskState(task.getName(), task.getStart(), task.getEnd(),
				task.getDuration(), task.getPercentComplete())), "duplicate task ID");
		}
		return result;
	}

	private static long at(int hour) {
		return LocalDate.of(2026, 8, 26).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static Project open(Path path) throws Exception {
		var importer = new MpoFileImporter();
		importer.setFileName(path.toString());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		return importer.getProject();
	}

	private static byte[] fixture(String base) throws IOException {
		try (var input = LegacyCcpmPreHistorySampleTest.class.getResourceAsStream("/old-ccpm-samples/" + base + ".mpo")) {
			assertNotNull(input, base);
			return input.readAllBytes();
		}
	}

	private static Map<String, byte[]> entries(byte[] bytes) throws IOException {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var input = new ZipInputStream(new ByteArrayInputStream(bytes))) {
			for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry())
				assertNull(entries.put(entry.getName(), input.readAllBytes()), entry.getName());
		}
		return entries;
	}
}
