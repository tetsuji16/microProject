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
package com.microproject.ui.dialog.calendar;

import java.awt.Color;
import java.awt.Component;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.Reader;
import java.nio.file.Files;
import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Iterator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.ButtonGroup;
import javax.swing.ComboBoxModel;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JTextArea;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import com.microproject.undo.EditSupport;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.contrib.calendar.ContribIntervals;
import com.microproject.ui.dialog.AbstractDialog;
import com.microproject.ui.dialog.ButtonPanel;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.configuration.Settings;
import com.microproject.model.calendar.CalendarExceptionImporter;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.DayDescriptor;
import com.microproject.model.calendar.InvalidCalendarException;
import com.microproject.model.calendar.WorkRangeException;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.i18n.Messages;
import com.microproject.undo.UndoController;
import com.microproject.util.UiServices;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.AlternativeCalendarDisplay;
import com.microproject.ui.util.CalendarDisplayPreference;


/**
 *
 */
public class ChangeWorkingTimeDialogBox extends AbstractDialog{
	private static final Logger logger = Logger.getLogger(ChangeWorkingTimeDialogBox.class.getName());
	private static final long serialVersionUID = 1L;
	public static class Form {
        protected WorkingCalendar calendar;
        public WorkingCalendar getCalendar() {
            return calendar;
        }
        public void setCalendar(WorkingCalendar calendar) {
            this.calendar = calendar;
        }
    }
    private UndoController undoController;
    private Form form;
    WorkingHours defaultWorkingHours = WorkingHours.getDefault();
    JComboBox<Object> calendarType;
    CalendarView sdCalendar;
    JRadioButton unknownWorkingTime;
    JRadioButton defaultWorkingTime;
    JRadioButton nonWorking;
    JRadioButton working;
    ButtonGroup datesSetting;
    JTextField[] timeStart;
    JTextField[] timeEnd;
    JLabel notEditable;
    JLabel caution;
    boolean dirtyWorkingHours = false;
    ContribIntervals lastSelection=new ContribIntervals();
    boolean lastWeekSelection[] = new boolean[7];
    JCheckBox test;
    JComponent cal;
    JButton newCalendar;
    JButton options;
    JButton importNonWorkingDays;
    WorkWeekEditorPanel workWeekEditor;
    ExceptionEditorPanel exceptionEditor;
    JTabbedPane calendarTabs;
    SimpleDateFormat hourFormat= DateTime.dateFormatInstance("H:mm"); //$NON-NLS-1$
    JLabel basedOnText;
    List<WorkingCalendar> documentCalendars;
    List<WorkingCalendar> projectCalendars;
    WorkingCalendar editedCalendar;
    boolean restrict;
	private Project project;
	// A task copy must not enter the global editor, even if the document closes
	// or becomes read-only while the dialog is open.
	private final WorkingCalendar taskCopy;
    /**
     * True while the scratch copy ({@code form}) holds edits not yet committed back to
     * {@code editedCalendar}. Per the MS Project "Change Working Time" spec (issue #353)
     * every in-dialog edit marks this; OK commits everything and Cancel discards it all.
     */
    boolean calendarEdited = false;
    /** Set once {@link #saveCalendar()} commits the scratch copy (test hook). */
    private boolean committed;
    /** Keep calendar edits private until the parent dialog's single OK is accepted. */
    private final Map<WorkingCalendar, WorkingCalendar> stagedCalendars = new IdentityHashMap<>();


    private void setEditable(boolean editable) {
    	notEditable.setVisible(!editable);
		caution.setVisible(editable && taskCopy == null);
    	sdCalendar.setEnabled(editable);
    	unknownWorkingTime.setEnabled(editable);
    	defaultWorkingTime.setEnabled(editable);
    	nonWorking.setEnabled(editable);
    	working.setEnabled(editable);
    	for (int i = 0; i < timeStart.length; i++) {
    		timeStart[i].setEditable(editable);
    		timeEnd[i].setEditable(editable);
    		timeStart[i].setEnabled(editable);
    		timeEnd[i].setEnabled(editable);
    	}
		if (importNonWorkingDays != null)
			importNonWorkingDays.setEnabled(editable);
		if (workWeekEditor != null)
			workWeekEditor.setEditable(editable);
		if (exceptionEditor != null)
			exceptionEditor.setEditable(editable);
    }
	public static ChangeWorkingTimeDialogBox getInstance(Frame owner, Project project, WorkingCalendar cal, List<WorkingCalendar> documentCalendars, boolean restrict, UndoController undoController) {
		return new ChangeWorkingTimeDialogBox(owner, project,cal,documentCalendars, restrict,undoController);
	}

