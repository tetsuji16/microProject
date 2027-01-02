/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.field;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.text.Format;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.Map;


import org.apache.commons.lang3.builder.ToStringBuilder;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.CanSupplyRateUnit;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.Hyperlink;
import com.microproject.datatype.Money;
import com.microproject.datatype.PercentFormat;
import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.datatype.Work;
import com.microproject.document.Document;
import com.microproject.field.Select.InvalidChoiceException;
import com.microproject.node.GroupNodeImpl;
import com.microproject.node.Node;
import com.microproject.node.VoidNodeImpl;
import com.microproject.node.hierarchy.BelongsToHierarchy;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.node.summaries.NodeWalker;
import com.microproject.node.summaries.SummaryNames;
import com.microproject.node.summaries.SummaryVisitor;
import com.microproject.node.summaries.SummaryVisitorFactory;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.BelongsToDocument;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.model.time.Interval;
import com.microproject.formula.ScriptedFormula;
import com.microproject.formula.FormulaFactory;
import com.microproject.persistence.data.DataObject;
import com.microproject.i18n.Messages;
import com.microproject.i18n.Symbols;
import com.microproject.util.ClassUtils;
import java.util.logging.Logger;
import java.util.logging.Level;

/**
 *
 */
public class Field implements SummaryNames, Cloneable, Comparable<Field>, Finder, Comparator<Object> {
	private static final Logger logger = Logger.getLogger(Field.class.getName());
	private static final String PASSWORD_MASK = "********";
	public static final String NOT_APPLICABLE = "<N/A>";
	public static final String NO_CHOICE = "";
	public static final String MULTIPLE_VALUES = Symbols.MULTIPLE_VALUES;
	private String configurationId; // what's read in from config file.
	private String id; // id read from config or modified if array field
	private String name; // only when set explicitly
	private String nameKey; // otherwise the id, translated into the display language
	private String nameIndex = ""; // the number that stands for '#' in an array field
	private transient String translatedName;
	private transient long translatedGeneration;
	private String englishName;
	private Select select = null;
	private OptionsFilter filter = null;
	private FieldAccessible accessControl = null;
	private ScriptedFormula formula = null;
	private int summary = NONE;
	private int groupSummary = NONE;
	private Range range = null;
	private Integer ZERO = Integer.valueOf(0);
	private boolean nameField = false;
	private boolean map = false;
	private String url = null;
	private boolean image = false;
	private boolean startValue = false; // for dates, whether to use start  of day
	private boolean endValue = false; // for dates, whether to end of day
	boolean dateOnly = false; // for date fields, whether to show time
	private String extraCategory = null; // for extra fields, such as those from salesforce
	// reflection info - these do not change, so that can be reused across all
	// fields
	private static final Class<?>[] getterParams = new Class<?>[0];
	private static final Class<?>[] getterIndexedParams = new Class<?>[] { int.class };
	private static final Class<?>[] getterContextParams = new Class<?>[] { FieldContext.class }; // context
	private static final Class<?>[] getterIndexedContextParams = new Class<?>[] { int.class, FieldContext.class }; // context
	private String property;
	private String referencedObjectProperty = null;
	private String referencedIdProperty = null;
	private String finder = null;
	private Class<?> clazz = null;
	private Method methodGet = null;
	private Method methodSet = null;
	private Method methodReset = null;
	private Method methodReadOnly = null;
	private Method methodHide = null;
	private Method methodOptions = null;
	private Method finderMethod = null;
	private Class<?> internalType = null; // return type of getter
	private Class<?> externalType = null; // if non null then its the logical
										// type. For example, externalType=Date,
										// internalType=long for date values
	private Class<?> displayType = null;
	private Object defaultValue = null;
	private String errorMessage = null;
	private int textWidth = Integer.MAX_VALUE;
	private int columnWidth = 0; // column width for spreadsheet
	private int svgColumnWidth = 0; //due to font conversion svg column width can different
	private Comparator<Object> comparator = null;
	private boolean getHasNoContext = false; // if the getter is just a property getter
	private boolean setHasNoContext = false; // if the setter is just a property setter
	private boolean resetHasNoContext = false; // if reset is just a getter
	private boolean readOnlyHasNoContext = false; // if read-only is just a getter
	private boolean hideHasNoContext = false; // if hide is just a getter
	private boolean optionsHasNoContext = false; // if options is just a getter

	// properties that can be set from XML
	private boolean readOnly = false; // if value is always read only
	private boolean dontLimitToChoices = false; // if a choice list exists and
												// value need not be in the list
	private boolean scalar = true; // if the value can be accessed as a scalar
									// (normal case)
	private boolean vector = false; // if the value can be accessed as a vector
	private boolean cantReset = false; // if the field can't be reset
	private boolean hideZeroValues = false; // if the field text should be null
											// if value is default
	private boolean callValidateOnClear = false; // if the value must be
													// validated on clearing

	private boolean password = false; // if the value is a password and should
										// not be displayed
	private boolean money = false; // if the value is a money
	private boolean percent = false; // if the value is a percentage and
										// should be displayed as such
	private boolean duration = false; // if the field holds a duration
	private boolean rate = false; // if the field holds a value
	private boolean work = false; // if the field holds a work value
	private boolean date = false; // if the field holds a date
	private boolean zeroBasedIndex = false; // if should create a 0 index too.
	private int indexes = 0; // nonzero number of elements
	private int index = 0; // index of this field in indexed property
	private boolean memo = false; // if the field is a multiline edit.
	private boolean dynamicOptions = false; // whether a combo needs to be
											// evaluated every time shown
	private boolean hasToolTip = false;
	private boolean validOnObjectCreate = true; // whether this field can appear on New Item Dialogs.
	private boolean dirtiesWholeDocument = false; // wehter modifying this field causes all parts of its document to be dirty
	private String action = null;
	private boolean graphical = false; // to flag for fields like indicator
	private FieldContext specialFieldContext = null; // for web to set exact context
	public String lookupTypes = null; // types separated by semicolons
	private String help = null;
	private String alias = null;
	private boolean custom = false;
	public String toString() {
		return getName();
	}

	/**
	 * @param range
	 *            The range to set.
	 */
	public void setRange(Range range) {
		this.range = range;
	}

	public Range getRange() {
		return range;
	}

	/**
	 * Fields are constructed using chained properties
	 *
	 */
	public Field() {
	}

	public final void setProperty(String property) {
		this.property = property;
	}

	public final void setClass(Class<?> clazz) {
		this.clazz = clazz;
	}

	public final Class<?> getClazz() {
		return clazz;
	}

	/**
	 * To see if the field applies to the object, see if the field's type is a
	 * supertype or same as object
	 *
	 * @param object
	 * @return
	 */
	public boolean isApplicable(Object object) {
		if (object == null)
			return false;
		if (object instanceof DelegatesFields delegator) {// for objects that delegate, they should be able to display anything
			if (delegator.delegates(this))
			   return true;
		}

		return isApplicable(object.getClass());
	}

	public boolean isApplicable(Class<?> type) {
		return clazz.isAssignableFrom(type);
	}

	/**
	 * Is field applicable to any type in types array
	 *
	 * @param types
	 * @return
	 */
	public boolean isApplicable(Class<?>[] types) {
		for (int i = 0; i < types.length; i++) {
			if (isApplicable(types[i]))
				return true;
		}
		return false;
	}

	public final void setName(String name) {
		this.name = name;
	}

	public final void setEnglishName(String englishName) {
		this.englishName = englishName;
	}

	/**
	 * @return Returns the select.
	 */
	public Select getSelect() {
		return select;
	}

	public final void setSelect(Select select) {
		this.select = select;
	}

	public final String convertIdToString(Object id) {
		if (select == null) {
			logger.severe("calling convertIdToString on non select field" + getName());
			return null;
		}
		return (String) select.getKey(id);
	}

	// Strange: digester doesn't set summary property. sum is used instead
	public final void setSum(String summaryType) {
		setSummary(summaryType);
	}

	public final void setSummary(String summaryType) {
		this.summary = SummaryVisitorFactory.getSummaryId(summaryType);
		if (summary == NONE)
			logger.warning("unknown summary type: " + summaryType + " for field " + getName());
	}

	public final void setGroupSum(String summaryType) {
		this.groupSummary = SummaryVisitorFactory.getSummaryId(summaryType);
		if (groupSummary == NONE)
			logger.warning("unknown summary type: " + summaryType + " for field " + getName());
	}

	public final void setExternalType(Class<?> externalType) {
		this.externalType = externalType;
	}

	public final void setTextWidth(int textWidth) {
		this.textWidth = textWidth;
	}

	public int getTextWidth(Object object, FieldContext context) { // can
																		// override
																		// in
																		// weird
																		// circumstances
		return textWidth;
	}

