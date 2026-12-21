/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.mpxj.ProjectFile;
import org.mpxj.Table;
import org.mpxj.common.FieldTypeHelper;

/** Convert the common view records shared by MPP9, MPP12 and MPP14. */
final class MppLegacyViews {
	private static final List<String> TABLES = List.of("CV_iew", "CTable", "CFilter", "CGrouping");
	private static final List<String> PARTS = List.of("FixedMeta", "FixedData", "VarMeta", "Var2Data");

	// Legacy palette in RGB order, matching MPXJ ColorType. MPP14 stores
	// R, G, B and an automatic-color indicator in separate bytes.
	private static final int[] RGB = {
		0x000000, 0xff0000, 0xffff00, 0x94ff94, 0xc2dcff, 0x0000ff, 0xff00ff, 0xffffff,
		0x800000, 0x008000, 0x808000, 0x000080, 0x800080, 0x008080, 0x808080, 0xc0c0c0
	};

	static void color(byte index, byte[] dst, int offset) {
		int code = Byte.toUnsignedInt(index);
		int rgb = code < RGB.length ? RGB[code] : 0;
		dst[offset] = (byte) (rgb >> 16);
		dst[offset + 1] = (byte) (rgb >> 8);
		dst[offset + 2] = (byte) rgb;
		dst[offset + 3] = (byte) (code < RGB.length ? 0 : 1);
	}

	private MppLegacyViews() {
	}

	static void convert(DirectoryNode source, Map<String, byte[]> output, int limit, int version, ProjectFile project) throws IOException {
		int available = Math.min(limit, Mpp14SourceData.MAX_VIEW_BYTES);
		for (String name : TABLES) {
			if (!source.hasEntry(name) || !(source.getEntry(name) instanceof DirectoryNode table)) continue;
			for (String part : PARTS) {
				if (!table.hasEntry(part)) continue;
				byte[] bytes = Mpp14SourceData.read(table, part, available);
				available -= bytes.length;
				output.put("   214/" + name + "/" + part, bytes);
			}
		}
		convertTables(output, version, project);
		if (version == 9) {
			for (String name : List.of("CV_iew", "CFilter", "CGrouping")) convertIndex(output, name);
		}
		MppLegacyFilters.convert(output, version);
		MppLegacyGantt.convert(output, version, project);
		// MPP9 view rows are 122 bytes, MPP14 uses 138 bytes.
		if (version == 9) {
			String prefix = "   214/CV_iew/";
			byte[] meta = output.get(prefix + "FixedMeta");
			byte[] data = output.get(prefix + "FixedData");
			if (meta == null || data == null || meta.length < 16) return;
			var index = ByteBuffer.wrap(meta).order(ByteOrder.LITTLE_ENDIAN);
			int count = index.getInt(8);
			if (count < 0 || count > (meta.length - 16) / 10) throw new IOException("Invalid legacy view index");
			if (count > Mpp14SourceData.MAX_VIEW_BYTES / 138) throw new IOException("Legacy view table too large");
			var rows = Mpp14Binary.buffer(Math.multiplyExact(count, 138));
			for (int i = 0; i < count; i++) {
				int offset = index.getInt(20 + i * 10);
				if (offset < 0 || offset > data.length - 122) throw new IOException("Invalid legacy view offset");
				rows.position(i * 138);
				rows.put(data, offset, 122);
			}
			output.put(prefix + "FixedData", rows.array());
			index.putInt(12, rows.capacity());
			for (int i = 0; i < count; i++) index.putInt(20 + i * 10, i * 138);
		}
	}

	private static void convertIndex(Map<String, byte[]> output, String name) throws IOException {
		String key = "   214/" + name + "/VarMeta";
		byte[] bytes = output.get(key);
		if (bytes == null) return;
		if (bytes.length < 24) throw new IOException("Invalid legacy view index");
		var source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int count = source.getInt(8);
		if (count < 0 || count > (bytes.length - 24) / 8) throw new IOException("Invalid legacy view index");
		var result = Mpp14Binary.buffer(Math.addExact(24, Math.multiplyExact(count, 12)));
		result.put(bytes, 0, 24);
		for (int i = 0; i < count; i++) {
			int pos = 24 + i * 8;
			int id = Byte.toUnsignedInt(source.get(pos)) | Byte.toUnsignedInt(source.get(pos + 1)) << 8
				| Byte.toUnsignedInt(source.get(pos + 2)) << 16;
			result.putInt(id).putInt(source.getInt(pos + 4)).putShort((short) Byte.toUnsignedInt(source.get(pos + 3))).putShort((short) 0);
		}
		output.put(key, result.array());
	}

