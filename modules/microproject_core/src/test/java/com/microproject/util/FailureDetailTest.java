/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;

class FailureDetailTest {
	@Test
	void emptyWhenThereIsNoUsableMessage() {
		assertEquals("", FailureDetail.of(null));
		assertEquals("", FailureDetail.of(new IOException()));
		assertEquals("", FailureDetail.of(new IOException("  \n ")));
	}

	@Test
	void paragraphsSkipEmptySentences() {
		assertEquals("One.\nTwo.", FailureDetail.paragraphs("One.", "", "Two."));
	}

	@Test
	void collapsesLineBreaksAndTrimsTheMessage() {
		assertEquals(Messages.format("Message.failureDetails", "broken archive"), FailureDetail.of(new IOException("broken\narchive")));
		assertEquals(Messages.format("Message.failureDetails", "a b"), FailureDetail.of(new IOException(" a\r\n\r\nb ")));
	}
}
