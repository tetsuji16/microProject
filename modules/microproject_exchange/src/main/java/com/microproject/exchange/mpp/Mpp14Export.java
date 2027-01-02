/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.task.Project;

/** Experimental command-line export. The destination must be a new file. */
public final class Mpp14Export {
	private Mpp14Export() {
	}

	public static void main(String[] args) throws Exception {
		if (args.length != 2) {
			throw new IllegalArgumentException("Usage: Mpp14Export <input.mpo|xml|mpp> <new.mpp>");
		}
		System.err.println("Experimental MPP export. Some project data may be lost. Resource IDs may be renumbered. Keep the original project.");
		export(Path.of(args[0]), Path.of(args[1]));
	}

	static void export(Path input, Path output) throws Exception {
		String extension = extension(input);
		if (!extension.equals("mpo") && !extension.equals("xml") && !extension.equals("mpp")) {
			throw new IOException("Input must be an MPO, XML or MPP file");
		}
		if (!extension(output).equals("mpp")) {
			throw new IOException("Output must have the .mpp extension");
		}
		if (Files.exists(output)) {
			throw new IOException("Output already exists: " + output);
		}
		Project project;
		if (extension.equals("mpo")) {
			MpoFileImporter reader = new MpoFileImporter();
			reader.setFileName(input.toAbsolutePath().toString());
			reader.importFile();
			project = reader.getProject();
		} else {
			try (InputStream in = Files.newInputStream(input)) {
				project = new MspImporter().importProject(in, extension, (progress, label) -> {});
			}
		}
		new Mpp14Writer().write(snapshot(project), output.toFile());
	}

	/** Rebuild parent references from the outline levels supplied by the XML serializer. */
	public static org.mpxj.ProjectFile snapshot(Project project) throws Exception {
		if (project.hasManualActualCostModeInTaskOwnership())
			throw new IOException("Manual actual costs are not supported by experimental MPP export; save as MPO or XML.");
		var serializer = MSPDISerializer.forMppExport();
		var data = serializer.serializeProject(project);
		var document = project.findTransientDocumentState(MppDocumentFields.class);
		if (document != null) document.apply(project, data.getProjectProperties());
		Mpp14SourceData.prepare(project, data);
		MppResourceFields.apply(project, data, serializer);
		var fields = project.findTransientDocumentState(MppAssignmentFields.class);
		if (fields != null) fields.restoreActualDates(serializer);
		for (var entry : serializer.exportedAssignmentUniqueIds().entrySet()) {
			var target = data.getResourceAssignments().getByUniqueID(entry.getValue());
			if (target == null) continue;
			var source = entry.getKey();
			boolean changed = fields == null || !fields.unchangedProfile(source);
			var originalOvertime = changed && fields != null ? fields.prepareSplit(source, target) : null;
			boolean split = changed && Mpp14Splits.apply(source, target);
			if (changed && source.hasOvertimeWork()) {
				if (split && originalOvertime != null) originalOvertime.restoreAfterSplit(target);
				else Mpp14Overtime.fromModel(source, target);
			}
			if (fields == null) continue;
			fields.restoreTaskWork(source, target);
			if (!split && fields.unchangedPlaceholder(source)) target.remove();
			else fields.apply(source, target);
		}
		if (fields != null) fields.restoreSummary(project, data);
		data.updateStructure();
		var summary = project.findTransientDocumentState(MppSummary.class);
		if (summary != null) summary.restore(data);
		useStoredTaskTimes(data);
		return data;
	}

	/**
	 * A calculated date can be finer than the file can hold, for example the finish of a contoured
	 * assignment (#3339). The snapshot states the times as they will be stored, so that the read-back check
	 * can stay exact. The project itself keeps its dates.
	 */
	private static void useStoredTaskTimes(org.mpxj.ProjectFile data) {
		for (var task : data.getTasks()) {
			task.setStart(Mpp14Binary.tick(task.getStart()));
			task.setFinish(Mpp14Binary.tick(task.getFinish()));
		}
	}

	private static String extension(Path path) {
		String name = path.getFileName().toString();
		int dot = name.lastIndexOf('.');
		return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}
}
