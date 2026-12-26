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
package com.microproject.ui.view.gantt;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;


import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.view.graph.GraphPopupMenu;
import com.microproject.view.configuration.BarStyle;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Task;


/**
 *
 */
public class GanttPopupMenu extends GraphPopupMenu{
	private static final long serialVersionUID = -5006500626139949187L;
	private static final int[] STANDARD_COLORS = {
		0x5B9BD5, 0x4472C4, 0x70AD47, 0xFFC000,
		0xED7D31, 0xC00000, 0xA5A5A5, 0x7030A0
	};


    private class AssignmentsMenuAction extends JCheckBoxMenuItem implements ActionListener {
		private static final long serialVersionUID = 3480838269288912755L;
    	
    	AssignmentsMenuAction() {
    		super(Messages.getString("Gantt.Popup.showAssignments"));
    		ViewTransformer shown = transformer();
    		setEnabled(shown != null);
    		setSelected(shown != null && shown.hasAssignmentRows());
    		addActionListener(this);
    	}
        public void actionPerformed(ActionEvent e) {
            transformer().setAssignmentRows(isSelected());
        }
        private ViewTransformer transformer() {
            var cache = interactor.getGraph().getModel().getCache();
            return cache != null && cache.getVisibleNodes().getTransformer() instanceof NodeCacheTransformer rows ? rows.getTransformer() : null;
        }
    }

    private class ProgressLineMenuAction extends JCheckBoxMenuItem implements ActionListener {
		private static final long serialVersionUID = -7938597987478064286L;

		private final Gantt gantt;
		private final GraphicManager owner;

		ProgressLineMenuAction() {
			super(Messages.getString("Gantt.Popup.showProgressLine"));
			gantt = interactor.getGraph() instanceof Gantt chart ? chart : null;
			owner = gantt == null ? null : GraphicManager.getInstance(gantt);
			setEnabled(owner != null && owner.canChangeProgressLineVisibility(gantt));
			setSelected(gantt != null && gantt.isProgressLineEnabled());
			addActionListener(this);
		}

		public void actionPerformed(ActionEvent e) {
			if (owner != null)
				owner.setProgressLineVisibility(gantt, isSelected());
			setSelected(gantt != null && gantt.isProgressLineEnabled());
		}
    }

    private class AnnotationTextMenuAction extends JRadioButtonMenuItem implements ActionListener {
		private static final long serialVersionUID = -6784371291922163170L;
		private final String fieldId;

		AnnotationTextMenuAction(String messageKey, String fieldId) {
			super(Messages.getString(messageKey));
			this.fieldId = fieldId;
			String current = interactor.getGraph() instanceof Gantt gantt ? gantt.getAnnotationFieldId() : null;
			setSelected(fieldId.equals(current == null ? GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES : current));
			addActionListener(this);
		}

		public void actionPerformed(ActionEvent e) {
			if (isSelected() && interactor.getGraph() instanceof Gantt gantt)
				gantt.chooseAnnotationField(fieldId);
		}
    }
   
