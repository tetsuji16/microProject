/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.Action;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.plaf.basic.BasicSplitPaneUI;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.views.TaskFormView;

/** Issue #3493: every route that hides a Task Form asks about its draft first and stops on a refusal. */
class TaskFormCloseRefusalTest {
	private static final class AnsweringManager extends GraphicManager {
		boolean discard;
		int prompts;
		AnsweringManager(JPanel host) { super(host); }
		@Override boolean confirmTaskFormDiscard(TaskFormView form) { prompts++; return discard; }
	}

	private static Map<String, Runnable> closingRoutes(DocumentFrame frame) {
		Map<String, Runnable> routes = new LinkedHashMap<>();
		routes.put("Details", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_DETAILS)));
		routes.put("no lower pane", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_NO_SUB_WINDOW)));
		routes.put("divider double click", () -> doubleClickDivider(frame));
		routes.put("the other form", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_TASK_DETAILS_FORM)));
		routes.put("another lower view", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_TASK_USAGE)));
		routes.put("resource sheet", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_RESOURCES)));
		routes.put("resource sheet from a dialog", frame::activateResourceView);
		routes.put("network diagram", () -> assertEquals(DocumentViewHost.ViewActivation.CANCELLED,
			frame.activateViewCommand(ACTION_NETWORK)));
		routes.put("direct close", () -> assertFalse(frame.deactivateBottomView()));
		return routes;
	}

	@Test
	void refusalKeepsThePaneTheDraftAndTheUpperViewOnEveryRoute() throws Exception {
		try (var fx = new HeadlessDocumentFixture(AnsweringManager::new, "Before")) {
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(fx.undo::discardAllEdits);
			HeadlessDocumentFixture.onEdt(() -> {
				var manager = (AnsweringManager) fx.manager;
				var form = openForm(fx.frame);
				var name = nameField(form);
				var top = fx.frame.getActiveTopView();
				name.setText("Draft");
				int asked = 0;
				for (var route : closingRoutes(fx.frame).entrySet()) {
					route.getValue().run();
					String message = route.getKey();
					assertEquals(++asked, manager.prompts, "one question for " + message);
					assertSame(form, fx.frame.getActiveBottomView(), message);
					assertSame(form, fx.frame.getMainView().getBottomComponent(), message);
					assertTrue(fx.frame.isActiveBottomView(ACTION_TASK_FORM), message);
					assertSame(top, fx.frame.getActiveTopView(), message);
					assertEquals(ACTION_GANTT, fx.frame.getTopViewId(), message);
					assertEquals("Draft", name.getText(), message);
					assertEquals("Before", fx.task(0).getName(), message);
					for (String open : List.of(ACTION_DETAILS, ACTION_TASK_FORM, ACTION_GANTT))
						assertTrue(selected(fx.frame, open), open + " stays selected: " + message);
					for (String refused : List.of(ACTION_NO_SUB_WINDOW, ACTION_TASK_DETAILS_FORM, ACTION_TASK_USAGE,
							ACTION_RESOURCES, ACTION_NETWORK))
						assertFalse(selected(fx.frame, refused), refused + " is not selected: " + message);
				}
				assertFalse(fx.undo.canUndo());
			});
		}
	}

	@Test
	void acceptanceDropsTheDraftAndFinishesTheRoute() throws Exception {
		try (var fx = new HeadlessDocumentFixture(AnsweringManager::new, "Before")) {
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(fx.undo::discardAllEdits);
			HeadlessDocumentFixture.onEdt(() -> {
				var manager = (AnsweringManager) fx.manager;
				manager.discard = true;
				nameField(openForm(fx.frame)).setText("Draft");
				fx.frame.activateView(ACTION_DETAILS);
				assertNull(fx.frame.getActiveBottomView());
				assertNull(fx.frame.getMainView().getBottomComponent());
				assertEquals(1, manager.prompts);

				fx.frame.activateView(ACTION_DETAILS);
				var form = (TaskFormView) fx.frame.getActiveBottomView();
				assertEquals("Before", nameField(form).getText(), "a discarded draft must not come back");
				nameField(form).setText("Draft");
				assertTrue(fx.frame.activateView(ACTION_RESOURCES));
				assertNull(fx.frame.getActiveBottomView(), "a resource sheet has no task for the form");
				assertEquals(ACTION_RESOURCES, fx.frame.getTopViewId());
				assertEquals(2, manager.prompts, "one question for one switch");
				assertEquals("Before", fx.task(0).getName());
				assertFalse(fx.undo.canUndo());
			});
		}
	}

	@Test
	void aFormWithoutADraftClosesWithoutAQuestion() throws Exception {
		try (var fx = new HeadlessDocumentFixture(AnsweringManager::new, "Before")) {
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(fx.undo::discardAllEdits);
			HeadlessDocumentFixture.onEdt(() -> {
				var manager = (AnsweringManager) fx.manager;
				var form = openForm(fx.frame);
				assertEquals("Before", nameField(form).getText());
				doubleClickDivider(fx.frame);
				assertNull(fx.frame.getActiveBottomView());
				openForm(fx.frame);
				nameField(form).setText("Draft");
				fx.frame.activateView(ACTION_TASK_FORM);
				assertSame(form, fx.frame.getActiveBottomView());
				assertEquals("Draft", nameField(form).getText(), "choosing the open form again is not a close");
				assertEquals(0, manager.prompts);
			});
		}
	}

	private static boolean selected(DocumentFrame frame, String actionId) {
		return Boolean.TRUE.equals(frame.getMenuManager().getActionFromId(actionId).getValue(Action.SELECTED_KEY));
	}

	private static TaskFormView openForm(DocumentFrame frame) {
		frame.activateView(ACTION_TASK_FORM);
		return assertInstanceOf(TaskFormView.class, frame.getActiveBottomView());
	}

	private static JTextField nameField(TaskFormView form) {
		return UiComponentWalker.flatten(form).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> "Field.name".equals(field.getName())).findFirst().orElseThrow();
	}

	private static void doubleClickDivider(DocumentFrame frame) {
		var divider = ((BasicSplitPaneUI) frame.getMainView().getUI()).getDivider();
		var event = new MouseEvent(divider, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 1, 1, 2, false,
			MouseEvent.BUTTON1);
		for (var listener : divider.getMouseListeners()) listener.mouseClicked(event);
	}
}
