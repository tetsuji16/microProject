/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.IOException;
import org.openpdf.text.pdf.CFFFont;
import org.openpdf.text.pdf.RandomAccessFileOrArray;

/** Inspect the actual character programs of an embedded CID-keyed CFF subset. */
final class PdfCffIdentity {
	private PdfCffIdentity() { }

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
