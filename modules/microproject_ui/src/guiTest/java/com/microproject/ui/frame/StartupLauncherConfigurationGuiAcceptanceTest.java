/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.exchange.LocalFileImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.xlsx.MicroProjectXlsxWriter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.testsupport.InMemoryPreferencesFactory;
import com.microproject.undo.DataFactoryUndoController;

class StartupLauncherConfigurationGuiAcceptanceTest {
	@TempDir Path temporary;

	@Test
	void actualLauncherServicesSwingWhileRequiredConfigWaitsAndOpensTheLegacyArgument() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "desktop unavailable");
		Path legacy = legacyFixture();
		byte[] original = Files.readAllBytes(legacy);

		run("healthy", 0, legacy.toString());
		assertArrayEquals(original, Files.readAllBytes(legacy));
	}

	@Test
	void actualLauncherAppliesTheCommandLineFontOnlyAfterConfigurationAndNativeLookAndFeel() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "desktop unavailable");
		Path legacy = legacyFixture();
		byte[] original = Files.readAllBytes(legacy);
		run("healthy-font", 0, "--fileNames", legacy.toString(), "--font", StartupEntryProbe.CUSTOM_FONT);
		assertArrayEquals(original, Files.readAllBytes(legacy));
	}

	@Test
	void actualJavaEntryOpensQuotedAndLegacyMixedFormatsInArgumentOrder() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "desktop unavailable");
		Path quotedRoot = Files.createDirectory(temporary.resolve("quoted inputs"));
		var quoted = writeMixedFixtures(Files.createDirectory(quotedRoot.resolve("Startup fixtures")));
		assertUnchangedAfterMixedLaunch("healthy-mixed-quoted", quotedRoot, quoted,
			"--font", StartupEntryProbe.CUSTOM_FONT, "--fileNames",
			quoted.getFirst().file().toString(), quoted.getLast().file().toString());

		// The two child processes use disjoint files and sidecar directories.
		// Supply the fragment vector explicitly, regardless of the runner's temp root.
		Path legacyRoot = Files.createDirectory(temporary.resolve("legacy inputs"));
		var legacy = writeMixedFixtures(Files.createDirectory(legacyRoot.resolve("Startup fixtures")));
		assertUnchangedAfterMixedLaunch("healthy-mixed-legacy", legacyRoot, legacy,
			"--fileNames", "./Startup", "fixtures/Zulu", "Workbook.xlsx",
			"./Startup", "fixtures/Alpha", "Native.mpo", "--font", StartupEntryProbe.CUSTOM_FONT);
	}

	private void assertUnchangedAfterMixedLaunch(String mode, Path directory,
			List<StartupEntryProbe.ExpectedDocument> expected, String... argv) throws Exception {
		var workbook = expected.getFirst().file();
		var nativeProject = expected.getLast().file();
		byte[] originalWorkbook = Files.readAllBytes(workbook);
		byte[] originalMpo = Files.readAllBytes(nativeProject);
		var workbookTime = Files.getLastModifiedTime(workbook);
		var nativeTime = Files.getLastModifiedTime(nativeProject);
		run(mode, 0, directory, expected, argv);
		assertArrayEquals(originalWorkbook, Files.readAllBytes(workbook));
		assertArrayEquals(originalMpo, Files.readAllBytes(nativeProject));
		assertEquals(workbookTime, Files.getLastModifiedTime(workbook));
		assertEquals(nativeTime, Files.getLastModifiedTime(nativeProject));
	}

	/** Only synthetic, independently created calendar/task data enters the two files. */
	private static List<StartupEntryProbe.ExpectedDocument> writeMixedFixtures(Path directory) throws Exception {
		// Reverse lexical order so a sorted display cannot satisfy the argument-order assertion.
		var workbook = new StartupEntryProbe.ExpectedDocument(directory.resolve("Zulu Workbook.xlsx"), "Synthetic workbook task");
		var nativeProject = new StartupEntryProbe.ExpectedDocument(directory.resolve("Alpha Native.mpo"), "Synthetic native task");
		try (var out = Files.newOutputStream(workbook.file())) {
			new MicroProjectXlsxWriter().writeMicroProjectProject(mixedProject(workbook.taskName()), out);
		}
		var writer = new MpoFileImporter();
		writer.setFileName(nativeProject.file().toString());
		writer.setProject(mixedProject(nativeProject.taskName()));
		writer.exportFile();
		return List.of(workbook, nativeProject);
	}

	private static Project mixedProject(String taskName) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(taskName + " pool", undo), undo);
		project.initialize(false, false);
		((Task) project.createLocalTaskNode(null).getImpl()).setName(taskName);
		return project;
	}

	@Test
	void actualLauncherRestoresLocaleAndDateFormatAcrossTwoProcesses() throws Exception {
		// This specifically measures real desktop startup, not the headless adapter.
		org.junit.jupiter.api.Assertions.assertFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Path profile = Files.createDirectory(temporary.resolve("persistent-profile"));
		Path home = Files.createDirectory(profile.resolve("home"));
		Path data = Files.createDirectory(profile.resolve("data"));
		Path tmp = Files.createDirectory(profile.resolve("tmp"));
		Path preferences = Files.createDirectory(profile.resolve("preferences"));
		Path mpo = temporary.resolve("same authored profile fixture.mpo");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("Profile fixture", undo), undo);
		// Use an independent default calendar option, not the parent GUI test
		// worker's active date/clock setting. WorkCalendar's standard weekdays
		// are represented in GMT; both actual application children use UTC.
		var calendar = com.microproject.options.CalendarOption.getNewInstance();
		calendar.setDefaultStartHour(8);
		calendar.setDefaultEndHour(17);
		calendar.setShowTimeInDates(false);
		project.setCalendarOption(calendar);
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getDefaultInstance());
		assertEquals(StartupProfileProbe.START,
			project.getEffectiveWorkCalendar().adjustInsideCalendar(StartupProfileProbe.START, false),
			"authored date must be on the fixed standard working calendar");
		project.setStart(StartupProfileProbe.START);
		project.initialize(false, false);
		Task task = project.createScriptedTask();
		task.setName(StartupProfileProbe.TASK);
		project.recalculate();
		assertEquals(StartupProfileProbe.START, task.getStart(), "fixed authored start");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(mpo.toString());
		writer.exportFile();
		byte[] original = Files.readAllBytes(mpo);

		// An isolated file-backed provider is required on Windows as well:
		// changing user.home alone would still use the user's real registry.
		org.junit.jupiter.api.Assertions.assertFalse(Files.exists(preferences.resolve("user.properties")));
		long firstPid = profileChild("cold", home, data, tmp, preferences, mpo);
		assertArrayEquals(original, Files.readAllBytes(mpo), "language rebuild must not rewrite the input");
		var stored = new java.util.Properties();
		try (var in = Files.newInputStream(preferences.resolve("user.properties"))) { stored.load(in); }
		String formatNode = "/com/microproject/preference/ui\0";
		String localeNode = "/com/microproject/preference\0";
		String counterNode = "/com/microproject/ui/app\0";
		assertEquals("ja_JP", stored.getProperty(localeNode + "locale"));
		assertEquals(StartupProfileProbe.PATTERN, stored.getProperty(formatNode + "datePattern"));
		assertEquals(StartupProfileProbe.TIMED_PATTERN, stored.getProperty(formatNode + "dateTimePattern"));
		assertEquals("1", stored.getProperty(counterNode + "microprojectRunNumber"));
		String firstRun = stored.getProperty(counterNode + "microprojectFirstRun");
		assertTrue(firstRun != null && Long.parseLong(firstRun) > 0);

		long secondPid = profileChild("warm", home, data, tmp, preferences, mpo);
		org.junit.jupiter.api.Assertions.assertNotEquals(firstPid, secondPid, "must be a new process");
		assertArrayEquals(original, Files.readAllBytes(mpo), "restart must not rewrite the input");
		stored.clear();
		try (var in = Files.newInputStream(preferences.resolve("user.properties"))) { stored.load(in); }
		assertEquals("ja_JP", stored.getProperty(localeNode + "locale"));
		assertEquals(StartupProfileProbe.PATTERN, stored.getProperty(formatNode + "datePattern"));
		assertEquals(StartupProfileProbe.TIMED_PATTERN, stored.getProperty(formatNode + "dateTimePattern"));
		assertEquals("2", stored.getProperty(counterNode + "microprojectRunNumber"));
		assertEquals(firstRun, stored.getProperty(counterNode + "microprojectFirstRun"));
		System.out.println("PROFILE_PIDS " + firstPid + " -> " + secondPid
			+ "; isolated real preferences; startup counter 1 -> 2; original MPO bytes unchanged");
	}

	private long profileChild(String mode, Path home, Path data, Path tmp, Path preferences, Path mpo) throws Exception {
		Path projectDir = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		Path libs = projectDir.resolve("modules/microproject_ui/build/install/microproject_ui/lib");
		assertTrue(Files.isRegularFile(libs.resolve("microproject_ui.jar")), "GUI acceptance requires installDist");
		Path javaExe = Path.of(System.getProperty("java.home"), "bin",
			System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
		String factory = com.microproject.testsupport.FilePreferencesFactory.class.getName();
		String classpath = pathOf(StartupProfileProbe.class) + File.pathSeparator
			+ pathOf(com.microproject.testsupport.FilePreferencesFactory.class) + File.pathSeparator + libs.toString() + File.separator + "*";
		var child = new ProcessBuilder(javaExe.toString(), "--enable-native-access=ALL-UNNAMED",
			"-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
			"-Duser.home=" + home, "-Djava.io.tmpdir=" + tmp, "-Dmicroproject.distribution=store",
			"-Djava.awt.headless=false", "-Duser.language=en", "-Duser.country=US", "-Duser.timezone=UTC",
			"-Djava.util.prefs.PreferencesFactory=" + factory,
			"-D" + com.microproject.testsupport.FilePreferencesFactory.ROOT_PROPERTY + "=" + preferences,
			"-cp", classpath, StartupProfileProbe.class.getName(), mode, mpo.toString());
		Path log = preferences.getParent().resolve(mode + ".log");
		child.redirectErrorStream(true).redirectOutput(log.toFile());
		child.environment().remove("JAVA_TOOL_OPTIONS");
		child.environment().remove("_JAVA_OPTIONS");
		child.environment().remove("JDK_JAVA_OPTIONS");
		child.environment().put("LOCALAPPDATA", data.toString());
		child.environment().put("APPDATA", data.toString());
		child.environment().put("XDG_DATA_HOME", data.toString());
		child.environment().put("XDG_CONFIG_HOME", data.toString());
		child.environment().put("XDG_CACHE_HOME", data.toString());
		Process process = child.start();
		try {
			assertTrue(process.waitFor(90, TimeUnit.SECONDS), () -> "profile launcher timed out: " + read(log));
			assertEquals(0, process.exitValue(), () -> read(log));
			assertTrue(read(log).contains("PROFILE_PROBE_OK " + mode + " pid=" + process.pid()), () -> read(log));
			// Include measured values in the test XML, not just a child-local log.
			System.out.println(read(log).lines().filter(line -> line.startsWith("PROFILE_"))
				.collect(java.util.stream.Collectors.joining("\n")));
			return process.pid();
		} finally {
			if (process.isAlive()) {
				process.destroyForcibly();
				process.waitFor(10, TimeUnit.SECONDS);
			}
		}
	}

	private Path legacyFixture() throws Exception {
		Path legacy = temporary.resolve("one legacy startup fixture.pod");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Startup fixture", undo), undo);
		project.initialize(false, false);
		((Task) project.createLocalTaskNode(null).getImpl()).setName("Synthetic legacy startup task");
		var writer = new LocalFileImporter();
		writer.setProject(project);
		writer.setFileName(legacy.toString());
		writer.exportFile();
		return legacy;
	}

	@ParameterizedTest
	@ValueSource(strings = {"malformed", "missing", "wrong-root", "empty-graphic", "timeout"})
	void actualLauncherReportsARequiredConfigurationFailureWithoutPublishingAnOwner(String mode) throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "desktop unavailable");
		run(mode, 1);
	}

	private void run(String mode, int exitCode, String... applicationArgs) throws Exception {
		run(mode, exitCode, null, List.of(), applicationArgs);
	}

	private void run(String mode, int exitCode, Path childDirectory,
			List<StartupEntryProbe.ExpectedDocument> expected, String... applicationArgs) throws Exception {
		Path projectDir = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		Path libs = projectDir.resolve("modules/microproject_ui/build/install/microproject_ui/lib");
		assertTrue(Files.isRegularFile(libs.resolve("microproject_ui.jar")), "GUI acceptance requires installDist");
		Path profile = Files.createDirectory(temporary.resolve(mode));
		Path home = Files.createDirectory(profile.resolve("home"));
		Path data = Files.createDirectory(profile.resolve("data"));
		Path tmp = Files.createDirectory(profile.resolve("tmp"));
		Path java = Path.of(System.getProperty("java.home"), "bin",
			System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
		String classpath = pathOf(StartupEntryProbe.class) + File.pathSeparator + pathOf(InMemoryPreferencesFactory.class);
		List<String> command = new ArrayList<>(List.of(java.toString(), "--enable-native-access=ALL-UNNAMED",
			"-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
			"-Duser.home=" + home, "-Djava.io.tmpdir=" + tmp, "-Dmicroproject.distribution=store",
			"-Djava.util.prefs.PreferencesFactory=" + InMemoryPreferencesFactory.class.getName(),
			"-Duser.language=" + System.getProperty("user.language"),
			"-Duser.country=" + System.getProperty("user.country", ""),
			"-cp", classpath, StartupEntryProbe.class.getName(), libs.toString(), mode));
		// Harness expectations are a preamble consumed by the probe, not application argv.
		for (var document : expected) {
			command.add(document.file().toAbsolutePath().toString());
			command.add(document.taskName());
		}
		command.addAll(List.of(applicationArgs));
		Path log = profile.resolve("launcher.log");
		var child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
		if (childDirectory != null) child.directory(childDirectory.toFile());
		child.environment().remove("JAVA_TOOL_OPTIONS");
		child.environment().remove("_JAVA_OPTIONS");
		child.environment().remove("JDK_JAVA_OPTIONS");
		child.environment().put("LOCALAPPDATA", data.toString());
		child.environment().put("APPDATA", data.toString());
		child.environment().put("XDG_DATA_HOME", data.toString());
		child.environment().put("XDG_CONFIG_HOME", data.toString());
		child.environment().put("XDG_CACHE_HOME", data.toString());
		Process process = child.start();
		try {
			assertTrue(process.waitFor(70, TimeUnit.SECONDS), () -> "launcher timed out: " + read(log));
			assertEquals(exitCode, process.exitValue(), () -> read(log));
			assertTrue(read(log).contains("STARTUP_PROBE " + mode + ":"), () -> read(log));
		} finally {
			if (process.isAlive()) process.destroyForcibly();
		}
	}

	private static Path pathOf(Class<?> type) throws Exception {
		return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
	}

	private static String read(Path log) {
		try { return Files.readString(log); }
		catch (Exception failure) { return failure.toString(); }
	}
}
