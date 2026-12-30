/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MidnightCalendarWarningTest {
	@TempDir
	Path temporaryDirectory;

	@Test
	void warnsOnceAndLeavesTheFileUnchangedWhenAWorkingTimeCrossesMidnight() throws IOException {
		Path file = mpo("22:00:00", "02:00:00");
		byte[] before = Files.readAllBytes(file);
		List<String> shown = new ArrayList<>();

		assertTrue(MidnightCalendarWarning.warnIfWorkingTimeCrossesMidnight(file.toString(), shown::add));

		assertEquals(1, shown.size());
		assertTrue(shown.get(0).contains("2026-12-07"));
		assertArrayEquals(before, Files.readAllBytes(file));
	}

	@Test
	void doesNotWarnForADaytimeCalendar() throws IOException {
		List<String> shown = new ArrayList<>();
		assertFalse(MidnightCalendarWarning.warnIfWorkingTimeCrossesMidnight(mpo("08:00:00", "17:00:00").toString(), shown::add));
		assertTrue(shown.isEmpty());
	}

	@Test
	void germanDesktopShowsTheGermanWarning() throws IOException {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.GERMANY);
			ResourceBundle.clearCache();
			List<String> shown = new ArrayList<>();
			assertTrue(MidnightCalendarWarning.warnIfWorkingTimeCrossesMidnight(mpo("22:00:00", "06:00:00").toString(), shown::add));

			assertEquals(1, shown.size());
			assertEquals(ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings", Locale.GERMANY)
				.getString("midnightCalendar.warning"), shown.get(0));
			assertNotEquals(ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings", Locale.ROOT,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES))
				.getString("midnightCalendar.warning"), shown.get(0));
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			ResourceBundle.clearCache();
		}
	}

	@Test
	void messageExistsInJapaneseAndEnglish() {
		for (Locale locale : new Locale[] { Locale.JAPANESE, Locale.ENGLISH }) {
			String text = ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings", locale)
				.getString("midnightCalendar.warning");
			assertTrue(text.contains("2026-12-07"), locale.toString());
		}
		assertTrue(ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings", Locale.JAPANESE)
			.getString("midnightCalendar.warning").contains("午前 0 時"));
	}

	private Path mpo(String from, String to) throws IOException {
		Path file = temporaryDirectory.resolve("plan.mpo");
		String xml = "<Project><Calendars><Calendar><WeekDays><WeekDay><WorkingTimes><WorkingTime><FromTime>" + from
			+ "</FromTime><ToTime>" + to + "</ToTime></WorkingTime></WorkingTimes></WeekDay></WeekDays></Calendar></Calendars></Project>";
		try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
			zip.putNextEntry(new ZipEntry("content.xml"));
			zip.write(xml.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return file;
	}
}
