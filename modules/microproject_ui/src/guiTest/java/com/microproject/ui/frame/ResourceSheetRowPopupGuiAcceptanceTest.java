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
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.ResourceIntervalTableFixture.click;
import static com.microproject.ui.testsupport.ResourceIntervalTableFixture.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.options.GeneralOption;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;

/**
 * Issue #997: the row popup fix made the Resource Sheet menu reachable. Its Delete command
 * must remove the clicked resource through the sheet's own action, and the project must
 * then prompt to save.
 */
class ResourceSheetRowPopupGuiAcceptanceTest {
	private MainRibbonFrame frame;
	private boolean confirmDeletes;
	private boolean previousClientSide;

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) {
			MainRibbonFrame closing = frame;
			SwingUtilities.invokeAndWait(closing::dispose);
		}
		GeneralOption.getInstance().setConfirmDeletes(confirmDeletes);
		Environment.setClientSide(previousClientSide);
		Alert.setPresenter(null);
	}

	/** #3368: Ctrl+Z after renaming in the Resource Sheet takes back the initials the rename filled in. */
	@Test
	void physicalUndoOfARenameTakesBackTheFilledInitials() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
				"A desktop session is required for Robot acceptance coverage.");
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
		confirmDeletes = GeneralOption.getInstance().isConfirmDeletes();

		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-sheet-rename", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		project.setName("Resource sheet rename");
		Resource alpha = pool.createScriptedResource();
		alpha.setName("Old");
		((com.microproject.model.resource.ResourceImpl) alpha).setInitials("");

		GraphicManager[] manager = new GraphicManager[1];
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("resource-sheet-rename", null);
			manager[0] = new GraphicManager(frame);
			frame.setGraphicManager(manager[0]);
			manager[0].initView();
			manager[0].addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setLocationByPlatform(true);
			frame.setVisible(true);
		});
		SwingUtilities.invokeAndWait(() -> manager[0].getCurrentFrame().activateResourceView());
		DocumentFrame documentFrame = manager[0].getCurrentFrame();
		ResourceView resourceView = documentFrame.getResourceView();
		GuiAcceptanceSupport.await(() -> documentFrame.getActiveTopView() == resourceView,
				"Resource Sheet did not become active");

		GuiRobot robot = new GuiRobot();
		robot.setAutoDelay(45);
		// ResourceView presents a one-time product notice for ordinary projects.
		if (Arrays.stream(Window.getWindows()).anyMatch(candidate -> candidate instanceof Dialog && candidate.isShowing())) {
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> Arrays.stream(Window.getWindows())
					.noneMatch(candidate -> candidate instanceof Dialog && candidate.isShowing()),
					"the expected Resource Sheet notice did not close");
		}

		SpreadSheet sheet = resourceView.getSpreadSheet();
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Resource Sheet painted");
		int row = rowForResource(sheet, "Old");
		int[] column = new int[1];
		Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
			column[0] = sheet.convertColumnIndexToView(model.getModelColumnForField(
					com.microproject.configuration.Configuration.getFieldFromId("Field.name")));
			cell[0] = sheet.getCellRect(row, column[0], true);
		});
		click(robot, sheet, cell[0], InputEvent.BUTTON1_DOWN_MASK);
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheet.isEditing(), "F2 did not open the name editor");
		chord(robot, KeyEvent.VK_A);
		for (int code : new int[] { KeyEvent.VK_Z, KeyEvent.VK_E, KeyEvent.VK_T, KeyEvent.VK_A })
			press(robot, code);
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> "zeta".equalsIgnoreCase(alpha.getName()), "the rename was not committed");
		String renamed = alpha.getName();
		String initials = alpha.getInitials();
		assertEquals(renamed.substring(0, 1), initials, "the rename fills blank initials");

		chord(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> "Old".equals(alpha.getName()), "Ctrl+Z did not restore the name");
		assertEquals("", alpha.getInitials());
		assertEquals("Old", alpha.getWorkCalendar().getName());
		chord(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> renamed.equals(alpha.getName()), "Ctrl+Y did not repeat the rename");
		assertEquals(initials, alpha.getInitials());
	}

	private static void press(GuiRobot robot, int code) {
		robot.keyPress(code);
		robot.keyRelease(code);
		robot.waitForIdle();
	}

	private static void chord(GuiRobot robot, int code) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		try {
			press(robot, code);
		} finally {
			robot.keyRelease(KeyEvent.VK_CONTROL);
		}
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.CONTEXT_MENU)
	void physicalRightClickOnAResourceRowDeletesIt() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
				"A desktop session is required for Robot acceptance coverage.");
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
		confirmDeletes = GeneralOption.getInstance().isConfirmDeletes();
		GeneralOption.getInstance().setConfirmDeletes(false);

		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-sheet-popup", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		project.setName("Resource sheet popup");
		Resource alpha = pool.createScriptedResource();
		alpha.setName("Alpha");
		Resource bravo = pool.createScriptedResource();
		bravo.setName("Bravo");
		assertEquals(2, pool.getResourceList().size());

		GraphicManager[] manager = new GraphicManager[1];
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("resource-sheet-popup", null);
			manager[0] = new GraphicManager(frame);
			frame.setGraphicManager(manager[0]);
			manager[0].initView();
			manager[0].addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setLocationByPlatform(true);
			frame.setVisible(true);
		});
		SwingUtilities.invokeAndWait(() -> manager[0].getCurrentFrame().activateResourceView());
		DocumentFrame documentFrame = manager[0].getCurrentFrame();
		ResourceView resourceView = documentFrame.getResourceView();
		GuiAcceptanceSupport.await(() -> documentFrame.getActiveTopView() == resourceView,
				"Resource Sheet did not become active");

		GuiRobot robot = new GuiRobot();
		robot.setAutoDelay(45);
		// ResourceView presents a one-time product notice for ordinary projects.
		if (Arrays.stream(Window.getWindows()).anyMatch(candidate -> candidate instanceof Dialog && candidate.isShowing())) {
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> Arrays.stream(Window.getWindows())
					.noneMatch(candidate -> candidate instanceof Dialog && candidate.isShowing()),
					"the expected Resource Sheet notice did not close");
		}

		SpreadSheet sheet = resourceView.getSpreadSheet();
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Resource Sheet painted");
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		int fixtureViolationsBefore = recorder.count("edt-violation");
		SwingUtilities.invokeAndWait(project::markSaved);
		assertEquals(fixtureViolationsBefore, recorder.count("edt-violation"),
			"Resource Sheet fixture save-state setup must stay on the EDT");
		int row = rowForResource(sheet, "Alpha");
		assertTrue(row >= 0, "the test resource must be present in the Resource Sheet rows");

		Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> cell[0] = sheet.getRowHeader().getCellRect(row, 0, true));
		click(robot, sheet.getRowHeader(), cell[0], InputEvent.BUTTON3_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> sheet.getPopup() != null && sheet.getPopup().isVisible(),
				"Physical right-click on a resource row did not open the row popup");
		assertEquals(row, sheet.getPopup().getRow(), "Popup context must resolve the clicked resource row");

		JMenuItem delete = find(sheet.getPopup(), JMenuItem.class,
				c -> ("popup." + MenuActionConstants.ACTION_DELETE).equals(c.getName()));
		assertNotNull(delete, "The Resource Sheet popup must offer Delete");
		click(robot, delete, new Rectangle(delete.getSize()), InputEvent.BUTTON1_DOWN_MASK);

		GuiAcceptanceSupport.await(() -> pool.getResourceList().size() == 1,
				"Popup Delete did not remove the resource");
		assertEquals(List.of("Bravo"), pool.getResourceList().stream().map(Resource::getName).toList(),
				"Popup Delete must remove exactly the clicked resource");
		GuiAcceptanceSupport.await(() -> List.of("Bravo").equals(sheetResourceNames(sheet)),
				"the Resource Sheet must drop the deleted resource and keep the other one");
		assertTrue(project.needsSaving(), "Removing a resource must prompt to save");
	}

	private static List<String> sheetResourceNames(SpreadSheet sheet) {
		List<String>[] names = new List[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
				names[0] = new ArrayList<>();
				for (int row = 0; row < sheet.getRowCount(); row++) {
					var graphicNode = model.getNode(row);
					if (graphicNode != null && graphicNode.getNode() != null
							&& graphicNode.getNode().getImpl() instanceof Resource resource)
						names[0].add(resource.getName());
				}
			});
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
		return names[0];
	}

	private static int rowForResource(SpreadSheet sheet, String name) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			var graphicNode = model.getNode(row);
			if (graphicNode == null)
				continue;
			var node = graphicNode.getNode();
			if (node != null && node.getImpl() instanceof Resource resource && name.equals(resource.getName()))
				return row;
		}
		return -1;
	}
}
