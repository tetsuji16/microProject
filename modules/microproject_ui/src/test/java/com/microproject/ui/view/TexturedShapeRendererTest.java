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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.Color;
import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.Test;

import com.microproject.view.configuration.TexturedShape;
import com.microproject.view.configuration.shape.PredefinedPaint;
import com.microproject.view.configuration.shape.PredefinedShape;
import com.microproject.view.configuration.shape.PredefinedStroke;

class TexturedShapeRendererTest {
	@Test
	void drawsFillAndStrokeAndRestoresGraphicsState() {
		BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		Color originalColor = Color.BLUE;
		Paint originalPaint = Color.GREEN;
		Stroke originalStroke = new BasicStroke(2.0f);
		graphics.setColor(originalColor);
		graphics.setPaint(originalPaint);
		graphics.setColor(originalColor);
		originalPaint = graphics.getPaint();
		graphics.setStroke(originalStroke);
		TexturedShape shape = shape();
		shape.setPaint(Color.RED);
		shape.setColor(Color.BLACK);
		shape.setStroke(new BasicStroke(3.0f));

		try {
			assertNotNull(TexturedShapeRenderer.draw(shape, graphics, 20, 20, 2, 2, true));
			assertEquals(Color.RED.getRGB(), image.getRGB(10, 10));
			assertEquals(originalColor, graphics.getColor());
			assertEquals(originalPaint, graphics.getPaint());
			assertEquals(originalStroke, graphics.getStroke());
		} finally {
			graphics.dispose();
		}
	}

	@Test
	void usesConfiguredFallbackColorWhenTextureIsDisabled() {
		BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		TexturedShape shape = shape();
		shape.setColor(Color.RED);
		shape.setPaint(new PredefinedPaint(PredefinedPaint.SOLID, Color.RED, Color.WHITE));
		try {
			TexturedShapeRenderer.draw(shape, graphics, 20, 20, 2, 2, false);
			assertEquals(((PredefinedPaint) shape.getPaint()).getFallbackColor().getRGB(), image.getRGB(10, 10));
		} finally {
			graphics.dispose();
		}
	}

	@Test
	void drawsConfiguredGeometryWithGraphicsTransform() {
		BufferedImage image = new BufferedImage(50, 50, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		TexturedShape shape = shape();
		shape.setPaint(Color.RED);
		try {
			graphics.translate(10, 0);
			var geometry = TexturedShapeRenderer.draw(shape, graphics, 20, 20, 2, 2, true);
			assertEquals(-7.0, geometry.getBounds2D().getX(), 0.01);
			assertEquals(Color.RED.getRGB(), image.getRGB(20, 10));
		} finally {
			graphics.dispose();
		}
	}

	private static TexturedShape shape() {
		TexturedShape shape = new TexturedShape();
		shape.setShape(PredefinedShape.find("SQUARE"));
		shape.setColor(Color.BLACK);
		shape.setStroke(PredefinedStroke.SOLID);
		return shape;
	}
}
