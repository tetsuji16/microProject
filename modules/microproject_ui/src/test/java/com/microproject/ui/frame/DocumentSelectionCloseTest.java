/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;

class DocumentSelectionCloseTest {
    @Test
    void finalFrameRemovalDoesNotLeaveCachedSelection() throws Exception {
        try (var fx = new HeadlessDocumentFixture("First")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var oldEvent = new DocumentSelectedEvent(this, fx.frame);
                assertSame(fx.frame, oldEvent.getCurrent());
                fx.manager.getFrameManager().removeFrame(fx.frame);
                assertNull(new DocumentSelectedEvent(this, null).getPrevious());
                assertSame(fx.frame, oldEvent.getCurrent());
            });
        }
    }

    @Test
    void workspaceRebuildDiscardsSelectionOfRetiredFrame() throws Exception {
        try (var fx = new HeadlessDocumentFixture("Only")) {
            HeadlessDocumentFixture.onEdt(() -> new DocumentSelectedEvent(this, fx.frame));
            fx.close();
            HeadlessDocumentFixture.onEdt(() ->
                assertNull(new DocumentSelectedEvent(this, null).getPrevious()));
        }
    }

    @Test
    void closingOtherManagerDoesNotClearStillSelectedFrame() throws Exception {
        try (var left = new HeadlessDocumentFixture("Left");
             var right = new HeadlessDocumentFixture("Right")) {
            HeadlessDocumentFixture.onEdt(() -> {
                var oldEvent = new DocumentSelectedEvent(this, right.frame);
                left.manager.getFrameManager().removeFrame(left.frame);
                assertSame(right.frame, new DocumentSelectedEvent(this, null).getPrevious());
                assertSame(right.frame, oldEvent.getCurrent());
            });
        }
    }
}
