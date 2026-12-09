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
		Path projectDir = Path.of(System.getProperty("microproject.project.dir", "."));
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
			"-Duser.home=" + home, "-Djava.io.tmpdir=" + tmp, "-Dmicroproject.distribution=store",
			"-Djava.util.prefs.PreferencesFactory=" + InMemoryPreferencesFactory.class.getName(),
			"-Duser.language=" + System.getProperty("user.language"),
			"-Duser.country=" + System.getProperty("user.country", ""),
			"-cp", classpath, StartupEntryProbe.class.getName(), libs.toString(), mode));
		command.addAll(List.of(applicationArgs));
		Path log = profile.resolve("launcher.log");
		var child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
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