	public int getTextWidth() {
		return textWidth;
	}
	/**
	 * @return Returns the .
	 */
	public int getColumnWidth() {
		return columnWidth;
	}

	/**
	 * @param columnWidth
	 *            The columnWidth to set.
	 */
	public void setColumnWidth(int columnWidth) {
		this.columnWidth = columnWidth;
	}

	public int getColumnWidth(boolean svg) {
		return (svg)?getSvgColumnWidth():getColumnWidth();
	}
	public int getSvgColumnWidth() {
		return svgColumnWidth;
	}

	public void setSvgColumnWidth(int svgColumnWidth) {
		this.svgColumnWidth = svgColumnWidth;
	}

	public final void setComparator(Comparator<Object> comparator) {
		this.comparator = comparator;
	}

	public Comparator<Object> getComparator() {
		if (comparator == null)
			return ClassUtils.getComparator(getDisplayType());
		return comparator;
	}

	public int getSummary() {
		return summary;
	}

	public int getGroupSummary() {
		return groupSummary;
	}

	// added for groups
	public SummaryVisitor getSummaryVisitor(int summary, boolean forceDeep) {
		// Summary visitors operate on the externally displayed values returned by this field.
		return SummaryVisitorFactory.getInstance(summary, getDisplayType(),forceDeep);
	}

	public SummaryVisitor getSummaryVisitor(boolean forceDeep) {
		return getSummaryVisitor(summary,forceDeep);
	}

	public boolean hasOptions() {
		return (select != null);
	}

	public boolean isHasOptions() {
		return hasOptions();
	}
	public boolean hasFilter() {
		return (filter != null);
	}

	public boolean isHasFilter() {
		return hasFilter();
	}

	/**
	 * For use in populating a list box
	 *
	 * @param object object used by dynamic option filters
	 * @return
	 */
	public Object[] getOptions(Object object) {
		if (select == null)
			return null;
		Object[] options=select.getKeyArray();
		if (filter==null)
			return options;
		else return filter.getOptions(options, select.getValueList(), object);
	}

	public boolean hasDynamicSelect() {
		return select != null && !select.isStatic();
	}

	/**
	 * @return Returns the type to use for this field in spreadsheets and
	 *         dialogs.
	 *
	 */
	public Class<?> getDisplayType() {
		return displayType;
	}

/**
 * Return the name in shortned form: e.g. Long, String, etc.
 * @return
 */
	public String typeName() {
		if (isPercent())
			return "Percent";
		if (isImage())
			return "Image";
		if (isDate())
			return "Date";
		if (isDuration())
			return "Duration";
		String t = getDisplayType().toString();
		int i = t.lastIndexOf(".");
		if (i != -1)
			return t.substring(i+1);
		return t;

	}
	public String internalTypeName() {
		String t = internalType.toString();
		int i = t.lastIndexOf(".");
		if (i != -1)
			return t.substring(i+1);
		return t;

	}
	private String toText(Object value, Object object, FieldContext context) {
		java.util.function.Supplier<Duration> displayDuration = null;
		if ("Field.duration".equals(getId()) && object instanceof com.microproject.model.task.NormalTask task)
			displayDuration = task::getDurationForDisplay;
		return FieldTextFormat.toText(value, getFormat(object), defaultValue, hideZeroValues, isHyperlink(), getId(),
			getDisplayType(), displayDuration, context);
	}

	/** The text of {@code value} as this field shows it, with the units that {@code context} defines. */
	public String toExternalText(Object value, Object obj, FieldContext context) {
		if (hasOptions())
			return convertValueToStringUsingOptions(value);
		else
			return toText(value, obj, context);
	}
	public final String getText(Object object, FieldContext context) {
		if (!isApplicable(object))
			return NOT_APPLICABLE;

		if (password) // don't show passwords
			return PASSWORD_MASK;

		if (context == null)
			context = specialFieldContext;
		Object value = null;
		try {
			value = getValue(object, context);
			if (hasOptions()) {
				return convertValueToStringUsingOptions(value);
			}
		} catch (IllegalArgumentException e1) {
			logger.log(Level.SEVERE, "Unexpected error", e1);
		}
		return toText(value, object, context);
	}

	public final String getText(Node node, WalkersNodeModel nodeModel, FieldContext context) {
		Object object = node.getImpl();
		if (!isApplicable(object))
			return NOT_APPLICABLE;

		if (password) // don't show passwords
			return PASSWORD_MASK;
		if (context == null)
			context = specialFieldContext;
		Object value = null;
		try {
			value = getValue(node, nodeModel, context);
			if (hasOptions()) {
				return convertValueToStringUsingOptions(value);
			}
		} catch (IllegalArgumentException e1) {
			logger.log(Level.SEVERE, "Unexpected error", e1);
		}
		return toText(value, object, context);
	}

	public final String getText(ObjectRef objectRef, FieldContext context) {
		if (context == null)
			context = specialFieldContext;

		if (objectRef.getCollection() != null) {
			return ""+getCommonValue(objectRef.getCollection(), true, true);
		}
		if (objectRef.getNode() != null)
			return getText(objectRef.getNode(), objectRef.getNodeModel(), context);
		else
			return getText(objectRef.getObject(), context);
	}

	public String convertValueToStringUsingOptions(Object value) {
		return FieldTextFormat.convertValueToStringUsingOptions(select, dontLimitToChoices, value, NO_CHOICE);
	}

	public int getSummaryForGroup() {
		if (groupSummary != NONE)
			return groupSummary;
			return summary;
	}

	/**
	 * See if this node displays its own data for the field or uses summary
	 * value
	 *
	 * @param node
	 * @param nodeModel
	 * @return true if the node dispalys own value
	 */
	private boolean nodeHasNonSummarizedValue(Node node, WalkersNodeModel nodeModel) {
		// special behaviour for groups
		int sum = summary;
		if (node.getImpl() instanceof GroupNodeImpl) {
			sum = getSummaryForGroup();
		}

		return (sum == NONE || sum == THIS || !nodeModel.isSummary(node));
	}

	public boolean hasSummary() {
		return summary != NONE;
	}

	public Object getValue(Node node, WalkersNodeModel nodeModel, FieldContext context) {
		Object result;
		Object object = node.getImpl();
		if (object instanceof VoidNodeImpl)
			return null;
		if (!(object instanceof GroupNodeImpl) && isHidden(object, context))
			return null;
		if (context == null)
			context = specialFieldContext;

		if (TaskSheetScheduleWorkflow.usesSummaryDisplay(object, nodeModel.isSummary(node), context, id)) {
			Long rawValue = TaskSheetScheduleWorkflow.getDisplayValue(object, id);
			if (rawValue == null)
				return null;
			result = rawValue;
			if (hasExternalType()) {
				try {
					result = FieldConverter.convert(result, externalType, context);
				} catch (FieldParseException e) {
					logger.log(Level.SEVERE, "Unexpected error", e);
					return null;
				}
			}
			return result;
		}

		if ("Field.duration".equals(id) && (object instanceof GroupNodeImpl)) {
			result = getGroupDuration(node, nodeModel, context);
		} else {
			if (nodeHasNonSummarizedValue(node, nodeModel)) {// if no summary
																// or leaf
				result = getValue(object, context);
				if (hasOptions()) {
					result = convertValueToStringUsingOptions(result);
				}
			} else {
				result = getSummarizedValueForField(this, node, nodeModel, context);
			}
		}
		if (isWork() && result != null) { // work must be formatted correctly
			((Work) result).setWork(true);
		}
		return result;
	}

	private Object getGroupDuration(Node node, WalkersNodeModel nodeModel, FieldContext context) {
		Document document = nodeModel.getDocument();
		if (!(document instanceof Project project))
			return null;
		Field startField = FieldDictionary.getInstance().getFieldFromId("Field.start");
		Field endField = FieldDictionary.getInstance().getFieldFromId("Field.finish");
		Date start = (Date) getSummarizedValueForField(startField, node, nodeModel, context);
		Date end = (Date) getSummarizedValueForField(endField, node, nodeModel, context);
		if (start == null || end == null)
			return null;
		WorkingCalendar calendar = (WorkingCalendar) project.getWorkCalendar();
		double millis = calendar.compare(end.getTime(), start.getTime(), false);
		return new Duration(groupDuration(millis, project.getDurationDefaults()));
	}

	/** The encoded duration, in days of {@code defaults}, of {@code workMillis} of working time. */
	static long groupDuration(double workMillis, DurationDefaults defaults) {
		return Duration.getInstance(workMillis / defaults.millisPerDay(), TimeUnit.DAYS, defaults);
	}

