/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;

/** Opens saved files in a new Java process and reports their CCPM values, one line per file. */
public final class CcpmReloadProbe {
	private static final String PREFIX = "rates=";

	private CcpmReloadProbe() { }

	public static void main(String[] files) throws Exception {
		for (String file : files) {
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file);
			reader.importFile();
			var project = reader.getProject();
			var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
			System.out.println(PREFIX + new CriticalChainService().reconstructHistory(project).points().stream()
				.map(point -> Math.rint(point.consumptionPercent())).toList()
				+ " observations=" + (history == null ? 0 : history.points().size()));
		}
		System.exit(0);
	}

	static List<String> inNewProcess(Path folder, List<Path> files) throws IOException, InterruptedException {
		// The class path is too long for a Windows command line, so it goes in an argument file.
		Path arguments = folder.resolve("reload.args");
		Files.writeString(arguments, "-cp \"" + System.getProperty("java.class.path").replace('\\', '/') + "\"",
			StandardCharsets.UTF_8);
		var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Djava.awt.headless=true", "@" + arguments, CcpmReloadProbe.class.getName()));
		files.forEach(file -> command.add(file.toString()));
		Path output = folder.resolve("reload.log");
		Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
		if (!process.waitFor(120, TimeUnit.SECONDS)) {
			process.destroyForcibly();
			throw new AssertionError("the new process did not finish");
		}
		// Log lines are in the platform encoding; the lines read back are ASCII.
		var lines = Files.readAllLines(output, StandardCharsets.ISO_8859_1);
		if (process.exitValue() != 0) throw new AssertionError(String.join("\n", lines));
		return lines.stream().filter(line -> line.startsWith(PREFIX)).toList();
	}
}
