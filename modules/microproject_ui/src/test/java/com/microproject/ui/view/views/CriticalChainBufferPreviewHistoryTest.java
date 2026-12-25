/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistoryService;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainBufferPreviewHistoryTest {
	@Test
	void tentativePreviewsNeverChangeCommittedObservationsOrRetractionAudit() throws Exception {
		Project project = newProject();
		try {
			var recorded = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
				CriticalChainBufferHistory::new);
			var first = new CriticalChainBufferHistory.Point(Instant.parse("2026-05-01T08:00:00Z"),
				"alice", "Alice", 25D, 20D, "GREEN", "original-plan");
			var retracted = new CriticalChainBufferHistory.Point(Instant.parse("2026-05-02T08:00:00Z"),
				"bob", "Bob", 40D, 22D, "GREEN", "original-plan");
			var second = new CriticalChainBufferHistory.Point(Instant.parse("2026-05-03T08:00:00Z"),
				"alice", "Alice", 50D, 55D, "AMBER", "original-plan");
			var audit = new CriticalChainBufferHistory.Retraction(retracted.observationId(),
				Instant.parse("2026-05-04T08:00:00Z"), "bob", "Bob", "duplicate observation");
			recorded.add(first);
			recorded.add(retracted);
			recorded.add(second);
			recorded.recordRetraction(audit);
			SwingUtilities.invokeAndWait(() -> {
				var preview = CriticalChainBufferChartPanel.createPreview(project);
				preview.setAnalysis(analysis(0.25D), true);
				assertEquals(3, preview.activeObservationCount(), "two committed points and one tentative point");
				assertEquals(List.of(first, second), recorded.points());
				preview.setAnalysis(analysis(0.66D), true);
				assertEquals(3, preview.activeObservationCount(), "a different candidate replaces the previous tentative point");
				preview.setAnalysis(null, false);
				assertEquals(0, preview.activeObservationCount(), "invalidated preview should be visibly empty");
				assertSame(recorded, project.findTransientDocumentState(CriticalChainBufferHistory.class));
				assertEquals(List.of(first, second), recorded.points());
				assertEquals(List.of(audit), recorded.retractions());
				preview.setAnalysis(analysis(0.75D), true);
				assertEquals(3, preview.activeObservationCount(), "a new Preview reads the unchanged recorded points again");
				assertEquals(List.of(first, second), recorded.points());
				assertEquals(List.of(audit), recorded.retractions());
			});
		} finally {
			project.dispose();
		}
	}

	@Test
	void newProjectPreviewDoesNotCreatePersistedHistoryButStatusStillRecords() throws Exception {
		Project project = newProject();
		try {
			SwingUtilities.invokeAndWait(() -> {
				var preview = CriticalChainBufferChartPanel.createPreview(project);
				preview.setAnalysis(analysis(0.1D), true);
				assertEquals(1, preview.activeObservationCount());
				assertNull(project.findTransientDocumentState(CriticalChainBufferHistory.class));
				preview.setAnalysis(null, false);
				assertNull(project.findTransientDocumentState(CriticalChainBufferHistory.class));
				var status = new CriticalChainBufferChartPanel(project);
				status.setAnalysis(analysis(0.1D), true);
				status.setAnalysis(analysis(0.1D), true);
				var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
				assertEquals(1, history.points().size(), "standalone status still records and deduplicates observations");
				assertEquals(10D, history.points().getFirst().consumptionPercent());
			});
		} finally {
			project.dispose();
		}
	}

	@Test
	void aTentativePointDoesNotHideTheOldestCommittedPointAtTheChartSessionLimit() throws Exception {
		Project project = newProject();
		try {
			var recorded = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
				CriticalChainBufferHistory::new);
			var base = Instant.parse("2026-05-01T08:00:00Z");
			for (int i = 0; i < 32; i++) {
				recorded.add(new CriticalChainBufferHistory.Point(base.plusSeconds(i),
					"alice", "Alice", i, 20D, "GREEN", "original-plan"));
			}
			var original = recorded.points();
			SwingUtilities.invokeAndWait(() -> {
				var preview = CriticalChainBufferChartPanel.createPreview(project);
				preview.setAnalysis(analysis(0.5D), true);
				assertEquals(33, preview.activeObservationCount(), "all committed points and the tentative point remain visible");
				assertEquals(original, recorded.points());
			});
		} finally {
			project.dispose();
		}
	}

	/** The same progress and consumption under another applied plan is a different observation (#3353). */
	@Test
	void anObservationBelongsToTheAppliedPlan() {
		Project project = newProject();
		try {
			var service = new CriticalChainService();
			var history = new CriticalChainBufferHistoryService();
			var buffer = analysis(0D).projectBuffer();
			assertEquals("", CriticalChainBufferChartPanel.currentPoint(project, buffer).baselineId(), "no applied plan");

			service.restoreBaseline(project, plan(4L, 0.5D));
			var underFirst = CriticalChainBufferChartPanel.currentPoint(project, buffer);
			assertTrue(history.record(project, underFirst).changed());
			assertFalse(history.record(project, CriticalChainBufferChartPanel.currentPoint(project, buffer)).changed(),
				"same plan");

			service.restoreBaseline(project, plan(2L, 0.25D));
			var underSecond = CriticalChainBufferChartPanel.currentPoint(project, buffer);
			assertNotEquals(underFirst.baselineId(), underSecond.baselineId());
			assertTrue(history.record(project, underSecond).changed(), "another plan");
			assertEquals(2, project.findTransientDocumentState(CriticalChainBufferHistory.class).points().size());
		} finally {
			project.dispose();
		}
	}

	private static CriticalChainService.Baseline plan(long bufferMillis, double fraction) {
		return new CriticalChainService.Baseline(100L, bufferMillis, fraction, List.of(1L), Map.of(), Map.of());
	}

	private static Project newProject() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("CCPM preview history", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static CriticalChainService.Analysis analysis(double consumedRatio) {
		long planned = 1000L, consumed = Math.round(planned * consumedRatio);
		var buffer = new CriticalChainService.Buffer(planned, consumed, planned - consumed, consumedRatio,
			CriticalChainService.BufferStatus.GREEN, CriticalChainService.BufferKind.PROJECT);
		return new CriticalChainService.Analysis(null, List.of(), planned, Map.of(), buffer, Map.of(), Map.of(), List.of());
	}
}
