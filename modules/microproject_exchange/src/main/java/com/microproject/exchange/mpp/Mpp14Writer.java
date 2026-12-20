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
import java.util.List;
import java.util.Map;

import org.mpxj.ProjectFile;
import org.mpxj.writer.ProjectWriter;

/** Internal only. Complete the record encoders and interoperability tests before registration. */
final class Mpp14Writer implements ProjectWriter {
	@Override
	public void write(ProjectFile project, String name) throws IOException {
		write(project, new File(name));
	}

	@Override
	public void write(ProjectFile project, File file) throws IOException {
		// Finish encoding before opening (and potentially truncating) the destination.
		byte[] contents = Mpp14CompoundFile.assemble(encode(project));
		Files.write(file.toPath(), contents);
	}

	@Override
	public void write(ProjectFile project, OutputStream out) throws IOException {
		out.write(Mpp14CompoundFile.assemble(encode(project)));
	}

	private static Map<Mpp14CompoundFile.Stream, byte[]> encode(ProjectFile project) throws IOException {
		throw new IOException("MPP14 export is unavailable: project record encoding is incomplete");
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
