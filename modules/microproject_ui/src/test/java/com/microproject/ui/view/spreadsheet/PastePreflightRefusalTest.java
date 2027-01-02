/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import com.microproject.field.Field;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import org.junit.jupiter.api.Test;

class PastePreflightRefusalTest {
	@Test
	void unwrapOnlyModelReasonsAndNeverInternalExceptionText() {
		var reason = new FieldParseException(Messages.getString("Message.invalidDate"));
		assertSame(reason, PasteValuesCommand.localizedFieldRefusal(reason));
		assertSame(reason, PasteValuesCommand.localizedFieldRefusal(new RuntimeException(new IllegalStateException(reason))));
		assertNull(PasteValuesCommand.localizedFieldRefusal(new RuntimeException("internal class or stack trace")));
		assertNull(PasteValuesCommand.localizedFieldRefusal(new FieldParseException(new IllegalStateException("internal cause"))));
		assertNull(PasteValuesCommand.localizedFieldRefusal(new FieldParseException("  ")));
	}

	@Test
	void nestedFieldRefusalsFromMultipleCellsNotifyOnlyOnceAndNeverStartWriting() {
		var reason = new FieldParseException(Messages.getString("Message.invalidDate"));
		var second = new FieldParseException(Messages.getString("Message.actualFinishCannotBeCleared"));
		var notified = new ArrayList<Exception>();
		SheetCellAccess access = new SheetCellAccess() {
			public SheetCellResolver.Cell resolve(int row, int col) { return new SheetCellResolver.Cell(null, null, row, col, row, col); }
			public SheetCellResolver.Cell resolve(int row, Field field) { throw new AssertionError("unexpected lookup"); }
			public boolean isEditable(SheetCellResolver.Cell cell) { return true; }
			public Object getValue(SheetCellResolver.Cell cell) { return null; }
			public boolean setValueReportingErrors(SheetCellResolver.Cell cell, Object value) { throw new AssertionError("must not write"); }
			public boolean setFillValue(SheetCellResolver.Cell cell, Object owner, Object value) { throw new AssertionError("must not write"); }
			public void validate(SheetCellResolver.Cell cell, Object value) {
				throw new RuntimeException(new IllegalStateException(cell.viewColumn() == 1 ? reason : second));
			}
			public void setValue(SheetCellResolver.Cell cell, Object value) { throw new AssertionError("must not write"); }
			public boolean applyAllOrNothing(BooleanSupplier change) { throw new AssertionError("must not open an Undo transaction"); }
		};
		PasteValuesCommand.Host host = new PasteValuesCommand.Host() {
			public boolean applying(BooleanSupplier pass) { throw new AssertionError("must not write"); }
			public void refused(Exception reason) { notified.add(reason); }
		};
		assertFalse(PasteValuesCommand.pasteAt(access, host, new String[][]{{"first","second"}}, 0, 1));
		assertEquals(List.of(reason), notified);
	}
}
