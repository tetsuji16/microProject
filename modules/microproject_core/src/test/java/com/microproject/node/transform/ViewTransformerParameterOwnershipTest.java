/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.node.transform;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ViewTransformerParameterOwnershipTest {
    @AfterEach void clearProvider() { TransformParameterDialogServices.setProvider(null); }

    @Test void aNestedProjectionReadsTheCommittedFilterWithoutAskingAgain() {
        ViewTransformer view = new ViewTransformer();
        view.setUserFilterId("Filter.IncompleteTasks");
        var previous = view.getUserFilter();
        assertNotNull(previous);
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            if (prompts.incrementAndGet() == 1) {
                assertSame(previous, view.getUserFilter());
                assertEquals("Filter.IncompleteTasks", view.getUserFilterId());
                assertSame(previous, view.getUserFilter());
            }
            answer(transform, 10L, 20L);
        });
        view.setUserFilterId("Filter.DateRange");
        var selected = view.getUserFilter();
        assertEquals(1, prompts.get());
        assertNotSame(previous, selected);
        assertEquals(10L, selected.getParameter("TransformParameter.StartDate"));
        assertEquals(20L, selected.getParameter("TransformParameter.FinishDate"));
        assertSame(selected, view.getUserFilter());
        assertEquals(1, prompts.get());
    }

    @Test void nestedEdtLoopReadsCommittedFilterAndDoesNotReenterThePrompt() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            ViewTransformer view = new ViewTransformer();
            view.setUserFilterId("Filter.IncompleteTasks");
            var previous = view.getUserFilter();
            var prompts = new AtomicInteger();
            var callbackFailure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            TransformParameterDialogServices.setProvider(() -> transform -> {
                if (prompts.incrementAndGet() == 1) {
                    var eventQueue = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue();
                    var modalLoop = eventQueue.createSecondaryLoop();
                    java.awt.EventQueue.invokeLater(() -> {
                        try {
                            assertSame(previous, view.getUserFilter());
                            assertEquals("Filter.IncompleteTasks", view.getUserFilterId());
                            assertSame(previous, view.getUserFilter());
                        } catch (Throwable failure) {
                            callbackFailure.set(failure);
                        } finally {
                            modalLoop.exit();
                        }
                    });
                    assertTrue(modalLoop.enter(), "the real AWT secondary event loop dispatched the nested read");
                }
                answer(transform, 10L, 20L);
            });
            view.setUserFilterId("Filter.DateRange");
            var selected = view.getUserFilter();
            assertNull(callbackFailure.get(), "nested event must see one coherent committed filter");
            assertEquals(1, prompts.get());
            assertEquals("Filter.DateRange", view.getUserFilterId());
            assertEquals(10L, selected.getParameter("TransformParameter.StartDate"));
            assertSame(selected, view.getUserFilter());
        });
    }

    @Test void repeatedSameSelectionWhilePendingDoesNotReopenThePrompt() {
        ViewTransformer view = new ViewTransformer();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            if (prompts.incrementAndGet() == 1) {
                view.setUserFilterId("Filter.DateRange");
                view.setUserFilterId("Filter.DateRange");
            }
            answer(transform, 10L, 20L);
        });
        view.setUserFilterId("Filter.DateRange");
        assertEquals(10L, view.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(1, prompts.get());
    }

    @Test void anotherViewMayAskAndKeepItsOwnDatesWhileTheFirstIsPending() {
        ViewTransformer a = new ViewTransformer(), b = new ViewTransformer();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            if (prompts.incrementAndGet() == 1) {
                b.setUserFilterId("Filter.DateRange");
                assertEquals(30L, b.getUserFilter().getParameter("TransformParameter.StartDate"));
                answer(transform, 10L, 20L);
            } else answer(transform, 30L, 40L);
        });
        a.setUserFilterId("Filter.DateRange");
        assertEquals(10L, a.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(30L, b.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(2, prompts.get());
    }

    @Test void aProjectionCopiedDuringTheSourcePromptKeepsItsCommittedIdAndFilter() {
        ViewTransformer source = new ViewTransformer(), copy = new ViewTransformer();
        source.setUserFilterId("Filter.IncompleteTasks");
        var old = source.getUserFilter();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            if (prompts.incrementAndGet() == 1) copy.showLike(source);
            answer(transform, 10L, 20L);
        });
        source.setUserFilterId("Filter.DateRange");
        var selected = source.getUserFilter();
        assertEquals(1, prompts.get());
        assertEquals("Filter.IncompleteTasks", copy.getUserFilterId());
        assertSame(old, copy.getUserFilter());
        assertNotSame(old, selected);
        assertEquals("Filter.DateRange", source.getUserFilterId());
    }

    @Test void anAdoptedProjectionWinsOverAnOlderPendingPrompt() {
        ViewTransformer target = new ViewTransformer(), source = new ViewTransformer();
        source.setUserFilterId("Filter.CompletedTasks");
        var adopted = source.getUserFilter();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            prompts.incrementAndGet();
            target.showLike(source);
            answer(transform, 10L, 20L);
        });
        target.setUserFilterId("Filter.DateRange");
        assertSame(adopted, target.getUserFilter());
        assertEquals("Filter.CompletedTasks", target.getUserFilterId());
        assertSame(adopted, target.getUserFilter());
        assertEquals(1, prompts.get());
    }

    @Test void aNewSelectionDuringThePromptOwnsTheResult() {
        ViewTransformer view = new ViewTransformer();
        view.setUserFilterId("Filter.IncompleteTasks");
        var previous = view.getUserFilter();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            prompts.incrementAndGet();
            view.setUserFilterId("Filter.CompletedTasks");
            answer(transform, 10L, 20L);
        });
        view.setUserFilterId("Filter.DateRange");
        var result = view.getUserFilter();
        assertEquals(1, prompts.get());
        assertEquals("Filter.CompletedTasks", view.getUserFilterId());
        assertNotSame(previous, result);
        assertNull(result.getParameters());
        assertSame(result, view.getUserFilter());
    }

    @Test void anExplicitReselectionCanAskAgainAndCancelKeepsThePriorValues() {
        ViewTransformer view = new ViewTransformer();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            int count = prompts.incrementAndGet();
            if (count == 1) answer(transform, 10L, 20L);
            if (count == 3) answer(transform, 30L, 40L);
            // Cancel returns without binding new parameter values.
        });
        view.setUserFilterId("Filter.DateRange");
        var first = view.getUserFilter();
        view.setUserFilterId("Filter.None");
        view.getUserFilter();
        view.setUserFilterId("Filter.DateRange");
        var second = view.getUserFilter();
        assertSame(first, second);
        assertEquals(10L, second.getParameter("TransformParameter.StartDate"));
        assertEquals(20L, second.getParameter("TransformParameter.FinishDate"));
        assertEquals(2, prompts.get());
        view.setUserFilterId("Filter.DateRange");
        var third = view.getUserFilter();
        assertNotSame(second, third);
        assertEquals(10L, second.getParameter("TransformParameter.StartDate"));
        assertEquals(30L, third.getParameter("TransformParameter.StartDate"));
        assertEquals(40L, third.getParameter("TransformParameter.FinishDate"));
        assertEquals(3, prompts.get());
    }

    @Test void sameIdReselectionDoesNotMutateProjectionAdoptedDuringThePrompt() {
        ViewTransformer source = new ViewTransformer(), copy = new ViewTransformer();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> draft -> {
            if (prompts.incrementAndGet() == 1) answer(draft, 10L, 20L);
            else {
                assertEquals(10L, draft.getParameter("TransformParameter.StartDate"));
                copy.showLike(source);
                answer(draft, 30L, 40L);
            }
        });
        source.setUserFilterId("Filter.DateRange");
        var previous = source.getUserFilter();
        source.setUserFilterId("Filter.DateRange");
        var next = source.getUserFilter();
        assertEquals(2, prompts.get());
        assertSame(previous, copy.getUserFilter());
        assertEquals("Filter.DateRange", copy.getUserFilterId());
        assertEquals(10L, copy.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(20L, copy.getUserFilter().getParameter("TransformParameter.FinishDate"));
        assertEquals(30L, next.getParameter("TransformParameter.StartDate"));
        assertEquals(40L, next.getParameter("TransformParameter.FinishDate"));
        assertNotSame(previous, next);
    }

    @Test void staleSameIdPromptCannotChangeAdoptedParametersOrTheNextDraft() {
        ViewTransformer source = new ViewTransformer(), target = new ViewTransformer();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> draft -> {
            switch (prompts.incrementAndGet()) {
                case 1 -> answer(draft, 10L, 20L);
                case 2 -> answer(draft, 30L, 40L);
                case 3 -> {
                    assertEquals(30L, draft.getParameter("TransformParameter.StartDate"));
                    target.showLike(source);
                    answer(draft, 90L, 99L); // stale, must never reach the adopted or next filter
                }
                case 4 -> {
                    assertEquals(10L, draft.getParameter("TransformParameter.StartDate"));
                    assertEquals(20L, draft.getParameter("TransformParameter.FinishDate"));
                    // no-bind cancel
                }
                default -> fail("unexpected prompt");
            }
        });
        source.setUserFilterId("Filter.DateRange");
        var adopted = source.getUserFilter();
        target.setUserFilterId("Filter.DateRange");
        var priorTarget = target.getUserFilter();
        target.setUserFilterId("Filter.DateRange");
        assertSame(adopted, target.getUserFilter());
        assertEquals(30L, priorTarget.getParameter("TransformParameter.StartDate"));
        assertEquals(10L, adopted.getParameter("TransformParameter.StartDate"));
        target.setUserFilterId("Filter.None");
        target.getUserFilter();
        target.setUserFilterId("Filter.DateRange");
        assertSame(adopted, target.getUserFilter());
        assertEquals(10L, target.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(4, prompts.get());
    }

    @Test void failureDoesNotPublishOrPoisonTheNextResolution() {
        ViewTransformer view = new ViewTransformer();
        view.setUserFilterId("Filter.IncompleteTasks");
        var previous = view.getUserFilter();
        AtomicInteger prompts = new AtomicInteger();
        TransformParameterDialogServices.setProvider(() -> transform -> {
            int count = prompts.incrementAndGet();
            if (count == 1) throw new IllegalStateException("fixture failure");
            if (count == 2) assertSame(previous, view.getUserFilter());
            answer(transform, 10L, 20L);
        });
        view.setUserFilterId("Filter.DateRange");
        assertThrows(IllegalStateException.class, view::getUserFilter);
        assertEquals(10L, view.getUserFilter().getParameter("TransformParameter.StartDate"));
        assertEquals(2, prompts.get());
    }

    private static void answer(CommonTransform transform, long start, long end) {
        for (TransformParameter parameter : transform.getParameters()) {
            parameter.setValue("TransformParameter.StartDate".equals(parameter.getId()) ? start : end);
            transform.setParameter(parameter);
        }
    }
}
