/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

/** Formats the reason of a failure for appending to a user-visible message. */
public final class FailureDetail {
	private FailureDetail() {
	}

	/**
	 * Returns {@code " Details: <message>."} with line breaks collapsed to spaces, or an
	 * empty string when the cause or its message is null or blank.
	 */
	public static String of(Throwable cause) {
		if (cause == null || cause.getMessage() == null || cause.getMessage().isBlank())
			return "";
		return " Details: " + cause.getMessage().replaceAll("[\\r\\n]+", " ").trim() + ".";
	}
}
