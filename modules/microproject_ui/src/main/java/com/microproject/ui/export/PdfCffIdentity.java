/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.IOException;
import java.nio.ByteBuffer;
import org.openpdf.text.pdf.CFFFont;
import org.openpdf.text.pdf.RandomAccessFileOrArray;

/** Identity-H uses glyph indices as CIDs. A mismatched charset can yield searchable but blank text. */
final class PdfCffIdentity {
	private PdfCffIdentity() { }

	static boolean compatible(ByteBuffer font, int offset, int length) throws IOException {
		var source = new RandomAccessFileOrArray(font.array());
		source.setStartOffset(offset);
		var dict = new CidDictionary(source);
		if (dict.getNames().length != 1) return false;
		if (!dict.isCID(dict.getNames()[0])) return true;
		int charset = dict.offset("charset");
		int strings = dict.offset("CharStrings");
		if (charset < 0 || charset > length - 5 || strings < 0 || strings > length - 2) return false;
		int count = Short.toUnsignedInt(font.getShort(offset + strings));
		// Format 2, one contiguous range starting at CID 1 (.notdef is implicit).
		return font.get(offset + charset) == 2 && font.getShort(offset + charset + 1) == 1
			&& Short.toUnsignedInt(font.getShort(offset + charset + 3)) == count - 2;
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
			throw new IllegalArgumentException("Missing " + operator + " in PDF subset");
		}
	}
}
