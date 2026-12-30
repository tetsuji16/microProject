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
package com.microproject.model.assignment;

import java.text.FieldPosition;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.Collection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.microproject.association.AssociationFormat;
import com.microproject.association.AssociationFormatParameters;
import com.microproject.association.AssociationList;
import com.microproject.configuration.Settings;
import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldParseException;
import com.microproject.options.GeneralOption;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;


public class AssignmentFormat extends AssociationFormat {
	private static final long serialVersionUID = 1941290733811499767L;

	public static AssignmentFormat getInstance(AssociationFormatParameters parameters) {
		return new AssignmentFormat(parameters);
	}
	
	private final boolean preview;
	// Prospective resources share the read-only default work resource during preview.
	// Remember whether their typed identifiers actually denote more than one person.
	private String firstProspectiveIdentifier;
	private boolean hasSeveralProspectiveResources;

	private AssignmentFormat(AssociationFormatParameters parameters) {
		this(parameters, false);
	}

	private AssignmentFormat(AssociationFormatParameters parameters, boolean preview) {
		super(parameters);
		this.preview = preview;
	}

	/** Validate every token without allocating a resource, before the setter opens an undo group. */
	public void validateInitialRecordedWork(String text) throws FieldParseException {
		if (!(parameters.getThisObject() instanceof NormalTask task) || text.trim().isEmpty()) return;
		var dryRun = new AssignmentFormat(parameters, true);
		var proposed = AssociationList.parseValidatedAssociations(text, dryRun);
		if (task.getSchedulingType() != SchedulingType.Kind.FIXED_WORK.code()) return;
		Assignment prior = task.findAssignment(ResourceImpl.getUnassignedInstance());
		if (prior == null || (prior.getActualWork(null) == 0L && task.getActualWork(null) == 0L)) return;
		if (dryRun.hasSeveralProspectiveResources || proposed.size() != 1
				|| !AssignmentService.canTransferRecordedWork(task, prior, (Assignment) proposed.getFirst()))
			throw new FieldParseException(Messages.getString("Message.cannotAssignRecordedWork"));
	}

	private String getErrorMessage(String text) {
		return Messages.getString("Message.invalidAssignments");
	}

	private static String typePatternString =  	
		 	"\\s*" // optional whitespace before 
			+ "(" // group1 
				+ "[^" + Messages.getString("Symbol.leftBracketRegex") + "]+" // anything, aside from bracket
			+ ")" // end of group1	
			+ "(?:" // non grouping
				+ Messages.getString("Symbol.leftBracketRegex") // open bracket
				+ "(" // group 2
					+ "\\d+" // one or more digits
					+ ".*" // room here for option percent
				+ ")" // group 2					
				+ Messages.getString("Symbol.rightBracketRegex") // clost bracket
			+ ")?"
		+ "\\s*" // optional white space
		 ;
	
	
	private static Pattern pattern = Pattern.compile(typePatternString);
	
	private static final Pattern FULL_WIDTH_UNITS = Pattern.compile("^(.*?)[\\[\uFF3B]([^\\]\uFF3D]*)[\\]\uFF3D](\\s*)$", Pattern.DOTALL);

	/**
	 * Converts a units suffix typed with an IME (full-width brackets, digits or percent sign)
	 * to its ASCII form.  The resource name before the suffix is kept exactly as typed.
	 */
	static String normalizeUnitsSyntax(String text) {
		Matcher matcher = FULL_WIDTH_UNITS.matcher(text);
		if (!matcher.matches())
			return text;
		return matcher.group(1) + "[" + com.microproject.util.FullWidthInput.normalize(matcher.group(2)) + "]" + matcher.group(3);
	}

	// The formatter is scoped to one association edit. Record an identity plan only
	// for ambiguous labels; unique and newly created labels follow their normal path.
	private transient Map<String, ArrayDeque<Resource>> ambiguousTargets;

	@Override
	protected void prepareElements(String[] elements) throws ParseException {
		ambiguousTargets = new TreeMap<>((a, b) -> parameters.getIdField().getComparator().compare(a, b));
		if (!(parameters.getThisObject() instanceof NormalTask task) || !parameters.isLeftAssociation()) return;
		var counts = new TreeMap<String, Integer>((a, b) -> parameters.getIdField().getComparator().compare(a, b));
		for (String element : elements) {
			Matcher matcher = pattern.matcher(normalizeUnitsSyntax(element));
			if (!matcher.matches()) throw new ParseException(getErrorMessage(element), 0);
			counts.merge(matcher.group(1), 1, Integer::sum);
		}
		var resources = getContainer(true);
		for (var entry : counts.entrySet()) {
			Object[] matches = parameters.getIdField().findAllInCollection(entry.getKey(), resources);
			if (matches.length < 2) continue;
			List<Resource> retained = retainedMatches(task, matches);
			if (retained.isEmpty() || retained.size() != entry.getValue()
					|| (parameters.isAllowDetailsEntry() && retained.size() != 1))
				throw ambiguousIdentifier();
			ambiguousTargets.put(entry.getKey(), new ArrayDeque<>(retained));
		}
	}

	@Override
	protected void finishElements() {
		ambiguousTargets = null;
	}

	private static List<Resource> retainedMatches(NormalTask task, Object[] matches) {
		List<Resource> retained = new ArrayList<>();
		for (Object match : matches) {
			Resource resource = (Resource) match;
			if (task.findAssignment(resource) != null) retained.add(resource);
		}
		return retained;
	}

