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
package com.microproject.model.dependency;

import java.text.FieldPosition;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.Collection;

import com.microproject.association.AssociationFormat;
import com.microproject.association.AssociationFormatParameters;
import com.microproject.configuration.Settings;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;


public class DependencyFormat extends AssociationFormat {
	private static final long serialVersionUID = 1965022191348537616L;

	public static DependencyFormat getInstance(AssociationFormatParameters parameters) {
		return new DependencyFormat(parameters);
	}
	
	private DependencyFormat(AssociationFormatParameters parameters) {
		super(parameters);
	}
	
	
	private String getErrorMessage(String text) {
		String errorMessage = MessageFormat.format(Messages.getString("Message.invalidDependency.mf"),
			new Object[] {parameters.isLeftAssociation() ?
					Messages.getString("Text.predecessor") : 
					Messages.getString("Text.successor")});
		return errorMessage;
	}
	// NumberFormat/DecimalFormat is not thread-safe; use a fresh instance per call (issue #184).
	private Object doParse(String string, ParsePosition pos) throws ParseException {
		Long number = (Long) NumberFormat.getIntegerInstance().parseObject(string, pos);
		if (number == null)
			throw new ParseException(getErrorMessage(string), pos.getIndex());
		
		Object found = null;
		Collection<?> container = getContainer(parameters.isLeftAssociation());
		if (container != null)
			found = parameters.getIdField().find(number,container);

		if (found == null) {
			// A dependency entry is a reference to an existing task.  Creating a
			// task while parsing a failed link input changes the document before the
			// user can correct the error and can make the edit appear successful.
			// The automatic-create option remains applicable to resource names.
			throw new ParseException(getErrorMessage(string), pos.getIndex());
		}
		Integer type = (Integer) DependencyType.Format.getInstance().parseObject(string, pos);
		
		if (type == null)
			throw new ParseException(getErrorMessage(string), pos.getIndex());

		Duration duration;
		String durationPart = string.substring(pos.getIndex()).trim();

		if (durationPart.length() == 0) { // if a duration was entered, use it, otherwise 0
			duration = Duration.ZERO;
		} else {
			duration = (Duration) DurationFormat.getProjectInstance().parseObject(string, pos,
				durationDefaults(parameters.getThisObject()));
			if (duration == null)
				throw new ParseException(getErrorMessage(string), pos.getIndex());
		}
		Dependency parsed = Dependency.getInstance(	parameters.isLeftAssociation() ? (HasDependencies)found : parameters.getAssociationObject(),
										parameters.isLeftAssociation() ? parameters.getAssociationObject() : (HasDependencies)found,
									  	type.intValue(),
										duration.getEncodedMillis());
		parsed(parsed, durationPart);
		return parsed;
	}
	// Observe the original suffix before AssociationList coalesces duplicate endpoints.
	void parsed(Dependency dependency, String suffix) { }

	static DependencyFormat observing(AssociationFormatParameters parameters,
			java.util.function.BiConsumer<Dependency, String> receipt) {
		return new DependencyFormat(parameters) {
			private static final long serialVersionUID = 1L;
			@Override void parsed(Dependency dependency, String suffix) { receipt.accept(dependency, suffix); }
		};
	}

	static String lagText(long lag, Object owner) {
		return Duration.isZero(lag) ? "" : ((DurationFormat) DurationFormat.getSignedInstance())
			.format(new Duration(lag), new StringBuffer(), new FieldPosition(0), durationDefaults(owner)).toString();
	}

	public Object parseObject(String string, ParsePosition pos) {
		try {
			return doParse(string, pos);
		} catch (ParseException e) {
			parameters.setError(e.getMessage());
			return null;
		}
	}

	/**
	 * convert to text.  The format is either, 123, 123FF, or 123FS-1d 
	 */
	public StringBuffer format(Object dependencyObject,	StringBuffer string, FieldPosition fieldPos) {
		Dependency dependency = (Dependency)dependencyObject;
		Task task = (Task) ((parameters.isLeftAssociation()) ? dependency.getPredecessor() : dependency.getSuccessor());
		string.append(parameters.getIdField().getValue(task,null));
		boolean hasLag = !Duration.isZero(dependency.getLag());

		StringBuilder details = new StringBuilder();
		if (!DependencyType.isDefault(dependency.getDependencyKind()) || hasLag)
			details.append(DependencyType.mapValueToString( Integer.valueOf(dependency.getDependencyType())));

		if (hasLag) details.append(lagText(dependency.getLag(), parameters.getThisObject()));
		if (details.length() != 0) {
			if (parameters.isEncloseInBrackets())
				string.append(Settings.LEFT_BRACKET);
			string.append(details);
			if (parameters.isEncloseInBrackets())
				string.append(Settings.RIGHT_BRACKET);
		}
		return string;
	}

	/**
	 * Lags are shown and entered in the day length of the project that owns the row's task, for both display
	 * and parsing, so a displayed lag typed back keeps its milliseconds even when the linked task belongs to
	 * a project with a different day length. The
	 * defaults are resolved from the task each time, so a project's changed day length is used at once.
	 * Without a project, null keeps the application-wide setting.
	 */
	private static DurationDefaults durationDefaults(Object task) {
		return task instanceof Task owner && owner.getProject() != null ? owner.getProject().getDurationDefaults() : null;
	}

	protected Collection<Task> getContainer(boolean left) {
		return ((Task) parameters.getThisObject()).getProject().getTaskList();
	}

	@Override
	protected Object createNewObject(boolean left) {
		// Dependency parsing is intentionally strict; unresolved task references
		// must be reported instead of creating a task as a side effect.
		return null;
	}
}
