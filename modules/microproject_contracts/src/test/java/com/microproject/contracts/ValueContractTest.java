// MIT License
// Copyright (c) 2026 microProject
package com.microproject.contracts;

import static org.assertj.core.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.schedule.ccpm.CriticalChainManagementFields;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult.Status;

class ValueContractTest {
	static GanttDrawing drawing(long id, double w, double h) {
		return new GanttDrawing(id, GanttDrawing.Kind.LINE, 27, GanttDrawing.AnchorSide.END,
				-2, 4, w, h, 7, 8, null);
	}

	@Test void drawingKeepsIdentityAndDoesNotMutateTheOriginal() {
		var original = drawing(1, 0, 0);
		var moved = original.withPosition(2, -3);
		assertThat(moved).isNotEqualTo(original);
		assertThat(moved.x()).isEqualTo(2);
		assertThat(moved.y()).isEqualTo(-3);
		assertThat(moved.id()).isEqualTo(1);
		assertThat(moved.anchorTaskUniqueId()).isEqualTo(27);
		assertThat(moved.anchorSide()).isEqualTo(GanttDrawing.AnchorSide.END);
		assertThat(moved.kind()).isEqualTo(GanttDrawing.Kind.LINE);
		assertThat(original.text()).isEmpty();
		assertThat(original).isEqualTo(drawing(1, 0, 0));
		assertThat(moved.withPosition(-2, 4)).isEqualTo(original).hasSameHashCodeAs(original);
		var formatted = moved.withFormat(10, 20, "test");
		assertThat(formatted.lineColor()).isEqualTo(10);
		assertThat(formatted.fillColor()).isEqualTo(20);
		assertThat(formatted.text()).isEqualTo("test");
		assertThat(formatted.withFormat(7, 8, "")).isEqualTo(moved);
	}

	@Test void drawingValueSemanticsAndDiagnosticIdentity() {
		var value = drawing(2, 4, 5);
		assertThat(value.equals(value)).isTrue();
		assertThat(value.equals(null)).isFalse();
		assertThat(value.equals("drawing")).isFalse();
		assertThat(value.withPosition(6, 7).width()).isEqualTo(4);
		assertThat(value.withFormat(9, 10, "label").height()).isEqualTo(5);
		assertThat(value.toString()).contains("LINE", "27", "END");
		// Individual collisions are legal. A constant hash degenerates every document index.
		assertThat(java.util.stream.LongStream.rangeClosed(1, 64)
				.mapToObj(id -> drawing(id, 4, 5)).mapToInt(Object::hashCode).distinct().count())
				.isGreaterThan(1);
	}

	@Test void invalidIdentityAndNegativeSizesAreRejected() {
		assertThatIllegalArgumentException().isThrownBy(() -> drawing(0, 1, 1));
		assertThatIllegalArgumentException().isThrownBy(() -> drawing(1, -1, 1));
		assertThatIllegalArgumentException().isThrownBy(() -> drawing(1, 1, -1));
	}

	@Test void commandSnapshotsCannotBeChangedByTheCaller() {
		var ids = new ArrayList<>(List.of(11L, 23L));
		var result = new TaskCommandResult(Status.CHANGED, null, null, ids, ids);
		ids.clear();
		assertThat(result.selectedTaskIds()).containsExactly(11L, 23L);
		assertThat(result.affectedTaskIds()).containsExactly(11L, 23L);
		assertThatThrownBy(() -> result.selectedTaskIds().clear()).isInstanceOf(UnsupportedOperationException.class);
		assertThat(result.commandId()).isEmpty();
		assertThat(result.reason()).isEmpty();
		assertThat(TaskCommandResult.of(Status.REJECTED))
				.isEqualTo(new TaskCommandResult(Status.REJECTED, null, null, null, null));
		assertThatIllegalArgumentException().isThrownBy(() -> TaskCommandResult.of(null));
	}

	@Test void optionalManagementColumnsDoNotChangeTheDefaultSheet() {
		assertThat(CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS)
				.containsExactly("Field.id", "Field.name", "Field.duration", "Field.finish", "Field.actualFinish");
		assertThat(CriticalChainManagementFields.OPTIONAL_FIELD_IDS).doesNotHaveDuplicates()
				.doesNotContainAnyElementsOf(CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS);
	}
}