	private ChangeWorkingTimeDialogBox(Frame owner, Project project, WorkingCalendar cal, List<WorkingCalendar> documentCalendars, boolean restrict,UndoController undoController)  {
		super(owner, Messages.getString("ChangeWorkingTimeDialogBox.ChangeWorkingTime"), true); //$NON-NLS-1$
		this.documentCalendars = documentCalendars;
		this.project=project;
		taskCopy = cal != null && cal.isTaskCopyFor(project) ? cal : null;
		this.restrict = restrict;
		this.undoController = undoController;
		ProjectFactory projectFactory = GraphicManager.getInstance(this).getProjectFactory();
		ArrayList<WorkingCalendar> projCals = projectFactory.getPortfolio().extractCalendars();
		projectCalendars = new ArrayList<>();
		for (WorkingCalendar current : projCals) { // add all non base cals that are project cals
			if (!current.isBaseCalendar())
				projectCalendars.add(current);
		}

	    newCalendar = new JButton(Messages.getString("ChangeWorkingTimeDialogBox.New")); //$NON-NLS-1$
		addDocHelp("Change_Working_Time_Dialog");

		form = new Form();
		form.setCalendar(cal);
	}

	private void setCal(WorkingCalendar cal) {
		editedCalendar = cal;
		WorkingCalendar staged = stagedCalendars.get(cal);
		form.setCalendar(CalendarService.getInstance().makeScratchCopy(staged == null ? cal : staged));
		calendarType.setSelectedItem(editedCalendar);


	}
	class ListRenderer extends DefaultListCellRenderer {
		private Icon resourceIcon = IconManager.getIcon("man");	 //$NON-NLS-1$
		private Icon greenCircle = IconManager.getIcon("greenCircle");	 //$NON-NLS-1$

		public Component getListCellRendererComponent(JList<?> arg0, Object arg1,
				int arg2, boolean arg3, boolean arg4) {
			Component c = super.getListCellRendererComponent(arg0, arg1, arg2, arg3,
					arg4);
			if (documentCalendars != null && documentCalendars.contains(arg1))
				setIcon(resourceIcon);
			else if (projectCalendars.contains(arg1))
				setIcon(greenCircle);
			return c;
		}
	}
	private void fillInCalendarNames() {
		if (taskCopy != null) {
			// Edit only the selected private assignment. No global bases or resource
			// calendars can be staged in this transaction.
			calendarType.setModel(new DefaultComboBoxModel<>(new Object[] { taskCopy }));
			return;
		}
		CalendarService service = CalendarService.getInstance();
		List<WorkingCalendar> baseCalendars = service.getBaseCalendars();
		int capacity = baseCalendars.size() + projectCalendars.size()
				+ (documentCalendars == null ? 0 : documentCalendars.size());
		ArrayList<WorkingCalendar> all = new ArrayList<>(capacity);
		all.addAll(baseCalendars);
		all.addAll(projectCalendars);

		if (documentCalendars != null)
			all.addAll(documentCalendars);
		ComboBoxModel<Object> calModel = new DefaultComboBoxModel<>(all.toArray());
		calendarType.setModel(calModel);
	}

