/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.ui.dialog.ReportPresetChoices.Choice;
import com.microproject.ui.dialog.ReportPresetChoices.ChoiceLabels;
import com.microproject.ui.dialog.ReportPresetChoices.Filter;
import com.microproject.ui.dialog.ReportPresetChoices.Group;

class ReportPresetChoicesTest {
	@Test
	void allHistoricallyShippedEnglishAndJapaneseLabelsKeepTheirMeaning() {
		record FilterExample(Filter choice, String en, String ja) { }
		record GroupExample(Group choice, String en, String ja) { }
		List<FilterExample> filters = List.of(
			new FilterExample(Filter.ALL, "All tasks", "すべてのタスク"),
			new FilterExample(Filter.INCOMPLETE, "Incomplete", "未完了"),
			new FilterExample(Filter.LATE, "Late", "遅延"),
			new FilterExample(Filter.MILESTONES, "Milestones", "マイルストーン"),
			new FilterExample(Filter.CRITICAL, "Critical", "クリティカル"),
			new FilterExample(Filter.MANUAL, "Manual", "手動スケジュール"),
			new FilterExample(Filter.INACTIVE, "Inactive", "非アクティブ"));
		List<GroupExample> groups = List.of(
			new GroupExample(Group.NONE, "None", "なし"),
			new GroupExample(Group.STATUS, "Status", "状態"),
			new GroupExample(Group.RESOURCE, "Resource", "リソース"));
		assertEquals(Filter.values().length, filters.size());
		assertEquals(Group.values().length, groups.size());
		for (FilterExample filter : filters)
			for (GroupExample group : groups)
				for (String f : List.of(filter.en(), filter.ja()))
					for (String g : List.of(group.en(), group.ja()))
						assertEquals(new ReportPresetChoices(filter.choice(), group.choice()),
							ReportPresetChoices.read(Map.of("filter", f, "group", g)));
	}

	@Test
	void stableValuesAreAuthoritativeAndOlderReadersKeepTheirLocaleMirrors() {
		var expected = new ReportPresetChoices(Filter.LATE, Group.STATUS);
		Map<String, String> values = new LinkedHashMap<>();
		expected.writeTo(values);
		assertEquals(Map.of("filterId", "late", "groupId", "status",
			"filter", UsabilityStrings.text("report.late"), "group", UsabilityStrings.text("report.status")), values);
		assertEquals(expected, ReportPresetChoices.read(CustomReportDialogBox.decodePreset(
			CustomReportDialogBox.encodePreset(values))));
		assertEquals(expected, ReportPresetChoices.read(Map.of("filterId", "late", "groupId", "status")));
		assertEquals(expected, ReportPresetChoices.read(Map.of("filterId", "late", "groupId", "status",
			"filter", "All tasks", "group", "None")));
	}

	@Test
	void rejectingUnknownIncompleteOrWrongAxisValuesDoesNotAssumeDefaults() {
		for (Map<String, String> values : List.of(
			Map.of("group", "Status"),
			Map.of("filter", "Late"),
			Map.of("filter", "late", "group", "Status"),
			Map.of("filter", "Late", "group", "Unknown"),
			Map.of("filter", "Late", "group", "Late"),
			Map.of("filter", "Late", "group", "Status", "filterId", "late"),
			Map.of("filter", "All tasks", "group", "None", "filterId", "unsupported", "groupId", "none"),
			Map.of("filter", "Late", "group", "Status", "filterId", "late", "groupId", "Late"),
			Map.of("filterId", "status", "groupId", "late"),
			Map.of("filterId", "Late", "groupId", "status"),
			Map.of("filterId", "", "groupId", "status")))
			assertNull(ReportPresetChoices.read(values), values.toString());
		assertNull(ReportPresetChoices.read(null));
	}

	@Test
	void ambiguityBetweenHistoricalLocalesIsNotResolvedByOrderOrViewingLanguage() {
		Choice sharedWithinOneChoice = () -> new ChoiceLabels("first", "unused", "Overlap", "Overlap");
		Choice different = () -> new ChoiceLabels("second", "unused", "Another name", "Overlap");
		assertEquals(sharedWithinOneChoice,
			ReportPresetChoices.findLegacyLabel(new Choice[] {sharedWithinOneChoice}, "Overlap"));
		assertNull(ReportPresetChoices.findLegacyLabel(new Choice[] {sharedWithinOneChoice, different}, "Overlap"));
		assertNull(ReportPresetChoices.findLegacyLabel(new Choice[] {different, sharedWithinOneChoice}, "Overlap"));
	}

	@Test
	void duplicateOrMalformedPayloadIsNeverPartiallyLoaded() {
		String known = CustomReportDialogBox.encodePreset(Map.of("filterId", "late", "groupId", "status"));
		String duplicate = CustomReportDialogBox.encodePreset(Map.of("filterId", "all"));
		assertNull(CustomReportDialogBox.decodePreset(known + "\n" + duplicate));
		assertNull(CustomReportDialogBox.decodePreset(known + "\n" + "bad\t=value"));
		assertNull(CustomReportDialogBox.decodePreset(""));
		assertNull(CustomReportDialogBox.decodePreset(known + "\n"));
	}
}
