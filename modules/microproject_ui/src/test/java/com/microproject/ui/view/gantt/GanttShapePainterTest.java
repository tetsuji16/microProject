/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import com.microproject.ui.util.MicrosoftProjectGanttPalette;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GanttShapePainterTest {
	@Test
	void eachTaskMarkLeavesTheCallerPaintStrokeClipAndTransformIntact() {
		var image = new BufferedImage(180, 150, BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try {
			graphics.scale(1.25, 1.25);
			graphics.translate(4, 8);
			graphics.clip(new Rectangle2D.Double(0, 5, 114, 80));
			var clip = graphics.getClip().getBounds2D();
			var transform = graphics.getTransform();
			var callerStroke = new BasicStroke(2f);
			graphics.setStroke(callerStroke);
			graphics.setColor(Color.MAGENTA);
			var callerPaint = new GradientPaint(0, 0, Color.BLACK, 45, 12, Color.WHITE);
			var palette = new MicrosoftProjectGanttPalette();
			java.util.List<Runnable> marks = java.util.List.of(
				() -> GanttShapePainter.paintCapsule(graphics, new Rectangle2D.Double(10, 10, 45, 8),
					Color.BLUE, Color.CYAN, true, palette, false),
				() -> GanttShapePainter.paintSummary(graphics, new Rectangle2D.Double(10, 28, 45, 8),
					Color.BLUE, Color.CYAN, Color.GRAY, .5, palette, false),
				() -> GanttShapePainter.drawMilestone("DIAMOND", graphics, 7, 35, 50, Color.RED, Color.BLUE),
				() -> GanttShapePainter.paintProgressIndicator(graphics, new Rectangle2D.Double(10, 66, 45, 8)));
			for (Runnable mark : marks) {
				graphics.setPaint(callerPaint);
				mark.run();
				assertSame(callerPaint, graphics.getPaint());
				assertEquals(Color.MAGENTA, graphics.getColor());
				assertSame(callerStroke, graphics.getStroke());
				assertEquals(clip, graphics.getClip().getBounds2D());
				assertEquals(transform, graphics.getTransform());
			}
			assertNotEquals(0, image.getRGB(42, 27) >>> 24, "task band never painted");
			assertEquals(0, image.getRGB(2, 2) >>> 24, "paint escaped its clip");
		} finally {
			graphics.dispose();
		}
	}
}
