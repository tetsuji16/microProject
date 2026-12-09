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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.Point;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.workspace.SavableToWorkspace;

/**
 * Restoring a resource sheet workspace must resolve selection and scroll position by resource ID,
 * because ResourceView applies its saved sort after the sheet restores.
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
			fixture.release();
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
			fixture.release();
		}
	}

	private static int rowOf(SpreadSheet sheet, long resourceId) {
		for (int row = 0; row < sheet.getRowCount(); row++) {
			Object implementation = sheet.getNodeAtRow(row) == null ? null : sheet.getNodeAtRow(row).getImpl();
			if (implementation instanceof Resource resource && resource.getUniqueId() == resourceId)
				return row;
		}
		throw new AssertionError("resource row not found for id " + resourceId);
	}

	private static final class Fixture {
		private final ReferenceNodeModelCache reference;
		private final ResourceView view;
		private final Resource alpha;

		private Fixture(ReferenceNodeModelCache reference, ResourceView view, Resource alpha) {
			this.reference = reference;
			this.view = view;
			this.alpha = alpha;
		}

		static Fixture create() throws Exception {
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

		void release() {
			reference.close();
		}
	}
}
