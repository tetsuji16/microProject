/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

/** Keeps PDF bytes emitted by a page painter off the destination stream until the worker resumes. */
final class PagePaintOutputStream extends OutputStream {
    private final OutputStream destination;
    private ByteArrayOutputStream pending;

    PagePaintOutputStream(OutputStream destination) {
        this.destination = Objects.requireNonNull(destination);
    }

    interface PaintLease extends AutoCloseable { @Override void close() throws IOException; }

    PaintLease beginPaint() {
        if (pending != null) throw new IllegalStateException("Page paint already active");
        pending = new ByteArrayOutputStream();
        return this::finishPaint;
    }

    void finishPaint() throws IOException {
        if (pending == null) throw new IllegalStateException("No active page paint");
        var page = pending;
        pending = null;
        page.writeTo(destination);
    }

    private OutputStream current() { return pending == null ? destination : pending; }

    @Override public void write(int value) throws IOException { current().write(value); }
    @Override public void write(byte[] bytes, int offset, int length) throws IOException {
        current().write(bytes, offset, length);
    }
    @Override public void flush() throws IOException { current().flush(); }
    @Override public void close() throws IOException {
        if (pending != null) throw new IllegalStateException("Cannot close a PDF destination during page paint");
        destination.close();
    }
}
