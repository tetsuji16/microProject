/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

class LocalSessionIdentityTest {
	@Test
	void loadingAnOldDocumentDoesNotChangeTheIdentitiesOfNewObjects() {
		LocalSession session = new LocalSession();
		long first = session.getId();
		assertEquals(1L, first, "zero means that there is no ID");
		for (int load = 0; load < 2; load++) {
			try (var ids = session.openDocumentLoadIds()) {
				assertEquals(-1_000_000_000L, session.getId(), "every load counts from the same base");
				assertEquals(-999_999_999L, session.getId());
				// The user can go on working while a file loads on another thread.
				assertTrue(CompletableFuture.supplyAsync(session::getId).join() > 0L);
				assertTrue(session.newPersistentId() > 0L);
				try (var nested = session.openDocumentLoadIds()) {
					assertEquals(-1_000_000_000L, session.getId());
				}
				assertEquals(-999_999_998L, session.getId());
			}
		}
		assertEquals(first + 5L, session.getId());
	}
}