	public Object getValue(ObjectRef objectRef, FieldContext context) {
		if (context == null)
			context = specialFieldContext;

		if (objectRef.getCollection() != null) {
			return getCommonValue(objectRef.getCollection(), true, false);
		}

		if (objectRef.getNode() != null)
			return getValue(objectRef.getNode(), objectRef.getNodeModel(), context);
		else
			return getValue(objectRef.getObject(), context);
	}

	private static Object getSummarizedValueForField(Field field, Node node, WalkersNodeModel nodeModel, FieldContext context) {
		// group's special summaries handled here
		if (context == null)
			context = field.specialFieldContext;

		Object object = node.getImpl();
		boolean groupNode = object instanceof GroupNodeImpl;
		int summary = groupNode ? field.getSummaryForGroup() : field.getSummary();
		NodeWalker walkingVisitor = (NodeWalker) field.getSummaryVisitor(summary, object instanceof Document);
		walkingVisitor.setNode(node);
		walkingVisitor.setNodeModel(nodeModel);
		walkingVisitor.setContext(context);
		walkingVisitor.setField(field);
		Object result = walkingVisitor.getSummary();
		if (result instanceof Double value) { // convert to proper display type
			result = SummaryFieldValue.materialize(value, field.getDisplayType());
		}
		if (groupNode && field.hasOptions()) {
			result = field.convertValueToStringUsingOptions(result);
		}
		return result;
	}

	private Object getPropertyValue(Object object, FieldContext context) {
		Object result = null;
		if (context == null)
			context = specialFieldContext;

		if (isFormula()) {
			result = this.evaluateFormula(object); // for now not time distrib
		} else {
			if (methodGet == null)
				return null;
			try {

				if (getHasNoContext)
					result = methodGet.invoke(object, (isIndexed() ? new Object[] { Integer.valueOf(index) } : new Object[] {}));
				else {
					result = methodGet.invoke(object, (isIndexed() ? new Object[] { Integer.valueOf(index), context }
							: new Object[] { context }));
				}

			} catch (IllegalArgumentException e) {
				logger.log(Level.SEVERE, "Bad field " + this, e);
				logger.log(Level.SEVERE, "Unexpected error", e);
			} catch (IllegalAccessException e) {
				logger.log(Level.SEVERE, "Bad field " + this, e);
				logger.log(Level.SEVERE, "Unexpected error", e);
			} catch (InvocationTargetException e) {
				logger.log(Level.SEVERE, "Bad field " + this, e);
				logger.log(Level.SEVERE, "Unexpected error", e);
			}
		}
		return result;
	}

	public Object getValue(Object object) {
		return getValue(object,null);
	}

 	public Object getValue(Object object, FieldContext context) {
		if (!isApplicable(object))
			return null;
		if (context == null)
			context = specialFieldContext;

		Object result = null;
		if (object instanceof DelegatesFields delegator) {
			if (delegator.delegates(this)) {
				result = delegator.getDelegatedFieldValue(this);
				return result;
			}
		}
		result = getPropertyValue(object,context);
		if (isMap()) {
			if (result == null) // if no map
				return null;
			result = ((Map)result).get(getId());
		}
		if (hasExternalType()) { // need to convert once more
			if (FieldContext.isScripting(context)) {
				if (isDuration()) // for durations get rid of unit when scripting
					result = Long.valueOf(Duration.millis(((Long)result).longValue()));
			} else {
				try {// convert to external type
					result = FieldConverter.convert(result, externalType, context); // convert a long to date for example
				} catch (FieldParseException e1) {
					logger.log(Level.SEVERE, "Unexpected error", e1);
					result = null;
				}
			}
		}
		if (hideZeroValues && isZero(result))
			return null;

		return result;
	}

	public boolean isZero(Object value) {
		if (value instanceof Number number)
			return number.doubleValue() == 0.0;
		else if (value instanceof String text)
			return text.isEmpty();
		return false;
	}

	public final void setText(Object object, String textValue, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		if (isReadOnly(object, context)) { // don't allow setting of read only
											// fields
			return;
		}
		Object value = preprocessText(object, textValue, context);
		if (value == textValue)
			value = FieldTextParser.parseText(textValue, getFormat(object), getSecondaryFormat(object),
				hasExternalType() ? externalType : internalType, context); // converts to Date etc.
		setInternalValueAndUpdate(object, this, value, context);
	}

	public final void setText(Node node, WalkersNodeModel nodeModel, String textValue, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		if (isReadOnly(node, nodeModel, context)) { // don't allow setting of
													// read only fields
			return;
		}
		Object object = node.getImpl();
		Object value = preprocessText(object, textValue, context);
		if (value == textValue)
			value = FieldTextParser.parseText(textValue, getFormat(object), null,
				hasExternalType() ? externalType : internalType, context); // converts to Date etc.
		setValue(node, nodeModel,this, value, context);
	}

	public final void setText(ObjectRef objectRef, String textValue, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		if (objectRef.getCollection() != null) {
			for (Object object : objectRef.getCollection()) {
				setText(object, textValue, context);
			}
		} else if (objectRef.getNode() != null)
			setText(objectRef.getNode(), objectRef.getNodeModel(), textValue, context);
		else
			setText(objectRef.getObject(), textValue, context);
	}

	/**
	 * Called from spreadsheet
	 *
	 * @param node
	 *            Node modifield
	 * @param nodeModel
	 *            nodeModel where node lives
	 * @param source
	 *            Source of change (for event)
	 * @param value
	 *            value
	 * @param context
	 * @throws FieldParseException
	 */
	public void setValue(Node node, WalkersNodeModel nodeModel, Object source, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		Object object = node.getImpl();
		setValue(object, source, value, context);
	}

	public void setValue(Object object, Object source, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		refuseClearingActualFinish(object, value, context);
		value = parseInput(object, value, context);
		setInternalValueAndUpdate(object, source, value, context);
	}

	/**
	 * Parses and range-checks a value exactly as {@link #setValue} would, but against no target object, so
	 * nothing can be written, renamed, created or posted for Undo. Throws {@link FieldParseException} for a
	 * value the field rejects; returns normally for an acceptable one.
	 */
	public void validateValue(Object value, FieldContext context) throws FieldParseException {
		validateValue(null, value, context);
	}

	/** Validates against the destination row without writing, including its rate units or assignment calendar. */
	public void validateValue(Object target, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		refuseClearingActualFinish(target, value, context);
		value = parseInput(isRate() ? target : null, value, context);
		if (hasExternalType())
			value = FieldConverter.convert(value, internalType, context);
		if (range != null)
			range.validate(value, this);

		if ("Field.actualStart".equals(id) && target instanceof com.microproject.model.assignment.Assignment assignment
				&& value instanceof Long instant && instant != 0L && !assignment.canEnterActualStart(instant))
			throw new FieldParseException(Messages.getString("Message.assignmentActualStartNotRepresentable"));
		refuseUnrecordableActualFinish(target, value, context);
	}

	private void refuseUnrecordableActualFinish(Object target, Object value, FieldContext context) throws FieldParseException {
		if (!"Field.actualFinish".equals(id) || FieldContext.isForceValue(context) || !(value instanceof Long finish))
			return;
		if (target instanceof com.microproject.model.task.Task task) {
			if (task.refusesActualFinish(finish, pairedActualStart(task, task.getActualStart(), context)))
				throw new FieldParseException(Messages.getString("Message.invalidDate"));
		} else if (target instanceof com.microproject.model.assignment.Assignment assignment
				&& assignment.refusesActualFinish(finish, pairedActualStart(assignment, assignment.actualStartForFinishEntry(), context))) {
			throw new FieldParseException(Messages.getString("Message.assignmentFinishNotAfterStart"));
		}
	}

	/** The destination row's actual start when a paired start/finish entry is applied. */
	private static long pairedActualStart(com.microproject.schedule.Schedule row, long current, FieldContext context) throws FieldParseException {
		Object entered = context == null ? null : context.getPairedActualStart();
		if (entered == null)
			return current;
		Field field = Configuration.getFieldFromId("Field.actualStart");
		Object value = field.parseInput(null, entered, context);
		if (field.hasExternalType())
			value = FieldConverter.convert(value, field.internalType, context);
		return value instanceof Long instant && instant != 0L
			? row.getEffectiveWorkCalendar().adjustInsideCalendar(instant, false) : current;
	}

	/** An actual finish is never removed by emptying it; say how the task is reopened instead. */
	private void refuseClearingActualFinish(Object target, Object value, FieldContext context) throws FieldParseException {
		if ("Field.actualFinish".equals(id) && !FieldContext.isForceValue(context)
				&& (value == null || value instanceof String text && text.isBlank())
				&& target instanceof com.microproject.model.task.Task task && task.getActualFinish() != 0L)
			throw new FieldParseException(Messages.getString("Message.actualFinishCannotBeCleared"));
	}

