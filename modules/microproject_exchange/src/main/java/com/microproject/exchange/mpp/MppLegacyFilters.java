/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Map;

import org.mpxj.mpp.ColorType;

/** Converts legacy group clauses and automatic filter headers to MPP14 layouts. */
final class MppLegacyFilters {
	private MppLegacyFilters() {}

	static void convert(Map<String, byte[]> output, int version) throws IOException {
		if (version != 9 && version != 12) return;
		convertDefinitions(output, version, true);
		convertDefinitions(output, version, false);
	}

	private static void convertDefinitions(Map<String, byte[]> output, int version, boolean grouping) throws IOException {
		String prefix = grouping ? "   214/CGrouping/" : "   214/CFilter/";
		byte[] metaBytes = output.get(prefix + "VarMeta");
		byte[] values = output.get(prefix + "Var2Data");
		if (metaBytes != null && values != null) {
			var meta = ByteBuffer.wrap(metaBytes.clone()).order(ByteOrder.LITTLE_ENDIAN);
			if (meta.capacity() < 24) throw new IOException("Invalid view definition index");
			int count = meta.getInt(8);
			if (count < 0 || count > (meta.capacity() - 24) / 12) throw new IOException("Invalid view definition index");
			var data = ByteBuffer.wrap(values).order(ByteOrder.LITTLE_ENDIAN);
			var result = new ByteArrayOutputStream();

			for (int i = 0; i < count; i++) {
				int pos = 24 + 12 * i;
				int type = Short.toUnsignedInt(meta.getShort(pos + 8));
				if (version == 9 && type == 1) {
					type = 6;
					meta.putShort(pos + 8, (short) type);
				}
				int offset = meta.getInt(pos + 4);
				if (offset < 0 || offset > values.length - 4) throw new IOException("Invalid view definition offset");
				int length = data.getInt(offset);
				if (length < 0 || length > values.length - offset - 4) throw new IOException("Invalid view definition length");
				byte[] definition = Arrays.copyOfRange(values, offset + 4, offset + 4 + length);
				byte[] clause = definition;
				if (type == 6) clause = grouping ? group(definition) : criteria(definition, 20);
				if ((long) result.size() + 4 + clause.length > Mpp14SourceData.MAX_VIEW_BYTES)
					throw new IOException("Converted definitions exceed view limit");
				meta.putInt(pos + 4, result.size());
				result.write(Mpp14Binary.buffer(4).putInt(clause.length).array());
				result.write(clause);
			}
			meta.putInt(20, result.size());
			output.put(prefix + "VarMeta", meta.array());
			output.put(prefix + "Var2Data", result.toByteArray());
		}
		if (version == 9) {
			byte[] fixed = output.get(prefix + "FixedData");
			byte[] meta = output.get(prefix + "FixedMeta");
			if (fixed == null || fixed.length == 0) return;
			if (meta == null || meta.length < 16) throw new IOException("Missing legacy definition index");
			var index = ByteBuffer.wrap(meta).order(ByteOrder.LITTLE_ENDIAN);
			int count = index.getInt(8);
			if (count == (meta.length - 16) / 10 && (meta.length - 16) % 10 == 0) return;
			if (count < 0 || count > (meta.length - 16) / 9) throw new IOException("Invalid legacy definition count");
			var updated = Mpp14Binary.buffer(16 + count * 10);
			updated.put(meta, 0, 16);
			for (int i = 0; i < count; i++) {
				int pos = 16 + i * 9;
				updated.put(meta, pos, 9).put((byte) 0);
			}
			output.put(prefix + "FixedMeta", updated.array());
		}
	}

	static byte[] group(byte[] bytes) throws IOException {
		if (bytes.length < 8) throw new IOException("Invalid legacy group");
		var source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int count = Short.toUnsignedInt(source.getShort(6));
		if (count > (bytes.length - 8) / 48) throw new IOException("Invalid legacy group clauses");
		var result = Mpp14Binary.buffer(12 + count * 71);
		result.put(bytes, 0, 6);
		result.putShort(10, (short) count);
		for (int i = 0; i < count; i++) {
			int from = 8 + 48 * i;
			int to = 12 + 71 * i;
			result.putInt(to, MppLegacyBars.displayField(source.getInt(from)));
			for (int j = 4; j < 10; j++) result.put(to + j, bytes[from + j]);
			color(result, to + 10, Byte.toUnsignedInt(bytes[from + 10]));
			color(result, to + 22, Byte.toUnsignedInt(bytes[from + 12]));
			result.put(to + 34, bytes[from + 13]);
			result.put(to + 38, bytes[from + 14]);
			for (int j = 0; j < 8; j++) {
				result.put(to + 47 + j, bytes[from + 24 + j]);
				result.put(to + 63 + j, bytes[from + 40 + j]);
			}
		}
		return result.array();
	}

