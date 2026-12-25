/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import java.awt.FontMetrics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;

import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.text.Element;
import javax.swing.text.FieldView;
import javax.swing.text.View;

/**
 * Swing measures text at 100% with whole-pixel advances, but draws it at the display scale, where
 * the same text can be several pixels wider (a digit of 6.5 pixels is measured as 6 and drawn
 * as 6.7). This gives that difference, so that labels and fields can leave room for it.
 */
final class ScaledText {
	private static double testScale;

	private ScaledText() {
	}

	/** Renders as a display of the given scale would; 0 goes back to the real display. */
	static void scaleForTests(double scale) {
		testScale = scale;
	}

	/** The width, in layout units, by which the drawn text exceeds the measured one; 0 at 100%. */
	static int excess(JComponent component, String text) {
		if (text == null || text.isEmpty() || text.startsWith("<html") || component.getFont() == null)
			return 0;
		double scale = testScale > 0 ? testScale : displayScale(component);
		if (scale == 1D)
			return 0;
		FontMetrics measured = component.getFontMetrics(component.getFont());
		FontRenderContext context = measured.getFontRenderContext();
		double drawn = component.getFont().getStringBounds(text, new FontRenderContext(
				AffineTransform.getScaleInstance(scale, scale), context.getAntiAliasingHint(),
				context.getFractionalMetricsHint())).getWidth();
		return (int) Math.max(0, Math.ceil(drawn - measured.stringWidth(text)));
	}

	/**
	 * The text of a field, as wide as it is drawn: the preferred width of the field grows with it and
	 * right-aligned text starts early enough to end inside the field.
	 */
	static View fieldView(Element element, View standard) {
		// Bidirectional text has its own view class, which stays as it is.
		if (standard == null || standard.getClass() != FieldView.class)
			return standard;
		return new FieldView(element) {
			@Override public float getPreferredSpan(int axis) {
				float span = super.getPreferredSpan(axis);
				if (axis == X_AXIS && getContainer() instanceof JTextField field)
					span += excess(field, field.getText());
				return span;
			}
		};
	}

	private static double displayScale(JComponent component) {
		GraphicsConfiguration display = component.getGraphicsConfiguration();
		if (display == null) {
			if (GraphicsEnvironment.isHeadless())
				return 1D;
			display = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
		}
		return display.getDefaultTransform().getScaleX();
	}
}