	private ParseException ambiguousIdentifier() {
		return new ParseException(Messages.getString("Message.ambiguousAssignmentResource"), 0);
	}

	private Object resolveTypedResource(String identifier) throws ParseException {
		if (ambiguousTargets != null) {
			var targets = ambiguousTargets.get(identifier);
			if (targets != null) {
				if (targets.isEmpty()) throw ambiguousIdentifier();
				return targets.removeFirst();
			}
		}
		if (parameters.getThisObject() instanceof NormalTask task && parameters.isLeftAssociation()) {
			Object[] matches = parameters.getIdField().findAllInCollection(identifier, getContainer(true));
			if (matches.length > 1) {
				List<Resource> retained = retainedMatches(task, matches);
				if (retained.size() != 1) throw ambiguousIdentifier();
				return retained.getFirst();
			}
			return matches.length == 0 ? null : matches[0];
		}
		return parameters.getIdField().find(identifier, getContainer(parameters.isLeftAssociation()));
	}

	private Object doParse(String string, ParsePosition pos) throws ParseException {
		Matcher matcher = pattern.matcher(normalizeUnitsSyntax(string.substring(pos.getIndex())));
		if (!matcher.matches())
			throw new ParseException(getErrorMessage(string), pos.getIndex());
		
		// group 1 is resource name
		// group 2 is percent

		
		Object found = resolveTypedResource(matcher.group(1));
 
		// For preview only, parse a new name as the default work resource, without changing the pool.
		if (found == null) {
			if (!GeneralOption.getInstance().isAutomaticallyAddNewResourcesAndTasks())
				throw new ParseException(getErrorMessage(string), pos.getIndex());
			if (preview) {
				String identifier = matcher.group(1);
				if (firstProspectiveIdentifier == null) firstProspectiveIdentifier = identifier;
				else if (parameters.getIdField().getComparator().compare(firstProspectiveIdentifier, identifier) != 0)
					hasSeveralProspectiveResources = true;
				found = ResourceImpl.getUnassignedInstance();
			} else {
				found = createNewObject(parameters.isLeftAssociation());
				
				if (found == null) // if couldn't create, such as trying to create a task on resource pool
					throw new ParseException(getErrorMessage(string), pos.getIndex());	
				try {
					parameters.getIdField().setText(found,matcher.group(1),null);
					// A resource entered in the task-sheet Resource Names field is a
					// real local work resource, not merely an assignment placeholder.
					// The generic field setter does not populate Resource.name for a
					// newly created resource, so preserve the typed name explicitly.
					if (found instanceof Resource resource && "Field.name".equals(parameters.getIdField().getId()))
						resource.setName(matcher.group(1));
				} catch (FieldParseException e) {
					throw new ParseException(e.getMessage(), pos.getIndex());
				}
			}
		}
		
		double percent = 1.0D;
		Resource resource = (Resource)(parameters.isLeftAssociation() ? found : parameters.getThisObject());
		Rate rate = null;
		if (matcher.group(2) != null) { // if text was empty use default
			if (!getParameters().isAllowDetailsEntry())
				throw new ParseException(Messages.getString("Message.cannotEnterUnits"),0);
			RateFormat format = resource.getRateFormat();
			rate = format.percent ? RateFormat.parseCompletePercent(matcher.group(2))
				: (Rate) format.parseObject(matcher.group(2));
			if (rate == null)
				throw new ParseException(getErrorMessage(string), pos.getIndex());
			percent = rate.getValue();
		} else if (resource.isMaterial() || resource.isCost()) {
			rate = new Rate(1,TimeUnit.NON_TEMPORAL);
		}
		Assignment ass = Assignment.getInstance((Task) (parameters.isLeftAssociation() ? parameters.getThisObject() : found),
										resource,
									  	percent,
										0);
		if (rate != null)
			ass.detail.setRate(rate);
		return ass;
	}
	public Object parseObject(String string, ParsePosition pos) {
		try {
			return doParse(string, pos);
		} catch (ParseException e) {
			parameters.setError(e.getMessage());
			return null;
		} catch (RuntimeException e) {
			parameters.setError(e.getMessage());
			return null;
		}
	}

	/**
	 * convert to text.  The format is either, John or John[50%] 
	 */
	public StringBuffer format(Object assignmentObject,	StringBuffer string, FieldPosition fieldPos) {
		Assignment assignment = (Assignment)assignmentObject;
		Object showObject = ((parameters.isLeftAssociation()) ? (Object)assignment.getResource() : (Object)assignment.getTask());
		string.append(parameters.getIdField().getValue(showObject,null));
		if (parameters.isEncloseInBrackets()) {
			double units = assignment.getUnits();
			if (units != 1D) {
				string.append(Settings.LEFT_BRACKET);
				string.append(assignment.getRateFormat().format(assignment.getRate()));
				string.append(Settings.RIGHT_BRACKET);
			}
		}
		return string;
	}

	protected Collection<Resource> getContainer(boolean left) {
		if (left)
			return ((Task) parameters.getThisObject()).getProject().getResourcePool().getResourceList();
		throw new IllegalArgumentException("Assignment parsing for the right side is not supported");
	}

	protected Object createNewObject(boolean left) {
		if (left)
			return ((Task) parameters.getThisObject()).getProject().getResourcePool().createScriptedResource();
		throw new IllegalArgumentException("Assignment parsing for the right side is not supported");
	}
	
}