	private static void color(ByteBuffer target, int offset, int index) {
		Color color = ColorType.getInstance(index).getColor();
		if (color == null) { target.put(offset + 3, (byte) 1); return; }
		target.put(offset, (byte) color.getRed());
		target.put(offset + 1, (byte) color.getGreen());
		target.put(offset + 2, (byte) color.getBlue());
	}

	// Criteria nodes shrink from 80 bytes to 36. Links are relative to the
	// header, while prompt and string offsets are relative to the text pool.
	static byte[] criteria(byte[] bytes, int entry) throws IOException {
		if (bytes.length < 20) throw new IOException("Truncated filter header");
		var src = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int text = Short.toUnsignedInt(src.getShort(16));
		if (text == 0) return bytes;
		if (text < 20 || text > bytes.length || (text - 20) % 80 != 0)
			throw new IOException("Invalid filter text offset");
		int count = (text - 20) / 80;
		if (count == 0) return bytes;
		if (entry < 20 || entry >= text || (entry - 20) % 80 != 0)
			throw new IOException("Invalid filter entry");
		int pool = 20 + count * 36;
		var dst = Mpp14Binary.buffer(pool + bytes.length - text);
		dst.put(bytes, 0, 20);
		dst.putShort(16, (short) pool);
		for (int from = 20; from < text; from += 80) {
			int to = link(from, entry, text);
			dst.position(to);
			dst.put(bytes, from, 8);
			if (bytes[from] == 7) dst.putInt(to + 8, MppLegacyBars.displayField(src.getInt(from + 40)));
			dst.position(to + 14);
			dst.put(bytes, from + 32, 10);
			dst.putShort(src.getShort(from + 42));
			dst.put(bytes, from + 68, 6);
			dst.putShort((short) link(Short.toUnsignedInt(src.getShort(from + 74)), entry, text));
			dst.putShort((short) link(Short.toUnsignedInt(src.getShort(from + 76)), entry, text));
		}
		dst.position(pool);
		dst.put(bytes, text, bytes.length - text);
		return dst.array();
	}

	private static int link(int offset, int entry, int text) {
		if (offset < 20 || offset >= text || (offset - 20) % 80 != 0) return 0;
		// MPP14 starts at the first node. Exchange it with the old root.
		int mapped = offset == entry ? 20 : offset == 20 ? entry : offset;
		return 20 + (mapped - 20) / 80 * 36;
	}

	// Follow the expression tree rather than the physical order of nodes.
	private static int firstField(ByteBuffer block) throws IOException {
		int end = Short.toUnsignedInt(block.getShort(16));
		int pos = 20;
		for (int remaining = (end - 20) / 36; remaining > 0 && pos != 0; remaining--) {
			if (pos < 20 || pos > end - 36) throw new IOException("Invalid automatic filter pointer");
			if (block.get(pos) == 7) return block.getInt(pos + 8);
			int link = block.get(pos) == 6 ? 34 : 32;
			pos = Short.toUnsignedInt(block.getShort(pos + link));
		}
		return 0;
	}

	static byte[] autoFilters(byte[] bytes, int version) throws IOException {
		if ((version != 9 && version != 12) || bytes == null) return bytes;
		if (bytes.length < 16) throw new IOException("Invalid automatic filters");
		var source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		int count = Short.toUnsignedInt(source.getShort(8));
		var output = new ByteArrayOutputStream();
		output.write(bytes, 0, 16);
		int offset = 16;
		for (int i = 0; i < count; i++) {
			if (offset > bytes.length - 4) throw new IOException("Invalid automatic filter");
			int size = Short.toUnsignedInt(source.getShort(offset));
			if (size == 0) break;
			if (i == count - 1 && size == bytes.length - offset + 4) size -= 4;
			if (size < 64 || size > bytes.length - offset || size > 65527)
				throw new IOException("Invalid automatic filter size");
			int entry = Short.toUnsignedInt(source.getShort(offset + 12));
			var data = criteria(Arrays.copyOfRange(bytes, offset + 4, offset + size), entry);
			var converted = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
			int field = firstField(converted);
			if (field == 0) throw new IOException("Missing automatic filter field");
			var block = Mpp14Binary.buffer(data.length + 12);
			block.putInt(field).putShort((short) block.capacity());
			block.position(12);
			block.put(data);
			output.write(block.array());
			offset += size;
		}
		if (offset < bytes.length) output.write(bytes, offset, bytes.length - offset);
		return output.toByteArray();
	}
}
