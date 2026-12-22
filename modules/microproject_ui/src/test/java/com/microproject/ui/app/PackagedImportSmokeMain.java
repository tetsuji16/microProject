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
package com.microproject.ui.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.Locale;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScale;
import com.microproject.timescale.TimeScaleManager;

public final class PackagedImportSmokeMain {
	private PackagedImportSmokeMain() {
	}

	public static void main(String[] args) {
		if (args == null || args.length == 0) {
			throw new IllegalArgumentException("usage: PackagedImportSmokeMain <file>...");
		}
		int fileIndex = 0;
		if (args.length >= 2 && "--windows-script".equals(args[0])) {
			verifyWindowsStartScript(Path.of(args[1]));
			fileIndex = 2;
		}
		if (fileIndex >= args.length) {
			throw new IllegalArgumentException("usage: PackagedImportSmokeMain [--windows-script <file>] <file>...");
		}
		verifyWeekdayLabels();
		ProjectMergeService mergeService = new ProjectMergeService();
		for (int i = fileIndex; i < args.length; i++) {
			String fileName = args[i];
			Project project = mergeService.loadExternalProject(fileName);
			if (project == null) {
				throw new IllegalStateException("Failed to load project file: " + fileName);
			}
			System.out.println("OK " + fileName + " tasks=" + project.getTasks().size());
		}
	}

	// Exercise the configured two-tier Gantt scale with the same module limit as the image;
	// checking only the hard-coded Japanese upper pattern would miss English fallback below.
	static void verifyWeekdayLabels() {
		TimeScaleManager scales = TimeScaleManager.createInstance();
		TimeScale week = null;
		for (int index = 0; index < scales.getScaleCount(); index++) {
			TimeScale scale = scales.getScale(index);
			if (scale.getCalendarField1() == Calendar.DAY_OF_WEEK && scale.getCalendarField2() == Calendar.WEEK_OF_YEAR) {
				week = scale;
				break;
			}
		}
		if (week == null) throw new IllegalStateException("Configured week/day Gantt scale not found");
		Locale previous = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			LocalDate sunday = LocalDate.of(2027, 2, 21);
			for (Locale locale : new Locale[] { Locale.JAPAN, Locale.US }) {
				Locale.setDefault(locale);
				StringBuilder lower = new StringBuilder();
				for (int i = 0; i < 7; i++) {
					lower.append(week.getText1(sunday.plusDays(i).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()));
				}
				String upper = week.getText2(sunday.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
				boolean japanese = Locale.JAPAN.equals(locale);
				if (!(japanese ? "日月火水木金土" : "SMTWTFS").contentEquals(lower)
						|| !(japanese ? "2月21日 27年" : "21 Feb 27").equals(upper)) {
					throw new IllegalStateException("Packaged Gantt " + locale + " week=" + upper + ", days=" + lower);
				}
				System.out.println("OK packaged Gantt " + locale + " " + upper + ": " + lower);
			}
		} finally {
			Locale.setDefault(previous);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}

	private static void verifyWindowsStartScript(Path scriptPath) {
		String script;
		try {
			script = Files.readString(scriptPath);
		} catch (IOException e) {
			throw new IllegalStateException("Failed to read generated Windows start script: " + scriptPath, e);
		}
		String expectedClasspath = "set CLASSPATH=%APP_HOME%\\lib\\microproject_ui.jar;"
				+ "%APP_HOME%\\lib\\jgoodies-forms-1.9.0.jar;%APP_HOME%\\lib\\*";
		if (!script.contains(expectedClasspath)) {
			throw new IllegalStateException(
					"Generated Windows start script does not preserve the required classpath order: " + scriptPath);
		}
		System.out.println("OK " + scriptPath + " preserves compatibility jars before the wildcard classpath");
	}
}
