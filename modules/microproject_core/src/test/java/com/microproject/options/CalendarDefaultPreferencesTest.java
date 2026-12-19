/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.CreateOptions;
import com.microproject.util.DateTime;
import com.microproject.testsupport.FilePreferencesFactory;

class CalendarDefaultPreferencesTest {
	@TempDir Path temp;
	private static final long CUSTOM_DURATION = Duration.setAsEstimated(12_345_678L, true);
	private static final LocalTime START = LocalTime.of(8, 30, 25);
	private static final LocalTime FINISH = LocalTime.of(17, 15, 45);
	private static final int WEEKS = com.microproject.datatype.TimeUnit.WEEKS;
	private static final int MINUTES = com.microproject.datatype.TimeUnit.MINUTES;
	private static final int EVIDENCE_TAIL_BYTES = 2_000;

	@Test
	void saveRestartsAcrossTwoFreshProcessesWithoutRewritingSessionOnlyChanges() throws Exception {
		Path preferences = Files.createDirectory(temp.resolve("saved-preferences"));
		child(preferences, "write", "Asia/Tokyo");
		child(preferences, "read", "America/Los_Angeles");
	}

	@Test
	void emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite() throws Exception {
		for (String state : List.of("missing", "legacy", "bad")) {
			Path preferences = Files.createDirectory(temp.resolve(state + "-preferences"));
			child(preferences, state, "UTC");
		}
	}

	private void child(Path preferences, String mode, String zone) throws Exception {
		Path log = temp.resolve(mode + ".stdout");
		Path err = temp.resolve(mode + ".stderr");
		String launcher = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		var command = new ProcessBuilder(launcher, "-Djava.awt.headless=true", "-Duser.timezone=" + zone,
			"-Duser.home=" + preferences, "-Djava.util.prefs.PreferencesFactory=" + FilePreferencesFactory.class.getName(),
			"-D" + FilePreferencesFactory.ROOT_PROPERTY + "=" + preferences,
			"-cp", testClasspath(), CalendarDefaultPreferencesTest.class.getName(), mode);
		command.environment().remove("JAVA_TOOL_OPTIONS");
		command.redirectOutput(log.toFile()).redirectError(err.toFile());
		Process child = command.start();
		try {
			var evidence = (java.util.function.Supplier<String>) () -> "mode=" + mode + ", zone=" + zone
				+ ", java=" + System.getProperty("java.runtime.version") + ", child=" + (child.isAlive() ? "running" : child.exitValue())
				+ "\nstdout: " + describe(log) + "\nstderr: " + describe(err);
			assertTrue(child.waitFor(35, TimeUnit.SECONDS), evidence);
			assertEquals(0, child.exitValue(), evidence);
			assertTrue(Files.readString(log, java.nio.charset.StandardCharsets.ISO_8859_1).lines()
				.anyMatch(("CALENDAR_DEFAULTS_CHILD_OK " + mode)::equals), evidence);
		} finally {
			if (child.isAlive()) child.destroyForcibly();
		}
	}

	/**
	 * Describes a child stream in a bounded form: its size and at most the last
	 * {@value #EVIDENCE_TAIL_BYTES} bytes, with bytes outside printable ASCII
	 * written as {@code \xNN}. That is enough to see an encoding mismatch without
	 * copying a whole log into the failure message.
	 */
	private static String describe(Path path) {
		try {
			byte[] bytes = Files.readAllBytes(path);
			int from = Math.max(0, bytes.length - EVIDENCE_TAIL_BYTES);
			StringBuilder text = new StringBuilder();
			for (int i = from; i < bytes.length; i++) {
				int value = bytes[i] & 0xFF;
				if (value == '\n' || value == '\t' || (value >= 0x20 && value < 0x7F)) text.append((char) value);
				else if (value != '\r') text.append(String.format("\\x%02X", value));
			}
			return bytes.length + " bytes" + (from > 0 ? ", last " + (bytes.length - from) + " shown" : "") + "\n" + text;
		}
		catch (Exception failure) { return failure.toString(); }
	}

