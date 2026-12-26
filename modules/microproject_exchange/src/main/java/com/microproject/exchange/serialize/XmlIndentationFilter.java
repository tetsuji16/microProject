/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.serialize;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Drops the indentation between the elements of the project XML while it is written (#3348). The external writer
 * always indents, which is more than a third of the snapshot of a large project with baselines. White space that
 * is the text of an element, such as a name of only spaces, is kept.
 *
 * <p>It reads tags, attributes and escaped text, which is all the external writer produces. From the first
 * comment or CDATA section on, everything is passed through unchanged.</p>
 */
final class XmlIndentationFilter extends FilterOutputStream {
	private enum State { TEXT, TAG_OPENED, TAG, VERBATIM }

	private final byte[] buffer = new byte[8192];
	private int buffered;
	/** White space since the last tag, while nothing else has followed it. */
	private byte[] space = new byte[64];
	private int spaces;
	private boolean onlySpace;
	private State state = State.TEXT;
	private boolean afterStartTag;
	private boolean startTag;
	private int quote;
	private int previous;

	XmlIndentationFilter(OutputStream out) {
		super(out);
	}

	@Override public void write(byte[] bytes, int offset, int length) throws IOException {
		java.util.Objects.checkFromIndexSize(offset, length, bytes.length);
		for (int i = offset; i < offset + length; i++) accept(bytes[i]);
	}

	@Override public void write(int value) throws IOException {
		accept((byte) value);
	}

	private void accept(byte value) throws IOException {
		switch (state) {
			case TEXT -> text(value);
			case TAG_OPENED -> tagOpened(value);
			case TAG -> tag(value);
			case VERBATIM -> put(value);
		}
	}

	private void text(byte value) throws IOException {
		if (value == '<') {
			state = State.TAG_OPENED;
		} else if (onlySpace && (value == ' ' || value == '\n' || value == '\r' || value == '\t')) {
			if (spaces == space.length) space = java.util.Arrays.copyOf(space, spaces * 2);
			space[spaces++] = value;
		} else {
			keepSpace();
			put(value);
		}
	}

	private void tagOpened(byte value) throws IOException {
		// Between a start tag and its own end tag, white space is the value of the element.
		if (value == '!' || value == '/' && afterStartTag) keepSpace();
		spaces = 0;
		put((byte) '<');
		put(value);
		startTag = value != '/' && value != '?';
		quote = 0;
		previous = value;
		state = value == '!' ? State.VERBATIM : State.TAG;
	}

	private void tag(byte value) throws IOException {
		put(value);
		if (quote != 0) {
			if (value == quote) quote = 0;
		} else if (value == '"' || value == '\'') {
			quote = value;
		} else if (value == '>') {
			afterStartTag = startTag && previous != '/';
			onlySpace = true;
			state = State.TEXT;
		}
		previous = value;
	}

	private void keepSpace() throws IOException {
		for (int i = 0; i < spaces; i++) put(space[i]);
		spaces = 0;
		onlySpace = false;
	}

	private void put(byte value) throws IOException {
		if (buffered == buffer.length) drain();
		buffer[buffered++] = value;
	}

	private void drain() throws IOException {
		out.write(buffer, 0, buffered);
		buffered = 0;
	}

	/** White space that may still turn out to be indentation stays here until the next tag. */
	@Override public void flush() throws IOException {
		drain();
		super.flush();
	}
}
