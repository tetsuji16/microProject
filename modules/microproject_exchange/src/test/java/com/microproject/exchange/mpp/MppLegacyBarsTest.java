/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;

import org.junit.jupiter.api.Test;
import org.mpxj.mpp.ColorType;

class MppLegacyBarsTest {
	@Test
	void mapsLegacyPaletteAndAutomaticColor() {
		var record = new byte[4];
		for (int i = 0; i <= 255; i++) {
			MppLegacyViews.color((byte) i, record, 0);
			var expected = ColorType.getInstance(i).getColor();
			assertEquals(expected == null ? 1 : 0, record[3]);
			if (expected != null) {
				assertEquals(expected.getRed(), Byte.toUnsignedInt(record[0]));
				assertEquals(expected.getGreen(), Byte.toUnsignedInt(record[1]));
				assertEquals(expected.getBlue(), Byte.toUnsignedInt(record[2]));
			}
		}
	}

	private static final int STYLE = 574619656;
	private static final int EXCEPTIONS = 574619661;
	private static final int ALTERNATE = 574619686;

	@Test
	void convertsAlternateStyleAndExceptions() throws Exception {
		var legacy = ByteBuffer.allocate(1000).order(ByteOrder.LITTLE_ENDIAN);
		legacy.put(812, (byte) 1);
		int a = 840;
		legacy.put(a, (byte) 2);
		legacy.put(a + 1, (byte) 3);
		legacy.put(a + 2, (byte) ColorType.RED.getValue());
		legacy.put(a + 4, (byte) 43);
		legacy.put(a + 5, (byte) ColorType.BLUE.getValue());
		legacy.putInt(a + 8, 1234);
		legacy.put(a + 16, (byte) 5);
		legacy.put(a + 24, (byte) 9);
		legacy.put(a + 32, (byte) 2);
		legacy.putInt(a + 34, 5678);
		legacy.putShort(a + 56, (short) 7);
		legacy.putShort(a + 58, (short) 'A');
		var exception = ByteBuffer.allocate(38).order(ByteOrder.LITTLE_ENDIAN);
		exception.putInt(0, 42);
		exception.putShort(4, (short) 7);
		exception.put(9, (byte) 43);
		exception.put(10, (byte) ColorType.RED.getValue());
		exception.putInt(16, 1234);
		var props = new HashMap<Integer, byte[]>();
		props.put(STYLE, new byte[41362]);
		props.put(ALTERNATE, legacy.array());
		props.put(EXCEPTIONS, exception.array());
		MppLegacyBars.convert(new byte[0], props, 9);
		var out = ByteBuffer.wrap(props.get(STYLE)).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(1, out.get(2243));
		assertEquals(1234, out.getInt(2255 + 41));
		assertEquals(5, out.get(2255 + 49));
		assertEquals(9, out.get(2255 + 57));
		assertEquals(2, out.getShort(2255 + 65));
		assertEquals(5678, out.getInt(2255 + 67));
		assertEquals(7, out.getShort(2255 + 89));
		assertEquals('A', out.getShort(2255 + 91));
		assertEquals(51, Byte.toUnsignedInt(out.get(2255 + 15)));
		assertEquals(ColorType.RED.getColor().getRed(), Byte.toUnsignedInt(out.get(2255 + 2)));
		var ex = ByteBuffer.wrap(props.get(EXCEPTIONS)).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(71, ex.capacity());
		assertEquals(42, ex.getInt(0));
		assertEquals(51, Byte.toUnsignedInt(ex.get(20)));
		assertEquals(1234, ex.getInt(49));
	}

	@Test
	void rejectsTruncatedStylesAndExceptions() {
		var props = new HashMap<Integer, byte[]>();
		props.put(STYLE, new byte[41362]);
		assertThrows(IOException.class, () -> MppLegacyBars.convert(new byte[10], props, 12));
		var malformed = new byte[1200];
		malformed[1162] = 2;
		assertThrows(IOException.class, () -> MppLegacyBars.convert(malformed, props, 12));
		props.put(EXCEPTIONS, new byte[37]);
		assertThrows(IOException.class, () -> MppLegacyBars.convert(null, props, 12));
	}
}