	private static String testClasspath() throws Exception {
		var entries = new LinkedHashSet<String>();
		for (ClassLoader loader = CalendarDefaultPreferencesTest.class.getClassLoader(); loader != null; loader = loader.getParent())
			if (loader instanceof URLClassLoader urls)
				for (var url : urls.getURLs())
					if ("file".equals(url.getProtocol())) entries.add(Path.of(url.toURI()).toString());
		entries.add(System.getProperty("java.class.path"));
		return String.join(File.pathSeparator, entries);
	}

	public static void main(String[] args) throws Exception {
		Preferences root = Preferences.userRoot();
		String mode = args[0];
		if (mode.equals("write")) {
			// Seed a supported nonproduct unit pair without borrowing an active document's options.
			root.node(CalendarDefaultPreferences.NODE).put(CalendarDefaultPreferences.SNAPSHOT,
				"2|1|0|28800|61200|8.0|40.0|20.0|28800000|false|false|3|0");
			root.flush();
			CalendarOption choice = CalendarOption.getDefaultInstance().copy();
			choice.setCalendarHoursPerDay(6.25D);
			choice.setHoursPerWeek(38.75D);
			choice.setDaysPerMonth(21D);
			choice.setDefaultStartTime(clock(START));
			choice.setDefaultEndTime(clock(FINISH));
			choice.setDefaultDuration(CUSTOM_DURATION);
			choice.setAddedCalendarTimeIsNonStop(true);
			choice.setShowTimeInDates(true);
			choice.setWeekStartsOn(Calendar.FRIDAY);
			choice.setFiscalYearStartsIn(12);
			CalendarOption.saveDefaultInstance(choice);
			String written = root.node(CalendarDefaultPreferences.NODE).get(CalendarDefaultPreferences.SNAPSHOT, null);
			CalendarOption sessionOnly = choice.copy();
			sessionOnly.setHoursPerDay(7D);
			CalendarOption.setDefaultInstance(sessionOnly);
			assertEquals(7D, CalendarOption.getDefaultInstance().getHoursPerDay());
			assertEquals(written, root.node(CalendarDefaultPreferences.NODE).get(CalendarDefaultPreferences.SNAPSHOT, null));
		} else if (mode.equals("read")) {
			var saved = CalendarOption.captureNewProjectDefaults();
			assertEquals(START, saved.startTime());
			assertEquals(FINISH, saved.finishTime());
			assertEquals(new DurationDefaults(375D, 2325D, 21D, WEEKS, MINUTES), saved.durationDefaults());
			assertEquals(CUSTOM_DURATION, saved.calendar().getDefaultDuration());
			assertTrue(saved.calendar().isAddedCalendarTimeIsNonStop());
			assertTrue(saved.calendar().isShowTimeInDates());
			assertEquals(Calendar.FRIDAY, saved.calendar().getWeekStartsOn());
			assertEquals(12, saved.calendar().getFiscalYearStartsIn());
			CalendarOption unrelated = CalendarOption.getNewInstance();
			unrelated.setDefaultStartHour(10);
			CalendarOption.setInstance(unrelated);
			var options = new CreateOptions();
			options.setName("Real fresh project");
			options.setLocal(true);
			options.setVerify(false);
			Project project = ProjectFactory.getInstance().createProject(options);
			assertNotSame(CalendarOption.getDefaultInstance(), project.getCalendarOption());
			assertEquals(START, project.getDefaultStartTime());
			assertEquals(FINISH, project.getDefaultFinishTime());
			assertEquals(saved.durationDefaults(), project.getDurationDefaults());
			assertEquals(project.getEffectiveWorkCalendar().adjustInsideCalendar(
				saved.applyClock(DateTime.midnightToday(), true), false), project.getStartDate());
		} else if (mode.equals("missing")) {
			assertEquals(480D, CalendarOption.captureNewProjectDefaults().durationDefaults().minutesPerDay());
			assertFalse(root.nodeExists(CalendarDefaultPreferences.NODE));
			assertFalse(root.nodeExists(CalendarDefaultPreferences.LEGACY_NODE));
		} else {
			seedLegacy(root);
			if (mode.equals("legacy")) {
				var read = CalendarOption.captureNewProjectDefaults();
				assertEquals(LocalTime.of(9, 0), read.startTime());
				assertEquals(LocalTime.of(16, 0), read.finishTime());
				assertEquals(360D, read.durationDefaults().minutesPerDay());
				assertEquals(12, read.calendar().getFiscalYearStartsIn());
				assertFalse(root.nodeExists(CalendarDefaultPreferences.NODE));
				assertEquals("true", root.node(CalendarDefaultPreferences.LEGACY_NODE).get("calendarDefaultsSaved", null));
			} else {
				final String malformed = "2|1|0|28800|61200|NaN|40|20|28800000|false|false|2|1";
				root.node(CalendarDefaultPreferences.NODE).put(CalendarDefaultPreferences.SNAPSHOT, malformed);
				root.flush();
				var safe = CalendarOption.captureNewProjectDefaults();
				assertEquals(LocalTime.of(8, 0), safe.startTime());
				assertEquals(DurationDefaults.PRODUCT_DEFAULTS, safe.durationDefaults());
				assertEquals(malformed, root.node(CalendarDefaultPreferences.NODE).get(CalendarDefaultPreferences.SNAPSHOT, null));
				assertEquals("6.0", root.node(CalendarDefaultPreferences.LEGACY_NODE).get("hoursPerDay", null));

				for (String bad : List.of("1|x", "2|", "2|100|0|28800|61200|8|40|20|28800000|false|false|2|1",
						"2|1|13|28800|61200|8|40|20|28800000|false|false|2|1",
						"2|1|0|86400|61200|8|40|20|28800000|false|false|2|1",
						"2|1|0|28800|61200|8|Infinity|20|28800000|false|false|2|1",
						"2|1|0|28800|61200|8|40|20|28800000|bad|false|2|1",
						"2|1|0|28800|61200|8|40|20|28800000|false|false|99|1")) {
					root.node(CalendarDefaultPreferences.NODE).put(CalendarDefaultPreferences.SNAPSHOT, bad);
					assertEquals(DurationDefaults.PRODUCT_DEFAULTS, CalendarDefaultPreferences.load(root).durationDefaults());
					assertEquals(bad, root.node(CalendarDefaultPreferences.NODE).get(CalendarDefaultPreferences.SNAPSHOT, null));
				}
			}
		}
		System.out.println("CALENDAR_DEFAULTS_CHILD_OK " + mode);
	}

	private static void seedLegacy(Preferences root) throws Exception {
		Preferences node = root.node(CalendarDefaultPreferences.LEGACY_NODE);
		node.put("calendarDefaultsSaved", "true");
		node.putInt("weekStartsOn", Calendar.SUNDAY);
		node.putInt("fiscalYearStartsIn", 12);
		node.putInt("defaultStartHour", 9);
		node.putInt("defaultEndHour", 16);
		node.putDouble("hoursPerDay", 6);
		node.putDouble("hoursPerWeek", 36);
		node.putDouble("daysPerMonth", 23);
		node.putBoolean("addedCalendarTimeIsNonStop", true);
		node.putBoolean("showTimeInDates", true);
		node.flush();
	}

	private static java.util.GregorianCalendar clock(LocalTime time) {
		var result = DateTime.calendarInstance();
		result.setTimeInMillis(time.atDate(java.time.LocalDate.of(2000, 1, 1)).toInstant(ZoneOffset.UTC).toEpochMilli());
		return result;
	}
}
