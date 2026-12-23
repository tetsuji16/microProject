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
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.TreeSet;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.Project;
import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttParams;
import com.microproject.ui.view.gantt.GanttParamsImpl;
import com.microproject.ui.view.gantt.GanttRenderer;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;

/** Baselines 5 and 10 are stacked without gaps inside their 23 px row, on screen and in the output (#2984). */
class GanttBaselineBarLayoutTest {
	private static final int ROWS = 3;

	@Test
	void packedBaselineBarsStayInsideTheirRows() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("baseline-layout", undo), undo);
		project.initialize(false, false);
		for (int i = 0; i < ROWS; i++) project.createScriptedTask().setName("Task " + i);
		project.recalculate();
		project.saveCurrentToSnapshot(Snapshottable.BASELINE_5, true, null);
		project.saveCurrentToSnapshot(Snapshottable.BASELINE_10, true, null);
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "baseline-layout", null);
		Gantt gantt = new Gantt(project, "Gantt");
		try {
			cache.update();
			gantt.setCache(cache);
			cache.update();
			SwingUtilities.invokeAndWait(() -> {
				int height = GanttRowHeight.calculate(project, true);
				assertEquals(23, height);

				gantt.setCoord(new CoordinatesConverter(project));
				gantt.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "standard"));
				TaskGanttSyncSupport.applyRowHeight(null, gantt, height);
				assertBarsInsideRows(gantt, gantt::setBaselineVisible, height);

				GanttSVGRenderer print = new GanttSVGRenderer();
				print.init(project, cache, null, new ArrayList<>(), -1, true);
				GanttParamsImpl params = (GanttParamsImpl) print.getParams();
				params.getRowHeights().setRowCount(cache.getSize());
				assertEquals(height, params.getRowHeight());
				assertBarsInsideRows(params, params::setBaselineVisible, height);

				print.setBaselineVisible(false);
				assertEquals(19, params.getRowHeight(), "output of a chart with hidden baseline bars");
				assertFalse(params.isBaselineVisible());
			});
		} finally {
			gantt.cleanUp();
			cache.close();
		}
	}

	/** The pixels that change when the baseline bars are shown are those bars. */
	private static void assertBarsInsideRows(GanttParams params, java.util.function.Consumer<Boolean> visible,
			int height) {
		visible.accept(false);
		BufferedImage without = paint(params, height);
		visible.accept(true);
		BufferedImage with = paint(params, height);
		TreeSet<Integer> changed = new TreeSet<>();
		for (int y = 0; y < with.getHeight(); y++)
			for (int x = 0; x < with.getWidth(); x++)
				if (with.getRGB(x, y) != without.getRGB(x, y)) {
					changed.add(y);
					break;
				}
		for (int row = 0; row < ROWS; row++) {
			int top = row * height;
			assertFalse(changed.subSet(top + 16, top + 18).isEmpty(), "first bar of row " + row + ": " + changed);
			assertFalse(changed.subSet(top + 20, top + 22).isEmpty(), "second bar of row " + row + ": " + changed);
			assertTrue(changed.subSet(top, top + 14).isEmpty(), "bars leave row " + row + ": " + changed);
		}
		assertTrue(changed.tailSet(ROWS * height + 1).isEmpty(), "bars below the last row: " + changed);
	}

	private static BufferedImage paint(GanttParams params, int height) {
		BufferedImage image = new BufferedImage(900, ROWS * height + 40, BufferedImage.TYPE_INT_RGB);
		Graphics2D g2 = image.createGraphics();
		try {
			g2.setClip(0, 0, image.getWidth(), image.getHeight());
			new GanttRenderer(params).paint(g2);
		} finally {
			g2.dispose();
		}
		return image;
	}
}
