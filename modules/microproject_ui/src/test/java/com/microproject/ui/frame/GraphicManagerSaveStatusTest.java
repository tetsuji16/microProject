/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.lang.reflect.Method;

import javax.swing.JPanel;
import javax.swing.Action;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.ui.menu.MenuActionConstants;

import sun.misc.Unsafe;

class GraphicManagerSaveStatusTest {
	@RegisterExtension final GraphicManagerTestOwners owners = new GraphicManagerTestOwners();

	@Test
	void refreshSaveStatusHandlesAnActiveFrameBeforeItsProjectIsAttached() throws Exception {
		DocumentFrame initializingFrame = allocateUninitializedDocumentFrame();
		GraphicManager manager = owners.own(new GraphicManager(new JPanel()) {
			@Override public DocumentFrame getCurrentFrame() { return initializingFrame; }
		});

		assertDoesNotThrow(() -> manager.refreshSaveStatus(false));
		assertFalse(manager.getAction(MenuActionConstants.ACTION_SAVE_PROJECT).isEnabled(),
			"Save must remain disabled until the active frame has a project");
	}

	@Test
	void ganttRibbonRefreshIgnoresAnActiveFrameBeforeItsProjectIsAttached() throws Exception {
		DocumentFrame initializingFrame = allocateUninitializedDocumentFrame();
		GraphicManager manager = owners.own(new GraphicManager(new JPanel()) {
			@Override public DocumentFrame getCurrentFrame() { return initializingFrame; }
		});
		Action reportStyle = manager.getAction(MenuActionConstants.ACTION_REPORT_TABLE_BANDED_ROWS);
		reportStyle.setEnabled(true);
		reportStyle.putValue(Action.SELECTED_KEY, true);
		Method refresh = GraphicManager.class.getDeclaredMethod("syncGanttViewRibbonState");
		refresh.setAccessible(true);

		assertDoesNotThrow(() -> refresh.invoke(manager),
			"a transient active frame without a project must not dereference its Gantt view");
		assertFalse(reportStyle.isEnabled(), "no document owns the report style command");
		assertEquals(Boolean.FALSE, reportStyle.getValue(Action.SELECTED_KEY),
			"no stale selected table style when the active frame has no project");
	}

	private static DocumentFrame allocateUninitializedDocumentFrame() throws Exception {
		var field = Unsafe.class.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		return (DocumentFrame) ((Unsafe) field.get(null)).allocateInstance(DocumentFrame.class);
	}
}