    private class SplitModeMenuAction extends AbstractAction {
    	/**
		 * 
		 */
		private static final long serialVersionUID = -8615889754474230400L;
		SplitModeMenuAction() {
    		super(Messages.getString("Gantt.Popup.splitMode"));
    	}
        public void actionPerformed(ActionEvent e) {
            ((GanttInteractor)interactor).setSplitMode();
        }
    }
    
    
    public GanttPopupMenu(final GraphInteractor interactor) {
        super(interactor);
    }
    
	
/**
 * Because the styles may change, rebuild the menu each time
 *
 */
	protected void init() {
    	removeAll();
		Task selectedTask = interactor instanceof GanttInteractor ganttInteractor
				? ganttInteractor.getSelectedTask()
				: null;
		if (selectedTask != null && interactor.getGraph() instanceof Gantt gantt) {
			boolean canFormat = !gantt.getProject().isReadOnly();
			JMenu colorMenu = createFillColorMenu(gantt, selectedTask);
			colorMenu.setEnabled(canFormat);
			add(colorMenu);
			JMenuItem formatItem = add(new AbstractAction(Messages.getString("Gantt.FormatBar.title")) {
				private static final long serialVersionUID = 1L;

				@Override
				public void actionPerformed(ActionEvent event) {
					GanttBarFormatDialog.show(gantt, gantt, selectedTask);
				}
			});
			formatItem.setEnabled(canFormat);
			addSeparator();
		}
			JMenuItem splitMode = add(new SplitModeMenuAction());
			if (interactor instanceof GanttInteractor ganttInteractor)
				splitMode.setEnabled(ganttInteractor.canStartSplitMode());
    	add(new AssignmentsMenuAction());
    	add(new ProgressLineMenuAction());
        final JMenu bars=new JMenu(Messages.getString("Gantt.Popup.barStylesMenu"));
        final JMenu annotations=new JMenu(Messages.getString("Gantt.Popup.annotationStylesMenu"));
        final JMenu annotationText=new JMenu(Messages.getString("Gantt.Popup.annotationTextMenu"));
        final ButtonGroup annotationTextGroup = new ButtonGroup();
		JRadioButtonMenuItem hiddenItem = new AnnotationTextMenuAction("Gantt.Popup.annotationHidden", Gantt.ANNOTATION_FIELD_HIDDEN);
        JRadioButtonMenuItem resourceNamesItem = new AnnotationTextMenuAction("Gantt.Popup.annotationResourceNames", GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES);
        JRadioButtonMenuItem taskNamesItem = new AnnotationTextMenuAction("Gantt.Popup.annotationTaskNames", GlobalPreferences.GANTT_BAR_TEXT_TASK_NAME);
		annotationTextGroup.add(hiddenItem);
        annotationTextGroup.add(resourceNamesItem);
        annotationTextGroup.add(taskNamesItem);
		annotationText.add(hiddenItem);
        annotationText.add(resourceNamesItem);
        annotationText.add(taskNamesItem);
        annotations.add(annotationText);
		for (BarStyle barStyle : interactor.getGraph().getBarStyles().getRows()) {
			BarMenuAction menuAction = new BarMenuAction(barStyle);
			if (barStyle.isLink()) // move the show links item to the main menu
				add(menuAction);
			else if (barStyle.isCalendar()) // move the show links item to the main menu
				add(menuAction);
			else if (barStyle.isHorizontalGrid()) // move the show links item to the main menu
				add(menuAction);
			else if (barStyle.isAnnotation())
				annotations.add(menuAction);
			else
				bars.add(menuAction);
		}
        add(bars);
        add(annotations);
    	
    }

	private JMenu createFillColorMenu(Gantt gantt, Task task) {
		JMenu menu = new JMenu(Messages.getString("Gantt.FormatBar.fillColor"));
		JMenuItem automatic = new JMenuItem(Messages.getString("Gantt.FormatBar.automatic"));
		automatic.addActionListener(event -> applyFillColor(gantt, task, null));
		menu.add(automatic);
		menu.addSeparator();
		for (int rgb : STANDARD_COLORS) {
			JMenuItem colorItem = new JMenuItem(String.format(Locale.ROOT, "#%06X", rgb), new ColorSwatchIcon(new Color(rgb)));
			colorItem.addActionListener(event -> applyFillColor(gantt, task, rgb));
			menu.add(colorItem);
		}
		menu.addSeparator();
		JMenuItem moreColors = new JMenuItem(Messages.getString("Gantt.FormatBar.moreColors"));
		moreColors.addActionListener(event -> {
			BarFormat current = gantt.getBarFormat(task);
			Integer currentRgb = task.isMilestone() ? current.getStartRgb() : current.getMiddleRgb();
			Color chosen = GanttBarFormatDialog.chooseColor(gantt, currentRgb);
			if (chosen != null)
				applyFillColor(gantt, task, chosen.getRGB() & 0x00FFFFFF);
		});
		menu.add(moreColors);
		return menu;
	}

	private void applyFillColor(Gantt gantt, Task task, Integer rgb) {
		BarFormat current = gantt.getBarFormat(task);
		gantt.applyBarFormat(task, current.withFillRgb(rgb));
	}

	private static final class ColorSwatchIcon implements Icon {
		private final Color color;

		private ColorSwatchIcon(Color color) {
			this.color = color;
		}

		@Override
		public int getIconWidth() {
			return 16;
		}

		@Override
		public int getIconHeight() {
			return 12;
		}

		@Override
		public void paintIcon(Component component, Graphics graphics, int x, int y) {
			graphics.setColor(color);
			graphics.fillRect(x, y, getIconWidth(), getIconHeight());
			graphics.setColor(MicroProjectTheme.tokens().borderColor());
			graphics.drawRect(x, y, getIconWidth() - 1, getIconHeight() - 1);
		}
	}

}
