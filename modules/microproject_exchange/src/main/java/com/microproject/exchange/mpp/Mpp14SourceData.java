/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.DocumentEntry;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.mpxj.ProjectFile;
import org.mpxj.ResourceAssignment;

import com.microproject.model.task.Project;

/** Only the view tables and regular-work blocks have a pass-through contract. */
public final class Mpp14SourceData {
	private static final List<String> TABLES = List.of("CV_iew", "CTable", "CFilter", "CGrouping");
	private static final List<String> PARTS = List.of("FixedMeta", "FixedData", "VarMeta", "Var2Data");
	private static final String FONTS = "fontBases";
	private static final List<String> VIEW_KEYS = java.util.stream.Stream.concat(java.util.stream.Stream.of(FONTS),
		TABLES.stream().flatMap(table -> PARTS.stream().map(part -> "   214/" + table + "/" + part))).toList();
	static final int MAX_VIEW_BYTES = 16 * 1024 * 1024;
	private final Map<String, byte[]> views = new HashMap<>();
	private final Map<Integer, Map<Integer, byte[]>> work = new HashMap<>();
	// MPXJ's final ProjectFile has no extension slot. Values must not reference their weak keys.
	private static final Map<ProjectFile, Map<String, byte[]>> VIEW_OUTPUT = Collections.synchronizedMap(new WeakHashMap<>());
	private static final Map<ResourceAssignment, Map<Integer, byte[]>> WORK_OUTPUT = Collections.synchronizedMap(new WeakHashMap<>());

	private Mpp14SourceData() {
	}

	public static Mpp14SourceData read(byte[] bytes) throws IOException {
		return read(bytes, null);
	}

	public static Mpp14SourceData read(byte[] bytes, ProjectFile project) throws IOException {
		var source = new Mpp14SourceData();
		try (var file = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
			var root = file.getRoot();
			int version = project == null || project.getProjectProperties().getMppFileType() == null ? 14 : project.getProjectProperties().getMppFileType();
			if ((version == 9 || version == 12) && root.hasEntry("   " + (version == 9 ? 29 : 212))
					&& root.getEntry("   " + (version == 9 ? 29 : 212)) instanceof DirectoryNode settings) {
				MppLegacyViews.convert(settings, source.views, bytes.length, version, project);
				if (settings.hasEntry("Props")) source.readFonts(read(settings, "Props", bytes.length));
			}
			if (root.hasEntry("   214") && root.getEntry("   214") instanceof DirectoryNode settings) {
				if (settings.hasEntry("Props")) source.readFonts(read(settings, "Props", bytes.length));
				for (String name : TABLES) {
					if (!settings.hasEntry(name) || !(settings.getEntry(name) instanceof DirectoryNode table)) continue;
					for (String part : PARTS) {
						if (table.hasEntry(part)) source.views.put("   214/" + name + "/" + part, read(table, part, bytes.length));
					}
				}
			}
			if (root.hasEntry("   114") && root.getEntry("   114") instanceof DirectoryNode data
					&& data.hasEntry("TBkndAssn") && data.getEntry("TBkndAssn") instanceof DirectoryNode assignments
					&& assignments.hasEntry("VarMeta") && assignments.hasEntry("Var2Data")) {
				source.readWork(read(assignments, "VarMeta", bytes.length), read(assignments, "Var2Data", bytes.length));
			}
		}
		return source;
	}

	static byte[] read(DirectoryNode table, String part, int limit) throws IOException {
		if (!(table.getEntry(part) instanceof DocumentEntry entry) || entry.getSize() < 0 || entry.getSize() > limit)
			throw new IOException("Invalid MPP table stream " + part);
		try (var input = table.createDocumentInputStream(part)) {
			byte[] bytes = input.readNBytes(entry.getSize());
			if (bytes.length != entry.getSize()) throw new IOException("Truncated MPP table stream " + part);
			return bytes;
		}
	}

	private void readFonts(byte[] props) throws IOException {
		if (props.length < 16) return;
		var data = ByteBuffer.wrap(props).order(ByteOrder.LITTLE_ENDIAN);
		data.position(16);
		while (data.remaining() >= 12) {
			int length = data.getInt();
			int key = data.getInt();
			data.getInt();
			if (length < 0 || length > data.remaining()) throw new IOException("Invalid view property length");
			if (key == 54525952) {
				byte[] fonts = new byte[length];
				data.get(fonts);
				validateFonts(fonts);
				views.put(FONTS, fonts);
				return;
			}
			if (length == data.remaining()) return;
			data.position(data.position() + length + (length & 1));
		}
	}

