/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import com.microproject.exchange.normalize.ExternalDuration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.mpxj.mspdi.DatatypeConverter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.model.task.TaskSplitIntervalSet;
import com.microproject.model.task.Task;
import com.microproject.model.costing.ExpenseType;
import com.microproject.field.CustomFields;
import com.microproject.field.CustomFieldsImpl;
import com.microproject.model.availability.Availability;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.BaselineAssignmentProfile;
import com.microproject.model.assignment.AssignmentLevelingSplitState;
import com.microproject.model.assignment.BaselineAssignmentProfile.Contour;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoJsonValues.*;
import static com.microproject.exchange.MpoBaselineProfilesJson.*;

/** Writes and reads the per-task, per-resource and per-assignment value sidecars that MSPDI cannot carry: splits, leveling options, text styles, marks and exact values (#2576, #3216). */
final class MpoTaskExtensionsJson {
	private static final ObjectMapper JSON = MpoFileImporter.JSON;
	private static final int MAX_RECORD_COUNT = MpoFileImporter.MAX_RECORD_COUNT;

	private MpoTaskExtensionsJson() {
	}

	static byte[] taskSplitsJson(Project project, String taskIdentities) throws IOException {
		try {
			JsonNode identities = MpoFileImporter.readTree(taskIdentities);
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			tools.jackson.databind.node.ArrayNode tasks = root.putArray("tasks");
			for (java.util.Iterator<?> it = MpoSidecarJson.writtenOutline(project); it.hasNext();) {
				Task task = (Task) it.next();
				NormalTask normalTask = task instanceof NormalTask normal ? normal : null;
				Task.LevelingManualDateState manualDates = task.getLevelingManualDateState();
				if ((normalTask == null || normalTask.getTaskSplitIntervals().isEmpty()) && manualDates == null) continue;
				JsonNode serializedUid = identities.path(String.valueOf(task.getUniqueId()));
				if (!serializedUid.canConvertToLong()) throw new IOException("Missing serialized task identity for task split");
				ObjectNode taskNode = tasks.addObject();
				taskNode.put("taskUid", serializedUid.longValue());
				tools.jackson.databind.node.ArrayNode intervals = taskNode.putArray("intervals");
				for (TaskSplitInterval interval : normalTask == null ? java.util.List.<TaskSplitInterval>of() : normalTask.getTaskSplitIntervals()) {
					ObjectNode intervalNode = intervals.addObject();
					intervalNode.put("startOffset", interval.startOffset());
					intervalNode.put("endOffset", interval.endOffset());
				}
				writeTaskSplitIntervals(taskNode.putArray("manualIntervals"), normalTask == null ? java.util.List.of() : normalTask.getManualTaskSplitIntervals());
				writeTaskSplitIntervals(taskNode.putArray("levelingIntervals"), normalTask == null ? java.util.List.of() : normalTask.getLevelingTaskSplitIntervals());
				writeTaskSplitIntervals(taskNode.putArray("importedIntervals"), normalTask == null ? java.util.List.of() : normalTask.getImportedTaskSplitIntervals());
				if (manualDates != null) {
					ObjectNode dates = taskNode.putObject("manualLevelingDates");
					dates.put("originalStart", manualDates.originalStart());
					dates.put("originalFinish", manualDates.originalFinish());
					dates.put("generatedStart", manualDates.generatedStart());
					dates.put("generatedFinish", manualDates.generatedFinish());
				}
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo task splits", exception);
		}
	}

	static byte[] taskLevelingOptionsJson(Project project, String taskIdentities) throws IOException {
		return perTaskOptionsJson(project, taskIdentities, "leveling options", "leveling options",
			// The current core model cannot encode MSPDI recurrence. Preserve an
			// imported recurring task's effective No/Yes values even when they equal
			// that source task's recurrence-sensitive defaults.
			task -> MpoExternalPredecessors.isOrphan(project, task)
				|| !task.isRecurringTask() && task.isLevelingCanSplit() && task.isLevelAssignments()
				&& !task.isIgnoreWarnings(),
			(task, node) -> {
				node.put("levelingCanSplit", task.isLevelingCanSplit());
				node.put("levelAssignments", task.isLevelAssignments());
				node.put("ignoreWarnings", task.isIgnoreWarnings());
			});
	}

	static void restoreTaskLevelingOptions(Project project, byte[] bytes) throws IOException {
		restorePerTaskOptions(project, bytes, "Invalid mpo task leveling options",
			"MPO contains too many task leveling options", "Duplicate MPO task leveling option identity",
			"MPO task leveling options reference an unknown task", node -> {
				JsonNode canSplit = node.get("levelingCanSplit");
				JsonNode levelAssignments = node.get("levelAssignments");
				if (canSplit == null || !canSplit.isBoolean() || levelAssignments == null || !levelAssignments.isBoolean())
					throw new IOException("Invalid MPO task leveling option values");
				JsonNode ignoreWarnings = node.get("ignoreWarnings");
				// Absent in files written before the Ignore Warnings field existed.
				if (ignoreWarnings != null && !ignoreWarnings.isBoolean())
					throw new IOException("Invalid MPO task leveling option values");
				return task -> {
					task.setIgnoreWarnings(ignoreWarnings != null && ignoreWarnings.booleanValue());
					task.setLevelingCanSplit(canSplit.booleanValue());
					task.setLevelAssignments(levelAssignments.booleanValue());
				};
			});
	}

	static boolean hasDefaultTextStyle(Task task) {
		return task.getFontFamily() == null && task.getFontSize() == 0 && task.getFontColor() == null
			&& !task.isFontBold() && !task.isFontItalic() && !task.isFontStrikethrough()
			&& !task.isFontUnderline() && task.getFontBackground() == null && !task.isDisplayOnTimeline();
	}

	static byte[] taskTextStylesJson(Project project, String taskIdentities) throws IOException {
		return perTaskOptionsJson(project, taskIdentities, "text style", "text styles",
			MpoTaskExtensionsJson::hasDefaultTextStyle,
			(task, node) -> {
				if (task.getFontFamily() != null) node.put("fontFamily", task.getFontFamily());
				node.put("fontSize", task.getFontSize());
				if (task.getFontColor() != null) node.put("fontColor", task.getFontColor().intValue());
				node.put("bold", task.isFontBold());
				node.put("italic", task.isFontItalic());
				node.put("strikethrough", task.isFontStrikethrough());
				// Absent keys mean the default, so files without underline/background stay byte-identical.
				if (task.isFontUnderline()) node.put("underline", true);
				if (task.isDisplayOnTimeline()) node.put("displayOnTimeline", true);
				if (task.getFontBackground() != null) node.put("fillColor", task.getFontBackground().intValue());
			});
	}

	static void restoreTaskTextStyles(Project project, byte[] bytes) throws IOException {
		restorePerTaskOptions(project, bytes, "Invalid mpo task text styles", "MPO contains too many task text styles",
			"Duplicate MPO task text style identity", "MPO task text styles reference an unknown task", node -> {
				JsonNode family = node.get("fontFamily");
				JsonNode size = node.get("fontSize");
				JsonNode color = node.get("fontColor");
				JsonNode bold = node.get("bold");
				JsonNode italic = node.get("italic");
				JsonNode strikethrough = node.get("strikethrough");
				JsonNode underline = node.get("underline");
				JsonNode fillColor = node.get("fillColor");
				JsonNode onTimeline = node.get("displayOnTimeline");
				// Task.setFontSize accepts 0 (inherit) through 72 points; a larger stored value
				// is corrupted data, not a size to clamp silently.
				if ((family != null && !family.isTextual()) || size == null || !size.isIntegralNumber()
						|| !size.canConvertToInt() || size.intValue() < 0 || size.intValue() > 72
						|| (color != null && (!color.isIntegralNumber() || !color.canConvertToInt()
							|| color.intValue() < 0 || color.intValue() > 0xFFFFFF))
						|| bold == null || !bold.isBoolean() || italic == null || !italic.isBoolean()
						|| strikethrough == null || !strikethrough.isBoolean()
						|| (underline != null && !underline.isBoolean())
						|| (onTimeline != null && !onTimeline.isBoolean())
						|| (fillColor != null && (!fillColor.isIntegralNumber() || !fillColor.canConvertToInt()
							|| fillColor.intValue() < 0 || fillColor.intValue() > 0xFFFFFF)))
					throw new IOException("Invalid MPO task text style values");
				return task -> {
					task.setFontFamily(family == null ? null : family.textValue());
					task.setFontSize(size.intValue());
					task.setFontColor(color == null ? null : Integer.valueOf(color.intValue()));
					task.setFontBold(bold.booleanValue());
					task.setFontItalic(italic.booleanValue());
					task.setFontStrikethrough(strikethrough.booleanValue());
					task.setFontUnderline(underline != null && underline.booleanValue());
					task.setDisplayOnTimeline(onTimeline != null && onTimeline.booleanValue());
					task.setFontBackground(fillColor == null ? null : Integer.valueOf(fillColor.intValue()));
				};
			});
	}

	static byte[] taskMarkedJson(Project project, String taskIdentities) throws IOException {
		boolean hasMarkedTask = false;
		for (java.util.Iterator<?> iterator = MpoSidecarJson.writtenOutline(project); iterator.hasNext();) {
			if (((Task) iterator.next()).isMarked()) {
				hasMarkedTask = true;
				break;
			}
		}
		if (!hasMarkedTask) return null;
		return perTaskOptionsJson(project, taskIdentities, "marked task", "marked tasks", task -> !task.isMarked(),
			(task, node) -> node.put("marked", true));
	}

	/** MSPDI rounds custom numbers to two decimals and custom durations to whole seconds. */
	private static final double NUMBER_PROJECTION_TOLERANCE = 0.005D;

	private static final long DURATION_PROJECTION_TOLERANCE = 500L;

	/**
	 * Exact task values that MSPDI cannot carry (issue #2388): the task's own
	 * expense type (NONE means inherited) and the full-precision custom costs, numbers
	 * and durations.  Only non-default values are listed.
	 */
	static byte[] taskExactValuesJson(Project project, String taskIdentities) throws IOException {
		boolean any = false;
		for (java.util.Iterator<?> iterator = MpoSidecarJson.writtenOutline(project); iterator.hasNext() && !any;)
			any = !isDefaultExactValues((Task) iterator.next());
		if (!any) return null;
		return perTaskOptionsJson(project, taskIdentities, "exact task values", "exact task values",
			MpoTaskExtensionsJson::isDefaultExactValues, (task, node) -> {
				ExpenseType.Kind expense = task.getExpenseKind();
				if (expense != ExpenseType.Kind.NONE) node.put("expenseType", expense.code());
				writeExactCustomValues(node, task);
			});
	}

	private static void writeExactCustomValues(ObjectNode node, CustomFields fields) {
		ObjectNode costs = null;
		for (int i = 0; i < CustomFieldsImpl.NUM_COST; i++) {
			double value = fields.getCustomCost(i);
			if (!needsExactCost(value)) continue;
			if (costs == null) costs = node.putObject("costs");
			costs.put(Integer.toString(i), value);
		}
		ObjectNode numbers = null;
		for (int i = 0; i < CustomFieldsImpl.NUM_NUMBER; i++) {
			double value = fields.getCustomNumber(i);
			if (value == 0.0D || !Double.isFinite(value)) continue;
			if (numbers == null) numbers = node.putObject("numbers");
			numbers.put(Integer.toString(i), value);
		}
		ObjectNode durations = null;
		for (int i = 0; i < CustomFieldsImpl.NUM_DURATION; i++) {
			long value = fields.getCustomDuration(i);
			if (value == 0L) continue;
			if (durations == null) durations = node.putObject("durations");
			durations.put(Integer.toString(i), value);
		}
	}

	private static boolean hasExactCustomValues(CustomFields fields) {
		for (int i = 0; i < CustomFieldsImpl.NUM_COST; i++) if (needsExactCost(fields.getCustomCost(i))) return true;
		for (int i = 0; i < CustomFieldsImpl.NUM_NUMBER; i++) if (fields.getCustomNumber(i) != 0.0D) return true;
		for (int i = 0; i < CustomFieldsImpl.NUM_DURATION; i++) if (fields.getCustomDuration(i) != 0L) return true;
		return false;
	}

	/**
	 * Validates the custom values of one record and returns the mutation that applies them.  A value is
	 * replaced only while content.xml still holds its rounded form.
	 */
	private static java.util.function.Consumer<CustomFields> readExactCustomValues(JsonNode node) throws IOException {
		double[] costs = new double[CustomFieldsImpl.NUM_COST];
		readIndexed(node.get("costs"), costs.length, (index, value) -> {
			if (!value.isNumber() || !Double.isFinite(value.doubleValue() * 100.0D))
				throw new IOException("Invalid MPO custom cost");
			costs[index] = value.doubleValue();
		});
		double[] numbers = new double[CustomFieldsImpl.NUM_NUMBER];
		boolean[] hasNumber = new boolean[CustomFieldsImpl.NUM_NUMBER];
		long[] durations = new long[CustomFieldsImpl.NUM_DURATION];
		boolean[] hasDuration = new boolean[CustomFieldsImpl.NUM_DURATION];
		readIndexed(node.get("numbers"), CustomFieldsImpl.NUM_NUMBER, (index, value) -> {
			if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
				throw new IOException("Invalid MPO custom number");
			numbers[index] = value.doubleValue();
			hasNumber[index] = true;
		});
		readIndexed(node.get("durations"), CustomFieldsImpl.NUM_DURATION, (index, value) -> {
			if (!value.isIntegralNumber() || !value.canConvertToLong())
				throw new IOException("Invalid MPO custom duration");
			durations[index] = value.longValue();
			hasDuration[index] = true;
		});
		return fields -> {
			for (int i = 0; i < costs.length; i++) {
				if (costs[i] != 0.0D && fields.getCustomCost(i) == projectedCost(costs[i]))
					fields.setCustomCost(i, costs[i]);
			}
			for (int i = 0; i < numbers.length; i++) {
				if (hasNumber[i] && Math.abs(fields.getCustomNumber(i) - numbers[i])
						<= NUMBER_PROJECTION_TOLERANCE + Math.ulp(Math.max(1.0D, Math.abs(numbers[i]))) * 8)
					fields.setCustomNumber(i, numbers[i]);
			}
			for (int i = 0; i < durations.length; i++) {
				if (hasDuration[i] && Math.abs(com.microproject.datatype.Duration.millis(fields.getCustomDuration(i))
						- com.microproject.datatype.Duration.millis(durations[i])) <= DURATION_PROJECTION_TOLERANCE)
					fields.setCustomDuration(i, durations[i]);
			}
		};
	}

	// The MSPDI snapshot stores custom costs as cents, rounded to two fractional
	// digits. Compare with the actual codec rather than guessing at tie rounding.
	private static double projectedCost(double cost) {
		return DatatypeConverter.parseCustomFieldCurrency(DatatypeConverter.printCustomFieldCurrency(cost)).doubleValue();
	}

	private static boolean needsExactCost(double cost) {
		return cost != 0.0D && Double.isFinite(cost * 100.0D) && cost != projectedCost(cost);
	}

	private static boolean isDefaultExactValues(Task task) {
		if (task.getExpenseKind() != ExpenseType.Kind.NONE) return false;
		return !hasExactCustomValues(task);
	}

	/**
	 * Applies the exact values over the MSPDI snapshot.  A custom value is
	 * replaced only while content.xml still holds its rounded form, so an edit
	 * written by a program that kept this entry without reading it wins.
	 */
	static void restoreTaskExactValues(Project project, byte[] bytes) throws IOException {
		Project.DirtyState dirtyState = project.captureDirtyState();
		try {
			restorePerTaskOptions(project, bytes, "Invalid MPO exact task values", "MPO contains too many exact task values",
				"Duplicate MPO exact task value identity", "MPO exact task values reference an unknown task", node -> {
					JsonNode expense = node.get("expenseType");
					ExpenseType.Kind expenseKind;
					try {
						expenseKind = expense == null ? ExpenseType.Kind.NONE : ExpenseType.Kind.fromCode(
							expense.isInt() ? expense.intValue() : Integer.MIN_VALUE);
					} catch (IllegalArgumentException invalid) {
						throw new IOException("Invalid MPO task expense type", invalid);
					}
					java.util.function.Consumer<CustomFields> custom = readExactCustomValues(node);
					return task -> {
						boolean wasDirty = task.isDirty();
						task.setExpenseKind(expenseKind);
						custom.accept(task);
						if (!wasDirty) task.setDirty(false);
					};
				});
		} finally {
			project.restoreDirtyState(dirtyState);
		}
	}

	/** MSPDI writes maximum units as a percentage with two decimals. */
	private static final double UNITS_PROJECTION_TOLERANCE = 0.00005D;

	private static final int MAX_AVAILABILITY_ROWS = 10_000;

	/**
	 * Exact resource values that MSPDI rounds (issue #3216): custom costs, numbers, durations and the
	 * maximum units of each availability row.  Returns null when there is nothing to keep.
	 */
	static byte[] resourceExactValuesJson(Project project, java.util.Map<Long, Long> serializedResourceIds)
			throws IOException {
		ObjectNode root = JSON.createObjectNode();
		root.put("version", 1);
		var resources = root.putArray("resources");
		for (Object value : project.getResourcePool().getResourceList()) {
			ResourceImpl resource = (ResourceImpl) value;
			if (resource.isDefault()) continue;
			ObjectNode node = JSON.createObjectNode();
			writeExactCustomValues(node, resource.getCustomFields());
			writeExactMaximumUnits(node, resource);
			// MSPDI has no element for the RBS code, and writes the external ID only as the resource UID.
			if (resource.getRbsCode() != null && !resource.getRbsCode().isEmpty()) node.put("rbsCode", resource.getRbsCode());
			if (resource.getExternalId() > 0L) node.put("externalId", resource.getExternalId());
			// MSPDI has no type for these kinds, which content.xml holds as work resources.
			for (ResourceType.Kind kind : EXTENSION_KINDS)
				if (resource.hasResourceType(kind)) node.put("kind", kind.name());
			if (node.isEmpty()) continue;
			Long serializedId = serializedResourceIds.get(Long.valueOf(resource.getUniqueId()));
			if (serializedId == null) throw new IOException("Missing serialized resource identity for exact values");
			node.put("resourceUid", serializedId.longValue());
			resources.add(node);
		}
		return resources.isEmpty() ? null : MpoFileImporter.jsonBytes(root);
	}

	/** The kinds that content.xml cannot name (#1820). */
	private static final java.util.List<ResourceType.Kind> EXTENSION_KINDS = java.util.List.of(
		ResourceType.Kind.MACHINE, ResourceType.Kind.LOCATION, ResourceType.Kind.OTHER);

	/**
	 * The saved kinds by resource UID. The import needs them before it reads rates and assignments, whose
	 * units depend on the kind. A kind of a later version is left out, so its resource opens as work.
	 */
	static java.util.Map<Long, ResourceType.Kind> resourceKinds(byte[] bytes) throws IOException {
		java.util.Map<Long, ResourceType.Kind> kinds = new java.util.HashMap<>();
		if (bytes == null) return kinds;
		for (JsonNode node : MpoFileImporter.readTree(bytes).path("resources")) {
			JsonNode saved = node.get("kind");
			if (saved == null) continue;
			if (!saved.isTextual()) throw new IOException("Invalid MPO resource kind");
			for (ResourceType.Kind kind : EXTENSION_KINDS)
				if (kind.name().equals(saved.textValue()))
					kinds.put(Long.valueOf(integralLong(node.path("resourceUid"), "resourceUid")), kind);
		}
		return kinds;
	}

	private static void writeExactMaximumUnits(ObjectNode node, ResourceImpl resource) throws IOException {
		ObjectNode units = null;
		int row = 0;
		for (Object value : resource.getAvailabilityTable().getList()) {
			double maximum = ((Availability) value).getMaximumUnits();
			// Whole hundredths of a percent survive MSPDI as they are.
			if (Double.isFinite(maximum) && Double.compare(maximum, Math.rint(maximum * 10_000.0D) / 10_000.0D) != 0) {
				if (row >= MAX_AVAILABILITY_ROWS)
					throw new IOException("Resource " + resource.getName() + " requires exact maximum units at row " + (row + 1)
						+ "; the MPO exact resource-values sidecar supports only the first " + MAX_AVAILABILITY_ROWS
						+ " availability rows");
				if (units == null) units = node.putObject("maximumUnits");
				units.put(Integer.toString(row), maximum);
			}
			row++;
		}
	}

	/**
	 * Applies the exact values over the MSPDI snapshot, under the rule of the task entry.  An older
	 * application keeps this entry without reading it, so a resource it has since deleted is skipped.
	 */
	static void restoreResourceExactValues(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode records = root.path("resources");
		if (requiredInt(root, "version") != 1 || !records.isArray() || records.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid MPO exact resource values");
		java.util.Map<Long, ResourceImpl> resources = new java.util.HashMap<>();
		for (Object value : project.getResourcePool().getResourceList()) {
			ResourceImpl resource = (ResourceImpl) value;
			if (!resource.isDefault()) resources.put(Long.valueOf(resource.getUniqueId()), resource);
		}
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		Project.DirtyState dirtyState = project.captureDirtyState();
		try {
			for (JsonNode node : records) {
				Long id = Long.valueOf(integralLong(node.path("resourceUid"), "resourceUid"));
				if (!seen.add(id)) throw new IOException("Duplicate MPO exact resource value identity");
				java.util.function.Consumer<CustomFields> custom = readExactCustomValues(node);
				java.util.Map<Integer, Double> units = new java.util.HashMap<>();
				readIndexed(node.get("maximumUnits"), MAX_AVAILABILITY_ROWS, (index, value) -> {
					if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
						throw new IOException("Invalid MPO resource maximum units");
					units.put(Integer.valueOf(index), Double.valueOf(value.doubleValue()));
				});
				JsonNode rbsCode = node.get("rbsCode");
				JsonNode externalId = node.get("externalId");
				if (rbsCode != null && !rbsCode.isTextual()
						|| externalId != null && (!externalId.isIntegralNumber() || !externalId.canConvertToLong()))
					throw new IOException("Invalid MPO resource identity values");
				ResourceImpl resource = resources.get(id);
				if (resource == null) continue;
				boolean wasDirty = resource.isDirty();
				custom.accept(resource.getCustomFields());
				if (rbsCode != null) resource.setRbsCode(rbsCode.textValue());
				if (externalId != null) resource.setExternalId(externalId.longValue());
				int row = 0;
				for (Object value : resource.getAvailabilityTable().getList()) {
					Availability availability = (Availability) value;
					Double exact = units.get(Integer.valueOf(row++));
					if (exact != null && Math.abs(availability.getMaximumUnits() - exact.doubleValue())
							<= UNITS_PROJECTION_TOLERANCE + Math.ulp(Math.max(1.0D, Math.abs(exact.doubleValue()))) * 8)
						availability.setMaximumUnits(exact.doubleValue());
				}
				if (!wasDirty) resource.setDirty(false);
			}
		} finally {
			project.restoreDirtyState(dirtyState);
		}
	}

	private interface IndexedValueReader {
		void read(int index, JsonNode value) throws IOException;
	}

	private static void readIndexed(JsonNode values, int limit, IndexedValueReader reader) throws IOException {
		if (values == null) return;
		if (!values.isObject() || values.size() > limit) throw new IOException("Invalid MPO exact task values");
		for (java.util.Map.Entry<String, JsonNode> entry : values.properties()) {
			int index;
			try {
				index = Integer.parseInt(entry.getKey());
			} catch (NumberFormatException invalid) {
				throw new IOException("Invalid MPO custom field index", invalid);
			}
			if (index < 0 || index >= limit || !entry.getKey().equals(Integer.toString(index)))
				throw new IOException("Invalid MPO custom field index");
			reader.read(index, entry.getValue());
		}
	}

	static void restoreTaskMarked(Project project, byte[] bytes) throws IOException {
		Project.DirtyState dirtyState = project.captureDirtyState();
		try {
			restorePerTaskOptions(project, bytes, "Invalid MPO marked tasks", "MPO contains too many marked tasks",
			"Duplicate MPO marked task identity", "MPO marked tasks reference an unknown task", node -> {
				JsonNode marked = node.get("marked");
				if (marked == null || !marked.isBoolean() || !marked.booleanValue())
					throw new IOException("Invalid MPO marked task value");
				return task -> {
					boolean wasDirty = task.isDirty();
					task.setMarked(true);
					if (!wasDirty) task.setDirty(false);
				};
			});
		} finally {
			project.restoreDirtyState(dirtyState);
		}
	}

	/** Validates one per-task record and returns the mutation to apply once its task is found. */
	@FunctionalInterface
	private interface TaskOptionReader {
		java.util.function.Consumer<Task> read(JsonNode node) throws IOException;
	}

	/**
	* Shared frame of the per-task option entries: version 1 plus a "tasks" array of {taskUid, fields},
	* listing only tasks whose options are not the defaults ({@code isDefault}).
	*/
	static byte[] perTaskOptionsJson(Project project, String taskIdentities, String identityLabel,
		String serializeLabel, java.util.function.Predicate<Task> isDefault,
		java.util.function.BiConsumer<Task, ObjectNode> fields) throws IOException {
		try {
			JsonNode identities = MpoFileImporter.readTree(taskIdentities);
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 1);
			var tasks = root.putArray("tasks");
			for (java.util.Iterator<?> iterator = MpoSidecarJson.writtenOutline(project); iterator.hasNext();) {
				Task task = (Task) iterator.next();
				if (isDefault.test(task)) continue;
				JsonNode serializedUid = identities.path(String.valueOf(task.getUniqueId()));
				if (!serializedUid.canConvertToLong())
					throw new IOException("Missing serialized task identity for " + identityLabel);
				ObjectNode node = tasks.addObject();
				node.put("taskUid", serializedUid.longValue());
				fields.accept(task, node);
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo task " + serializeLabel, exception);
		}
	}

	static void restorePerTaskOptions(Project project, byte[] bytes, String invalidMessage,
		String tooManyMessage, String duplicateMessage, String unknownTaskMessage, TaskOptionReader reader)
		throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode tasks = root.path("tasks");
		if (requiredInt(root, "version") != 1 || !tasks.isArray()) throw new IOException(invalidMessage);
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		int count = 0;
		java.util.Map<Long, Task> byUniqueId = MpoSidecarJson.tasksByUniqueId(project);
		for (JsonNode node : tasks) {
			if (++count > MAX_RECORD_COUNT) throw new IOException(tooManyMessage);
			long serializedId = integralLong(node.path("taskUid"), "taskUid");
			if (!seen.add(Long.valueOf(serializedId))) throw new IOException(duplicateMessage);
			java.util.function.Consumer<Task> apply = reader.read(node);
			Task task = byUniqueId.get(Long.valueOf(serializedId));
			if (task == null) throw new IOException(unknownTaskMessage);
			apply.accept(task);
		}
	}

	/** Older MPO snapshots predate these task flags; use the documented Yes defaults. */
	static void resetLegacyTaskLevelingDefaults(Project project) {
		for (java.util.Iterator<?> iterator = MpoSidecarJson.writtenOutline(project); iterator.hasNext();) {
			Task task = (Task) iterator.next();
			task.setLevelingCanSplit(!task.isRecurringTask());
			task.setLevelAssignments(true);
			task.setIgnoreWarnings(false);
		}
	}

	static void restoreTaskSplits(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode tasks = root.path("tasks");
		if (requiredInt(root, "version") != 1 || !tasks.isArray()) throw new IOException("Invalid mpo task split data");
		int intervalCount = 0;
		java.util.Map<Long, Task> byUniqueId = MpoSidecarJson.tasksByUniqueId(project);
		for (JsonNode taskNode : tasks) {
			JsonNode uidNode = taskNode.path("taskUid");
			JsonNode intervalsNode = taskNode.path("intervals");
			long serializedId = integralLong(uidNode, "taskUid");
			if (!intervalsNode.isArray()) throw new IOException("Invalid mpo task split record");
			Task task = byUniqueId.get(Long.valueOf(serializedId));
			if (task == null) throw new IOException("MPO task split references an unknown task");
			NormalTask normalTask = task instanceof NormalTask normal ? normal : null;
			if (normalTask == null && !intervalsNode.isEmpty()) throw new IOException("MPO task split references a non-normal task");
			java.util.ArrayList<TaskSplitInterval> intervals = new java.util.ArrayList<>();
			long previousEnd = Long.MIN_VALUE;
			for (JsonNode intervalNode : intervalsNode) {
				if (++intervalCount > MAX_RECORD_COUNT) throw new IOException("MPO contains too many task split intervals");
				JsonNode startNode = intervalNode.path("startOffset");
				JsonNode endNode = intervalNode.path("endOffset");
				TaskSplitInterval interval;
				try {
					interval = new TaskSplitInterval(integralLong(startNode, "startOffset"),
						integralLong(endNode, "endOffset"));
				} catch (IllegalArgumentException exception) {
					throw new IOException("Invalid mpo task split interval", exception);
				} catch (ArithmeticException exception) {
					throw new IOException("Invalid mpo task split interval", exception);
				}
				if (interval.startOffset() < previousEnd) throw new IOException("MPO task split intervals overlap or are unsorted");
				previousEnd = interval.endOffset();
				intervals.add(interval);
			}
			java.util.ArrayList<TaskSplitInterval> manualIntervals = new java.util.ArrayList<>();
			java.util.ArrayList<TaskSplitInterval> levelingIntervals = new java.util.ArrayList<>();
			java.util.ArrayList<TaskSplitInterval> importedIntervals = new java.util.ArrayList<>();
			JsonNode manualNodes = taskNode.get("manualIntervals");
			JsonNode levelingNodes = taskNode.get("levelingIntervals");
			JsonNode importedNodes = taskNode.get("importedIntervals");
			if (normalTask == null) {
				if ((manualNodes != null && !manualNodes.isArray()) || (levelingNodes != null && !levelingNodes.isArray())
						|| (importedNodes != null && !importedNodes.isArray()))
					throw new IOException("Invalid MPO task split provenance");
			} else if (manualNodes == null && levelingNodes == null && importedNodes == null) {
				manualIntervals.addAll(intervals);
			} else {
				if (manualNodes != null) readTaskSplitIntervals(manualNodes, manualIntervals, "manualIntervals");
				if (levelingNodes != null) readTaskSplitIntervals(levelingNodes, levelingIntervals, "levelingIntervals");
				if (importedNodes != null) readTaskSplitIntervals(importedNodes, importedIntervals, "importedIntervals");
				if (!TaskSplitIntervalSet.of(manualIntervals, levelingIntervals, importedIntervals).intervals().equals(intervals))
					throw new IOException("MPO task split provenance does not match task split intervals");
			}
			if (normalTask != null) normalTask.restoreTaskSplitProvenance(manualIntervals, levelingIntervals, importedIntervals);
			JsonNode dates = taskNode.get("manualLevelingDates");
			if (dates != null) {
				long originalStart = integralLong(dates.path("originalStart"), "originalStart");
				long originalFinish = integralLong(dates.path("originalFinish"), "originalFinish");
				long generatedStart = integralLong(dates.path("generatedStart"), "generatedStart");
				long generatedFinish = integralLong(dates.path("generatedFinish"), "generatedFinish");
				if (originalStart <= 0L || originalFinish < originalStart || generatedStart <= 0L || generatedFinish < generatedStart)
					throw new IOException("Invalid MPO manual leveling date provenance");
				task.setLevelingManualDateState(new Task.LevelingManualDateState(originalStart, originalFinish,
					generatedStart, generatedFinish));
			}
		}
	}

	static void writeTaskSplitIntervals(tools.jackson.databind.node.ArrayNode nodes,
		java.util.List<TaskSplitInterval> intervals) {
		for (TaskSplitInterval interval : intervals) {
			ObjectNode intervalNode = nodes.addObject();
			intervalNode.put("startOffset", interval.startOffset());
			intervalNode.put("endOffset", interval.endOffset());
		}
	}

	static void readTaskSplitIntervals(JsonNode nodes, java.util.List<TaskSplitInterval> target,
		String fieldName) throws IOException {
		if (nodes == null || !nodes.isArray()) throw new IOException("Invalid MPO " + fieldName);
		long previousEnd = Long.MIN_VALUE;
		for (JsonNode node : nodes) {
			TaskSplitInterval interval;
			try {
				interval = new TaskSplitInterval(integralLong(node.path("startOffset"), "startOffset"),
					integralLong(node.path("endOffset"), "endOffset"));
			} catch (IllegalArgumentException | ArithmeticException exception) {
				throw new IOException("Invalid MPO " + fieldName, exception);
			}
			if (interval.startOffset() < previousEnd) throw new IOException("MPO " + fieldName + " overlap or unsorted");
			previousEnd = interval.endOffset();
			target.add(interval);
		}
	}

	static byte[] assignmentLevelingSplitsJson(Project project,
		java.util.Map<Assignment, Integer> serializedAssignmentUids) throws IOException {
		try {
			ObjectNode root = JSON.createObjectNode();
			root.put("version", 2);
			var assignments = root.putArray("assignments");
			for (java.util.Iterator<?> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext();) {
				Task task = (Task) tasks.next();
				if (!(task instanceof NormalTask normalTask)) continue;
				for (Object value : normalTask.getAssignments()) {
					Assignment assignment = (Assignment) value;
					AssignmentLevelingSplitState state = assignment.getLevelingSplitState();
					if (state == null) continue;
					checkLevelingDurations(state.beforeDuration(), state.generatedDuration());
					Integer uid = serializedAssignmentUids.get(assignment);
					if (uid == null) throw new IOException("Missing canonical MSPDI assignment identity for leveling split");
					ObjectNode node = assignments.addObject();
					node.put("assignmentUid", uid.intValue());
					node.put("beforeDuration", state.beforeDuration());
					node.put("generatedDuration", state.generatedDuration());
					node.put("sourceContourMatchesGenerated",
						state.matchesGenerated(assignment.getWorkContour(), assignment.getDurationMillis()));
					writeContour(node.putObject("beforeContour"), state.beforeContourSnapshot());
					writeContour(node.putObject("generatedContour"), state.generatedContourSnapshot());
					writeTaskSplitIntervals(node.putArray("generatedGaps"), state.generatedGaps());
				}
			}
			return MpoFileImporter.jsonBytes(root);
		} catch (IOException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new IOException("Unable to serialize mpo assignment leveling splits", exception);
		}
	}

	static void restoreAssignmentLevelingSplits(Project project, byte[] bytes) throws IOException {
		JsonNode root = MpoFileImporter.readTree(bytes);
		JsonNode assignments = root.path("assignments");
		int version = requiredInt(root, "version");
		if ((version != 1 && version != 2) || !assignments.isArray() || assignments.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo assignment leveling split data");
		java.util.ArrayList<AssignmentSplitReplacement> replacements = new java.util.ArrayList<>();
		java.util.HashSet<Long> seen = new java.util.HashSet<>();
		int gapCount = 0;
		java.util.Map<Long, Assignment> byAssignmentId = assignmentsByUniqueId(project);
		for (JsonNode node : assignments) {
			long uid = integralLong(node.path("assignmentUid"), "assignmentUid");
			long beforeDuration = integralLong(node.path("beforeDuration"), "beforeDuration");
			long generatedDuration = integralLong(node.path("generatedDuration"), "generatedDuration");
			checkLevelingDurations(beforeDuration, generatedDuration);
			if (uid <= 0L || !seen.add(Long.valueOf(uid)))
				throw new IOException("Invalid or duplicate MPO assignment leveling identity");
			Assignment assignment = byAssignmentId.get(Long.valueOf(uid));
			if (assignment == null) throw new IOException("MPO assignment leveling split references an unknown assignment uid=" + uid);
			BaselineAssignmentProfile.Contour before = readContour(node.path("beforeContour"));
			BaselineAssignmentProfile.Contour generated = readContour(node.path("generatedContour"));
			JsonNode gaps = node.path("generatedGaps");
			if (!gaps.isArray() || gaps.isEmpty()) throw new IOException("MPO assignment leveling split has no generated gaps");
			java.util.ArrayList<TaskSplitInterval> intervals = new java.util.ArrayList<>();
			readTaskSplitIntervals(gaps, intervals, "generatedGaps");
			gapCount += intervals.size();
			if (gapCount > MAX_RECORD_COUNT) throw new IOException("MPO contains too many assignment leveling gaps");
			try {
				var beforeContour = BaselineAssignmentProfile.restoreContour(before);
				var generatedContour = BaselineAssignmentProfile.restoreContour(generated);
				AssignmentLevelingSplitState state = new AssignmentLevelingSplitState(
					beforeContour, beforeDuration, generatedContour, generatedDuration, intervals);
				boolean sourceContourMatchesGenerated = version >= 2
					&& node.path("sourceContourMatchesGenerated").isBoolean()
					&& node.path("sourceContourMatchesGenerated").booleanValue();
				if (sourceContourMatchesGenerated
					&& !state.matchesGenerated(assignment.getWorkContour(), assignment.getDurationMillis())
					&& assignment.importedProfilesMatchWorkTotal(generatedContour, generatedDuration)) {
					state = new AssignmentLevelingSplitState(beforeContour, beforeDuration,
						assignment.getWorkContour(), assignment.getDurationMillis(), intervals);
				}
				replacements.add(new AssignmentSplitReplacement(assignment, state));
			} catch (RuntimeException exception) {
				throw new IOException("Invalid MPO assignment leveling split for uid=" + uid, exception);
			}
		}
		for (AssignmentSplitReplacement replacement : replacements)
			replacement.assignment().restoreLevelingSplitState(replacement.state());
	}

	private static void checkLevelingDurations(long before, long generated) throws IOException {
		if (before < 0L || generated < 0L || !ExternalDuration.supportsMillis(before) || !ExternalDuration.supportsMillis(generated))
			throw new IOException("Invalid or duplicate MPO assignment leveling identity");
	}

	/** One pass over the outline, for callers that would otherwise search it per assignment. */
	private static java.util.Map<Long, Assignment> assignmentsByUniqueId(Project project) {
		java.util.Map<Long, Assignment> result = new java.util.HashMap<>();
		for (java.util.Iterator<?> tasks = MpoSidecarJson.writtenOutline(project); tasks.hasNext();) {
			if (!(tasks.next() instanceof NormalTask normalTask)) continue;
			for (Object value : normalTask.getAssignments()) {
				Assignment assignment = (Assignment) value;
				result.putIfAbsent(Long.valueOf(assignment.getUniqueId()), assignment);
			}
		}
		return result;
	}

	static Assignment findAssignmentByUniqueId(Project project, long uniqueId) {
		return assignmentsByUniqueId(project).get(Long.valueOf(uniqueId));
	}

	private record AssignmentSplitReplacement(Assignment assignment, AssignmentLevelingSplitState state) { }
}
