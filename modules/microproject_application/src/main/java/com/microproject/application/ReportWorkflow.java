// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.application;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.function.Supplier;

/** Keeps the preview and its output together without depending on a particular report model. */
public final class ReportWorkflow<T> {
	private final ReportExportWorkflow.Writer<T> writer;
	private T current;

	public ReportWorkflow(ReportExportWorkflow.Writer<T> writer) {
		this.writer = writer;
	}

	public T generate(Supplier<T> generator) {
		return generate(generator, Function.identity());
	}

	/** A generator may return summary values alongside the model used for output. */
	public <R> R generate(Supplier<R> generator, Function<R, T> model) {
		R result = generator.get();
		current = model.apply(result);
		return result;
	}

	public void clear() {
		current = null;
	}

	/** Standard reports use the active preview after the chooser returns. */
	public void exportCurrent(String selectedFile) throws IOException {
		exportSnapshot(selectedFile, current);
	}

	/** Custom reports keep the preview captured before entering the chooser's nested event loop. */
	public void exportSnapshot(String selectedFile, T snapshot) throws IOException {
		if (selectedFile != null && snapshot != null)
			ReportExportWorkflow.exportCsv(Path.of(selectedFile), snapshot, writer);
	}
}
