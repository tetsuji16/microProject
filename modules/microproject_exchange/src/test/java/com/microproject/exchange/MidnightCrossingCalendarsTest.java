/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/**
 * The shifted CCPM samples distributed from 2026-08-23 to 2026-12-07 have
 * working times such as 22:00-02:00. Opening one must be detected; the current
 * samples must not be.
 */
class MidnightCrossingCalendarsTest {

	static Stream<String> oldSamples() {
		return Stream.of("path-comparison-en.mpo", "path-comparison-ja.mpo", "sample-en.mpo",
			"standard-20-ja.mpo", "standard-20-history-ja.mpo");
	}

	@ParameterizedTest
	@MethodSource("oldSamples")
	void shiftedOldSampleIsDetected(String name) throws Exception {
		File sample = new File(MidnightCrossingCalendarsTest.class.getResource("/old-ccpm-samples/" + name).toURI());
		assertTrue(MidnightCrossingCalendars.isPresentIn(sample.getAbsolutePath()), name);
	}

	@Test
	void everyCurrentSampleMpoAndMspdiIsNotDetected() throws Exception {
		File dir = findSamplesDirectory();
		int checked = 0;
		for (File file : dir.listFiles()) {
			String lower = file.getName().toLowerCase(java.util.Locale.ROOT);
			if (!lower.endsWith(".mpo") && !lower.endsWith(".xml"))
				continue;
			assertFalse(MidnightCrossingCalendars.isPresentIn(file.getAbsolutePath()), file.getName());
			checked++;
		}
		assertTrue(checked >= 6, "expected the sample MPO and MSPDI files, found " + checked);
	}

	@Test
	void detectionDoesNotModifyTheFile() throws Exception {
		File sample = new File(MidnightCrossingCalendarsTest.class.getResource("/old-ccpm-samples/sample-en.mpo").toURI());
		byte[] before = Files.readAllBytes(sample.toPath());
		assertTrue(MidnightCrossingCalendars.isPresentIn(sample.getAbsolutePath()));
		assertArrayEquals(before, Files.readAllBytes(sample.toPath()));
	}

	@Test
	void conditionIsToTimeEarlierThanFromTimeAndNotMidnight() throws Exception {
		assertTrue(detect("22:00:00", "02:00:00"));
		assertFalse(detect("22:00:00", "00:00:00"));
		assertFalse(detect("08:00:00", "17:00:00"));
		assertFalse(detect("08:00:00", "08:00:00"));
	}

	@Test
	void unreadableOrUnrelatedFilesAreNotDetected() {
		assertFalse(MidnightCrossingCalendars.isPresentIn((String) null));
		assertFalse(MidnightCrossingCalendars.isPresentIn("does-not-exist.mpo"));
		assertFalse(MidnightCrossingCalendars.isPresentIn("plan.pod"));
		assertEquals(false, MidnightCrossingCalendars.isPresentIn(""));
	}

	private static boolean detect(String from, String to) throws Exception {
		String xml = "<Project><Calendars><Calendar><WeekDays><WeekDay><WorkingTimes><WorkingTime><FromTime>" + from
			+ "</FromTime><ToTime>" + to + "</ToTime></WorkingTime></WorkingTimes></WeekDay></WeekDays></Calendar></Calendars></Project>";
		return MidnightCrossingCalendars.isPresentIn(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
	}

	private static File findSamplesDirectory() {
		for (String prefix : new String[] { "samples", "../samples", "../../samples" }) {
			File dir = new File(prefix);
			if (dir.isDirectory())
				return dir;
		}
		throw new AssertionError("Missing samples directory");
	}
}
