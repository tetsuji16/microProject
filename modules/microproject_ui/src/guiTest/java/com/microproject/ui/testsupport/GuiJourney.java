/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Tag;

/**
 * Marks a physical Robot test as the journey that proves one user input
 * mechanism end to end. The journey suite ({@code -PguiTestSuite=journeys})
 * runs exactly the tests carrying this annotation.
 *
 * <p>A journey proves that a real input reaches the canonical command and that
 * the result is visible. Command behavior (model change, rejection,
 * Undo/Redo, MPO reload) belongs to headless tests in {@code src/test}; do not
 * add a journey per command. See {@code docs/test-strategy.md}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@Tag(GuiJourney.TAG)
public @interface GuiJourney {

	/** JUnit tag shared by every journey; the Gradle journey suite selects it. */
	String TAG = "gui-journey";

	/** The input mechanism this journey proves. */
	InputMechanism value();

	/** User input mechanisms that need one physical journey each. */
	enum InputMechanism {
		/** Ribbon button click that runs a document command. */
		RIBBON_CLICK,
		/** Keyboard shortcut handled by the active document. */
		KEYBOARD_SHORTCUT,
		/** Bare F1 release versus the Ctrl+F1 document shortcut. */
		CONTEXT_HELP,
		/** Typing in title search while a document selection is active. */
		TITLE_SEARCH,
		/** Default button activation and dismissal by keyboard. */
		DIALOG_KEYS,
		/** Typing into a spreadsheet cell and committing the edit. */
		CELL_EDIT,
		/** Plain arrow keys move the active spreadsheet cell without editing it. */
		CELL_NAVIGATION,
		/** Mouse drag on the Gantt chart. */
		GANTT_DRAG,
		/** Mouse drag on a PERT box or its edge. */
		PERT_DRAG,
		/** Shared Ctrl-click and keyboard multiselection of Network Diagram boxes followed by Align. */
		NETWORK_BOX_MULTI_ALIGN,
		/** Mouse drag on a task table row header. */
		TASK_ROW_DRAG,
		/** Mouse wheel scrolling or zooming over the synchronized Gantt view. */
		GANTT_WHEEL,
		/** Vertical resource handover in the Team Planner without a date drag. */
		TEAM_PLANNER_VERTICAL_DRAG,
		/** Mouse click on a task row to change the active selection. */
		TASK_ROW_CLICK,
		/** Right-click context menu command. */
		CONTEXT_MENU,
		/** Column header click. */
		HEADER_CLICK,
		/** Double-clicking a column header boundary to fit its content. */
		HEADER_DOUBLE_CLICK,
		/** Opening a modal dialog and closing it with OK or Cancel. */
		DIALOG,
		/** Mouse focus return from a nested modal into its modeless owner, then keyboard dismissal. */
		NESTED_MODAL_OWNER_HANDOFF,
		/** Native or Swing file chooser for open and save. */
		FILE_CHOOSER,
		/** Keyboard selection of a dialog table row and the jump from it to the document sheet. */
		DIALOG_ROW_JUMP,
		/** Window shell operations such as caption drag and close. */
		WINDOW_SHELL
	}
}
