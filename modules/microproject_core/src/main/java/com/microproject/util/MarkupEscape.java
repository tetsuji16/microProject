/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

/** Escapes text for use in XML (escape) and HTML (escapeHtml) markup. */
public final class MarkupEscape {
	private MarkupEscape() {
	}

	/** Escapes {@code & < >} and the double quote; {@code null} becomes the empty string. */
	public static String escape(String value) {
		if (value == null) return "";
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	/**
	 * Escapes text for Swing/HTML labels via commons-text (HTML 3.2 entities, the set Swing renders; HTML4-only
	 * entities such as &ndash; would be shown literally); {@code null} becomes the empty string.
	 * The apostrophe is left as is because Swing HTML does not interpret {@code &apos;}.
	 */
	public static String escapeHtml(String value) {
		if (value == null) return "";
		return org.apache.commons.text.StringEscapeUtils.escapeHtml3(value);
	}
}
