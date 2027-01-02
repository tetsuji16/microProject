/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.mpxj.ProjectFile;
import org.mpxj.writer.ProjectWriter;

/** Experimental export only. Never use this writer for an in-place native save. */
public final class Mpp14Writer implements ProjectWriter {
	@Override
	public void write(ProjectFile project, String name) throws IOException {
		write(project, new File(name));
	}

	@Override
	public void write(ProjectFile project, File file) throws IOException {
		Path target = file.toPath().toAbsolutePath();
		if (Files.exists(target)) {
			throw new java.nio.file.FileAlreadyExistsException(target.toString());
		}
		byte[] contents = encode(project);
		Path temporary = Files.createTempFile(target.getParent(), ".mpp14-", ".tmp");
		try {
			Files.write(temporary, contents);
			Files.move(temporary, target);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	@Override
	public void write(ProjectFile project, OutputStream out) throws IOException {
		out.write(encode(project));
	}

	private static byte[] encode(ProjectFile project) throws IOException {
		if (project.getProjectProperties().getEditableActualCosts())
			throw new IOException("Manual actual costs are not supported by experimental MPP export; save as MPO or XML.");
		Map<String, byte[]> streams = new HashMap<>();
		try {
			Mpp14Properties.encode(project, streams);
			Mpp14SourceData.writeViews(project, streams);
			var resourceIds = Mpp14ResourceIds.of(project);
			Mpp14Calendars.encode(project, resourceIds, streams);
			Mpp14Tasks.encode(project, streams);
			Mpp14Resources.encode(project, resourceIds, streams);
			String prefix = "   114/TBkndOutlCode/";
			for (String part : List.of("Fixed", "Fixed2")) {
				streams.put(prefix + part + "Meta", Mpp14Binary.fixedMeta(10, 0, 0));
				streams.put(prefix + part + "Data", new byte[0]);
			}
			new Mpp14Variables().write(streams, prefix);
			byte[] bytes = Mpp14CompoundFile.assemble(project.getProjectProperties(), streams);
			Mpp14ReadBack.verify(project, bytes);
			return bytes;
		} catch (IllegalArgumentException | ArithmeticException ex) {
			throw new IOException("Cannot represent project in MPP14", ex);
		}
	}

	@Override
	public void write(List<ProjectFile> projects, String name) throws IOException {
		write(singleProject(projects), name);
	}

	@Override
	public void write(List<ProjectFile> projects, File file) throws IOException {
		write(singleProject(projects), file);
	}

	@Override
	public void write(List<ProjectFile> projects, OutputStream out) throws IOException {
		write(singleProject(projects), out);
	}

	private static ProjectFile singleProject(List<ProjectFile> projects) throws IOException {
		if (projects == null || projects.size() != 1) {
			throw new IOException("MPP14 export requires one project");
		}
		return projects.getFirst();
	}
}
