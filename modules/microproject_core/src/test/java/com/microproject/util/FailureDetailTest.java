/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;

import org.junit.jupiter.api.Test;

class FailureDetailTest {
	@Test
	void emptyWhenThereIsNoUsableMessage() {
		assertEquals("", FailureDetail.of(null));
		assertEquals("", FailureDetail.of(new IOException()));
		assertEquals("", FailureDetail.of(new IOException("  \n ")));
	}

	@Test
	void collapsesLineBreaksAndTrimsTheMessage() {
		assertEquals(" Details: broken archive.", FailureDetail.of(new IOException("broken\narchive")));
		assertEquals(" Details: a b.", FailureDetail.of(new IOException(" a\r\n\r\nb ")));
	}
}
