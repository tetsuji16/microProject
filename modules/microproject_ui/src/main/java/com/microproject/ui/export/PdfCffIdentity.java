/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.IOException;
import java.nio.ByteBuffer;
import org.openpdf.text.pdf.CFFFont;
import org.openpdf.text.pdf.RandomAccessFileOrArray;

/** Adapter for the two bundled CID-keyed OpenType fonts, not a parser for user-supplied files. */
final class PdfCffIdentity {
	private PdfCffIdentity() {}

	/** OpenPDF writes GIDs under Identity-H. The subset font must interpret the same values as CIDs. */
	static byte[] prepare(byte[] privateFontCopy) {
		ByteBuffer font = ByteBuffer.wrap(privateFontCopy);
		if (font.getInt(0) != 0x4f54544f) throw new IllegalArgumentException("Expected OpenType-CFF PDF font");
		int cffRecord = table(font, 0x43464620); // CFF
		int cff = font.getInt(cffRecord + 8), cffLength = font.getInt(cffRecord + 12);
		int head = font.getInt(table(font, 0x68656164) + 8);
		int maxp = font.getInt(table(font, 0x6d617870) + 8);
		int glyphs = Short.toUnsignedInt(font.getShort(maxp + 4));
		RandomAccessFileOrArray source = new RandomAccessFileOrArray(privateFontCopy);
		source.setStartOffset(cff);
		try {
			CidDictionary dict = new CidDictionary(source);
			int relative = dict.offset("charset");
			if (relative < 0 || relative > cffLength - 5
					|| glyphs != Short.toUnsignedInt(font.getShort(cff + dict.offset("CharStrings"))))
				throw new IllegalArgumentException("Unexpected bundled PDF font directory");
			int offset = cff + relative;
			// Format 2: one consecutive range, CID 1 through glyphs-1 (.notdef is implicit).
			// Our fonts' original format 1 ranges cover >257 glyphs, so occupy at least seven bytes.
			if (font.get(offset) != 1 || glyphs <= 257) throw new IllegalArgumentException("Unexpected PDF font charset");
			font.put(offset, (byte) 2).putShort(offset + 1, (short) 1).putShort(offset + 3, (short) (glyphs - 2));
		} catch (IOException ex) {
			throw new IllegalStateException("Cannot prepare the bundled PDF font", ex);
		}
		font.putInt(cffRecord + 4, checksum(font, cff, cffLength));
		font.putInt(head + 8, 0);
		font.putInt(head + 8, 0xb1b0afba - checksum(font, 0, font.capacity()));
		return privateFontCopy;
	}

	private static int table(ByteBuffer font, int tag) {
		int count = Short.toUnsignedInt(font.getShort(4));
		for (int i = 0; i < count; i++) {
			int offset = 12 + 16 * i;
			if (font.getInt(offset) == tag) return offset;
		}
		throw new IllegalArgumentException("Missing table in bundled PDF font: " + Integer.toHexString(tag));
	}

	private static int checksum(ByteBuffer font, int start, int length) {
		int sum = 0;
		for (int i = 0; i < length; i += 4) sum += font.getInt(start + i); // sfnt tables are padded to 4 bytes.
		return sum;
	}

	static final class CidDictionary extends CFFFont {
		CidDictionary(RandomAccessFileOrArray data) { super(data); }
		int offset(String operator) throws IOException {
			if (getNames().length != 1 || !isCID(getNames()[0])) throw new IllegalArgumentException("Expected one CID-keyed font");
			buf.seek(topdictOffsets[0]);
			while (buf.getFilePointer() < topdictOffsets[1]) {
				getDictItem();
				if (operator.equals(key)) return (Integer) args[0];
			}
			throw new IllegalArgumentException("Missing " + operator + " in bundled PDF font");
		}
	}
}