	private static void validateFonts(byte[] fonts) throws IOException {
		if (fonts.length < 2 || Short.toUnsignedInt(ByteBuffer.wrap(fonts).order(ByteOrder.LITTLE_ENDIAN).getShort())
				> (fonts.length - 2) / 68) throw new IOException("Invalid MPP font table");
	}

	private void readWork(byte[] index, byte[] values) throws IOException {
		if (index.length < 24) return;
		var meta = ByteBuffer.wrap(index).order(ByteOrder.LITTLE_ENDIAN);
		var data = ByteBuffer.wrap(values).order(ByteOrder.LITTLE_ENDIAN);
		int count = meta.getInt(8);
		if (count < 0 || count > (index.length - 24) / 12) throw new IOException("Invalid assignment index");
		int budget = values.length;
		meta.position(24);
		for (int i = 0; i < count; i++) {
			int uid = meta.getInt();
			int offset = meta.getInt();
			int key = meta.getInt() & 0xffff;
			if (key != 49 && key != 50) continue;
			if (offset < 0 || offset > values.length - 4) throw new IOException("Invalid work block offset");
			int length = data.getInt(offset);
			if (length < 0 || length > budget || length > values.length - offset - 4)
				throw new IOException("Invalid work block length");
			budget -= length;
			byte[] copy = new byte[length];
			data.get(offset + 4, copy);
			work.computeIfAbsent(uid, ignored -> new LinkedHashMap<>()).put(key, copy);
		}
	}

	/** Store the allowlisted streams by fixed position. MPO cannot supply an OLE path. */
	public static byte[] saveViews(Project project) throws IOException {
		var source = project.findTransientDocumentState(Mpp14SourceData.class);
		if (source == null || source.views.isEmpty()) return null;
		var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes)) {
			out.writeInt(1);
			for (String key : VIEW_KEYS) {
				byte[] value = source.views.get(key);
				if (value == null) {
					out.writeInt(-1);
				} else {
					if (value.length > MAX_VIEW_BYTES - bytes.size() - 4) throw new IOException("MPP views exceed MPO limit");
					out.writeInt(value.length);
					out.write(value);
				}
			}
		}
		if (bytes.size() > MAX_VIEW_BYTES) throw new IOException("MPP views exceed MPO limit");
		return bytes.toByteArray();
	}

	public static void loadViews(Project project, byte[] bytes) throws IOException {
		if (bytes == null) return;
		if (bytes.length > MAX_VIEW_BYTES) throw new IOException("MPP views exceed MPO limit");
		var source = new Mpp14SourceData();
		try (var input = new DataInputStream(new ByteArrayInputStream(bytes))) {
			if (input.readInt() != 1) throw new IOException("Unknown MPP view format");
			for (String key : VIEW_KEYS) {
				int length = input.readInt();
				if (length == -1) continue;
				if (length < 0 || length > input.available()) throw new IOException("Invalid view stream length");
				source.views.put(key, input.readNBytes(length));
			}
			if (source.views.containsKey(FONTS)) validateFonts(source.views.get(FONTS));
			if (input.read() != -1) throw new IOException("Trailing MPP view data");
		}
		source.attach(project);
	}

	public void attach(Project project) {
		project.getOrCreateTransientDocumentState(Mpp14SourceData.class, () -> this);
	}

	static void prepare(Project project, ProjectFile output) {
		var source = project.findTransientDocumentState(Mpp14SourceData.class);
		if (source != null && !source.views.isEmpty()) VIEW_OUTPUT.put(output, source.views);
	}

	static void writeViews(ProjectFile project, Map<String, byte[]> streams) {
		var tables = VIEW_OUTPUT.get(project);
		if (tables != null) tables.forEach((key, value) -> {
			if (!FONTS.equals(key)) streams.put(key, value);
		});
	}

	static byte[] fonts(ProjectFile project) {
		return VIEW_OUTPUT.getOrDefault(project, Map.of()).get(FONTS);
	}

	static void bind(Project project, Integer originalId, ResourceAssignment target) {
		var source = project.findTransientDocumentState(Mpp14SourceData.class);
		if (source != null && source.work.containsKey(originalId)) WORK_OUTPUT.put(target, source.work.get(originalId));
	}

	static Map<Integer, byte[]> assignmentFields(ResourceAssignment assignment) {
		return WORK_OUTPUT.getOrDefault(assignment, Map.of());
	}
}
