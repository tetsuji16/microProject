/*
 * Copyright (c) 2026 microProject
 * SPDX-License-Identifier: MIT
 */
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import javax.swing.undo.AbstractUndoableEdit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.util.Environment;

/** What Cancel and Discard of a dialog take back (#3540). */
class UndoControllerSessionTest {
	private final Object dialog = new Object();
	private final UndoController history = new UndoController();
	private UndoController.Session session;

	@BeforeEach
	void open() {
		post("Before");
		session = history.beginSession(dialog);
	}

	@AfterEach
	void resetBatchMode() {
		Environment.setBatchMode(false);
	}

	@Test
	void rollbackTakesBackItsEditsAndLeavesNothingToRedo() {
		postInDialog("First");
		postInDialog("Second");
		assertTrue(session.rollback());
		assertEquals(List.of("Before"), history.getUndoNames(10));
		assertEquals(List.of(), history.getRedoNames(10));
	}

	@Test
	void editsTheUserTookBackAreNoInput() {
		postInDialog("First");
		postInDialog("Second");
		history.undo();
		assertTrue(session.hasEdits());
		history.undo();
		assertFalse(session.hasEdits());
		assertTrue(session.rollback());
		assertEquals(List.of("Before"), history.getUndoNames(10));
		assertEquals(List.of(), history.getRedoNames(10), "the input must not come back");
	}

	@Test
	void rollbackAfterAnUndoOfTheLastEditTakesBackTheRest() {
		postInDialog("First");
		postInDialog("Second");
		history.undo();
		assertTrue(session.rollback());
		assertEquals(List.of("Before"), history.getUndoNames(10));
		assertEquals(List.of(), history.getRedoNames(10));
	}

	@Test
	void rollbackReportsAnEditBelowALaterOneFromElsewhere() {
		postInDialog("First");
		post("Elsewhere");
		postInDialog("Second");
		assertFalse(session.rollback());
		assertEquals(List.of("Elsewhere", "First", "Before"), history.getUndoNames(10));
		assertEquals(List.of(), history.getRedoNames(10));
	}

	private void postInDialog(String name) {
		UndoController.enterDialogEditScope(dialog);
		try {
			post(name);
		} finally {
			UndoController.exitDialogEditScope();
		}
	}

	private void post(String name) {
		history.getEditSupport().postEdit(new AbstractUndoableEdit() {
			@Override
			public String getPresentationName() {
				return name;
			}
		});
	}
}
