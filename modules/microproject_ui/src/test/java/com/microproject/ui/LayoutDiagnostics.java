// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui;

import java.awt.Component;
import java.util.Locale;

import javax.swing.UIManager;

import com.formdev.flatlaf.util.UIScale;

/** Capture the failing EDT's metrics before the fixture restores its look and feel. */
public final class LayoutDiagnostics {
	private LayoutDiagnostics() {}

	public static String describe(Component component) {
		var font = component.getFont();
		var context = component.getFontMetrics(font).getFontRenderContext();
		return " JDK=" + Runtime.version() + " locale=" + Locale.getDefault()
			+ " laf=" + UIManager.getLookAndFeel() + " scale=" + UIScale.getUserScaleFactor()
			+ " font=" + font.getFontName() + "/" + font.getSize2D()
			+ " transform=" + context.getTransform() + " aa=" + context.getAntiAliasingHint()
			+ " fractional=" + context.getFractionalMetricsHint()
			+ " default=" + UIManager.getFont("defaultFont") + " button=" + UIManager.getFont("Button.font")
			+ " table=" + UIManager.getFont("Table.font") + " editor=" + UIManager.getFont("TextField.font");
	}
}