	/** Compares a labor duration by its exact parsed milliseconds, independent of display unit flags. */
	public boolean matchesDurationMillis(Object object, Object input, FieldContext context, long currentMillis)
			throws FieldParseException {
		Long parsed = parsedDurationMillis(object, input, context);
		return parsed != null && parsed == currentMillis;
	}

	/** Parses a duration using the actual input owner and context, without making any model changes. */
	public Long parsedDurationMillis(Object object, Object input, FieldContext context) throws FieldParseException {
		if (!isDuration()) return null;
		if (context == null) context = specialFieldContext;
		Object value = parseInput(object, input, context);
		if (hasExternalType()) value = FieldConverter.convert(value, internalType, context);
		if (range != null) range.validate(value, this);
		return value instanceof Number number ? Duration.millis(number.longValue()) : null;
	}

	/** The first parsing pass of {@link #setValue}: displayed text to the field's external value. */
	private Object parseInput(Object object, Object value, FieldContext context) throws FieldParseException {
		if (hasOptions()) {
			if (value instanceof String text)
				value = preprocessText(object, text, context);
			return value;
		}
		if (value instanceof String text && isRate()) // pasted text; the cell editor reads it with the same format
			try {
				return FieldTextParser.parseFormattedText(getFormat(object), text, context);
			} catch (ParseException e) {
				throw new FieldParseException(errorMessage(null, object));
			}
		return FieldTextParser.parseInput(value, isPercent() && !isRate(), hasExternalType() ? externalType : null,
			context, () -> errorMessage(null, object));
	}

	private void setInternalValueAndUpdate(Object object, Object source, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		if (setInternalValue(object, value, context)) { // if succeeded in setting value
			if (context == null || !context.isNoUpdate())
				fireEvent(object,source,context);
		}
	}

	public void fireEvent(Object object, Object source,FieldContext context) {
		if (context == null)
			context = specialFieldContext;
		if (object instanceof BelongsToDocument belongsToDocument && source != null) { // if no source then no update
			if (!FieldContext.isNoUpdate(context)) {
				Document document = belongsToDocument.getDocument();
				document.getObjectEventManager().fireUpdateEvent(source, object, this);
				if (isDirtiesWholeDocument())
					document.setAllChildrenDirty(true);
			}
		}
	}

	public boolean setValue(Object object, Object source, Object value) {
		try {
			setValue(object, source, value, null);
			return true;
		} catch (FieldParseException e) {
			return false;
		}
	}

	public void setValue(ObjectRef objectRef, Object source, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		if (objectRef.getCollection() != null) {
			// One of several tasks may refuse an actual finish; writing back an empty one is refused too.
			if ("Field.actualFinish".equals(id)) {
				for (Object object : objectRef.getCollection())
					validateValue(object, value, context);
			}
			for (Object object : objectRef.getCollection()) {
				setValue(object, source, value, context);
			}
		} else if (objectRef.getNode() != null)
			setValue(objectRef.getNode(), objectRef.getNodeModel(), source, value, context);
		else
			setValue(objectRef.getObject(), source, value, context);
	}

	public String syntaxErrorForField() {
		return errorMessage(null, null);
	}

	private String errorMessage(Object value, Object object) {
		String message;
		if (errorMessage != null)
			message = errorMessage;
		else if (isDuration())
			message = "Message.invalidDuration";
		else if (isDate())
			message = "Message.invalidDate";
		else if (isRate())
			message = "Message.invalidRate";
		else if (isMoney())
			message = "Message.invalidCost";
		else
			message = "Message.invalidInput";
		return Messages.getString(message);

	}

	public Object getMultipleValueForType() {
		if (isDuration())
			return Duration.ZERO;
		else if (isDate())
			return null;
		else if (isPercent())
			return ClassUtils.PERCENT_MULTIPLE_VALUES;
		else
			return ClassUtils.getMultipleValueForType(internalType);
	}

	public boolean setInternalValue(Object object, Object value, FieldContext context) throws FieldParseException {
		if (context == null)
			context = specialFieldContext;
		// Refuse before the caller records a scalar history entry, even if the
		// surviving resource pool's own history is still writable.
		if (!FieldContext.isParseOnly(context) && !FieldContext.isForceValue(context)
				&& object instanceof com.microproject.model.assignment.Assignment assignment
				&& assignment.hasRetiredOwningProject())
			throw new FieldParseException(Messages.getString("Message.readOnlyTask"));
		if (!FieldContext.isForceValue(context) && isReadOnly(object, context)) { // don't allow setting of read only
											// fields
			return false;
		}

		var finishInput = value instanceof com.microproject.model.task.Project.FinishFieldValue input
			&& "Field.finishDate".equals(id) && object instanceof com.microproject.model.task.Project ? input : null;
		if (value != null && value.equals(getValue(object, context))
				&& (finishInput == null || java.util.Objects.equals(finishInput.civilDay(),
					((com.microproject.model.task.Project) object).getCivilFinishDay()))
				&& !TaskSheetScheduleWorkflow.needsTaskPercentRepair(object, id, context, value))
			return false;

		if (hasExternalType()) { // does the second pass, converting from
									// say, Date to long
			value = FieldConverter.convert(value, internalType, context); // convert
																			// from
																			// date
																			// to
																			// long
																			// for
																			// example
		}

		if (range != null) {
			range.validate(value, this);
		}

		refuseUnrecordableActualFinish(object, value, context);

		// A clipboard paste validates every cell with a parse-only context before it
		// applies any change.  Task-sheet fields must honour that contract too:
		// applying the scheduling workflow here mutates a task during validation and
		// leaves a partial paste behind when a later cell is invalid.
		if (FieldContext.isParseOnly(context))
			return false;

		if (finishInput != null) {
			((com.microproject.model.task.Project) object).setFinishDate(finishInput.getTime(), finishInput.civilDay());
			if (object instanceof DataObject dataObject && (context == null || !context.isNoDirty()))
				markAuthoredFieldDirty(dataObject);
			return true;
		}

		if (TaskSheetScheduleWorkflow.applyTaskPercentComplete(object, id, context, value)) {
			if (object instanceof DataObject dataObject) {
				if (context == null || !context.isNoDirty())
					markAuthoredFieldDirty(dataObject);
			}
			return true;
		}

		Long taskSheetScheduleValue = toTaskSheetScheduleValue(value);
		if (FieldContext.isTaskSheetUpdate(context) && TaskSheetScheduleWorkflow.isScheduleField(id) && taskSheetScheduleValue != null) {
			if (TaskSheetScheduleWorkflow.apply(object, id, taskSheetScheduleValue.longValue())) {
				if (object instanceof DataObject dataObject) {
					if (context == null || !context.isNoDirty())
						markAuthoredFieldDirty(dataObject);
				}
				return true;
			}
		}

		if (methodSet == null)
			return false;
		writeInternal(object, value, context);
		return true;
	}

	/** The normal field setter is the shared authored-value boundary, including scalar Undo/Redo. */
	private static void markAuthoredFieldDirty(DataObject object) {
		if (object instanceof Task task) task.markAuthoredFieldDirty();
		else object.setDirty(true);
	}

	/** Writes an already converted internal value through the field's setter. */
	private void writeInternal(Object object, Object value, FieldContext context) throws FieldParseException {
		try {
			if (isMap()) {
				Map map = (Map)getPropertyValue(object,context);
				map.put(getId(), value);
			} else if (setHasNoContext) {
				methodSet.invoke(object, (isIndexed() ? new Object[] { Integer.valueOf(index), value } : new Object[] { value }));
			} else {
				methodSet.invoke(object, (isIndexed() ? new Object[] { Integer.valueOf(index), value, context }
						: new Object[] { value, context }));
			}
			//LC
			if (object instanceof DataObject dataObject){
				if (context == null || !context.isNoDirty())
					markAuthoredFieldDirty(dataObject);
			}

		} catch (IllegalArgumentException e) {
			throw new FieldParseException(e);
		} catch (IllegalAccessException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		} catch (InvocationTargetException e) {
			Throwable cause = e.getCause();
			logger.log(Level.SEVERE, "Unexpected error", e);
			if (cause instanceof FieldParseException parseException)
				throw parseException;
			else {
				// setters can throw other values, so don't treat as bad exception
				throw new FieldParseException(cause.getMessage());
			}
		}
	}

