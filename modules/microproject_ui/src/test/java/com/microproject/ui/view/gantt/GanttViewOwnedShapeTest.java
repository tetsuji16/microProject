/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.ui.view.model.cache.*;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.view.configuration.*;
import com.microproject.view.configuration.shape.PredefinedShape;

class GanttViewOwnedShapeTest {
	@Test
	void updatingSmallShapeInSecondViewCannotChangeFirstViewHitRegion() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("two-view-shape",undo),undo);
			project.initialize(false,false);
			project.createScriptedTask().setName("shared scheduled task");
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project,project.getTaskModel());
			var cacheA = NodeModelCacheFactory.getInstance().createFilteredCache(reference,"shape-A",null);
			var cacheB = NodeModelCacheFactory.getInstance().createFilteredCache(reference,"shape-B",null);
			var a = view(project,cacheA,PredefinedShape.FULL_HEIGHT);
			var b = view(project,cacheB,PredefinedShape.QUARTER_HEIGHT_CENTER);
			try {
				var nodeA = cacheA.getVisibleNodes().getProjectionIndex().nodeAt(0);
				var nodeB = cacheB.getVisibleNodes().getProjectionIndex().nodeAt(0);
				assertSame(nodeA,nodeB,"show that separate view projections currently share a GraphicNode");
				var rendererA = ((GanttUI)a.getUI()).getGanttRenderer();
				var rendererB = ((GanttUI)b.getUI()).getGanttRenderer();
				rendererA.updateShape(nodeA);
				double tallHeight = shape(rendererA,nodeA)[1];
				assertTrue(tallHeight >= 8,"fixture must generate full-height configured geometry: "+tallHeight);
				var ui = (GanttUI)a.getUI();
				double x = a.getCoord().toX((nodeA.getStart()+nodeA.getEnd())/2);
				double y = ui.getBarY(0)+shape(rendererA,nodeA)[0]+tallHeight-1;
				assertNotNull(ui.getNodeAt(x,y),"A really hits its own full-height shape first");
				rendererB.updateShape(nodeB);
				double smallHeight=shape(rendererB,nodeB)[1];
				assertTrue(smallHeight < tallHeight/2,
					"fixture must generate distinct configured shape heights, initial="+tallHeight+" next="+smallHeight);
				assertNotNull(ui.getNodeAt(x,y),"B updating its quarter-height shape must not affect A's hit region");
				var print = new GanttParamsImpl();
				print.setCache(cacheA);
				print.setCoord(a.getCoord());
				print.setBarStyles(b.getBarStyles());
				print.setRowHeights(a.getRowHeights().copy());
				var out = new GanttRenderer(print);
				out.updateShape(nodeA);
				assertEquals(smallHeight,shape(out,nodeA)[1],"offscreen uses its own shape style");
				assertEquals(tallHeight,shape(rendererA,nodeA)[1],"offscreen shape operations must not modify the screen");
				assertNotNull(ui.getNodeAt(x,y));
				assertEquals(project.getMutationState().revision(),
					cacheA.getVisibleNodes().getProjectionIndex().modelRevision());
				try (var change = project.getMutationState().begin()) { change.commit(true); }
				assertNull(ui.getNodeAt(x,y), "reject hits while a newer committed model lacks a new projection");
				cacheA.update();
				assertNotNull(ui.getNodeAt(x,y), "rebound projection can hit with view-owned geometry");

			} finally {
				a.cleanUp(); b.cleanUp(); cacheA.close(); cacheB.close(); reference.close();
			}
		});
	}
	private static double[] shape(GanttRenderer renderer, GraphicNode node) {
		var shape = renderer.barShapeFor(node);
		assertTrue(shape.rendered());
		return new double[]{shape.offset(),shape.height()};
	}

	private static Gantt view(Project p, NodeModelCache cache, PredefinedShape shape) {
		var g = new Gantt(p,"Gantt");
		cache.update(); g.setCache(cache); g.setRowHeight(24); g.setCoord(new CoordinatesConverter(p));
		var format = new BarFormat();
		format.setId("custom.shape");
		format.setMain(true);
		format.setRow(1);
        format.setLayer(1);
		format.setFrom("Field.start");
		format.setTo("Field.finish");
		var texture = new TexturedShape();
		texture.setShapeName(shape == PredefinedShape.FULL_HEIGHT ? "FULL_HEIGHT" : "QUARTER_HEIGHT_CENTER");
        texture.setColorName("PURPLE"); texture.setPaintName("DEFAULT"); texture.setStrokeName("FRAMED");
		format.setMiddle(texture);
		g.setBarStyles(new BarStyles() {
			@Override public void apply(Object value, java.util.function.Consumer<Object> sink,
					boolean link,boolean annotation,boolean calendar,boolean grid) {
				if (!link && !annotation && !calendar && !grid) sink.accept(format);
			}
		});
		return g;
	}
}