	private static void convertTables(Map<String, byte[]> output, int version, ProjectFile project) throws IOException {
		String prefix = "   214/CTable/";
		if (version == 9) {
			byte[] fixed = output.get(prefix + "FixedData");
			if (fixed != null && fixed.length != 0) {
				int size = fixed.length % 115 == 0 ? 115 : 110;
				if (fixed.length % size != 0) throw new IOException("Invalid legacy table rows");
				int rows = fixed.length / size;
				var converted = Mpp14Binary.buffer(Math.multiplyExact(rows, 230));
				for (int i = 0; i < rows; i++) {
					converted.position(i * 230);
					converted.put(fixed, i * size, size);
				}
				output.put(prefix + "FixedData", converted.array());
			}
		}
		byte[] metaBytes = output.get(prefix + "VarMeta");
		byte[] dataBytes = output.get(prefix + "Var2Data");
		if (metaBytes == null || dataBytes == null) return;
		var meta = ByteBuffer.wrap(metaBytes).order(ByteOrder.LITTLE_ENDIAN);
		int stride = version == 9 ? 8 : 12;
		if (meta.capacity() < 24) throw new IOException("Invalid legacy table index");
		int count = meta.getInt(8);
		if (count < 0 || count > (meta.capacity() - 24) / stride) throw new IOException("Invalid legacy table index");
		var convertedMeta = Mpp14Binary.buffer(Math.addExact(24, Math.multiplyExact(count, 12)));
		convertedMeta.put(metaBytes, 0, 24);
		var tables = new HashMap<Integer, Table>();
		for (var table : project.getTables()) tables.putIfAbsent(table.getID(), table);
		var convertedData = new ByteArrayOutputStream();
		convertedData.write(dataBytes);
		var data = ByteBuffer.wrap(dataBytes).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < count; i++) {
			int pos = 24 + i * stride;
			int id, type, offset;
			if (version == 9) {
				id = Byte.toUnsignedInt(meta.get(pos)) | Byte.toUnsignedInt(meta.get(pos + 1)) << 8
					| Byte.toUnsignedInt(meta.get(pos + 2)) << 16;
				type = Byte.toUnsignedInt(meta.get(pos + 3));
				offset = meta.getInt(pos + 4);
				if (type == 1 || type == 2) type += 5;
			} else {
				id = meta.getInt(pos);
				offset = meta.getInt(pos + 4);
				type = Short.toUnsignedInt(meta.getShort(pos + 8));
			}
			if (type >= 6 && type <= 8 && offset >= 0 && offset <= data.capacity() - 4) {
				int size = data.getInt(offset);
				if (size < 0 || size > data.capacity() - offset - 4) throw new IOException("Invalid legacy table columns");
				byte[] columns = convertColumns(dataBytes, offset + 4, size);
				var table = tables.get(id);
				if (table != null && table.getColumns().size() == (columns.length - 12) / 115) {
					var encoded = ByteBuffer.wrap(columns).order(ByteOrder.LITTLE_ENDIAN);
					for (int j = 0; j < table.getColumns().size(); j++) {
						var column = table.getColumns().get(j);
						if (column.getFieldType() != null) encoded.putInt(12 + j * 115, FieldTypeHelper.getFieldID(column.getFieldType()));
						String title = column.getTitle();
						if (title == null) continue;
						byte[] text = title.getBytes(StandardCharsets.UTF_16LE);
						if (text.length > 100) throw new IOException("Legacy table column title is too long");
						int start = 12 + j * 115 + 13;
						java.util.Arrays.fill(columns, start, start + 102, (byte) 0);
						System.arraycopy(text, 0, columns, start, text.length);
					}
				}
				if ((long) convertedData.size() + 4 + columns.length > Mpp14SourceData.MAX_VIEW_BYTES)
					throw new IOException("Legacy table columns exceed the MPP view limit");
				offset = convertedData.size();
				convertedData.write(Mpp14Binary.buffer(4).putInt(columns.length).array());
				convertedData.write(columns);
			}
			convertedMeta.putInt(id).putInt(offset).putShort((short) type).putShort((short) 0);
		}
		convertedMeta.putInt(20, convertedData.size());
		output.put(prefix + "VarMeta", convertedMeta.array());
		output.put(prefix + "Var2Data", convertedData.toByteArray());
	}

	static byte[] convertColumns(byte[] bytes, int offset, int size) throws IOException {
		if (size < 8) throw new IOException("Invalid legacy table columns");
		var source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int count = Short.toUnsignedInt(source.getShort(offset + 4)) + 1;
		if (count > (size - 8) / 12) throw new IOException("Invalid legacy table column count");
		var target = Mpp14Binary.buffer(Math.addExact(12, Math.multiplyExact(count, 115)));
		target.put(bytes, offset, 8);
		for (int i = 0; i < count; i++) {
			int from = offset + 8 + i * 12;
			int to = 12 + i * 115;
			target.putInt(to, source.getInt(from));
			target.put(to + 4, source.get(from + 4));
			target.put(to + 5, source.get(from + 8));
			target.put(to + 7, source.get(from + 10));
			int title = Short.toUnsignedInt(source.getShort(from + 6));
			if (title != 0) {
				if (title > size - 2) throw new IOException("Invalid legacy table column title");
				int length = 0;
				while (title + length + 1 < size && length < 100 && source.getShort(offset + title + length) != 0) length += 2;
				for (int j = 0; j < length; j++) target.put(to + 13 + j, bytes[offset + title + j]);
			}
		}
		return target.array();
	}
}
