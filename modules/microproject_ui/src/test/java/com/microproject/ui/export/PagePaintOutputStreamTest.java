/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.microproject.ui.util.SwingUiDispatcher;

class PagePaintOutputStreamTest {
    @Test
    void bytesProducedOnTheEdtReachTheDestinationInOrderOnlyAfterTheWorkerResumes() throws Exception {
        var sink = new ByteArrayOutputStream() {
            @Override public synchronized void write(int value) {
                assertFalse(SwingUtilities.isEventDispatchThread()); super.write(value);
            }
            @Override public synchronized void write(byte[] bytes, int offset, int length) {
                assertFalse(SwingUtilities.isEventDispatchThread()); super.write(bytes, offset, length);
            }
            @Override public void flush() {
                assertFalse(SwingUtilities.isEventDispatchThread());
            }
        };
        var stream = new PagePaintOutputStream(sink);
        stream.write('A');
        try (var paint = stream.beginPaint()) {
            SwingUiDispatcher.callAndWait(() -> {
                stream.write('B');
                stream.write(new byte[]{'x','C','D','x'}, 1, 2);
                stream.flush();
                assertEquals("A", sink.toString(StandardCharsets.UTF_8));
                return null;
            });
        }
        stream.write('E');
        stream.flush();
        assertEquals("ABCDE", sink.toString(StandardCharsets.UTF_8));
    }
}