	/**
	 * Puts back a value read from this field before an edit, for Undo and Redo. A value that was
	 * not set (null) is restored as not set, which an ordinary entry cannot do (#2442).
	 */
	public void restoreValue(Object object, Object source, Object value, FieldContext context) throws FieldParseException {
		if (value != null) {
			setValue(object, source, value, context);
			return;
		}
		if (context == null)
			context = specialFieldContext;
		if (getValue(object, context) == null)
			return;
		if (methodSet == null || !FieldContext.isForceValue(context) && isReadOnly(object, context))
			throw new FieldParseException(errorMessage(null, object));
		writeInternal(object, unsetInternalValue(), context);
		if (getValue(object, context) != null)
			throw new FieldParseException(errorMessage(null, object));
		if (context == null || !context.isNoUpdate())
			fireEvent(object, source, context);
	}

	/** True when {@link #restoreValue} can put the value back. */
	public boolean canRestoreValue(Object object, Object value, FieldContext context) {
		if (value != null) {
			try {
				validateValue(value, context);
				return true;
			} catch (FieldParseException e) {
				return false;
			}
		}
		return methodSet != null;
	}

	/** The stored form of "not set": zero for a date or number kept as a primitive, otherwise null. */
	private Object unsetInternalValue() {
		if (internalType == long.class) return Long.valueOf(0L);
		if (internalType == int.class) return Integer.valueOf(0);
		if (internalType == double.class) return Double.valueOf(0D);
		if (internalType == boolean.class) return Boolean.FALSE;
		return null;
	}

	private Long toTaskSheetScheduleValue(Object value) {
		if (value instanceof Number number)
			return Long.valueOf(number.longValue());
		if (value instanceof Duration duration)
			return Long.valueOf(duration.getEncodedMillis());
		if (value instanceof Date date)
			return Long.valueOf(date.getTime());
		return null;
	}

	/**
	 * @return Returns the readOnly. It's a static vlue
	 */
	public boolean isReadOnly() {
		return readOnly;
	}

	/**
	 * See if a node is read only. Before calling the object-based version of
	 * read-only, it checks to see if the node is a summarized parent and if the
	 * field is a summarized value, thus read only
	 *
	 * @param node
	 * @param nodeModel
	 * @param context
	 * @return
	 */
	public boolean isReadOnly(Node node, WalkersNodeModel nodeModel, FieldContext context) {
		if (context == null)
			context = specialFieldContext;
		if (TaskSheetScheduleWorkflow.usesSummaryDisplay(node.getImpl(), nodeModel.isSummary(node), context, id))
			return isReadOnly(node.getImpl(), context);
		if (node.getImpl() instanceof GroupNodeImpl)
			return true;
		if (summary == THIS && nodeModel.isSummary(node)) // for parents with
															// This summary type
			return true;
		if (!nodeHasNonSummarizedValue(node, nodeModel))
			return true;
		return isReadOnly(node.getImpl(), context);

	}

	public boolean isReadOnly(ObjectRef objectRef, FieldContext context) {
		if (context == null)
			context = specialFieldContext;
		if (objectRef.getCollection() != null) {
			for (Object object : objectRef.getCollection()) {
				if (isReadOnly(object, context))
					return true;
			}
			return false;
		}
		if (objectRef.getNode() != null)
			return isReadOnly(objectRef.getNode(), objectRef.getNodeModel(), context);
		else
			return isReadOnly(objectRef.getObject(), context);
	}

	/**
	 * See if the field is read only
	 *
	 * @param object
	 * @param context
	 * @return
	 */
	public boolean isReadOnly(Object object, FieldContext context) {
		if (context == null)
			context = specialFieldContext;
		// A task projected below a read-only subproject belongs to the master
		// outline for rendering, so Project.isReadOnly() alone cannot protect it.
		// Keep the child editable in its own writable document, but reject every
		// field edit made through the master projection.
		if (object instanceof Task task) {
			SubProj enclosingSubproject = task.getEnclosingSubproject();
			if (enclosingSubproject != null && ((Task) enclosingSubproject).isSubprojectReadOnly())
				return true;
		}
		BelongsToHierarchy hierarchy = object instanceof BelongsToHierarchy belongsToHierarchy
			? belongsToHierarchy : null;
		boolean taskSheetSummaryScheduleEdit = FieldContext.isTaskSheetUpdate(context)
				&& TaskSheetScheduleWorkflow.isScheduleField(id)
				&& (object instanceof Project || (hierarchy != null && hierarchy.isParent()));

		if (readOnly) {
			return true;
		}
		if (!isApplicable(object)) { // if the object doesn't treat this
										// field
			return true;
		}
		if (isFormula())
			return true;

		if (hierarchy != null) { // for dialogs
		// for parents with This summary type
			if (!taskSheetSummaryScheduleEdit && summary != NONE)
				if (hierarchy.isParent())
					return true;
		}

		if (ClassUtils.isObjectReadOnly(object))
			return true;
		if (ClassUtils.isObjectReadOnly(object, Field.class, this))
			return true;
		if (object instanceof DelegatesFields delegator && delegator.delegates(this))
			return true;
		Boolean value = (Boolean) invokeContextMethod(methodReadOnly, object, context, readOnlyHasNoContext);
		if (value != null)
			return value.booleanValue();

		return false;
	}


	public boolean isHidden(Object object, FieldContext context) {
		if (context == null)
			context = specialFieldContext;
		if (methodHide == null)
			return false;
		Boolean value = (Boolean) invokeContextMethod(methodHide, object, context, hideHasNoContext);
		if (value != null)
			return value.booleanValue();
		return false;
	}

	public Object mapStringToValue(String textValue) {
		return FieldTextParser.mapStringToValue(select, textValue);
	}

	public String mapValueToString(Object value) {
		if (select == null)
			return null;
		return (String) select.getKey(value);
	}

	protected Object preprocessText(Object object, String textValue, FieldContext context) throws FieldParseException {
		return FieldTextParser.preprocess(select, isBoolean(), getId(), textValue);
	}

	/** Converts the displayed Yes/No text of a Boolean field to its value; unknown text is an invalid choice. */
	public Boolean parseYesNo(String text) throws FieldParseException {
		return (Boolean) preprocessText(null, text, null);
	}

	public boolean isValidChoice(String textValue) {
		try {
			preprocessText(null,textValue,null);
		} catch (FieldParseException e) {
			return false;
		}
		return true;
	}

	private final void setAccessorMethods() {
		if (clazz != null && property != null) {
			StringBuilder javaName = new StringBuilder(property);
			javaName.setCharAt(0, Character.toUpperCase(javaName.charAt(0)));

			// First look for a getter that has a context (indexed or not)
			methodGet = ClassUtils.getAccessibleMethod(clazz, "get" + javaName, (isIndexed() ? getterIndexedContextParams : getterContextParams));
			if (methodGet == null) // try is instead of get
				methodGet = ClassUtils.getAccessibleMethod(clazz, "is" + javaName, (isIndexed() ? getterIndexedContextParams : getterContextParams));

			// If not found, then use standard getter (indexed or not)
			if (methodGet == null) {
				getHasNoContext = true;
				methodGet = ClassUtils.getAccessibleMethod(clazz, "get" + javaName, (isIndexed() ? getterIndexedParams : getterParams));
				if (methodGet == null) // try is instead of get
					methodGet = ClassUtils.getAccessibleMethod(clazz, "is" + javaName, (isIndexed() ? getterIndexedParams : getterParams));
			}
			if (methodGet != null)
				internalType = methodGet.getReturnType();
			else
				logger.severe("Not getter found for field " + getId());

			// First look for a setter that has a context (indexed or not)
			methodSet = ClassUtils.getAccessibleMethod(clazz, "set" + javaName, (isIndexed() ? new Class<?>[] { int.class, internalType,
					FieldContext.class } : new Class<?>[] { internalType, FieldContext.class }));

			// If not found, then use standard setter (indexed or not)
			if (methodSet == null) {
				setHasNoContext = true;
				methodSet = ClassUtils.getAccessibleMethod(clazz, "set" + javaName, (isIndexed() ? new Class<?>[] { int.class, internalType }
						: new Class<?>[] { internalType }));
			}
			if (methodSet == null && !readOnly) {
				logger.warning("No setter found for non-read-only field: " + getId());
			}
			methodReset = ClassUtils.getAccessibleMethod(clazz, "fieldReset" + javaName, getterContextParams);

			if (resetHasNoContext = (methodReset == null))
				methodReset = ClassUtils.getAccessibleMethod(clazz, "fieldReset" + javaName, getterParams);

			methodReadOnly = ClassUtils.getAccessibleMethod(clazz, "isReadOnly" + javaName, getterContextParams);
			if (readOnlyHasNoContext = (methodReadOnly == null))
				methodReadOnly = ClassUtils.getAccessibleMethod(clazz, "isReadOnly" + javaName, getterParams);
			methodHide = ClassUtils.getAccessibleMethod(clazz, "fieldHide" + javaName, (isIndexed() ? getterIndexedContextParams
					: getterContextParams));
			if (hideHasNoContext = (methodHide == null))
				methodHide = ClassUtils.getAccessibleMethod(clazz, "fieldHide" + javaName, (isIndexed() ? getterIndexedParams : getterParams));
			methodOptions = ClassUtils.getAccessibleMethod(clazz, "fieldOptions" + javaName, getterContextParams);
			if (optionsHasNoContext = (methodOptions == null))
				methodOptions = ClassUtils.getAccessibleMethod(clazz, "fieldOptions" + javaName, getterParams);
		}
	}

