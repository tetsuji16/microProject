/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.ui.frame.ApplicationStartupFactory;

class MainArgumentsTest {
	private static Map<String, Object> startupOptions(String... argv) {
		return ApplicationStartupFactory.extractOpts(argv);
	}

	@Test
	void reassemblesUnquotedWindowsMpoPaths() {
		assertEquals(List.of(
			"C:\\workspace\\CCPM sample English.mpo",
			"C:\\workspace\\CCPM path comparison English.mpo"),
			startupOptions("--fileNames", "C:\\workspace\\CCPM", "sample", "English.mpo",
				"C:\\workspace\\CCPM", "path", "comparison", "English.mpo").get("fileNames"));
	}

	@Test
	void delegatesEveryOpenFormatWithQuotedArgumentsAndLegacyBatchFragments() {
		for (String extension : List.of("mpo", "pod", "xml", "xlsx", "planner", "mpp", "mpx")) {
			List<String> files = List.of("C:\\schedules\\First plan." + extension,
				"C:\\schedules\\Second plan." + extension.toUpperCase(Locale.ROOT));
			var legacy = startupOptions("--font", "Yu_Gothic",
				"--fileNames", "C:\\schedules\\First", "plan." + extension,
				"C:\\schedules\\Second", "plan." + extension.toUpperCase(Locale.ROOT),
				"--setting", "kept", "separate");
			assertEquals(files, legacy.get("fileNames"), extension);
			assertEquals("Yu_Gothic", legacy.get("font"));
			assertEquals(List.of("kept", "separate"), legacy.get("setting"));
			assertEquals(files, startupOptions("--setting", "a", "--fileNames", files.getFirst(),
				files.getLast(), "--font", "Yu Gothic").get("fileNames"));
		}
	}

	@Test
	void unixShapedLegacyBatchSeparatesXlsxFromTheNextMpo() {
		assertEquals(List.of("/tmp/My Plan/one.xlsx", "/tmp/My Plan/two.mpo"),
			startupOptions("--fileNames", "/tmp/My", "Plan/one.xlsx",
				"/tmp/My", "Plan/two.mpo", "--font", "Monospaced").get("fileNames"));
	}

	@Test
	void legacyPathCanSpanBothADirectoryAndAFileNameContainingSpaces() {
		assertEquals(List.of("/tmp/My Plan/first schedule.xlsx", "/tmp/Next Plan/second schedule.mpo"),
			startupOptions("--fileNames", "/tmp/My", "Plan/first", "schedule.xlsx",
				"/tmp/Next", "Plan/second", "schedule.mpo").get("fileNames"));
	}

	@Test
	void unanchoredExtensionlessValueIsNotSilentlyTurnedIntoAFilePrefix() {
		assertEquals(List.of("Company", "plan.mpo"),
			startupOptions("--fileNames", "Company", "plan.mpo").get("fileNames"));
		assertEquals("Company plan.mpo",
			startupOptions("--fileNames", "Company plan.mpo").get("fileNames"));
	}

	@Test
	void leavesQuotedPathsUrisAndUnsupportedNamesUnchanged() {
		List<String> files = List.of("C:\\workspace\\quoted one.mpo", "file:///tmp/Other%20Plan.xlsx",
			"C:\\workspace\\extensionless", "C:\\workspace\\different.mpo", "diagnostics.txt",
			"plain.mpx", "./-plan.planner");
		var raw = new ArrayList<>(files);
		raw.addFirst("--fileNames");
		assertEquals(files, startupOptions(raw.toArray(String[]::new)).get("fileNames"));
		assertEquals(List.of("bare unknown", "file:/tmp/Quoted%20Plan.pod", "local.mpo"),
			startupOptions("bare unknown", "file:/tmp/Quoted%20Plan.pod", "local.mpo").get("fileNames"));
	}

	@Test
	void driveQualifiedAndExplicitRelativePathsAreNotJoinedToAnUnfinishedWindowsPath() {
		String prefix = "C:\\tmp\\unfinished";
		for (String independent : List.of("D:Other.mpo", "d:Plan/Other.xlsx", "D:", "E:\\Other.mpo",
			"./Other.xlsx", ".\\Other.mpo")) {
			var parsed = startupOptions("--font", "Monospaced", "--fileNames", prefix, independent);
			assertEquals(List.of(prefix, independent), parsed.get("fileNames"), independent);
			assertEquals("Monospaced", parsed.get("font"));
		}
	}

	@Test
	void legacyWindowsPrefixStillAcceptsUnqualifiedRelativeDirectoryFragments() {
		assertEquals("C:\\tmp\\unfinished Plan/one.xlsx",
			startupOptions("--fileNames", "C:\\tmp\\unfinished", "Plan/one.xlsx").get("fileNames"));
		assertEquals("C:\\tmp\\unfinished \u8868:plan.mpo",
			startupOptions("--fileNames", "C:\\tmp\\unfinished", "\u8868:plan.mpo").get("fileNames"));
	}

	@Test
	void doesNotJoinIncompleteFragmentsAcrossFlagsAnotherRootOrUnknownSuffix() {
		assertEquals(List.of("C:\\first\\incomplete", "piece", "C:\\second\\valid.xlsx",
				"C:\\third\\unknown", "unsupported.csv", "after.pod", "C:\\fourth\\unfinished"),
			startupOptions("--fileNames", "C:\\first\\incomplete", "piece",
				"C:\\second\\valid.xlsx", "C:\\third\\unknown", "unsupported.csv",
				"after.pod", "C:\\fourth\\unfinished", "--font", "Lucida_Sans").get("fileNames"));
	}
}
