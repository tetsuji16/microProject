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
import java.util.List;
import java.util.ServiceLoader;

import com.microproject.application.ProjectPortCoordinator;
import com.microproject.application.ReportWorkflow;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.port.LegacySampleProvider;
import com.microproject.port.ProjectInspectionProvider;
import com.microproject.port.SessionImporterProvider;
import com.microproject.reports.model.ReportCsvWriter;
import com.microproject.reports.model.ReportModel;
import com.microproject.session.LocalSession;
import com.microproject.undo.DataFactoryUndoController;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScale;
import com.microproject.timescale.TimeScaleManager;

public final class PackagedImportSmokeMain {
	private PackagedImportSmokeMain() {
	}

	public static void main(String[] args) throws IOException {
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
		verifyInstalledWorkflows();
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

	private static void verifyInstalledWorkflows() throws IOException {
		for (Class<?> service : List.of(SessionImporterProvider.class, ProjectInspectionProvider.class, LegacySampleProvider.class)) {
			var provider = ServiceLoader.load(service).findFirst().orElseThrow();
			System.out.println("OK " + service.getSimpleName() + " -> " + provider.getClass().getName());
		}
		Path directory = Files.createTempDirectory("microproject-installed-");
		Path archive = directory.resolve("roundtrip.mpo");
		Path csv = directory.resolve("report.csv");
		try {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("Installed", undo), undo);
			project.initialize(false, false);
			var task = project.createScriptedTask();
			task.setName("Installed task");
			project.recalculate();
			var ports = new ProjectPortCoordinator();
			var saved = ports.saveProject(LocalSession.MPO_PROJECT_IMPORTER, project, archive);
			if (!saved.succeeded()) throw new IOException("MPO save failed: " + saved.diagnostics());
			var opened = ports.importProject(LocalSession.MPO_PROJECT_IMPORTER, archive);
			if (!opened.succeeded()) throw new IOException("MPO load failed: " + opened.diagnostics());
			var restored = opened.value().getTaskOutlineIterator().next();
			if (restored.getUniqueId() != task.getUniqueId() || !task.getName().equals(restored.getName()))
				throw new IOException("MPO task ID or name changed");
			Field column = new Field();
			column.setName("Name");
			var reports = new ReportWorkflow<ReportModel>(ReportCsvWriter::write);
			reports.generate(() -> new ReportModel("Tasks", List.of(column), List.of(List.of(restored.getName())),
					new int[] { 100 }, -1, java.util.Collections.singletonList(null), "Installed", false, false, false));
			reports.exportCurrent(csv.toString());
			if (!Files.readString(csv).equals("\uFEFFName\r\nInstalled task\r\n"))
				throw new IOException("Unexpected report content");
			System.out.println("OK installed MPO round trip and CSV export");
		} finally {
			Files.deleteIfExists(csv);
			Files.deleteIfExists(archive);
			Files.deleteIfExists(directory);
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
						|| !(japanese ? "27年2月21日" : "21 Feb 27").equals(upper)) {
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
		if (!script.contains("set CLASSPATH=%APP_HOME%\\lib\\*")) {
			throw new IllegalStateException(
					"Generated Windows start script does not use the short classpath: " + scriptPath);
		}
		System.out.println("OK " + scriptPath + " uses the short classpath");
	}
}