	private final Object invokeContextMethod(Method method, Object object, FieldContext context, boolean noContext) {
		if (context == null)
			context = specialFieldContext;
		if (method == null)
			return null;
		try {
			if (noContext) {
				if (isIndexed())
					return method.invoke(object, new Object[] { Integer.valueOf(getIndex()), null });
				else
					return method.invoke(object, (Object[])null);
			} else {
				if (isIndexed())
					return method.invoke(object, new Object[] { Integer.valueOf(getIndex()), context });
				else
					return method.invoke(object, new Object[] { context });
			}
		} catch (IllegalArgumentException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		} catch (IllegalAccessException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		} catch (InvocationTargetException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		}
		return null;
	}

	private boolean hasExternalType() {
		return (externalType != null && externalType != internalType);
	}

	/**
	 * @return Returns the id.
	 */
	public String getId() {
		return id;
	}

	/**
	 * @param id
	 *            The id to set.
	 */
	public void setId(String id) {
		this.id = id;
	}

	public String getIdWithoutPrefix() {
		int i = id.indexOf('.');
		if (i != -1)
			return id.substring(i+1);
		else
			return id;
	}
	private int getDefaultColumnWidth() {
		if (isDuration()) {
			return 75;
		} else if (isDate()) {
			return 115;
		} else if (isMoney()) {
			return 100;
		} else if (isRate()) {
			return 75;
		} else if (getDisplayType() == Boolean.class) {
			return BooleanText.isTaskMode(getId()) ? 120 : 40; // Task Mode shows "Manually Scheduled"
		} else {
			return 150;
		}
	}
	private int getSvgDefaultColumnWidth() {
		if (isDate()) return 130;
		else return getDefaultColumnWidth();
	}

	public boolean build() {
		configurationId = id; // id can change if array field, so store off
								// initial value
		boolean result = true;
		if (id == null) {
			logger.severe("Field has no id!");
			result = false;
		}
		if (property == null) {
			logger.severe("Field has no property:" + id);
			result = false;
		}

		if (name == null) // if not explicitly set, use id as string id
			nameKey = id;
		setAccessorMethods();
		map = Map.class.isAssignableFrom(internalType); // see if map

		if (isWork()) {
			setExternalType(Work.class);
		} else if (isDuration()) {
			setExternalType(Duration.class);
		} else if (isDate()) {
			setExternalType(Date.class);
		} else if (isMoney() && !isRate()) {
			setExternalType(Money.class);
		}

		displayType = (externalType == null) ? internalType : externalType;

		if (displayType != null && displayType.isPrimitive()) {
			displayType = ClassUtils.primitiveToObjectClass(displayType);
			externalType = displayType; // is this necessary?
		}
		if (finder != null) {
			finderMethod = ClassUtils.staticMethodFromFullName(finder, new Class<?>[] { Object.class, Object.class });
			if (finderMethod == null)
				Field.logger.severe("invalid finder method " + finder + " for field" + getDefaultName());

		}
		if (columnWidth == 0)
			columnWidth = getDefaultColumnWidth();
		if (svgColumnWidth == 0)
			svgColumnWidth = getSvgDefaultColumnWidth();

		return result;
	}

	public void setType(String type) {
		try {
			setExternalType(Class.forName(type));
		} catch (ClassNotFoundException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		}
	}
	/**
	 * @return Returns the name.
	 */
	public String getName() {
		if (getAlias() != null)
			return getAlias();
		return getDefaultName();
	}

	public String getDefaultName() {
		if (name != null || nameKey == null)
			return name;
		long generation = Messages.generation();
		if (translatedName == null || translatedGeneration != generation) {
			translatedName = Messages.getString(nameKey).replaceFirst("#", nameIndex);
			translatedGeneration = generation;
		}
		return translatedName;
	}
	public boolean isBoolean() {
		return getDisplayType() == Boolean.class;
	}

	/**
	 * @return Returns the duration.
	 */
	public boolean isDuration() {
		return duration;
	}

	/**
	 * @param duration
	 *            The duration to set.
	 */
	public void setDuration(boolean duration) {
		this.duration = duration;
	}

	/**
	 * @return Returns the callValidateOnClear.
	 */
	public boolean isCallValidateOnClear() {
		return callValidateOnClear;
	}

	/**
	 * @param callValidateOnClear
	 *            The callValidateOnClear to set.
	 */
	public void setCallValidateOnClear(boolean callValidateOnClear) {
		this.callValidateOnClear = callValidateOnClear;
	}

	/**
	 * @return Returns the cantReset.
	 */
	public boolean isCantReset() {
		return cantReset;
	}

	/**
	 * @param cantReset
	 *            The cantReset to set.
	 */
	public void setCantReset(boolean cantReset) {
		this.cantReset = cantReset;
	}

	/**
	 * @return Returns the money.
	 */
	public boolean isMoney() {
		return money;
	}

	/**
	 * @param money
	 *            The money to set.
	 */
	public void setMoney(boolean money) {
		this.money = money;
	}

	/**
	 * @return Returns the defaultValue.
	 */
	public Object getDefaultValue() {
		return defaultValue;
	}

	/**
	 * @param defaultValue
	 *            The defaultValue to set.
	 */
	public void setDefaultValue(Object defaultValue) {
		this.defaultValue = defaultValue;
	}

	/**
	 * @return Returns the dontLimitToChoices.
	 */
	public boolean isDontLimitToChoices() {
		return dontLimitToChoices;
	}

	/**
	 * @param dontLimitToChoices
	 *            The dontLimitToChoices to set.
	 */
	public void setDontLimitToChoices(boolean dontLimitToChoices) {
		this.dontLimitToChoices = dontLimitToChoices;
	}

	/**
	 * @return Returns the formula.
	 */
	public boolean isFormula() {
		return formula != null;
	}

	/**
	 * @param formula
	 *            The formula to set.
	 */
	public void setFormula(String formulaName, String variableName, String formulaText) {
		formula = FormulaFactory.addScripted("Field", formulaName, variableName, formulaText);
	}

	public void clearFormula() {
		formula = null;
	}

	public Object evaluateFormula(Object object) {
		try {
			return formula.evaluate(object);
		} catch (InvalidFormulaException e) {
			logger.severe("Formula is invalid " + formula.getText());
			return null;
		}
	}

	/**
	 * @return Returns the hideZeroValues.
	 */
	public boolean isHideZeroValues() {
		return hideZeroValues;
	}

	/**
	 * @param hideZeroValues
	 *            The hideZeroValues to set.
	 */
	public void setHideZeroValues(boolean hideZeroValues) {
		this.hideZeroValues = hideZeroValues;
	}

	/**
	 * @return Returns the password.
	 */
	public boolean isPassword() {
		return password;
	}

	/**
	 * @param password
	 *            The password to set.
	 */
	public void setPassword(boolean password) {
		this.password = password;
	}

	/**
	 * @return Returns the percent.
	 */
	public boolean isPercent() {
		return percent;
	}

	/**
	 * @param percent
	 *            The percent to set.
	 */
	public void setPercent(boolean percent) {
		this.percent = percent;
	}

	/**
	 * @param readOnly
	 *            The readOnly to set.
	 */
	public void setReadOnly(boolean readOnly) {
		this.readOnly = readOnly;
	}

	/**
	 * @return Returns the scalar.
	 */
	public boolean isScalar() {
		return scalar;
	}

	/**
	 * @param scalar
	 *            The scalar to set.
	 */
	public void setScalar(boolean scalar) {
		this.scalar = scalar;
	}

	/**
	 * @return Returns the vector.
	 */
	public boolean isVector() {
		return vector;
	}

	/**
	 * @param vector
	 *            The vector to set.
	 */
	public void setVector(boolean vector) {
		this.vector = vector;
	}

	/**
	 * @return Returns the indexes.
	 */
	public int getIndexes() {
		return indexes;
	}

	/**
	 * @param indexes
	 *            The indexes to set.
	 */
	public void setIndexes(int indexes) {
		this.indexes = indexes;
	}

	/**
	 * Set the array size of the custom field this applies to
	 *
	 * @param boundsField
	 */
	public void setBoundsField(String boundsField) {
		if (indexes>0) //Pb with IBM JDK, some boundsField with indexes=0 are reseting some settings
		ClassUtils.setStaticField(boundsField, indexes);
	}

