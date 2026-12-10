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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;
import java.util.Arrays;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.workspace.SavableToWorkspace;

/**
 * Restoring a resource sheet workspace must resolve selection and scroll position by resource ID,
 * including when the full Resource View restores a saved sort.
 */
class ResourceViewWorkspaceRestoreTest {
	@Test
	void sortedResourceSheetRestoresTheSelectedResourceByUniqueId() throws Exception {
		Fixture fixture = Fixture.create();
		try {
			SwingUtilities.invokeAndWait(() -> {
				SpreadSheet sheet = fixture.view.getSpreadSheet();
				sheet.setRowSelectionInterval(rowOf(sheet, fixture.alpha.getUniqueId()),
					rowOf(sheet, fixture.alpha.getUniqueId()));
				ResourceView.Workspace saved = (ResourceView.Workspace) fixture.view.createWorkspace(SavableToWorkspace.PERSIST);
				CommonSpreadSheet.Workspace sheetWorkspace = (CommonSpreadSheet.Workspace) saved.getSpreadSheet();
				assertTrue(sheetWorkspace.isStableResourceSelectionPresent(),
					"the save must record resource IDs; selectedRows="
						+ java.util.Arrays.toString(sheet.getSelectedRows()) + ", alphaId="
						+ fixture.alpha.getUniqueId() + ", projectionRow="
						+ fixture.projectionRowOf(fixture.alpha.getUniqueId()));
				assertEquals(fixture.alpha.getUniqueId(), sheetWorkspace.getSelectedResourceIds()[0]);

				assertTrue(fixture.view.applySortOrder("Field.name", false));

				// ResourceView.sort runs after SpreadSheet.restoreWorkspace, so the sheet must resolve
				// the saved rows against the projection it is restoring into.
				sheet.restoreWorkspace(saved.getSpreadSheet(), SavableToWorkspace.PERSIST);

				Resource selected = assertInstanceOf(Resource.class, sheet.getCurrentRowImpl(),
					"selectedRows=" + java.util.Arrays.toString(sheet.getSelectedRows()));
				assertEquals(fixture.alpha.getUniqueId(), selected.getUniqueId(),
					"the selected resource must be the saved one, not the row at the saved index");
			});
		} finally {
			fixture.close();
		}
	}

	@Test
	void sortedResourceSheetRestoresTheScrollAnchorToItsResourceRow() throws Exception {
		Fixture fixture = Fixture.create();
		try {
			SwingUtilities.invokeAndWait(() -> {
				SpreadSheet sheet = fixture.view.getSpreadSheet();
				fixture.view.setSize(new Dimension(700, 70));
				fixture.view.doLayout();
				JViewport viewport = (JViewport) sheet.getParent();
				viewport.setViewSize(sheet.getPreferredSize());

				int maxY = Math.max(0, sheet.getPreferredSize().height - viewport.getExtentSize().height);
				int anchorRow = sheet.rowAtPoint(new Point(0, maxY));
				while (anchorRow > 0 && !(sheet.getNodeAtRow(anchorRow) != null
						&& sheet.getNodeAtRow(anchorRow).getImpl() instanceof Resource))
					anchorRow--;
				Resource anchor = assertInstanceOf(Resource.class, sheet.getNodeAtRow(anchorRow).getImpl());
				int anchorY = sheet.getCellRect(anchorRow, 0, true).y;
				viewport.setViewPosition(new Point(0, anchorY));
				assertEquals(anchorRow, sheet.rowAtPoint(new Point(0, viewport.getViewPosition().y)),
					"the fixture must scroll to the anchor row");

				ResourceView.Workspace saved = (ResourceView.Workspace) fixture.view.createWorkspace(SavableToWorkspace.PERSIST);
				assertTrue(fixture.view.applySortOrder("Field.name", true));
				sheet.restoreWorkspace(saved.getSpreadSheet(), SavableToWorkspace.PERSIST);

				int topRow = sheet.rowAtPoint(new Point(0, viewport.getViewPosition().y));
				Resource top = assertInstanceOf(Resource.class, sheet.getNodeAtRow(topRow).getImpl());
				assertEquals(anchor.getUniqueId(), top.getUniqueId(),
					"the saved scroll anchor must resolve to the anchor resource after the sort is restored; anchorRow="
						+ anchorRow + ", sortedAnchorRow=" + rowOf(sheet, anchor.getUniqueId()) + ", topRow=" + topRow);
			});
		} finally {
			fixture.close();
		}
	}

