/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.util.Map;
import java.util.function.Predicate;

/** Stable preset values, independent of the locale or order of the report controls. */
record ReportPresetChoices(Filter filter, Group group) {
	private static final String FILTER_ID = "filterId";
	private static final String GROUP_ID = "groupId";
	private static final String LEGACY_FILTER = "filter";
	private static final String LEGACY_GROUP = "group";

	// Exact values written by the historical EN/JA bundles. Do not substitute
	// current translations here: editing a display label must not break a file.
	enum Filter implements Choice {
		ALL("all", "report.all", "All tasks", "すべてのタスク"),
		INCOMPLETE("incomplete", "report.incomplete", "Incomplete", "未完了"),
		LATE("late", "report.late", "Late", "遅延"),
		MILESTONES("milestones", "report.milestones", "Milestones", "マイルストーン"),
		CRITICAL("critical", "report.critical", "Critical", "クリティカル"),
		MANUAL("manual", "report.manual", "Manual", "手動スケジュール"),
		INACTIVE("inactive", "report.inactive", "Inactive", "非アクティブ");

		private final ChoiceLabels value;
		Filter(String id, String labelKey, String english, String japanese) {
			value = new ChoiceLabels(id, labelKey, english, japanese);
		}
		@Override public ChoiceLabels value() { return value; }
		@Override public String toString() { return value.label(); }
	}

	enum Group implements Choice {
		NONE("none", "report.none", "None", "なし"),
		STATUS("status", "report.status", "Status", "状態"),
		RESOURCE("resource", "common.resource", "Resource", "リソース");

		private final ChoiceLabels value;
		Group(String id, String labelKey, String english, String japanese) {
			value = new ChoiceLabels(id, labelKey, english, japanese);
		}
		@Override public ChoiceLabels value() { return value; }
		@Override public String toString() { return value.label(); }
	}

	interface Choice {
		ChoiceLabels value();
	}

	record ChoiceLabels(String id, String labelKey, String english, String japanese) {
		String label() { return UsabilityStrings.text(labelKey); }
		boolean hasLegacyLabel(String label) { return english.equals(label) || japanese.equals(label); }
	}

	void writeTo(Map<String, String> values) {
		values.put(FILTER_ID, filter.value.id());
		values.put(GROUP_ID, group.value.id());
		// Mirrors only for older readers in the same locale. This reader never
		// falls back to a label when any stable identity is present.
		values.put(LEGACY_FILTER, filter.toString());
		values.put(LEGACY_GROUP, group.toString());
	}

	static ReportPresetChoices read(Map<String, String> values) {
		if (values == null) return null;
		boolean hasIds = values.containsKey(FILTER_ID) || values.containsKey(GROUP_ID);
		Filter filter = hasIds ? findId(Filter.values(), values.get(FILTER_ID))
			: findLegacyLabel(Filter.values(), values.get(LEGACY_FILTER));
		Group group = hasIds ? findId(Group.values(), values.get(GROUP_ID))
			: findLegacyLabel(Group.values(), values.get(LEGACY_GROUP));
		return filter == null || group == null ? null : new ReportPresetChoices(filter, group);
	}

	private static <T extends Choice> T findId(T[] options, String id) {
		return findUnique(options, option -> option.value().id().equals(id));
	}

	static <T extends Choice> T findLegacyLabel(T[] options, String label) {
		return findUnique(options, option -> option.value().hasLegacyLabel(label));
	}

	private static <T> T findUnique(T[] options, Predicate<T> match) {
		T found = null;
		for (T option : options) {
			if (!match.test(option)) continue;
			if (found != null) return null;
			found = option;
		}
		return found;
	}
}
