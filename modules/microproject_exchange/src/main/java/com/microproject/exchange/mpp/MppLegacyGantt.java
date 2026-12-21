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
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.mpxj.ProjectFile;
import org.mpxj.mpp.BackgroundPattern;
import org.mpxj.mpp.ColorType;
import org.mpxj.mpp.GanttChartView;

/** Upgrade CV_iew properties without interpreting non-Gantt layouts as Gantt records. */
final class MppLegacyGantt {
	private static final String PREFIX = "   214/CV_iew/";
	private static final int STYLE = 574619656;
	private static final int COLUMNS = 574619660;
	private static final int AUTO_FILTER = 574619669;
	private static final int PROGRESS = 574619671;
	private static final int TIMESCALE = 574619678;

	private MppLegacyGantt() {}

	static void convert(Map<String, byte[]> output, int version, ProjectFile project) throws IOException {
		byte[] index = output.get(PREFIX + "VarMeta");
		byte[] bytes = output.get(PREFIX + "Var2Data");
		if (index == null || bytes == null) return;
		Set<Integer> gantt = project.getViews().stream().filter(GanttChartView.class::isInstance)
			.map(v -> v.getID()).collect(Collectors.toSet());
		var meta = little(index);
		var data = little(bytes);
		if (index.length < 24 || meta.getInt(8) < 0 || meta.getInt(8) > (index.length - 24) / 12)
			throw new IOException("Invalid view property index");
		var result = new ByteArrayOutputStream();
		for (int i = 0; i < meta.getInt(8); i++) {
			int pos = 24 + 12 * i;
			int id = meta.getInt(pos);
			int offset = meta.getInt(pos + 4);
			int key = Short.toUnsignedInt(meta.getShort(pos + 8));
			if (offset < 0 || offset > bytes.length - 4) throw new IOException("Invalid view offset");
			int length = data.getInt(offset);
			if (length < 0 || length > bytes.length - offset - 4 || length > Mpp14SourceData.MAX_VIEW_BYTES - result.size() - 4)
				throw new IOException("Invalid view property length");
			byte[] block = Arrays.copyOfRange(bytes, offset + 4, offset + 4 + length);
			if (key == (version == 9 ? 1 : 6)) {
				meta.putShort(pos + 8, (short) 6);
				if (gantt.contains(id)) block = properties(block, version);
			} else if (version == 9 && key == 3) {
				meta.putShort(pos + 8, (short) 20);
			}
			if (block.length > Mpp14SourceData.MAX_VIEW_BYTES - result.size() - 4)
				throw new IOException("Converted views exceed limit");
			meta.putInt(pos + 4, result.size());
			result.write(Mpp14Binary.buffer(4).putInt(block.length).array());
			result.write(block);
		}
		meta.putInt(20, result.size());
		output.put(PREFIX + "Var2Data", result.toByteArray());
	}

	private static ByteBuffer little(byte[] bytes) {
		return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
	}

	private static byte[] properties(byte[] block, int version) throws IOException {
		if (block.length < 16) throw new IOException("Missing Gantt properties");
		var input = little(block);
		int count = Short.toUnsignedInt(input.getShort(12));
		var props = new LinkedHashMap<Integer, byte[]>();
		var flags = new HashMap<Integer, Integer>();
		input.position(16);
		for (int i = 0; i < count; i++) {
			if (input.remaining() < 12) throw new IOException("Truncated Gantt property");
			int length = input.getInt();
			int key = input.getInt();
			flags.put(key, input.getInt());
			if (length <= 0 || length > input.remaining() || props.containsKey(key))
				throw new IOException("Invalid Gantt property");
			byte[] value = new byte[length];
			input.get(value);
			props.put(key, value);
			if ((length & 1) != 0 && input.hasRemaining()) input.get();
		}
		byte[] style = props.get(STYLE);
		if (style != null) props.put(STYLE, style(style, props.get(TIMESCALE)));
		MppLegacyBars.convert(style, props, version);
		if (props.containsKey(COLUMNS)) props.put(COLUMNS, columns(props.get(COLUMNS)));
		if (props.containsKey(PROGRESS)) props.put(PROGRESS, progress(props.get(PROGRESS)));
		if (props.containsKey(AUTO_FILTER)) props.put(AUTO_FILTER, MppLegacyFilters.autoFilters(props.get(AUTO_FILTER), version));
		long size = 16;
		for (var value : props.values()) size += 12L + value.length + (value.length & 1);
		if (size > Mpp14SourceData.MAX_VIEW_BYTES) throw new IOException("Gantt properties exceed limit");
		var out = Mpp14Binary.buffer((int) size);
		out.putInt(out.capacity() - 4).putInt(out.capacity() - 4).putInt(input.getInt(8)).putShort((short) props.size()).putShort(input.getShort(14));
		for (var entry : props.entrySet()) {
			byte[] value = entry.getValue();
			out.putInt(value.length).putInt(entry.getKey()).putInt(flags.get(entry.getKey())).put(value);
			if ((value.length & 1) != 0) out.put((byte) 0);
		}
		return out.array();
	}