	@Test
	void freshResourceViewRestoresAnchorAndSelectionAfterItsSavedSort() throws Exception {
		try (Fixture source = Fixture.create(); Fixture target = Fixture.create()) {
			SwingUtilities.invokeAndWait(() -> {
				long anchorId = 910005L; // Echo: row 7 after descending, row 4 in the default order.
				long firstSelected = 910003L;
				long secondSelected = 910010L;
				JViewport sourceViewport = layoutViewport(source.view, 80);
				JViewport targetViewport = layoutViewport(target.view, 80);
				SpreadSheet sourceSheet = source.view.getSpreadSheet();
				SpreadSheet targetSheet = target.view.getSpreadSheet();
				int defaultAnchorRow = rowOf(targetSheet, anchorId);
				assertNull(target.view.getSortedFieldId(), "Start with the untouched Resource View projection");
				assertTrue(source.view.applySortOrder("Field.name", false));
				int sortedAnchorRow = rowOf(sourceSheet, anchorId);
				assertNotEquals(defaultAnchorRow, sortedAnchorRow, "Fixture must move the anchor when sorted");
				int sourceAnchorY = positionAt(sourceSheet, sortedAnchorRow, 3);
				sourceViewport.setViewPosition(new Point(0, sourceAnchorY));
				assertEquals(sourceAnchorY, sourceViewport.getViewPosition().y, "Fixture must keep the intra-row offset");
				int firstSourceRow = rowOf(sourceSheet, firstSelected);
				int secondSourceRow = rowOf(sourceSheet, secondSelected);
				sourceSheet.setRowSelectionInterval(firstSourceRow, firstSourceRow);
				sourceSheet.addRowSelectionInterval(secondSourceRow, secondSourceRow);
				sourceSheet.getRowHeader().setRowSelectionInterval(firstSourceRow, firstSourceRow);
				sourceSheet.getRowHeader().addRowSelectionInterval(secondSourceRow, secondSourceRow);
				sourceSheet.setRowHeaderSelectionActive(true);

				ResourceView.Workspace saved = (ResourceView.Workspace) source.view.createWorkspace(SavableToWorkspace.PERSIST);
				CommonSpreadSheet.Workspace savedSheet = (CommonSpreadSheet.Workspace) saved.getSpreadSheet();
				assertEquals(anchorId, savedSheet.getScrollAnchorResourceId());
				assertEquals(3, savedSheet.getScrollAnchorResourceOffset());
				resetSharedSorter(target.view);
				assertEquals(defaultAnchorRow, rowOf(targetSheet, anchorId),
						"Restoring into a fresh application's projection must not inherit the saved sort");

				target.view.restoreWorkspace(saved, SavableToWorkspace.PERSIST);

				assertEquals("Field.name", target.view.getSortedFieldId());
				assertEquals(sortedAnchorRow, rowOf(targetSheet, anchorId));
				Resource top = assertInstanceOf(Resource.class,
						targetSheet.getNodeAtRow(targetSheet.rowAtPoint(targetViewport.getViewPosition())).getImpl());
				assertEquals(anchorId, top.getUniqueId(), "Full ResourceView restore must anchor the final sorted projection");
				assertEquals(positionAt(targetSheet, sortedAnchorRow, 3), targetViewport.getViewPosition().y,
						"Restore the offset inside the same resource row");
				int[] selectedRows = {rowOf(targetSheet, firstSelected), rowOf(targetSheet, secondSelected)};
				Arrays.sort(selectedRows);
				assertArrayEquals(selectedRows, targetSheet.getSelectedRows());
				assertArrayEquals(selectedRows, targetSheet.getRowHeader().getSelectedRows());
				assertTrue(targetSheet.isRowHeaderSelectionActive(), "Restored row-header selection remains active");
			});
		}
	}

	@Test
	void freshResourceViewDoesNotSelectDeletedResourceAndFallsBackToSavedPixel() throws Exception {
		int deletedId = 910005;
		try (Fixture source = Fixture.create(); Fixture target = Fixture.create(deletedId)) {
			SwingUtilities.invokeAndWait(() -> {
				JViewport viewport = layoutViewport(source.view, 80);
				JViewport targetViewport = layoutViewport(target.view, 80);
				SpreadSheet sheet = source.view.getSpreadSheet();
				assertTrue(source.view.applySortOrder("Field.name", false));
				int row = rowOf(sheet, deletedId);
				int pixel = positionAt(sheet, row, 3);
				viewport.setViewPosition(new Point(0, pixel));
				sheet.setRowSelectionInterval(row, row);
				ResourceView.Workspace saved = (ResourceView.Workspace) source.view.createWorkspace(SavableToWorkspace.PERSIST);
				resetSharedSorter(target.view);

				target.view.restoreWorkspace(saved, SavableToWorkspace.PERSIST);

				assertEquals("Field.name", target.view.getSortedFieldId());
				assertEquals(0, target.view.getSpreadSheet().getSelectedRowCount(),
						"Do not substitute another resource at the old selected index");
				assertEquals(0, target.view.getSpreadSheet().getRowHeader().getSelectedRowCount());
				assertEquals(pixel, targetViewport.getViewPosition().y, "Missing anchor retains the saved pixel fallback");
			});
		}
	}

