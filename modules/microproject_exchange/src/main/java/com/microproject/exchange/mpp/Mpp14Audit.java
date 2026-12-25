/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;

/** Independent decoder for the structural profile emitted by this writer only. */
record Mpp14Audit(Map<Integer, Schedule> tasks, Map<Link, Integer> links, Map<Integer, Integer> workContours) {
	record Schedule(LocalDateTime start, LocalDateTime finish, int percent) {}
	record Link(int from, int to, int type, int lagTenths) {}

	static Mpp14Audit inspect(byte[] bytes) throws IOException {
		try (var file = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
			var project = (DirectoryNode) file.getRoot().getEntry("   114");
			var tasks = new HashMap<Integer, Schedule>();
			ByteBuffer rows = table(project, "TBkndTask", 47, 206);
			for (int i = 0; i < rows.limit(); i += 206) {
				int uid = rows.getInt(i);
				if (i < 3 * 206 && uid == -1) {
					continue;
				}
				int progress = rows.getShort(i + 90);
				var schedule = new Schedule(date(rows, i + 64), date(rows, i + 68), progress);
				if (uid < 0 || progress < 0 || progress > 100 || tasks.put(uid, schedule) != null) {
					throw new IOException("Invalid MPP14 task record " + uid);
				}
			}
			var links = new HashMap<Link, Integer>();
			rows = table(project, "TBkndCons", 10, 20);
			for (int i = 0; i < rows.limit(); i += 20) {
				var link = new Link(rows.getInt(i + 4), rows.getInt(i + 8), rows.getShort(i + 12), rows.getInt(i + 14));
				if (!tasks.containsKey(link.from()) || !tasks.containsKey(link.to()) || rows.getShort(i + 18) != 3) {
					throw new IOException("Invalid MPP14 dependency " + link);
				}
				links.merge(link, 1, Integer::sum);
			}
			return new Mpp14Audit(tasks, links, workContours(project));
		}
	}

	/**
	 * MPXJ normalizes unknown MPP contour codes to FLAT, so inspect the raw
	 * field-49 records before relying on its independent logical reader.
	 */
	private static Map<Integer, Integer> workContours(DirectoryNode project) throws IOException {
		var folder = (DirectoryNode) project.getEntry("TBkndAssn");
		var meta = stream(folder, "VarMeta");
		var data = stream(folder, "Var2Data");
		if (meta.limit() < 24 || meta.getInt(0) != 0xfadfadba || meta.getInt(20) != data.limit()
				|| meta.getInt(8) < 0 || meta.limit() != 24L + 12L * meta.getInt(8)) {
			throw new IOException("Invalid MPP14 assignment work contour index");
		}
		var contours = new HashMap<Integer, Integer>();
		int cursor = 0;
		for (int i = 0; i < meta.getInt(8); i++) {
			int pos = 24 + 12 * i;
			int uid = meta.getInt(pos);
			int field = meta.getInt(pos + 8);
			// This writer emits literal field IDs. MPXJ reads only the low short,
			// so a nonzero high word could otherwise hide a duplicate field-49.
			if ((field & 0xffff0000) != 0)
				throw new IOException("Invalid MPP14 assignment work contour field ID");
			if (uid < 0 || meta.getInt(pos + 4) != cursor || cursor > data.limit() - 4) {
				throw new IOException("Invalid MPP14 assignment work contour record offset");
			}
			int length = data.getInt(cursor);
			if (length < 0 || length > data.limit() - cursor - 4) {
				throw new IOException("Invalid MPP14 assignment work contour record length");
			}
			if (field == 49) {
				if (length < 30) throw new IOException("Missing MPP14 work contour header for assignment " + uid);
				int code = Short.toUnsignedInt(data.getShort(cursor + 4 + 28));
				if (code > 8) throw new IOException("Invalid MPP14 work contour code for assignment " + uid + ": " + code);
				if (contours.put(uid, code) != null)
					throw new IOException("Duplicate MPP14 work contour for assignment " + uid);
			}
			cursor += 4 + length;
		}
		if (cursor != data.limit()) throw new IOException("Trailing MPP14 assignment work contour data");
		return contours;
	}

	private static LocalDateTime date(ByteBuffer rows, int offset) throws IOException {
		int day = Short.toUnsignedInt(rows.getShort(offset + 2));
		int time = Short.toUnsignedInt(rows.getShort(offset));
		if (day == 65535 && time == 65535) {
			return null;
		}
		if (day < 2 || day == 65535 || time >= 14400) {
			throw new IOException("Invalid MPP14 schedule date");
		}
		return LocalDate.of(1983, 12, 31).plusDays(day).atStartOfDay().plusSeconds(6L * time);
	}

	private static ByteBuffer table(DirectoryNode project, String name, int stride, int width) throws IOException {
		var folder = (DirectoryNode) project.getEntry(name);
		ByteBuffer meta = stream(folder, "FixedMeta");
		ByteBuffer data = stream(folder, "FixedData");
		if (meta.limit() < 16 || meta.getInt(0) != 0xfadfadba || meta.getInt(12) != data.limit()
			|| data.limit() % width != 0 || meta.getInt(8) != data.limit() / width
			|| meta.limit() != 16L + (long) stride * meta.getInt(8)) {
			throw new IOException("Invalid MPP14 table " + name);
		}
		for (int i = 0; i < meta.getInt(8); i++) {
			if (meta.getInt(20 + i * stride) != i * width) {
				throw new IOException("Invalid MPP14 row offset in " + name);
			}
		}
		return data;
	}

	private static ByteBuffer stream(DirectoryNode folder, String name) throws IOException {
		try (var input = folder.createDocumentInputStream(name)) {
			return ByteBuffer.wrap(input.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN);
		}
	}
}
