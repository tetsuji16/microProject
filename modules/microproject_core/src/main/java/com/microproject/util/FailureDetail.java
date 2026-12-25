/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.microproject.i18n.Messages;

/** Formats the reason of a failure for appending to a user-visible message. */
public final class FailureDetail {
	private FailureDetail() {
	}

	/** Joins whole sentences onto separate lines, skipping the empty ones. */
	public static String paragraphs(String... sentences) {
		return Stream.of(sentences).filter(sentence -> !sentence.isEmpty()).collect(Collectors.joining("\n"));
	}

	/**
	 * Returns the localized {@code "Details: <message>"} sentence with line breaks collapsed to
	 * spaces, or an empty string when the cause or its message is null or blank.
	 */
	public static String of(Throwable cause) {
		if (cause == null || cause.getMessage() == null || cause.getMessage().isBlank())
			return "";
		return Messages.format("Message.failureDetails", cause.getMessage().replaceAll("[\\r\\n]+", " ").trim());
	}
}