	private void clearLastSelection() {
		lastSelection.clear();
		for (int i=0; i < 7; i++)
			lastWeekSelection[i] = false;
	}
	protected void initControls() {
	    calendarType = new JComboBox<>() ;
	    calendarType.setRenderer( new ListRenderer());
	    fillInCalendarNames();
	    basedOnText =  new JLabel();

	    sdCalendar=new CalendarView();

	    unknownWorkingTime= new JRadioButton();
	    notEditable = new JLabel(themedMessageHtml(Messages.getString("ChangeWorkingTimeDialogBox.NotEdiableMessage"))); // html provides word wrap //$NON-NLS-1$
	    caution = new JLabel(themedMessageHtml(Messages.getString("ChangeWorkingTimeDialogBox.ModificationMessage"))); // html provides word wrap //$NON-NLS-1$

	    // Calendar persistence still needs a dedicated save path here.
	    notEditable.setVisible(false);
	    caution.setVisible(false);

	    defaultWorkingTime= new JRadioButton(Messages.getString("ChangeWorkingTimeDialogBox.UseDefault")); //$NON-NLS-1$
	    nonWorking= new JRadioButton(Messages.getString("ChangeWorkingTimeDialogBox.NonWorkingTime")); //$NON-NLS-1$
	    working= new JRadioButton(Messages.getString("ChangeWorkingTimeDialogBox.NonDefaultWorkingTime")); //$NON-NLS-1$
	    datesSetting= new ButtonGroup();
	    datesSetting.add(unknownWorkingTime);
	    datesSetting.add(defaultWorkingTime);
	    datesSetting.add(nonWorking);
	    datesSetting.add(working);

	    timeStart=new JTextField[Settings.CALENDAR_INTERVALS];
	    timeEnd=new JTextField[Settings.CALENDAR_INTERVALS];
	    DocumentListener makeDirtyListener = new DocumentListener(){
            public void changedUpdate(DocumentEvent e) {
		           markCalendarEdited();
	            }
	            public void insertUpdate(DocumentEvent e) {
	                markCalendarEdited();
	            }
	            public void removeUpdate(DocumentEvent e) {
	                markCalendarEdited();
	            }
	    	};

	    for (int i=0;i<timeStart.length;i++){
		    timeStart[i]=new JTextField(""); //$NON-NLS-1$
		    timeStart[i].setEnabled(false);
		    timeStart[i].getDocument().addDocumentListener(makeDirtyListener);
		    timeEnd[i]=new JTextField(""); //$NON-NLS-1$
		    timeEnd[i].setEnabled(false);
		    timeEnd[i].getDocument().addDocumentListener(makeDirtyListener);
	    }


	    defaultWorkingTime.addActionListener(new ActionListener(){
		    public void actionPerformed(ActionEvent e){
		        setWorkingHours(null);
			    CalendarService service=CalendarService.getInstance();
			    WorkingCalendar wc=form.getCalendar();
			    service.makeDefaultDays(wc,sdCalendar.getSelectedFixedIntervals(), sdCalendar.getSelectedWeekDays());
			    markCalendarEdited();
			    updateWorkingHours();
			    updateView();
			    clearLastSelection();

		    }});

	    nonWorking.addActionListener(new ActionListener(){
		    public void actionPerformed(ActionEvent e){
			    Intervals selectedIntervals = sdCalendar.getSelectedFixedIntervals();
			    boolean[] selectedWeekDays = sdCalendar.getSelectedWeekDays().clone();
		        setWorkingHours(null);
			    CalendarService service=CalendarService.getInstance();
			    WorkingCalendar wc=form.getCalendar();
			    WorkingCalendar copy = wc.makeScratchCopy();
			    try {
			    	// try on copy first
					service.setDaysNonWorking(copy,selectedIntervals, selectedWeekDays);
				    service.setDaysNonWorking(wc,selectedIntervals, selectedWeekDays);
				} catch (InvalidCalendarException e1) {
					Alert.error(e1.getMessage(),ChangeWorkingTimeDialogBox.this);
					return;
				}
			    markCalendarEdited();
			    updateWorkingHours();
			    updateView();
	            clearLastSelection();
		    }});

	    working.addActionListener(new ActionListener(){
		    public void actionPerformed(ActionEvent e){
			    CalendarService service=CalendarService.getInstance();
			    WorkingCalendar wc=form.getCalendar();

		        setWorkingHours(defaultWorkingHours);
			    WorkingCalendar copy = wc.makeScratchCopy();

			    try {
                    service.setDaysWorkingHours(copy,sdCalendar.getSelectedFixedIntervals(), sdCalendar.getSelectedWeekDays(),defaultWorkingHours);
                    service.setDaysWorkingHours(wc,sdCalendar.getSelectedFixedIntervals(), sdCalendar.getSelectedWeekDays(),defaultWorkingHours);
    			    markCalendarEdited();
    			    updateWorkingHours();
                    updateView();
                } catch (WorkRangeException e1) {
                    logger.log(Level.WARNING, "Failed to update working hours", e1);
                } catch (InvalidCalendarException e2) {
                	Alert.error(e2.getMessage(),ChangeWorkingTimeDialogBox.this);
                	return;
				}
                clearLastSelection();
		    }});
	    sdCalendar.addPropertyChangeListener(new PropertyChangeListener(){
	        final CalendarService service=CalendarService.getInstance();
	        public void propertyChange(PropertyChangeEvent e){
	            String property=e.getPropertyName();
	            if ("lastDisplayedDate".equals(property)||"firstDisplayedDate".equals(property)){ //$NON-NLS-1$ //$NON-NLS-2$
	            	updateView();
	            }else if ("selectedDates".equals(property)){ //$NON-NLS-1$
	            	updateWorkingHours();
	            }
	        }
	    });
		setCal(form.getCalendar());
		// add listener at end so above setCal won't trigger update
		calendarType.addActionListener(new ActionListener(){
		    public void actionPerformed(ActionEvent e){
		    	WorkingCalendar cal = (WorkingCalendar)calendarType.getSelectedItem();
		    	if (cal != form.getCalendar()) {
		    		setNewCalendar(cal);
			    	setEditable(isCalEditable(cal));
		    	}
		    }});

		calendarType.setEnabled(!restrict && taskCopy == null);
		setEditable(isCalEditable(form.getCalendar()));
		newCalendar.setVisible(!restrict && taskCopy == null);
	}

