/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** The names shown on screen, in English and Japanese. */
class ScreenTextNamesTest {
	private static final String CORE = "com.microproject.i18n.client";
	private static final String MENU = "com.microproject.ui.menu.menu";
	private static final String USABILITY = "com.microproject.ui.dialog.usability";

	private record Text(String bundle, String key, String english, String japanese) { }

	private static final List<Text> TEXTS = List.of(
			new Text(MENU, "RibbonProjectsDialog.text", "Projects", "プロジェクト一覧"),
			new Text(MENU, "RibbonProjectsDialog.tooltip", "Projects", "プロジェクト一覧"),
			new Text(MENU, "RibbonChangeWorkingTime.text", "Change Working Time", "作業時間の変更"),
			new Text(MENU, "RibbonChangeWorkingTime.tooltip", "Change Working Time", "作業時間の変更"),
			new Text(CORE, "ChangeWorkingTimeDialogBox.ChangeWorkingTime", "Change Working Time", "作業時間の変更"),
			new Text(CORE, "InformationDialog.ChangeWorkingTime", "Change Working Time", "作業時間の変更"),
			new Text(MENU, "RibbonCalendarOptions.text", "Calendar Options", "カレンダー オプション"),
			new Text(CORE, "CalendarDialogBox.DurationSettings", "Calendar Options", "カレンダー オプション"),
			new Text(CORE, "CalendarDialogBox.SessionDefaultsTitle", "Calendar Options (Session Defaults)",
					"カレンダー オプション（このセッションの既定値）"),
			new Text(CORE, "Text.work", "Work", "作業"),
			new Text(CORE, "Text.cost", "Cost", "コスト"),
			new Text(CORE, "Text.DefaultLocale", "Default", "デフォルトロケール"),
			new Text(CORE, "Text.Language", "Language:", "言語:"),
			new Text(CORE, "Text.Country", "Country:", "国:"),
			new Text(MENU, "FileBackstage.saveAs.mpo", "microProject file (*.mpo)", "microProject ファイル (*.mpo)"),
			new Text(CORE, "StatusBar.Interval.Month", "Month", "月"),
			new Text(CORE, "ProjectDialog.ResourcePool", "Resource Pool:", "リソース プール:"),
			new Text(USABILITY, "leveling.sensitivity", "Leveling sensitivity:", "平準化の感度:"));

	@Test
	void screenNamesReadTheSameInEnglishAndJapanese() {
		assertAll(TEXTS.stream().flatMap(text -> java.util.stream.Stream.<Executable>of(
				() -> assertEquals(text.english(), value(text, Locale.ROOT), text.key()),
				() -> assertEquals(text.japanese(), value(text, Locale.JAPANESE), text.key() + " (ja)"))));
	}

	private static String value(Text text, Locale locale) {
		return ResourceBundle.getBundle(text.bundle(), locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES))
				.getString(text.key()).trim();
	}
}