	static byte[] style(byte[] old, byte[] top) throws IOException {
		if (old.length < 1189 || (top != null && top.length < 61)) throw new IOException("Truncated legacy Gantt style");
		byte[] out = new byte[41363];
		System.arraycopy(old, 0, out, 0, 26);
		for (int i = 0; i < 17; i++) font(old, 26 + 4 * i, out, 26 + 32 * i);
		for (int i = 0; i < 13; i++) grid(old, 99 + 10 * i, out, 667 + 30 * i);
		out[1086] = old[228];
		System.arraycopy(old, 242, out, 1152, 16);
		out[1164] -= 32;
		out[1166] -= 32;
		out[1180] = old[268];
		if (top != null) {
			grid(top, 39, out, 1057);
			out[41255] = top[0];
			System.arraycopy(top, 30, out, 41311, 8);
			out[41317] -= 20;
			out[41349] = top[48];
			out[41361] = (byte) (top[60] == 0 ? 0 : 1);
		}
		System.arraycopy(old, 352, out, 1422, 800);
		out[2222] = old[1152];
		color(old[1153], out, 2223);
		System.arraycopy(old, 1154, out, 2235, 10);
		out[2247] = old[1182];
		out[2251] = old[1186];
		out[2253] = old[1188];
		return out;
	}

	private static void grid(byte[] src, int from, byte[] dst, int to) {
		color(src[from], dst, to);
		System.arraycopy(src, from + 3, dst, to + 13, 3);
		color(src[from + 6], dst, to + 16);
	}

	private static void color(byte index, byte[] dst, int to) {
		var color = ColorType.getInstance(Byte.toUnsignedInt(index)).getColor();
		if (color == null) dst[to + 3] = 1;
		else {
			dst[to] = (byte) color.getRed();
			dst[to + 1] = (byte) color.getGreen();
			dst[to + 2] = (byte) color.getBlue();
		}
	}

	private static void font(byte[] src, int from, byte[] dst, int to) {
		dst[to] = src[from];
		dst[to + 3] = (byte) (src[from + 1] & 7);
		color(src[from + 2], dst, to + 4);
		dst[to + 28] = (byte) BackgroundPattern.SOLID.getValue();
		dst[to + 19] = 1; // automatic background
	}

	static byte[] columns(byte[] old) throws IOException {
		if (old.length % 16 != 0 || old.length / 16 > Mpp14SourceData.MAX_VIEW_BYTES / 44)
			throw new IOException("Invalid table fonts");
		byte[] out = new byte[old.length / 16 * 44];
		for (int i = 0, j = 0; i < old.length; i += 16, j += 44) {
			System.arraycopy(old, i, out, j, 8);
			little(out).putInt(j + 4, MppLegacyBars.displayField(little(old).getInt(i + 4)));
			font(old, i + 8, out, j + 8);
			out[j + 27] = 0;
			out[j + 36] = (byte) BackgroundPattern.TRANSPARENT.getValue();
			int background = little(old).getInt(i) == -1 ? 0xc0 : 0;
			out[j + 40] = (byte) ((old[i + 12] & 31) | background);
		}
		return out;
	}

	static byte[] progress(byte[] old) throws IOException {
		if (old.length < 72 || Short.toUnsignedInt(little(old).getShort(50)) > (old.length - 72) / 2)
			throw new IOException("Invalid progress lines");
		byte[] out = new byte[old.length + 72];
		System.arraycopy(old, 0, out, 0, 60);
		font(old, 60, out, 60);
		for (int i = 0; i < 4; i++) {
			color(old[64 + 2 * i], out, 92 + 13 * i);
			out[104 + 13 * i] = old[65 + 2 * i];
		}
		System.arraycopy(old, 72, out, 144, old.length - 72);
		return out;
	}
}