	private boolean isCalEditable(WorkingCalendar cal) {
		if (taskCopy != null)
			return CalendarService.getInstance().canEditTaskCalendar(project, taskCopy);
	    // form.getCalendar() is a scratch copy, so compare the original selected
	    // calendar as well; otherwise project calendars become falsely read-only.
	    boolean editable = projectCalendars.contains(cal) || projectCalendars.contains(editedCalendar)
			|| documentCalendars != null && (documentCalendars.contains(cal) || documentCalendars.contains(editedCalendar));
    	if (GraphicManager.getInstance().isEditingMasterProject()) // always editable if master project
    		editable = true;
    	return editable;

	}
	private static final java.util.regex.Pattern FIXED_FONT_COLOR =
		java.util.regex.Pattern.compile("<font\\s+color\\s*=\\s*[\"']?(blue|red)[\"']?\\s*>", java.util.regex.Pattern.CASE_INSENSITIVE);

	/**
	 * The message bundles fix the caution text to blue and the not-editable text to red,
	 * which is unreadable on the dark theme. In dark mode the two colors are replaced by
	 * the theme accent and error colors; light mode keeps the bundle text unchanged.
	 */
	static String themedMessageHtml(String html) {
		if (html == null || !FlatUiSupport.isDarkTheme())
			return html;
		java.util.regex.Matcher matcher = FIXED_FONT_COLOR.matcher(html);
		StringBuilder result = new StringBuilder();
		while (matcher.find()) {
			Color color = "blue".equalsIgnoreCase(matcher.group(1)) ? FlatUiSupport.accentColor() : FlatUiSupport.errorForeground();
			matcher.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(
				String.format("<font color=\"#%02X%02X%02X\">", color.getRed(), color.getGreen(), color.getBlue())));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	private void setNewCalendar(WorkingCalendar cal) {
		if (!stageCurrentCalendar()) {
			calendarType.setSelectedItem(editedCalendar);
			return;
		}
        setCal(cal);
		updateView();

	}
	private boolean saveWorkingHoursChanges(){
	    try {
	        WorkingHours hours=parseWorkingHours(texts(timeStart),texts(timeEnd),hourFormat);
		    CalendarService service=CalendarService.getInstance();
		    WorkingCalendar wc=form.getCalendar();
		    WorkingCalendar copy = wc.makeScratchCopy();
		    service.setDaysWorkingHours(copy,lastSelection,lastWeekSelection,hours);
		    service.setDaysWorkingHours(wc,lastSelection,lastWeekSelection,hours);

			markCalendarEdited();
	    } catch (WorkRangeException e) {
	        Alert.warn(Messages.getString("Message.badTimeIntervals"),this); //$NON-NLS-1$
	        return false;
	    } catch (ParseException e) {
	        Alert.warn(Messages.getString("Message.badTimeFormat"),this); //$NON-NLS-1$
	        return false;
	    } catch (IllegalArgumentException e) {
	        Alert.warn(Messages.getString("Message.badTimeFormat"),this); //$NON-NLS-1$
	        return false;
	    } catch (InvalidCalendarException e) {
	    	Alert.warn(e.getMessage(),this);
			return false;
		}
	    updateView();
	    return true;
	}

	private boolean saveCalendar() {
		if (!stageCurrentCalendar()) return false;
		if (stagedCalendars.isEmpty()) return true;
		CalendarService service = CalendarService.getInstance();
		EditSupport editSupport = undoController == null ? null : undoController.getEditSupport();
		if (taskCopy != null) {
			if (stagedCalendars.size() != 1 || !stagedCalendars.containsKey(taskCopy)) return false;
			if (taskCopy.hasSameDefinition(stagedCalendars.get(taskCopy))) {
				stagedCalendars.clear();
				return true;
			}
			if (!service.commitTaskCalendars(project, stagedCalendars, editSupport)) return false;
		} else {
			service.commitCalendars(stagedCalendars, editSupport);
		}
		stagedCalendars.clear();
		committed = true;
		return true;

	}

	private void importNonWorkingDays() {
		String selectedFile = UiServices.getFileChooserProvider().chooseFileName(
			new UiServices.FileChooserOptions(false, null,
				Messages.getString("ChangeWorkingTimeDialogBox.ImportNonWorkingDays"), Messages.getString("ChangeWorkingTimeDialogBox.ImportNonWorkingDaysFilter"),
				List.of("csv", "ics"), "csv"), this);
		if (selectedFile == null)
			return;
		try (Reader reader = Files.newBufferedReader(java.nio.file.Path.of(selectedFile))) {
			int imported = CalendarExceptionImporter.applyNonWorkingDates(form.getCalendar(),
				CalendarExceptionImporter.readNonWorkingDates(reader));
			if (imported > 0) {
				markCalendarEdited();
				updateView();
			}
		} catch (Exception error) {
			Alert.error(error.getMessage(), this);
		}
	}

	/**
	 * Marks the scratch calendar as edited so {@link #onOk()} commits it (issue #353).
	 */
	void markCalendarEdited() {
		calendarEdited = true;
	}

	WorkingCalendar getScratchCalendar() {
		return form == null ? null : form.getCalendar();
	}

	long[] getSelectedCalendarDateRange() {
		if (sdCalendar == null) return new long[] { DateTime.midnightToday(), DateTime.midnightToday() };
		Intervals selected = sdCalendar.getSelectedFixedIntervals();
		if (selected == null || selected.isEmpty()) {
			long today = DateTime.midnightToday();
			return new long[] { today, today };
		}
		return new long[] { DateTime.dayFloor(selected.getStart()), DateTime.dayFloor(selected.getEnd()) };
	}

	/**
	 * Test/verification hook: true once the scratch copy has been committed back
	 * to {@code editedCalendar} via {@link #saveCalendar()}.
	 */
	boolean isCalendarCommitted() {
		return committed;
	}

	/** Test hook: name of the scratch calendar currently being edited. */
	String getFormCalendarName() {
		return form.getCalendar().getName();
	}

	public boolean saveIfNeeded() {
		return saveCalendar();
	}

	private boolean stageCurrentCalendar() {
		if (dirtyWorkingHours && !saveWorkingHoursChanges()) return false;
		if (calendarEdited && editedCalendar != null && form.getCalendar() != null)
			stagedCalendars.put(editedCalendar, form.getCalendar().makeScratchCopy());
		calendarEdited = false;
		dirtyWorkingHours = false;
		return true;
	}

	private Calendar _calendar=DateTime.calendarInstance();
	public long getTimeInMillis(int h,int m){
        _calendar.setTimeInMillis(0);
        _calendar.set(Calendar.HOUR_OF_DAY,h);
        _calendar.set(Calendar.MINUTE,m);
        return _calendar.getTimeInMillis();
	}


	private String formatTime(long time) {
		GregorianCalendar cal = DateTime.calendarInstance();;
		cal.setTimeInMillis(time);
		return hourFormat.format(cal.getTime());
	}
	private long parseTime(String s) throws ParseException {
		return parseTime(s, hourFormat);
	}

	private static String[] texts(JTextField[] fields) {
		String[] texts = new String[fields.length];
		for (int i = 0; i < fields.length; i++)
			texts[i] = fields[i].getText();
		return texts;
	}

	/**
	 * Parses the working-time rows in their visible order. Fully blank rows are
	 * skipped so a gap in the middle does not discard the rows below it; a row
	 * with only one side filled stays a bad-format error.
	 */
	static WorkingHours parseWorkingHours(String[] startTexts, String[] endTexts, DateFormat hourFormat)
			throws ParseException, WorkRangeException {
		WorkingHours hours = new WorkingHours();
		int interval = 0;
		for (int i = 0; i < startTexts.length; i++) {
			String startS = startTexts[i] == null ? "" : startTexts[i];
			String endS = endTexts[i] == null ? "" : endTexts[i];
			if (startS.isEmpty() && endS.isEmpty())
				continue;
			if (startS.isEmpty() || endS.isEmpty())
				throw new IllegalArgumentException("Working time row needs both a start and an end");
			hours.setInterval(interval++, parseTime(startS, hourFormat), parseTime(endS, hourFormat));
		}
		return hours;
	}

	static long parseTime(String s, DateFormat hourFormat) throws ParseException {
		GregorianCalendar cal = DateTime.calendarInstance();;
		cal.setTime(hourFormat.parse(s));
		return cal.getTimeInMillis();
	}
	private void setWorkingHours(WorkingHours hours){
		// if not working treat as empty
		if (hours != null && hours.getDuration() == 0)
			hours = null;
	    for (int i=0;i<timeStart.length;i++){
	         timeStart[i].setEnabled(hours!=null);
	         timeEnd[i].setEnabled(hours!=null);
	         if (hours==null){
		         timeStart[i].setText(""); //$NON-NLS-1$
		         timeEnd[i].setText(""); //$NON-NLS-1$
	         }
	    }

	    if (hours!=null){
            HasStartAndEnd interval;
            int intervals = hours.getIntervals().size();
            for (int j = 0; j < Settings.CALENDAR_INTERVALS; j++) {
                interval=(HasStartAndEnd)hours.getInterval(j);
                if (interval!=null){
                    String startS=formatTime(interval.getStart());
                    timeStart[j].setText(startS);
                    timeEnd[j].setText(formatTime(interval.getEnd()));
                } else {
                	timeStart[j].setText(""); //$NON-NLS-1$
                	timeEnd[j].setText(""); //$NON-NLS-1$
                }
            }
            clearLastSelection();
            lastSelection.addAll(sdCalendar.getSelectedFixedIntervals());
            for (int i =0; i <7; i++)
            	lastWeekSelection[i] = sdCalendar.getSelectedWeekDays()[i];
	    }

	}


	protected void updateView(){
		if (workWeekEditor != null) workWeekEditor.refresh();
		if (exceptionEditor != null) exceptionEditor.refresh();

	    CalendarService service=CalendarService.getInstance();
	    WorkingCalendar wc=form.getCalendar();
	    if (wc.isBaseCalendar()) {
	    	basedOnText.setText(" "); // a space.  need a space for vertical spacing //$NON-NLS-1$
	    } else {
		basedOnText.setText(Messages.format("Format.join",
				Messages.getString("ChangeWorkingTimeDialogBox.BasedOn"), wc.getBaseCalendar().getName())); //$NON-NLS-1$
	    }

	    long first=sdCalendar.getFirstDisplayedDate();
	    long last=sdCalendar.getLastDisplayedDate();
	    Calendar calendar=DateTime.calendarInstance();
	    calendar.setTimeInMillis(first);

	    sdCalendar.setFlaggedDates(null);
        sdCalendar.setColorDates(null);

	    DayDescriptor day;
	    ArrayList<Long> flaggedDates = new ArrayList<>();
	    ArrayList<Long> colorDates = new ArrayList<>();
	    while(calendar.getTimeInMillis()<=last){
	        day=service.getDay(wc,calendar.getTimeInMillis());
	        if (day.isModified())
	            flaggedDates.add(Long.valueOf(calendar.getTimeInMillis()));
	        if (!day.isWorking())
	            colorDates.add(Long.valueOf(calendar.getTimeInMillis()));
	        calendar.add(Calendar.DATE,1);
	    }


	    if (flaggedDates.size()>0)
	    	sdCalendar.setFlaggedDates(toLongArray(flaggedDates));
	    if (colorDates.size()>0)
	    	sdCalendar.setColorDates(toLongArray(colorDates));

	    boolean colorWeekDates[] = new boolean[7];
	    boolean flaggedWeekDates[] = new boolean[7];
	    for (int i =0; i < 7; i++) {
	    	day = service.getWeekDay(wc,i+1);
	    	if (day.isModified())
    			flaggedWeekDates[i] = true;
	    	if (!day.isWorking())
    			colorWeekDates[i] = true;
	    }
	    sdCalendar.setColorWeekDates(colorWeekDates);
	    sdCalendar.setFlaggedWeekDates(flaggedWeekDates);
	}

	//stupid jdnc calendar use long[]
	public long[] toLongArray(ArrayList<Long> list){
	    long[] array=new long[list.size()];
	    int j=0;
	    for (Iterator<Long> i=list.iterator();i.hasNext();j++) array[j]=i.next().longValue();
	    return array;
	}


	private void updateWorkingHours() {
        final CalendarService service=CalendarService.getInstance();

		 if (dirtyWorkingHours){
	        saveWorkingHoursChanges();
	    }

        DayDescriptor day=service.getDay(form.getCalendar(),sdCalendar.getSelectedFixedIntervals(),sdCalendar.getSelectedWeekDays());
        if (day==null){
            ChangeWorkingTimeDialogBox.this.datesSetting.setSelected(ChangeWorkingTimeDialogBox.this.unknownWorkingTime.getModel(),true);
            setWorkingHours(null);
        }else if (!day.isModified()){
            ChangeWorkingTimeDialogBox.this.datesSetting.setSelected(ChangeWorkingTimeDialogBox.this.defaultWorkingTime.getModel(),true);
            setWorkingHours(day.getWorkingHours());
        }else if (!day.isWorking()){
            ChangeWorkingTimeDialogBox.this.datesSetting.setSelected(ChangeWorkingTimeDialogBox.this.nonWorking.getModel(),true);
            setWorkingHours(null);
        }else{
            ChangeWorkingTimeDialogBox.this.datesSetting.setSelected(ChangeWorkingTimeDialogBox.this.working.getModel(),true);
            setWorkingHours(day.getWorkingHours());
        }
        // Re-arm the text-field dirty flag: setWorkingHours() programmatically updates the
        // fields and the DocumentListener then marks calendarEdited. Do not clear
        // calendarEdited here: radio-button actions have already changed the scratch
        // calendar and must remain eligible for saveIfNeeded() (issue #430).
        dirtyWorkingHours = false;
	}

	private JComponent createSettingsPanel() {
		FormLayout settingsLayout = new FormLayout("100dlu,3dlu,100dlu", //$NON-NLS-1$
		"pref,0dlu,p,3dlu,p,3dlu,p,3dlu,p,0dlu,p,0dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p"); //$NON-NLS-1$
		DefaultFormBuilder settingBuilder = new DefaultFormBuilder(settingsLayout);

		settingBuilder.addLabel(Messages.getString("ChangeWorkingTimeDialogBox.For")); //$NON-NLS-1$
		settingBuilder.nextLine(2);
		settingBuilder.add(calendarType);
		settingBuilder.nextLine(2);
		settingBuilder.add(basedOnText, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));
		settingBuilder.nextLine(2);
		settingBuilder.add(notEditable);
		settingBuilder.add(caution);
		settingBuilder.nextLine(2);
		settingBuilder.add(defaultWorkingTime, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));
		settingBuilder.nextLine(2);
		settingBuilder.add(nonWorking, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));
		settingBuilder.nextLine(2);
		settingBuilder.add(working, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));
		settingBuilder.nextLine(2);

		JPanel time = new JPanel();
		time.setLayout(new GridLayout(1,2));
		time.add(new JLabel(Messages.getString("ChangeWorkingTimeDialogBox.From"))); //$NON-NLS-1$
		time.add(new JLabel(Messages.getString("ChangeWorkingTimeDialogBox.To"))); //$NON-NLS-1$
		settingBuilder.add(time, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));


		for (int i=0;i<timeStart.length;i++){
			JPanel timePanel = new JPanel();
			timePanel.setLayout(new GridLayout(1,2));
			timePanel.add(timeStart[i]);
			timePanel.add(timeEnd[i]);
			settingBuilder.nextLine(2);
			settingBuilder.add(timePanel, new CellConstraints().xyw(1, settingBuilder.getRow(), 3));
		}
		return settingBuilder.getPanel();
}

	public JComponent createContentPanel() {

		initControls();

		FormLayout layout = new FormLayout(
		        "300dlu:grow", //$NON-NLS-1$
			"pref,pref,fill:260dlu:grow"); //$NON-NLS-1$

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();



	    JSplitPane panel=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
		panel.setLeftComponent(createSettingsPanel());

		calendarTabs = new JTabbedPane();
		JPanel calendarPanel = new JPanel(new BorderLayout(0, 6));
		JTextArea calendarDateExplanation = new JTextArea(
			AlternativeCalendarDisplay.calendarLegend(Locale.getDefault(Locale.Category.FORMAT)), 5, 40);
		CalendarDisplayPreference.refreshWhileShowing(calendarDateExplanation, () -> calendarDateExplanation.setText(
			AlternativeCalendarDisplay.calendarLegend(Locale.getDefault(Locale.Category.FORMAT))));
		calendarDateExplanation.setLineWrap(true);
		calendarDateExplanation.setWrapStyleWord(true);
		calendarDateExplanation.setEditable(false);
		calendarDateExplanation.setFocusable(false);
		calendarDateExplanation.setOpaque(false);
		calendarDateExplanation.setName("workingTimeCalendarDateExplanation");
		calendarPanel.add(calendarDateExplanation, BorderLayout.NORTH);
		calendarPanel.add(sdCalendar, BorderLayout.CENTER);
		calendarTabs.addTab(Messages.getString("ChangeWorkingTimeDialogBox.CalendarTab"), calendarPanel);
		workWeekEditor = new WorkWeekEditorPanel(this);
		workWeekEditor.setEditable(isCalEditable(form.getCalendar()));
		calendarTabs.addTab(Messages.getString("ChangeWorkingTimeDialogBox.WorkWeeksTab"), workWeekEditor);
		exceptionEditor = new ExceptionEditorPanel(this);
		exceptionEditor.setEditable(isCalEditable(form.getCalendar()));
		calendarTabs.addTab(Messages.getString("ChangeWorkingTimeDialogBox.ExceptionsTab"), exceptionEditor);
		panel.setRightComponent(calendarTabs);

		JPanel buttonPanel=new JPanel();
		buttonPanel.setLayout(new FlowLayout(FlowLayout.RIGHT));
		JButton backButton=new JButton(IconManager.getIcon("calendar.back")); //$NON-NLS-1$
		FlatUiSupport.styleToolBarButton(backButton);
		backButton.addActionListener(new ActionListener(){
	        public void actionPerformed(ActionEvent e) {
	            long first=sdCalendar.getFirstDisplayedDate();
	            Calendar calendar=DateTime.calendarInstance();
	    	    calendar.setTimeInMillis(sdCalendar.getLastDisplayedDate());
	    	    int nbMonth=0;
	    	    while(calendar.getTimeInMillis()>first){
	    	        calendar.add(Calendar.MONTH,-1);
	    	        nbMonth++;
	    	    }
	    	    calendar.setTimeInMillis(first);
	    	    calendar.add(Calendar.MONTH,-nbMonth);
	    	    sdCalendar.setFirstDisplayedDate(calendar.getTimeInMillis());
	        }
        });
		JButton todayButton=new JButton(IconManager.getIcon("calendar.today")); //$NON-NLS-1$
		FlatUiSupport.styleToolBarButton(todayButton);
		todayButton.addActionListener(new ActionListener(){
	        public void actionPerformed(ActionEvent e) {
	            Calendar calendar=DateTime.calendarInstance();
	    	    calendar.setTimeInMillis(System.currentTimeMillis());
	    	    calendar.set(Calendar.DATE,1);
	    	    sdCalendar.setFirstDisplayedDate(calendar.getTimeInMillis());
	        }
        });
		JButton forwardButton=new JButton(IconManager.getIcon("calendar.forward")); //$NON-NLS-1$
		FlatUiSupport.styleToolBarButton(forwardButton);
		forwardButton.addActionListener(new ActionListener(){
	        public void actionPerformed(ActionEvent e) {
	            Calendar calendar=DateTime.calendarInstance();
	    	    calendar.setTimeInMillis(sdCalendar.getLastDisplayedDate());
	    	    calendar.add(Calendar.DATE,1);
	    	    sdCalendar.setFirstDisplayedDate(calendar.getTimeInMillis());
	        }
        });
		buttonPanel.add(backButton);
		buttonPanel.add(todayButton);
		buttonPanel.add(forwardButton);
		builder.nextLine();
		builder.append(buttonPanel);
		builder.nextLine();
		builder.append(panel);

		return builder.getPanel();
	}


	public Object getBean(){
		return form;
	}

	public ButtonPanel createButtonPanel() {
		createOkCancelButtons();
	    newCalendar.addActionListener(new ActionListener(){
			    public void actionPerformed(ActionEvent e){
			    	NewBaseCalendarDialog dialog = NewBaseCalendarDialog.getInstance(owner,null);
			    	if (dialog.doModal()) {
			    		fillInCalendarNames();
			    		WorkingCalendar cal = dialog.getNewCalendar();
			    		setNewCalendar(cal);
			    	}
	            }
			 });

	    options = new JButton(Messages.getString("ChangeWorkingTimeDialogBox.Options")); //$NON-NLS-1$
		FlatUiSupport.styleDialogButton(options, false);
	    Frame optionsOwner = (Frame) getOwner();
	    GraphicManager optionsManager = GraphicManager.getInstance(optionsOwner);
	    options.addActionListener(event -> {
			if (optionsManager != null) optionsManager.editCalendarOptions(optionsOwner, project);
		});
		importNonWorkingDays = new JButton(Messages.getString("ChangeWorkingTimeDialogBox.ImportNonWorkingDays")); //$NON-NLS-1$
		FlatUiSupport.styleDialogButton(newCalendar, false);
		FlatUiSupport.styleDialogButton(importNonWorkingDays, false);
		importNonWorkingDays.addActionListener(new ActionListener(){
				public void actionPerformed(ActionEvent e){
					importNonWorkingDays();
				}
			});

		ButtonPanel buttonPanel = new ButtonPanel();
		buttonPanel.addButton(newCalendar);
		buttonPanel.addButton(options);
		buttonPanel.addButton(importNonWorkingDays);
		buttonPanel.addButton(ok);
		buttonPanel.addButton(cancel);
		buttonPanel.add(getHelpButton());
		return buttonPanel;
	}
	public void onOk() {
		if (!saveIfNeeded()) return;
		super.onOk();
	}
}
