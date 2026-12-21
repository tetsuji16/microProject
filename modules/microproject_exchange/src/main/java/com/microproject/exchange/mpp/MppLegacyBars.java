/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

import org.mpxj.TaskField;
import org.mpxj.common.FieldTypeHelper;
import org.mpxj.mpp.ColorType;

/** Translate the compact bar records used by MPP9 and MPP12. */
final class MppLegacyBars {
	private MppLegacyBars() {}

	static void convert(byte[] legacyStyle, Map<Integer, byte[]> props, int version) throws IOException {
		if (version != 9 && version != 12) return;
		int styleKey = 574619656;
		byte[] target = props.get(styleKey);
		if (props.containsKey(574619686)) legacyStyle = props.get(574619686);
		if (legacyStyle != null && target != null) {
			var source = buffer(legacyStyle);
			var dest = buffer(target);
			int countOffset = props.containsKey(574619686) ? 812 : 1162;
			if (source.capacity() <= countOffset + 28 || dest.capacity() < 2255)
				throw new IOException("Invalid legacy bar style header");
			int count = Byte.toUnsignedInt(source.get(countOffset));
			int start = countOffset + 28;
			int name = start + count * 58;
			if (name > source.capacity() || count > 200 || 2255 + count * 195 > dest.capacity())
				throw new IOException("Invalid legacy bar style count");
			dest.put(2243, (byte) count);
			for (int i = 0; i < count; i++) {
				int a = start + i * 58;
				int b = 2255 + i * 195;
				dest.put(b, source.get(a));
				dest.put(b + 1, source.get(a + 1));
				color(source, a + 2, dest, b + 2);
				shape(source, a + 4, dest, b + 15);
				color(source, a + 5, dest, b + 16);
				shape(source, a + 6, dest, b + 28);
				color(source, a + 7, dest, b + 29);
				fields(source, a + 8, dest, b + 41, 2);
				copy(source, a + 16, dest, b + 49, 6);
				copy(source, a + 24, dest, b + 57, 6);
				dest.putShort(b + 65, (short) Byte.toUnsignedInt(source.get(a + 32)));
				fields(source, a + 34, dest, b + 67, 5);
				dest.putShort(b + 89, source.getShort(a + 56));
				int n = 0;
				while (name + n + 1 < source.capacity() && source.getShort(name + n) != 0) n += 2;
				if (name + n + 1 >= source.capacity() || n > 102) throw new IOException("Invalid legacy bar style name");
				copy(source, name, dest, b + 91, n + 2);
				name += n + 2;
			}
		}
		int exceptionKey = 574619661;
		byte[] exceptions = props.get(exceptionKey);
		if (exceptions != null) {
			if (exceptions.length % 38 != 0 || exceptions.length / 38 > Mpp14SourceData.MAX_VIEW_BYTES / 71) throw new IOException("Invalid legacy bar exceptions");
			var source = buffer(exceptions);
			var dest = ByteBuffer.allocate(Math.multiplyExact(exceptions.length / 38, 71)).order(ByteOrder.LITTLE_ENDIAN);
			for (int i = 0; i < exceptions.length / 38; i++) {
				int a = i * 38, b = i * 71;
				copy(source, a, dest, b, 6);
				dest.put(b + 6, source.get(a + 6));
				dest.put(b + 7, source.get(a + 7));
				color(source, a + 8, dest, b + 8);
				shape(source, a + 9, dest, b + 20);
				color(source, a + 10, dest, b + 21);
				shape(source, a + 11, dest, b + 33);
				color(source, a + 12, dest, b + 34);
				fields(source, a + 16, dest, b + 49, 5);
			}
			props.put(exceptionKey, dest.array());
		}
	}

	// In MPP14 the old IDs refer specifically to scheduled dates. Bars and
	// their labels must keep following the task's displayed dates.
	static int displayField(int field) {
		return switch (field) {
			case 0x0b400023 -> FieldTypeHelper.getFieldID(TaskField.START);
			case 0x0b400024 -> FieldTypeHelper.getFieldID(TaskField.FINISH);
			case 0x0b40001d -> FieldTypeHelper.getFieldID(TaskField.DURATION_TEXT);
			default -> field;
		};
	}

	private static void fields(ByteBuffer src, int from, ByteBuffer dst, int to, int count) {
		for (int i = 0; i < count; i++) dst.putInt(to + 4 * i, displayField(src.getInt(from + 4 * i)));
	}

	private static ByteBuffer buffer(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
	private static void copy(ByteBuffer a, int x, ByteBuffer b, int y, int length) {
		for (int i = 0; i < length; i++) b.put(y + i, a.get(x + i));
	}
	private static void shape(ByteBuffer a, int x, ByteBuffer b, int y) throws IOException {
		int value = Byte.toUnsignedInt(a.get(x));
		int converted = value % 21 + (value / 21) * 25;
		if (converted > 255) throw new IOException("Invalid legacy bar shape");
		b.put(y, (byte) converted);
	}
	private static void color(ByteBuffer a, int x, ByteBuffer b, int y) throws IOException {
		ColorType type = ColorType.getInstance(Byte.toUnsignedInt(a.get(x)));
		if (type == null || type.getColor() == null) {
			b.put(y + 3, (byte) 1);
			return;
		}
		var color = type.getColor();
		b.put(y, (byte) color.getRed());
		b.put(y + 1, (byte) color.getGreen());
		b.put(y + 2, (byte) color.getBlue());
		b.put(y + 3, (byte) 0);
	}
}