	@Test
	void freshResourceViewClampsAnchorToTheEndOfAShorterScrollableArea() throws Exception {
		long anchorId = 910004L; // Delta close to the bottom in descending order.
		try (Fixture source = Fixture.create(); Fixture target = Fixture.create()) {
			SwingUtilities.invokeAndWait(() -> {
				JViewport viewport = layoutViewport(source.view, 64);
				JViewport targetViewport = layoutViewport(target.view, 180);
				SpreadSheet sheet = source.view.getSpreadSheet();
				assertTrue(source.view.applySortOrder("Field.name", false));
				int savedY = positionAt(sheet, rowOf(sheet, anchorId), 3);
				viewport.setViewPosition(new Point(0, savedY));
				assertEquals(savedY, viewport.getViewPosition().y);
				ResourceView.Workspace saved = (ResourceView.Workspace) source.view.createWorkspace(SavableToWorkspace.PERSIST);
				resetSharedSorter(target.view);

				target.view.restoreWorkspace(saved, SavableToWorkspace.PERSIST);

				int lastY = Math.max(0, targetViewport.getViewSize().height - targetViewport.getExtentSize().height);
				assertTrue(savedY > lastY, "A taller viewport must not be able to put the resource at the exact pixel");
				assertEquals(lastY, targetViewport.getViewPosition().y, "No empty space beyond the legal scroll range");
			});
		}
	}

	private static void resetSharedSorter(ResourceView target) {
		// The transformer is shared across Resource Views in the same JVM. Reset it
		// to the new-process default only after the source's sorted workspace is saved.
		((ViewNodeModelCache) target.getCache()).getViewTransformer().setUserSorter(null);
	}

	private static JViewport layoutViewport(ResourceView view, int height) {
		view.setSize(new Dimension(700, height));
		view.doLayout();
		JViewport viewport = view.getViewport();
		viewport.setViewSize(view.getSpreadSheet().getPreferredSize());
		return viewport;
	}

	private static int positionAt(SpreadSheet sheet, int row, int offset) {
		return sheet.getCellRect(row, 0, true).y + offset;
	}

	private static int rowOf(SpreadSheet sheet, long resourceId) {
		for (int row = 0; row < sheet.getRowCount(); row++) {
			Object implementation = sheet.getNodeAtRow(row) == null ? null : sheet.getNodeAtRow(row).getImpl();
			if (implementation instanceof Resource resource && resource.getUniqueId() == resourceId)
				return row;
		}
		throw new AssertionError("resource row not found for id " + resourceId);
	}

	private static final class Fixture implements AutoCloseable {
		private final ReferenceNodeModelCache reference;
		private final ResourceView view;
		private final Resource alpha;

		private Fixture(ReferenceNodeModelCache reference, ResourceView view, Resource alpha) {
			this.reference = reference;
			this.view = view;
			this.alpha = alpha;
		}

		static Fixture create() throws Exception {
			return create(-1L);
		}

		static Fixture create(long deletedResourceId) throws Exception {
			Dictionary.getInstance();
			DataFactoryUndoController undo = new DataFactoryUndoController();
			ResourcePool pool = ResourcePool.createRourcePool("resource-workspace-restore", undo);
			Project project = Project.createProject(pool, undo);
			project.initialize(false, false);
			pool.addProject(project);
			pool.setLocal(true);
			Resource alpha = namedResource(pool, "Alpha", 910001L);
			namedResource(pool, "Bravo", 910002L);
			namedResource(pool, "Charlie", 910003L);
			namedResource(pool, "Delta", 910004L);
			if (deletedResourceId != 910005L)
				namedResource(pool, "Echo", 910005L);
			namedResource(pool, "Foxtrot", 910006L);
			namedResource(pool, "Golf", 910007L);
			namedResource(pool, "Hotel", 910008L);
			namedResource(pool, "India", 910009L);
			namedResource(pool, "Juliet", 910010L);
			namedResource(pool, "Kilo", 910011L);
			namedResource(pool, "Lima", 910012L);
			Fixture[] built = new Fixture[1];
			SwingUtilities.invokeAndWait(() -> {
				ReferenceNodeModelCache cache = NodeModelCacheFactory.createResourceNodeModelCache(pool,
					pool.getResourceOutline());
				cache.update();
				ResourceView view = new ResourceView(cache, pool.getResourceOutline(), pool, false, false);
				built[0] = new Fixture(cache, view, alpha);
			});
			return built[0];
		}

		private static Resource namedResource(ResourcePool pool, String name, long uniqueId) {
			Resource resource = pool.createScriptedResource();
			resource.setName(name);
			pool.setResourceUniqueId(resource, uniqueId);
			return resource;
		}

		int projectionRowOf(long resourceId) {
			var projection = view.getCache().getVisibleNodes().getProjectionIndex();
			for (int row = 0; row < projection.size(); row++) {
				if (projection.keyAt(row) instanceof com.microproject.ui.view.model.cache.ProjectionRowKey.SyntheticRow synthetic
						&& synthetic.node().getImpl() instanceof Resource resource
						&& resource.getUniqueId() == resourceId)
					return row;
			}
			return -1;
		}

		@Override
		public void close() {
			reference.close();
		}
	}
}