	/**
	 * @return Returns the index.
	 */
	public int getIndex() {
		return index;
	}

	/**
	 * @param index
	 *            The index to set.
	 */
	public void setIndex(int index) {
		this.index = index;
	}

	public boolean isIndexed() {
		return indexes != 0;
	}


	public Object clone()  {
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
			return null;
		}
	}

	public Field createIndexedField(int index) {
		Field indexedField = (Field) clone();
		indexedField.setIndex(index);
		String indexSuffix = "";
		if (indexedField.isZeroBasedIndex()) {
			if (index > 0)
				indexSuffix += index;
		} else {
			indexSuffix += index + 1;
		}
		indexedField.setId(getId().replaceFirst("#", indexSuffix));
		if (getAlias() == null && name == null && nameKey != null) {
			indexedField.nameIndex = indexSuffix;
			indexedField.translatedName = null;
		} else {
			indexedField.setName(getName().replaceFirst("#", indexSuffix));
		}
		return indexedField;
	}
	/**
	 * Make a new field with an integrated context that uses the given interval
	 * @param f
	 * @param interval
	 * @return
	 */
	public static Field createIntervalField(Field f, Interval interval) {
		FieldContext fieldContext = new FieldContext();
		fieldContext.setInterval(interval);
		Field field =(Field) f.clone();
		field.specialFieldContext = fieldContext; // keep the interval-configured context (issue #166)
		return field;
	}

	// DateTimeFormatter is immutable and safe to share across EDT/import threads.
	private static final DateTimeFormatter DAY_OF_WEEK_FORMAT = DateTimeFormatter.ofPattern("E", Locale.getDefault())
			.withZone(ZoneId.systemDefault());
	public String getLabel() {
		if (specialFieldContext == null)
			return getName();
		long start = specialFieldContext.getInterval().getStart();
		return DAY_OF_WEEK_FORMAT.format(Instant.ofEpochMilli(start));
	}


	/**
	 * @return Returns the date.
	 */
	public boolean isDate() {
		return date;
	}

	/**
	 * @param date
	 *            The date to set.
	 */
	public void setDate(boolean date) {
		this.date = date;
	}

	/** Use the same total name order as field pickers. Numeric name segments sort naturally;
	 * unfinished fields without names/IDs retain their index order without overflow. */
	public int compareTo(Field to) {
		return FieldDictionary.displayOrder().compare(this, to);
	}

	/**
	 * Sets each object in a collection to value. Exceptions are ignored
	 *
	 * @param collection
	 * @param value
	 */
	public void setValueForEach(Collection<?> collection, Object value, FieldContext context, Object eventSource) {
		if (context == null)
			context = specialFieldContext;
		if (collection == null)
			return;
		for (Object current : collection) {
			try {
				setValue(current, eventSource, value, context);
			} catch (FieldParseException e) {
				logger.log(Level.SEVERE, "Unexpected error", e);
			}
		}

	}

	/**
	 * Given a collection, if each elements shares the same value for this
	 * field, the value is returned, Otherwise null is returned.
	 *
	 * @param collection
	 * @param useMultipleValue
	 *            If true, the default value will be used if no elements or
	 *            values differ
	 * @return
	 */
	public Object getCommonValue(Collection<?> collection, boolean useMultipleValue, boolean text) {
		if (collection == null)
			return null;
		Object value = null;
		Object currentValue;
		Comparator<Object> comparatorToUse = (text ? ClassUtils.naturalComparator() : getComparator());
		for (Object current : collection) {
			if (text)
				currentValue = getText(current, null);
			else
				currentValue = getValue(current, null);
			if (value == null)
				value = currentValue;
			else if (0 != comparatorToUse.compare(currentValue, value)) {
				value = null;
				break;
			}
		}
		if (value == null && useMultipleValue) {
			value = getMultipleValueForType();
		}
		return value;
	}

	/**
	 * Given a collection, return the text for a field if each elements shares
	 * the same value, otherwise return "--"
	 *
	 * @param collection
	 * @return
	 */
	public String getCommonValueString(Collection<?> collection) {
		if (collection == null || collection.size() == 0)
			return null;
		Object common = getCommonValue(collection, false, true);
		if (common == null)
			return MULTIPLE_VALUES;
		else
			return common.toString();
	}

	public Object findFirstInCollection(Object value, Collection<?> collection) {
		for (Object current : collection) {
			if (0 == getComparator().compare(getValue(current, null), value))
				return current;
		}
		return null;
	}

	public Object[] findAllInCollection(Object value, Collection<?> collection) {
		ArrayList<Object> result = new ArrayList<>();
		for (Object current : collection) {
			if (0 == getComparator().compare(getValue(current, null), value))
				result.add(current);
		}
		return result.toArray();
	}

	/**
	 * @return Returns the work.
	 */
	public boolean isWork() {
		return work;
	}

	public boolean isDurationOrWork() {
		return isWork() || isDuration();
	}

	/**
	 * @param work
	 *            The work to set.
	 */
	public void setWork(boolean work) {
		setDuration(work); // work is always a duration too
		this.work = work;
	}

	public void setFinder(String finder) {
		this.finder = finder;
	}

	public Object find(Object key, Collection<?> container) {
		if (finderMethod == null)
			return findFirstInCollection(key, container);

		try {
			return finderMethod.invoke(null, new Object[] { key, container });
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * Compare two objects using this field. In this way i
	 */
	public int compare(Object arg0, Object arg1) {
		return getComparator().compare(getValue(arg0, null), getValue(arg1, null));
	}

	/**
	 * @return Returns the value.
	 */
	public boolean isRate() {
		return rate;
	}

	/**
	 * @param value
	 *            The value to set.
	 */
	public void setRate(boolean rate) {
		this.rate = rate;
	}

	/**
	 * @return Returns the zeroBasedIndex.
	 */
	public boolean isZeroBasedIndex() {
		return zeroBasedIndex;
	}

	/**
	 * @param zeroBasedIndex
	 *            The zeroBasedIndex to set.
	 */
	public void setZeroBasedIndex(boolean zeroBasedIndex) {
		this.zeroBasedIndex = zeroBasedIndex;
	}

	public double getScaleFactor(DurationDefaults defaults) {
		if (isWork() || isDuration()) {
			if (defaults != null)
				return defaults.millisPerDay();
			return CalendarOption.getInstance().getMillisPerDay();
		}
		return 1.0;
	}

	public Format getFormat() {
		return getFormat(null);
	}

	public Format getFormat(Object object) {
		if (isWork()) {
			return DurationFormat.getWorkInstance();
		} else if (isRate()) {
			// A material quantity is a number of units, not a percentage; the cell editor makes the same choice.
			boolean labor = !(object instanceof CanSupplyRateUnit unit) || unit.getTimeUnitLabel() == null;
			return RateFormat.getInstance(object, isMoney(), labor && isPercent(), true);
		} else if (isMoney()) {
			return Money.getMoneyFormatInstance();
		} else if (isDuration()) {
			return DurationFormat.getInstance();
		} else if (isPercent()) {
			return PercentFormat.getInstance();
		} else if (isDate()) {
			return EditOption.getInstance().getDateFormat();
		} else if (displayType == Double.class || displayType == Float.class || displayType == Integer.class) {
			return NumberFormat.getInstance(Locale.getDefault());
		}
		return null;
	}

	private Format getSecondaryFormat(Object object) {
		if (isMoney())
			return NumberFormat.getInstance(Locale.getDefault());
		return null;

	}
	public boolean isNumber() {
		return  displayType == Double.class
				|| displayType == Float.class
				|| displayType == Integer.class
				|| displayType == Long.class;

	}

	public static Object value(Field field, Node node, NodeModel nodeModel) {
		return field.getValue(node, nodeModel, null);
	}

	public static Object value(Field field, Object object) {
		return field.getValue(object, null);
	}

	/**
	 * @return Returns the property.
	 */
	public String getProperty() {
		return property;
	}

	/**
	 * @return Returns the referencedObjectProperty.
	 */
	public String getReferencedObjectProperty() {
		return referencedObjectProperty;
	}

	/**
	 * @param referencedObjectProperty
	 *            The referencedObjectProperty to set.
	 */
	public void setReferencedObjectProperty(String referencedObjectProperty) {
		this.referencedObjectProperty = referencedObjectProperty;
	}

	/**
	 * @return Returns the referencedIdProperty.
	 */
	public String getReferencedIdProperty() {
		return referencedIdProperty;
	}

	/**
	 * @param referencedIdProperty
	 *            The referencedIdProperty to set.
	 */
	public void setReferencedIdProperty(String referencedIdProperty) {
		this.referencedIdProperty = referencedIdProperty;
	}

	public Object getValueFromProperty(Object obj) {
		if (property == null)
			return null;
		try {
			return ClassUtils.getSimpleProperty(obj, property);
		} catch (Exception e) { //claur
		}
		return null;

	}

	public Object getReferencedObject(Object obj) {
		if (referencedObjectProperty == null)
			return null;
		try {
			return ClassUtils.getSimpleProperty(obj, referencedObjectProperty);
		} catch (Exception e) { //claur
		}
		return null;
	}

	public Long getReferencedId(Object obj) {
		Long result = null;
		if (referencedIdProperty != null) {
			try {
				result = (Long) ClassUtils.getSimpleProperty(obj, referencedIdProperty);
			} catch (Exception e) { //claur
			}
		}
		return result;
	}

	public boolean isLink() {
		return referencedObjectProperty != null
		|| referencedIdProperty != null;
	}

	/**
	 * @return Returns the memo.
	 */
	public boolean isMemo() {
		return memo;
	}

	/**
	 * @param memo
	 *            The memo to set.
	 */
	public void setMemo(boolean memo) {
		this.memo = memo;
	}

	/**
	 * @return Returns the nameField.
	 */
	public boolean isNameField() {
		return nameField;
	}

	/**
	 * @param nameField
	 *            The nameField to set.
	 */
	public void setNameField(boolean nameField) {
		this.nameField = nameField;
	}

	public final String getErrorMessage() {
		return errorMessage;
	}

	public final void setErrorMessage(String errorMessage) {
		this.errorMessage = errorMessage;
	}

	public boolean isStandardType() {
		boolean nonStandard = isDuration() || isRate() || hasOptions() || isMoney();
		return !nonStandard;
	}

	final public boolean isDynamicOptions() {
		return dynamicOptions;
	}

	final public void setDynamicOptions(boolean dynamicOptions) {
		this.dynamicOptions = dynamicOptions;
	}

	/**
	 * Copies field data from one object to another. Does not copy read only
	 * fields
	 *
	 * @param to
	 * @param from
	 */
	public void copyData(Object to, Object from) {
		if (isReadOnly(to, null))
			return;
		Object value = getValue(from, null);
		setValue(to, null, value);
	}

	/**
	 * Copies multiple fields from one object to another
	 *
	 * @param fieldArray
	 * @param to
	 * @param from
	 */
	public static void copyData(Collection<Field> fieldArray, Object to, Object from) {
		for (Field field : fieldArray) {
			field.copyData(to, from);
		}

	}

	/**
	 * Copies data from a map which contains Field Ids (e.g. Field.work) as keys
	 * and values (either string or object) to the destination to. Read Only
	 * fields are ignored.
	 *
	 * @param to
	 * @param fromMap
	 * @throws FieldParseException
	 */
	public static void copyData(Object to, Map<String, ?> fromMap) throws FieldParseException {
		FieldContext context;
		for (String fieldId : fromMap.keySet()) {
			Field field = Configuration.getFieldFromId(fieldId);
			context = field.specialFieldContext;
			if (!field.isReadOnly(to, context)) {
				Object data = fromMap.get(fieldId);
				if (data instanceof String)
					field.setText(to, (String) data, context);
				else
					field.setValue(to, data, context);
			}
		}
	}

	/**
	 * Copies a set of fields, defined by the fieldArray to a map with their
	 * values
	 *
	 * @param toMap
	 * @param from
	 * @param fieldArray
	 */
	public static void copyData(Map<String, String> toMap, Object from, Collection<Field> fieldArray) {
		FieldContext context = null;
		for (Field field : fieldArray) {
			context = field.specialFieldContext;
			String value = field.getText(from, context);
			toMap.put(field.getId(), value);
		}

	}

	public final boolean isHasToolTip() {
		return hasToolTip;
	}

	public final void setHasToolTip(boolean hasToolTip) {
		this.hasToolTip = hasToolTip;
	}

	public final boolean isMap() {
		return map;
	}

	public final String getExtraCategory() {
		return extraCategory;
	}

	public final void setExtraCategory(String extraCategory) {
		this.extraCategory = extraCategory;
	}
	public boolean isExtra() {
		return extraCategory != null;
	}
	public Object convertValueForExport(Object value) {
		return FieldTextFormat.convertValueForExport(value);
	}

	public final String getUrl() {
		return url;
	}

	public final void setUrl(String url) {
		this.url = url;
	}

	public final boolean isHyperlink() {
		return getUrl() != null;
	}

	public final boolean isValidOnObjectCreate() {
		return validOnObjectCreate;
	}

	public final void setValidOnObjectCreate(boolean validOnObjectCreate) {
		this.validOnObjectCreate = validOnObjectCreate;
	}

	public final boolean isDirtiesWholeDocument() {
		return dirtiesWholeDocument;
	}

	public final void setDirtiesWholeDocument(boolean dirtiesWholeDocument) {
		this.dirtiesWholeDocument = dirtiesWholeDocument;
	}

	public final String getAction() {
		return action;
	}

	public final void setAction(String action) {
		this.action = action;
	}

	public void invokeAction(Object obj) {
		if (action == null || obj == null)
			return;
		Object value = getValue(obj,null);
		if (value instanceof Hyperlink hyperlink)
			hyperlink.invoke();
	}

	public final boolean isImage() {
		return image;
	}

	public final void setImage(boolean image) {
		this.image = image;
	}
	public String dump() {
		return ToStringBuilder.reflectionToString(this);
	}

	public FieldContext getSpecialFieldContext() {
		return specialFieldContext;
	}

	public void setSpecialFieldContext(FieldContext specialFieldContext) {
		this.specialFieldContext = specialFieldContext;
	}
	public Comparator<Object> getComparator(boolean ascending) {
		if (ascending)
			return this;
		return (o1, o2) -> compare(o2, o1);
	}
	public boolean isComparable() {
		return !isImage();
	}

	public OptionsFilter getFilter() {
		return filter;
	}

	public void setFilter(OptionsFilter filter) {
		this.filter = filter;
	}

	public FieldAccessible getAccessControl() {
		return accessControl;
	}

	public void setAccessControl(FieldAccessible accessControl) {
		this.accessControl = accessControl;
	}

	public boolean isAuthorized(int role){
		return accessControl==null||accessControl.isAuthorized(role);
	}

	public boolean isGraphical() {
		return graphical;
	}

	public void setGraphical(boolean graphical) {
		this.graphical = graphical;
	}

	public String getLookupTypes() {
		return lookupTypes;
	}

	public void setLookupTypes(String lookupTypes) {
		this.lookupTypes = lookupTypes;
	}


	public static String getMetadataStringHeader() {
		return "Name"
		+ "\t" + "Id (for API)"
		+ "\t" + "API type"
		+ "\t" + "POD type"
		+ "\t" + "Read Only"
		+ "\t" + "Notes";

	}
	public String getMetadataString() {
		String result = getName()
		+ "\t" + getIdWithoutPrefix()
		+ "\t" + internalTypeName()
		+ "\t" + typeName()
		+ "\t" + isReadOnly()
		+ "\t";
		if (hasDynamicSelect()) {
			result += "Choices are dynamic";
		} else if (select != null) {
			result += select.documentOptions();
		}
		return result;
	}

	public boolean isStartValue() {
		return startValue;
	}

	public void setStartValue(boolean startValue) {
		this.startValue = startValue;
	}

	public boolean isEndValue() {
		return endValue;
	}

	public void setEndValue(boolean endValue) {
		this.endValue = endValue;
	}

	public boolean isDateOnly() {
		return dateOnly;
	}

	public void setDateOnly(boolean dateOnly) {
		this.dateOnly = dateOnly;
	}

	public String getHelp() {
		return help;
	}

	public void setHelp(String help) {
		this.help = help;
	}

	public String getAlias() {
		return alias;
	}

	public void setAlias(String alias) {
		this.alias = alias;
	}

	public boolean isCustom() {
		return custom;
	}

	public void setCustom(boolean custom) {
		this.custom = custom;
	}

	public String getSummaryType() {
		if (isStartValue())
			return "min";
		if (isEndValue())
			return "max";
		int summary = getGroupSummary();
		if (summary == SummaryNames.NONE)
			summary = getSummary();
		return switch (summary) {
			case SummaryNames.SUM -> "sum";
			case SummaryNames.COUNT_ALL, SummaryNames.COUNT_FIRST_SUBLEVEL, SummaryNames.COUNT_NONSUMMARIES -> "count";
			case SummaryNames.AVERAGE, SummaryNames.AVERAGE_FIRST_SUBLEVEL -> "average";
			default -> null;
		};
	}


}
