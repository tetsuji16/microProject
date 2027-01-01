/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/**
 * Golden bytes for the MPO and MSPDI writers (issue #982). The digests were captured on the
 * writers before the duplicated calendar / leveling / text-style / baseline-row code was
 * consolidated; a mismatch means the consolidation changed a persisted byte, not just a path.
 * A single small project covers base and derived calendars with exceptions, task leveling
 * options, task text styles, and assignment baseline work and cost rows.
 */
class MpoMspdiConsolidationGoldenTest {
	private static final String EXCEPTION = "<Exceptions><Exception><EnteredByOccurrences>0</EnteredByOccurrences>"
		+ "<TimePeriod><FromDate>2026-10-14T00:00:00</FromDate><ToDate>2026-10-14T23:59:00</ToDate></TimePeriod>"
		+ "<Occurrences>1</Occurrences><Name>%s</Name><Type>1</Type><DayWorking>0</DayWorking></Exception></Exceptions>";

	/** SHA-256 per MPO entry (zip entry names sorted) and for the MSPDI export, captured pre-consolidation. */
	private static final Map<String, String> GOLDEN = new TreeMap<>(Map.ofEntries(
		// The fixture has no StatusDate (NA), so the manifest carries no statusDate attribute.
		// #3247 intentionally adds headerOwnsLengths to duration-defaults.json and changes only its manifest digest.
		Map.entry("mpo:META-INF/manifest.xml",
			"0ff0af87094e0f4798d978cd3bb92ea84c7acd4673a34d83e94d5ae78fbe4f56"),
		Map.entry("mpo:ccpm/history.jsonl",
			"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
		Map.entry("mpo:changes/task-identities.json",
			"002110d1d9da8da95128c8ade4ab33f62ab5a02b247bbc4a8d229a820d9a4b88"),
		// The indentation went with #3348; the test compares the rest with the MSPDI export, which keeps it.
		Map.entry("mpo:content.xml",
			"12bb32f14a7f0f1283a656568aacc2838c63e0c1c85a3a5f2775b95e8d5693ee"),
		Map.entry("mpo:meta.xml",
			"f707a5988d439d14a3dee96a86143f635ac537474fb1b92a57f9041570c4b206"),
		// The exact assignment values came with #3224.
		Map.entry("mpo:microproject/assignment-exact-values.json",
			"561e5ad76006cf3f89c25552b4ef1fe2a6d030bb491dbc22e227cbf628a03744"),
		Map.entry("mpo:microproject/assignment-leveling-splits.json",
			"d08651ac0d6ba728e312fd8a690ff3717bde335bf7876fe7f6677eecd5fd6171"),
		// Version 2 with its calendar table came with #3348; #3810 removes synthetic endpoint rows.
		Map.entry("mpo:microproject/baseline-profiles.json",
			"fcfac0f592d0dd59358b20ee61851f9d9229882d84ed2f5f07042d33b681b6f0"),
		Map.entry("mpo:microproject/duration-defaults.json",
			"3961a41cc313788170008149b48cf631b460842703b4057971a86ee9e99f1566"),
		// The calendar options entry and the WeekStartDay element of content.xml came with #3217.
		Map.entry("mpo:microproject/calendar-options.json",
			"4f26a9df7252b6c675b115c008b4d4e440e5ff2504b5168888ae33e9d9c0086c"),
		Map.entry("mpo:microproject/dependency-lags.json",
			"0edd5dde84667546d25d14e5941c44b17e7781d81a24fd3da71fe0344c065345"),
		Map.entry("mpo:microproject/task-leveling-options.json",
			"d9a62165b5d43424796a10c391acf5a409f330ad3d223d02dae80b453f04447f"),
		Map.entry("mpo:microproject/task-schedules.json",
			"191d2c6f7c6345ca55fa6dcc514ca6ed9ae951f06d39b1d7a9e461de0b06fcb5"),
		Map.entry("mpo:microproject/task-splits.json",
			"6b71b36759c13432a556fba204a6fd583716f1c78918ee0a5fffbf9180a9e6ab"),
		Map.entry("mpo:microproject/task-text-styles.json",
			"fa1bb1b3b29284848726f9aca286fbc8835c4fe7d91d8703b8b5957e3386f733"),
		Map.entry("mpo:microproject/visibility.json",
			"1d4493b16fabcc3b126d078a572fe359f791b3a521b0c5c33c725d4f0eb0a58f"),
		Map.entry("mpo:mimetype",
			"d20065074eed50aba9f9f5755528d78e8977bd0c011d4999fc60a4de492540af"),
		Map.entry("mpo:operations/log.jsonl",
			"c1d9b1e6d62e1ab9b3381951aac7ab482aef8d3533925e09cba13591cbeac8d8"),
		Map.entry("mpo:settings.xml",
			"d4cafce40b45ca0550508c61ad15e3441d687d23779448cf83c8f50cc7fae8b4"),
		Map.entry("mspdi",
			"c676ad350f298471069837fb1fa0bac962301164add12b90dafd26bbe9c68a19")));

	@Test
	void mpoAndMspdiBytesAreDeterministicAndMatchGolden() throws Exception {
		Project project = fixtureProject();
		byte[] mpo = mpo(project);
		byte[] mspdi = mspdi(project);

		Map<String, String> actual = digests(mpo, mspdi);
		assertEquals(actual, digests(mpo(project), mspdi(project)),
			"output must be deterministic across saves of one model once the export clock is masked");
		// Guard that the fixture really exercises the consolidated writers.
		assertTrue(actual.keySet().stream().anyMatch(name -> name.contains("level")), actual.keySet().toString());
		assertTrue(actual.keySet().stream().anyMatch(name -> name.contains("style")), actual.keySet().toString());
		String xml = new String(mspdi, StandardCharsets.UTF_8);
		assertTrue(xml.contains("<Exception>"), "MSPDI export carries calendar exceptions");
		assertTrue(xml.contains("<Type>4</Type>") && xml.contains("<Type>5</Type>"),
			"MSPDI export carries baseline work and cost timephased rows");

		assertDurationOwnershipMarker(mpo);
		assertBaselineCalendarEndpointRemoval(mpo);
		assertFlexibleConstraintDateOmission(mpo, mspdi);
		assertEquals(MpoArchives.withoutIndentation(new String(withoutClock(mspdi), StandardCharsets.UTF_8)),
			new String(withoutClock(entries(mpo).get("content.xml")), StandardCharsets.UTF_8));
		assertEquals(GOLDEN, actual);
	}

	/** Verify the intended format change independently of simply accepting two new SHA-256 values. */
	private static void assertDurationOwnershipMarker(byte[] mpo) throws Exception {
		Map<String, byte[]> entries = entries(mpo);
		// The fixture's XML specifies 480 min/day, 2400 min/week, 20 days/month, days and hours.
		String priorSidecar = "{\"version\":1,\"minutesPerDay\":480.0,\"minutesPerWeek\":2400.0,"
			+ "\"daysPerMonth\":20.0,\"durationEnteredIn\":2,\"workUnit\":1}";
		String expectedSidecar = priorSidecar.replace("\"version\":1,", "\"version\":1,\"headerOwnsLengths\":true,");
		byte[] oldBytes = priorSidecar.getBytes(StandardCharsets.UTF_8);
		byte[] newBytes = entries.get("microproject/duration-defaults.json");
		assertEquals(expectedSidecar, new String(newBytes, StandardCharsets.UTF_8));
		String priorDigest = sha256(oldBytes);
		assertEquals("4725bb85401a11877d150e37be8fda114113ea3cb83103faedb1bc55999cc60a", priorDigest);
		String digest = sha256(newBytes);
		String manifest = new String(entries.get("META-INF/manifest.xml"), StandardCharsets.UTF_8);
		String currentEntry = "path=\"microproject/duration-defaults.json\" sha256=\"" + digest + "\"";
		assertTrue(manifest.contains(currentEntry), "manifest must bind the actual ownership-marker bytes");
		String priorManifest = manifest.replace(currentEntry,
			"path=\"microproject/duration-defaults.json\" sha256=\"" + priorDigest + "\"");
		// Reversing only that digest restores the complete pre-#3247 masked manifest.
		assertEquals("4ded5a29a239aada30a1c3b193557ba4fc5fa4cbbb60cce4d8ea2f0e75f84937",
			sha256(withoutClock(priorManifest.getBytes(StandardCharsets.UTF_8))));
	}

	/** #3810: endpoint markers are iteration data, not authored baseline calendar exceptions. */
	private static void assertBaselineCalendarEndpointRemoval(byte[] mpo) throws Exception {
		byte[] actual = entries(mpo).get("microproject/baseline-profiles.json");
		String sidecar = new String(actual, StandardCharsets.UTF_8);
		String holiday = "{\"defined\":true,\"start\":1791936000000,\"end\":1791936000000,"
			+ "\"description\":\"Default\",\"ranges\":[]}";
		String minimum = "{\"defined\":true,\"start\":0,\"end\":0,\"description\":\"Default\",\"ranges\":[]}";
		String maximum = "{\"defined\":true,\"start\":9223372036854775807,\"end\":0,"
			+ "\"description\":\"Default\",\"ranges\":[]}";
		String corrected = "\"exceptions\":[" + holiday + "]";
		int offset = sidecar.indexOf(corrected);
		assertTrue(offset >= 0, "the assignment baseline calendar retains its real 2026-10-14 holiday");
		assertEquals(offset, sidecar.lastIndexOf(corrected), "only the assignment baseline calendar is changed");
		for (var calendar : MpoFileImporter.readTree(sidecar).path("calendars"))
			for (var exception : calendar.path("calendar").path("exceptions")) {
				long start = exception.path("start").longValue();
				assertTrue(start != 0L && start != Long.MAX_VALUE, "fixture has no authored endpoint exceptions");
			}
		String prior = sidecar.substring(0, offset) + "\"exceptions\":[" + minimum + "," + holiday + "," + maximum + "]"
			+ sidecar.substring(offset + corrected.length());
		// Reversing exactly the two removed rows reproduces every earlier masked byte.
		assertEquals("708b270cb6dddae3350084eec9fcf33cad0c71a639abd7bacd9e58143b084340",
			sha256(withoutClock(prior.getBytes(StandardCharsets.UTF_8))));
	}

	/** #4108: flexible ASAP has no authored ConstraintDate. Restore exactly the old
	 * synthetic epoch field to prove no other masked content bytes were changed. */
	private static void assertFlexibleConstraintDateOmission(byte[] mpo, byte[] mspdi) throws Exception {
		String compact = new String(withoutClock(entries(mpo).get("content.xml")), StandardCharsets.UTF_8);
		String indented = new String(withoutClock(mspdi), StandardCharsets.UTF_8);
		assertFalse(compact.contains("<ConstraintDate>"), "ASAP fixture must not invent a date");
		assertFalse(indented.contains("<ConstraintDate>"), "ASAP fixture must not invent a date");
		String compactBefore = "<ConstraintType>0</ConstraintType><CalendarUID>3</CalendarUID>";
		String compactAfter = "<LevelAssignments>0</LevelAssignments>";
		String indentedBefore = "<ConstraintType>0</ConstraintType>\n            <CalendarUID>3</CalendarUID>";
		String indentedAfter = "\n            <LevelAssignments>0</LevelAssignments>";
		String legacyDate = "<ConstraintDate>1970-01-01T00:00:00</ConstraintDate>";
		assertEquals(1, compact.split(java.util.regex.Pattern.quote(compactBefore + compactAfter), -1).length - 1);
		assertEquals(1, indented.split(java.util.regex.Pattern.quote(indentedBefore + indentedAfter), -1).length - 1);
		String oldCompact = compact.replace(compactBefore + compactAfter, compactBefore + legacyDate + compactAfter);
		String oldIndented = indented.replace(indentedBefore + indentedAfter,
			indentedBefore + "\n            " + legacyDate + indentedAfter);
		assertEquals("05253bdfbb7a921876a089f9583b72eeb9f51c2aee05edb1b83eb4dd62e704c0",
			sha256(oldCompact.getBytes(StandardCharsets.UTF_8)));
		assertEquals("cd5d7ebf996a1d846befc41ee1ab2f717b9f9ece4a6297c8e17612a3d03dedb3",
			sha256(oldIndented.getBytes(StandardCharsets.UTF_8)));
	}

	private static Map<String, byte[]> entries(byte[] mpo) throws Exception {
		Map<String, byte[]> entries = new TreeMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(mpo), StandardCharsets.UTF_8)) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	private static Map<String, String> digests(byte[] mpo, byte[] mspdi) throws Exception {
		Map<String, String> actual = new TreeMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(mpo), StandardCharsets.UTF_8)) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				actual.put("mpo:" + entry.getName(), sha256(withoutClock(zip.readAllBytes())));
		}
		actual.put("mspdi", sha256(withoutClock(mspdi)));
		return actual;
	}

	private static Project fixtureProject() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		String xml = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace("2026-10-12T17:00:00", "2026-10-13T17:00:00")
			.replace("<Duration>PT8H0M0S</Duration><DurationFormat>7", "<Duration>PT16H0M0S</Duration><DurationFormat>7");
		// Calendar exceptions: one on the base calendar, one on a derived task calendar.
		int baseWeekDaysEnd = xml.indexOf("</WeekDays>") + "</WeekDays>".length();
		xml = xml.substring(0, baseWeekDaysEnd) + String.format(EXCEPTION, "Base holiday") + xml.substring(baseWeekDaysEnd);
		xml = xml.replace("</Calendars>", "<Calendar><UID>2</UID><Name>Task calendar</Name><IsBaseCalendar>0</IsBaseCalendar>"
			+ "<BaseCalendarUID>1</BaseCalendarUID><WeekDays><WeekDay><DayType>4</DayType><DayWorking>1</DayWorking>"
			+ "<WorkingTimes><WorkingTime><FromTime>09:00:00</FromTime><ToTime>13:00:00</ToTime></WorkingTime>"
			+ "</WorkingTimes></WeekDay></WeekDays>" + String.format(EXCEPTION, "Task holiday") + "</Calendar></Calendars>");
		xml = xml.replace("<Milestone>0</Milestone><CalendarUID>1</CalendarUID>",
			"<Milestone>0</Milestone><CalendarUID>2</CalendarUID>");
		int assignmentStart = xml.indexOf("<Assignment>");
		int assignmentEnd = xml.indexOf("</Assignment>", assignmentStart);
		String assignmentXml = xml.substring(assignmentStart, assignmentEnd);
		assignmentXml = assignmentXml.replace("<Units>1</Units>", "<Units>1</Units><WorkContour>8</WorkContour>"
			+ "<TimephasedData><Type>1</Type><UID>1</UID><Start>2026-10-12T08:00:00</Start><Finish>2026-10-12T17:00:00</Finish><Unit>2</Unit><Value>PT2H0M0S</Value></TimephasedData>"
			+ "<TimephasedData><Type>1</Type><UID>2</UID><Start>2026-10-13T08:00:00</Start><Finish>2026-10-13T17:00:00</Finish><Unit>2</Unit><Value>PT6H0M0S</Value></TimephasedData>");
		xml = xml.substring(0, assignmentStart) + assignmentXml + xml.substring(assignmentEnd);
		xml = xml.replace("<Baseline><Number>0</Number><Start>2026-10-05T17:00:00</Start><Work>PT8H0M0S</Work></Baseline>",
			"<Baseline><TimephasedData><Type>4</Type><UID>1</UID><Start>2026-10-05T08:00:00</Start>"
				+ "<Finish>2026-10-05T17:00:00</Finish><Unit>2</Unit><Value>PT2H0M0S</Value></TimephasedData>"
				+ "<TimephasedData><Type>4</Type><UID>1</UID><Start>2026-10-06T08:00:00</Start>"
				+ "<Finish>2026-10-06T17:00:00</Finish><Unit>2</Unit><Value>PT6H0M0S</Value></TimephasedData>"
				+ "<TimephasedData><Type>5</Type><UID>1</UID><Start>2026-10-05T08:00:00</Start>"
				+ "<Finish>2026-10-05T17:00:00</Finish><Unit>2</Unit><Value>0.1</Value></TimephasedData>"
				+ "<TimephasedData><Type>5</Type><UID>1</UID><Start>2026-10-06T08:00:00</Start>"
				+ "<Finish>2026-10-06T17:00:00</Finish><Unit>2</Unit><Value>0.3</Value></TimephasedData>"
				+ "<Number>0</Number><Start>2026-10-05T08:00:00</Start><Finish>2026-10-06T17:00:00</Finish>"
				+ "<Work>PT8H0M0S</Work></Baseline>");
		Project project = new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> {});
		Task task = null;
		for (Task candidate : project.getTaskList())
			if ("Assignment baseline task".equals(candidate.getName())) task = candidate;
		// The document id is random per project and the serializer stamps CurrentDate; pin both.
		project.setDocumentId("00000000-0000-4000-8000-000000000982");
		task.setLevelingCanSplit(false);
		task.setLevelAssignments(false);
		task.setFontFamily("Dialog");
		task.setFontSize(15);
		task.setFontColor(Integer.valueOf(0x2457A6));
		task.setFontBold(true);
		task.setFontItalic(true);
		task.setFontStrikethrough(true);
		Assignment assignment = (Assignment) ((com.microproject.model.task.NormalTask) task).getAssignments().iterator().next();
		assertTrue(assignment.getBaselineAssignment(Integer.valueOf(0), false).getWorkContour().isPersonal());
		return project;
	}

	private static byte[] mpo(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, output));
		return output.toByteArray();
	}

	private static byte[] mspdi(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(project, output));
		return output.toByteArray();
	}

	/**
	 * CurrentDate is the export wall clock. The manifest records the digest of content.xml as written
	 * (clock included), so that digest is masked, and likewise the baseline-profiles digest. profileUid comes from a
	 * process-wide id counter and depends on which tests ran first, so it is masked too. XML line ends follow the OS.
	 * The application version comes from the build (-PreleaseVersion), so it and the meta.xml checksum are masked.
	 */
	private static byte[] withoutClock(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8).replaceAll("<CurrentDate>[^<]*</CurrentDate>", "")
			.replace("\r\n", "\n")
			.replaceAll("\"profileUid\":-?\\d+", "\"profileUid\":0")
			.replaceAll("projectUniqueId=\"-?[0-9]+\"", "projectUniqueId=\"0\"")
			.replaceAll(" applicationVersion=\"[^\"]*\"", "")
			.replaceAll("projectSha256=\"[0-9a-f]+\"", "projectSha256=\"\"")
			.replaceAll("(path=\"(?:content.xml|meta.xml|microproject/baseline-profiles.json)\" sha256=)\"[0-9a-f]+\"", "$1\"\"")
			.getBytes(StandardCharsets.UTF_8);
	}

	private static String sha256(byte[] bytes) throws Exception {
		return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}
}
