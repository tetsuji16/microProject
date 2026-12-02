/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;

import com.microproject.view.configuration.TexturedShape;
import com.microproject.view.configuration.shape.PredefinedPaint;
import com.microproject.view.configuration.shape.PredefinedStroke;

/** Applies configured shape styles to a UI graphics context. */
public final class TexturedShapeRenderer {
	private TexturedShapeRenderer() {
	}

	public static Shape draw(TexturedShape shape, Graphics2D graphics, double width, double height,
			double x, double y, boolean texture) {
		return draw(shape, graphics, width, height, x, y, null, shape.getPaint(), shape.getColor(), texture);
	}

	public static Shape draw(TexturedShape shape, Graphics2D graphics, double x, double y,
			AffineTransform transform, boolean texture) {
		return draw(shape, graphics, shape.getShapeScaleX(), shape.getShapeScaleY(), x, y,
				transform, shape.getPaint(), shape.getColor(), texture);
	}

	public static Shape draw(TexturedShape shape, Graphics2D graphics, double width, double height,
			double x, double y, Paint paint, Color color, boolean texture) {
		return draw(shape, graphics, width, height, x, y, null, paint, color, texture);
	}

	public static Shape draw(TexturedShape shape, Graphics2D graphics, double width, double height,
			double x, double y, AffineTransform transform, Paint paint, Color color, boolean texture) {
		Shape geometry = shape.toGeneralPath(width, height, x, y, transform);
		Stroke stroke = shape.getStroke();
		if (paint == null) {
			Color oldColor = graphics.getColor();
			graphics.setColor(color);
			if (stroke != PredefinedStroke.SOLID) {
				Stroke oldStroke = graphics.getStroke();
				graphics.setStroke(stroke);
				graphics.draw(geometry);
				graphics.setStroke(oldStroke);
			} else {
				graphics.draw(geometry);
			}
			graphics.setColor(oldColor);
		} else {
			Paint oldPaint = graphics.getPaint();
			applyPaint(graphics, paint, texture);
			graphics.fill(geometry);
			if (stroke != PredefinedStroke.SOLID) {
				Color oldColor = graphics.getColor();
				Stroke oldStroke = graphics.getStroke();
				graphics.setColor(color);
				graphics.setStroke(stroke);
				graphics.draw(geometry);
				graphics.setColor(oldColor);
				graphics.setStroke(oldStroke);
			}
			graphics.setPaint(oldPaint);
		}
		return geometry;
	}

	public static void applyPaint(Graphics2D graphics, Paint paint, boolean texture) {
		if (texture || !(paint instanceof PredefinedPaint predefinedPaint))
			graphics.setPaint(paint);
		else
			graphics.setColor(predefinedPaint.getFallbackColor());
	}
}
