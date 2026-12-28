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
package com.microproject.ui.print;

import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.text.DecimalFormat;
import java.util.ArrayList;

import javax.print.PrintService;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.TitledBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.export.svg.SVGRenderer;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.print.FitToSettings;
import com.microproject.print.GanttSettings;
import com.microproject.print.PageSize;
import com.microproject.print.PrintSettings;
import com.microproject.print.ScaleToSettings;
import com.microproject.print.ScalingSettings;
import com.microproject.print.ViewSettings;
import com.microproject.util.MarkupEscape;
/**
 *
 */
public class PageSetup{
	private static final long serialVersionUID = 1L;

	public static final double INCH=2.54;
	public static final double POINT=INCH/72;

	private GraphPageable document;
	private ExtendedPageFormat pageFormat;
	private ExtendedPrintService extendedPrintService;
	private final ExtendedPageFormat initialPageFormat;
	private final javax.print.PrintService initialPrintService;
	private final double initialZoomX;
	private final double initialZoomY;
	private final boolean initialScaleToSelected;
	private final boolean initialShowSpreadsheet;
	private final boolean initialShowGantt;
	private final boolean initialLeftPartVisible;
	private final boolean initialRightPartVisible;

	public static PageSetup getInstance(GraphPageable document) {
		return new PageSetup(document);
	}
	private PageSetup(GraphPageable document) {
		this.document=document;
		pageFormat=document.getPageFormat();
		extendedPrintService=ExtendedPrintServiceFactory.getExtendedPrintService();
		initialPageFormat=(ExtendedPageFormat)pageFormat.clone();
		initialPrintService=document.getPrintService();
		initialZoomX=document.getTotalZoomX();
		initialZoomY=document.getTotalZoomY();
		initialScaleToSelected=document.isScaleToSelected();
		initialShowSpreadsheet=document.isShowSpreadsheet();
		initialShowGantt=document.isShowGantt();
		initialLeftPartVisible=document.getRenderer().getParams().isLeftPartVisible();
		initialRightPartVisible=document.getRenderer().getParams().isRightPartVisible();
	}


	protected JTabbedPane tabbedPane;

	protected JComboBox<Object> paperSize;
	protected JComboBox<PrintServiceOption> printers;
	protected JFormattedTextField paperWidth,paperHeight;
	protected JLabel paperWidthLabel,paperHeightLabel;

	protected JLabel marginLeftLabel,marginRightLabel,marginTopLabel,marginBottomLabel;
	protected JFormattedTextField marginLeft,marginRight,marginTop,marginBottom;

	protected JComboBox<Object> orientation;
	protected String portrait,landscape,reverseLandscape;

	protected JCheckBox printSpreadSheet,printGantt;

	protected JRadioButton scaleTo,fitTo;
	protected JSpinner fitToWidth,fitToHeight,scaleToWidth,scaleToHeight;
	protected JLabel fitToWidthLabel,fitToHeightLabel,scaleToWidthLabel,scaleToHeightLabel;
	protected JCheckBox constrainProportions;

	protected JButton saveSettings;

	protected double svgPaperWidth,svgPaperHeight;

	protected PageSizes.MediaSizeNameModel sizesModel;

	protected void initFont(JComponent c){
		if (c != null)
			// Use the active FlatLaf UI font.  The previous fixed 8pt font made
			// Japanese labels and high-DPI controls unreadable in print settings.
			c.setFont(FlatUiSupport.uiFont());
	}

	protected int updating;
	protected void beginUpdate(){
		updating++;
	}
	protected void endUpdate(){
		updating--;
	}
	protected boolean isUpdaping(){
		return updating>0;
	}


	protected PrintServiceOption[] printerList;
	protected static class PrintServiceOption{
		private static final int maxLen=25;
		protected PrintService printService;
		public PrintServiceOption(PrintService printService) {
			super();
			this.printService = printService;
		}
		public String toString() {
			String name=printService.getName();
			if (name.length()>maxLen) name=name.substring(0,maxLen);
			return name;
		}
		public PrintService getValue() {
			return printService;
		}
		public boolean equals(Object o){
			if (!(o instanceof PrintServiceOption p)) return false;
			return printService.equals(p.getValue());
		}
		@Override
		public int hashCode(){
			// consistent with the printService-based equals above (issue #177)
			return printService.hashCode();
		}
	}
	protected PrintServiceOption pdfPrintServiceOption;




	protected void initControls() {
		beginUpdate();
		PrintSettings printSettings=document.getPrintSettings();
		PrintService[] pss=document.getPrintServices();
		PrintService ps=document.getPrintService();
		PrintService pdfPrintService=document.getPdfPrintService();
		printerList=new PrintServiceOption[pss.length];
		PrintServiceOption selectedOption=null;
		for (int i=0;i<pss.length;i++){
			printerList[i]=new PrintServiceOption(pss[i]);
			if (pss[i].equals(ps)) selectedOption=printerList[i];
			if (pss[i].equals(pdfPrintService)) pdfPrintServiceOption=printerList[i];
		}
		printers=new JComboBox<>(printerList);
		printers.addActionListener(new ActionListener(){
			public void actionPerformed(ActionEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				PrintServiceOption option=(PrintServiceOption)printers.getSelectedItem();
				PrintService printService=option.getValue();
				document.setPrintService(printService,false);
				validatePageFormat();
				sizesModel.update(printService);
				handlePaperSizeChange();
				switch (pageFormat.getOrientation()){
					case PageFormat.LANDSCAPE: orientation.setSelectedItem(landscape);
						break;
					case PageFormat.REVERSE_LANDSCAPE: orientation.setSelectedItem(reverseLandscape);
						break;
					default: orientation.setSelectedItem(portrait);
				}
				orientation.setEnabled(!isBigPage());
				updateOrientation();
				endUpdate();
				refresh();
			}
		});
		printers.setSelectedItem(selectedOption);
		initFont(printers);

		sizesModel=PageSizes.getInstance().createComboBoxModel(document.getPrintService());
		paperSize=new JComboBox<>(sizesModel);
		paperSize.addActionListener(new ActionListener(){
			public void actionPerformed(ActionEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				 orientation.setEnabled(!isBigPage());
				handlePaperSizeChange();
				endUpdate();
				refresh();
			}
		});
		initFont(paperSize);
		paperWidthLabel=new JLabel(Messages.getString("PageSetupDialog.PaperSizeSettings.Custom.Width"));
		paperWidthLabel.setEnabled(false);
		initFont(paperWidthLabel);
		DecimalFormat decimalFormat=new DecimalFormat("#0.0");
		paperWidth=new JFormattedTextField(decimalFormat);
		paperWidth.setEnabled(false);
		paperWidth.setColumns(8);
		paperWidth.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				applyCustomPaperDimension(paperWidth, e.getNewValue(), true);
			}
		});
		initFont(paperWidth);
		paperHeightLabel=new JLabel(Messages.getString("PageSetupDialog.PaperSizeSettings.Custom.Height"));
		paperHeightLabel.setEnabled(false);
		initFont(paperHeightLabel);
		paperHeight=new JFormattedTextField(decimalFormat);
		paperHeight.setEnabled(false);
		paperHeight.setColumns(8);
		paperHeight.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				applyCustomPaperDimension(paperHeight, e.getNewValue(), false);
			}
		});
		initFont(paperHeight);

		paperSize.setSelectedItem(PageSizes.getInstance().getPageSize(pageFormat));
		initFont(paperSize);

		//margins
		marginLeftLabel=new JLabel(Messages.getString("PageSetupDialog.Margins.Left"));
		initFont(marginLeftLabel);
		marginLeft=new JFormattedTextField(decimalFormat);
		marginLeft.setColumns(8);
		marginLeft.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				double[] margins=updateImageableArea(((Number)e.getNewValue()).doubleValue(), -1.0, -1.0, -1.0,0);
				if (margins!=null){
					marginLeft.setValue(margins[0]);
					marginRight.setValue(margins[1]);
					marginTop.setValue(margins[2]);
					marginBottom.setValue(margins[3]);

				}
				endUpdate();
				refresh();
			}
		});
		initFont(marginLeft);

		marginRightLabel=new JLabel(Messages.getString("PageSetupDialog.Margins.Right"));
		initFont(marginRightLabel);
		marginRight=new JFormattedTextField(decimalFormat);
		marginRight.setColumns(8);
		marginRight.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				double[] margins=updateImageableArea(-1.0, ((Number)e.getNewValue()).doubleValue(), -1.0, -1.0,1);
				if (margins!=null){
					marginLeft.setValue(margins[0]);
					marginRight.setValue(margins[1]);
					marginTop.setValue(margins[2]);
					marginBottom.setValue(margins[3]);

				}
				endUpdate();
				refresh();
			}
		});
		initFont(marginRight);

		marginTopLabel=new JLabel(Messages.getString("PageSetupDialog.Margins.Top"));
		initFont(marginTopLabel);
		marginTop=new JFormattedTextField(decimalFormat);
		marginTop.setColumns(8);
		marginTop.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				double[] margins=updateImageableArea(-1.0, -1.0, ((Number)e.getNewValue()).doubleValue(), -1.0,2);
				if (margins!=null){
					marginLeft.setValue(margins[0]);
					marginRight.setValue(margins[1]);
					marginTop.setValue(margins[2]);
					marginBottom.setValue(margins[3]);

				}
				endUpdate();
				refresh();
			}
		});
		initFont(marginTop);

		marginBottomLabel=new JLabel(Messages.getString("PageSetupDialog.Margins.Bottom"));
		initFont(marginBottomLabel);
		marginBottom=new JFormattedTextField(decimalFormat);
		marginBottom.setColumns(8);
		marginBottom.addPropertyChangeListener("value",new PropertyChangeListener(){
			public void propertyChange(PropertyChangeEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				double[] margins=updateImageableArea(-1.0, -1.0, -1.0, ((Number)e.getNewValue()).doubleValue(),3);
				if (margins!=null){
					marginLeft.setValue(margins[0]);
					marginRight.setValue(margins[1]);
					marginTop.setValue(margins[2]);
					marginBottom.setValue(margins[3]);

				}
				endUpdate();
				refresh();
			}
		});
		initFont(marginBottom);

		portrait=Messages.getString("PageSetupDialog.Orientation.Portrait");
		landscape=Messages.getString("PageSetupDialog.Orientation.Landscape");
		reverseLandscape=Messages.getString("PageSetupDialog.Orientation.ReverseLandscape");
		orientation=new JComboBox<>(new Object[]{portrait,landscape/*,reverseLandscape*/});
		orientation.addActionListener(new ActionListener(){
			public void actionPerformed(ActionEvent e) {
				if (isUpdaping()) return;
				Object selected=orientation.getSelectedItem();
				if (portrait.equals(selected)) pageFormat.setOrientation(PageFormat.PORTRAIT);
				if (landscape.equals(selected)) pageFormat.setOrientation(PageFormat.LANDSCAPE);
				if (reverseLandscape.equals(selected)) pageFormat.setOrientation(PageFormat.REVERSE_LANDSCAPE);
				beginUpdate();
				updateOrientation();
				endUpdate();
				refresh();
			}
		});
		initFont(orientation);
		switch (printSettings.getPageFormat().getOrientation()) {
		case PageFormat.PORTRAIT: orientation.setSelectedItem(portrait);
			break;
		case PageFormat.REVERSE_LANDSCAPE: orientation.setSelectedItem(reverseLandscape);
			break;
		default: orientation.setSelectedItem(landscape);
		}
		orientation.setEnabled(!isBigPage());

		if (document.getRenderer().getParams().isSupportLeftAndRightParts()){

			printSpreadSheet=new JCheckBox(Messages.getString("PageSetupDialog.ShowSpreadSheet"),document.isShowSpreadsheet());
			printSpreadSheet.addItemListener(new ItemListener(){
				public void itemStateChanged(ItemEvent e) {
					if (isUpdaping()) return;
					selectPart(true, printSpreadSheet.isSelected());
				}
			});
			initFont(printSpreadSheet);
			printGantt=new JCheckBox(Messages.getString("PageSetupDialog.ShowGantt"),document.isShowGantt());
			printGantt.addItemListener(new ItemListener(){
				public void itemStateChanged(ItemEvent e) {
					if (isUpdaping()) return;
					selectPart(false, printGantt.isSelected());
				}
			});
			initFont(printGantt);
		}





		//scaling
		scaleToWidthLabel=new JLabel(Messages.getString("PageSetupDialog.Scaling.ScaleToWidth"));
		scaleToWidthLabel.setEnabled(document.isScaleToSelected());
		initFont(scaleToWidthLabel);
		scaleToWidth=new JSpinner(new SpinnerNumberModel(document.getScaleToSettings().getWidth(),0.1,10.0,0.05));
		scaleToWidth.setEditor(new JSpinner.NumberEditor(scaleToWidth,"#%"));
		scaleToWidth.addChangeListener(new ChangeListener(){
			public void stateChanged(ChangeEvent e) {
				double ratio=((Number)scaleToWidth.getValue()).doubleValue();
				beginUpdate();
				document.setZoomX(ratio);
				if (constrainProportions.isSelected()){
					document.setZoomY(ratio);
					scaleToHeight.setValue(ratio);
				}
				if (isBigPage()) handlePaperSizeChange();
				endUpdate();
				refresh();
			}
		});
		scaleToWidth.setEnabled(document.isScaleToSelected());
		initFont(scaleToWidth);

		scaleToHeightLabel=new JLabel(Messages.getString("PageSetupDialog.Scaling.ScaleToHeight"));
		scaleToHeightLabel.setEnabled(document.isScaleToSelected()&&!document.getScaleToSettings().isConstrainProportions());
		initFont(scaleToHeightLabel);
		scaleToHeight=new JSpinner(new SpinnerNumberModel(document.getScaleToSettings().getHeight(),0.1,10.0,0.05));
		scaleToHeight.setEditor(new JSpinner.NumberEditor(scaleToHeight,"#%"));
		scaleToHeight.addChangeListener(new ChangeListener(){
			public void stateChanged(ChangeEvent e) {
				if (isUpdaping()) return;
				beginUpdate();
				double ratio=((Number)scaleToHeight.getValue()).doubleValue();
				document.setZoomY(ratio);
				if (isBigPage()&&!constrainProportions.isSelected())  handlePaperSizeChange(); //will be done by scaleToWidth
				endUpdate();
				refresh();
			}
		});
		scaleToHeight.setEnabled(document.isScaleToSelected()&&!document.getScaleToSettings().isConstrainProportions());
		initFont(scaleToHeight);
		constrainProportions=new JCheckBox(Messages.getString("PageSetupDialog.Scaling.ConstrainProportions"),document.getScaleToSettings().isConstrainProportions());
		constrainProportions.addItemListener(new ItemListener(){
			public void itemStateChanged(ItemEvent e) {
				boolean selected=constrainProportions.isSelected();
				scaleToHeightLabel.setEnabled(!selected);
				scaleToHeight.setEnabled(!selected);
				if (selected) scaleToHeight.setValue(scaleToWidth.getValue());
			}
		});
		constrainProportions.setEnabled(document.isScaleToSelected());
		initFont(constrainProportions);


		fitToWidthLabel=new JLabel(Messages.getString("PageSetupDialog.Scaling.FitToWidth"));
		fitToWidthLabel.setEnabled(!document.isScaleToSelected());
		initFont(fitToWidthLabel);
		fitToWidth=new JSpinner(new SpinnerNumberModel(document.getFitToSettings().getColumns(),1,99999,1));
		fitToWidth.setEnabled(!document.isScaleToSelected());
		fitToWidth.setEditor(new JSpinner.NumberEditor(fitToWidth,"#"));
		fitToWidth.addChangeListener(new ChangeListener(){
			public void stateChanged(ChangeEvent e) {
				if (isUpdaping()) return;
				document.updateZoom(((Number)fitToWidth.getValue()).intValue(),getRequestedFitToRows());
				refresh();
			}
		});
		initFont(fitToWidth);
		fitToHeightLabel=new JLabel(Messages.getString("PageSetupDialog.Scaling.FitToHeight"));
		fitToHeightLabel.setEnabled(!document.isScaleToSelected()&&!isFitHeightAutomatic());
		initFont(fitToHeightLabel);
		fitToHeight=new JSpinner(new SpinnerNumberModel(document.getFitToSettings().isRowsAutomatic()?1:document.getFitToSettings().getEffectiveRows(),1,99999,1));
		fitToHeight.setEnabled(!document.isScaleToSelected()&&!isFitHeightAutomatic());
		fitToHeight.setEditor(new JSpinner.NumberEditor(fitToHeight,"#"));
		fitToHeight.addChangeListener(new ChangeListener(){
			public void stateChanged(ChangeEvent e) {
				if (isUpdaping()) return;
				if (isFitHeightAutomatic()) return;
				document.updateZoom(((Number)fitToWidth.getValue()).intValue(),((Number)fitToHeight.getValue()).intValue());
				refresh();
			}
		});
		initFont(fitToHeight);
		updateFitToHeightControl();


		scaleTo=new JRadioButton(Messages.getString("PageSetupDialog.Scaling.ScaleTo"),document.isScaleToSelected());
		scaleTo.setEnabled(true);
		initFont(scaleTo);
		fitTo=new JRadioButton(Messages.getString("PageSetupDialog.Scaling.FitTo"),!document.isScaleToSelected());
		fitTo.setEnabled(true);
		initFont(fitTo);
		ButtonGroup scalingRadio=new ButtonGroup();
		scalingRadio.add(scaleTo);
		scalingRadio.add(fitTo);
		scaleTo.addItemListener(new ItemListener(){
			public void itemStateChanged(ItemEvent e) {
				boolean selected=scaleTo.isSelected();

				scaleToWidth.setEnabled(selected);
				scaleToWidthLabel.setEnabled(selected);
				boolean constrain=constrainProportions.isSelected();
				scaleToHeight.setEnabled(selected&&!constrain);
				scaleToHeightLabel.setEnabled(selected&&!constrain);
				constrainProportions.setEnabled(selected);
				fitToWidth.setEnabled(!selected);
				fitToWidthLabel.setEnabled(!selected);
				fitToHeight.setEnabled(!selected&&!isFitHeightAutomatic());
				fitToHeightLabel.setEnabled(!selected&&!isFitHeightAutomatic());
				if (!selected){
					if (PageSizes.getInstance().isBigPageSize(paperSize.getSelectedItem())){
						paperSize.setSelectedItem(sizesModel.selectDefault(document.getPrintService(),false));
						paperSize.repaint();
					}
				}


				if (selected){
					document.restoreZoom();
				}else{
					document.saveZoom();
					updateZoom();
				}
				refresh();
			}
		});

		saveSettings=new JButton(Messages.getString("PageSetupDialog.SaveSettings"));
		saveSettings.addActionListener(new ActionListener(){
			public void actionPerformed(ActionEvent e) {
				saveSettings(true);
			}
		});
		saveSettings.setToolTipText(Messages.getString("PageSetupDialog.SaveSettings.ToolTip"));
		initFont(saveSettings);
		updatePageSize(true);
		updateOrientation();
		endUpdate();
	}

	private void saveSettings(boolean persist) {
		PrintSettings printSettings=new PrintSettings();
		printSettings.setPageFormat((ExtendedPageFormat)document.getPageFormat().clone());
		printSettings.setPdfService(document.getPrintService() instanceof PDFPrintService);
		printSettings.setPrintServiceName(document.getPrintService()==null?null:document.getPrintService().getName());
		captureScalingSettings(printSettings);

		ArrayList<ViewSettings> viewSettings = null;
		if (printSpreadSheet!=null&&printGantt!=null){
			GanttSettings s=new GanttSettings();
			s.setSpreadSheetVisible(printSpreadSheet.isSelected());
			s.setGanttVisible(printGantt.isSelected());
			viewSettings=new ArrayList<>(1);
			viewSettings.add(s);
		}else{
			ArrayList<ViewSettings> documentViewSettings = document.getPrintSettings().getViewSettings();
			if (documentViewSettings!=null) viewSettings=(ArrayList<ViewSettings>)documentViewSettings.clone();
		}
		printSettings.setViewSettings(viewSettings);

		PrintSettingsManager.saveSettings(printSettings, persist);

	}

	/** Commits page setup dialog edits to the in-memory settings used by the next print document. */
	public void saveDialogSettings(){
		saveSettings(false);
	}

	private void captureScalingSettings(PrintSettings printSettings){
		ScaleToSettings scaleSettings=new ScaleToSettings();
		scaleSettings.setWidth(((Number)scaleToWidth.getValue()).doubleValue());
		scaleSettings.setHeight(((Number)scaleToHeight.getValue()).doubleValue());
		scaleSettings.setConstrainProportions(constrainProportions.isSelected());
		FitToSettings fitSettings=new FitToSettings();
		fitSettings.setColumns(((Number)fitToWidth.getValue()).intValue());
		fitSettings.setRows(isFitHeightAutomatic()?FitToSettings.AUTOMATIC:
				((Number)fitToHeight.getValue()).intValue());
		ArrayList<ScalingSettings> scalingSettings=new ArrayList<>(2);
		scalingSettings.add(scaleSettings);
		scalingSettings.add(fitSettings);
		printSettings.setScalingSettings(scalingSettings);
		printSettings.setScalingIndex(scaleTo.isSelected()?0:1);

		// Keep the live preview document in step with settings that a newly-created print document will read.
		document.setScaleToSettings(scaleSettings);
		document.setFitToSettings(fitSettings);
		document.setScaleToSelected(scaleTo.isSelected());
		if (printSpreadSheet!=null&&printGantt!=null){
			document.setShowSpreadsheet(printSpreadSheet.isSelected());
			document.setShowGantt(printGantt.isSelected());
		}
	}

	private void selectPart(boolean table, boolean selected){
		document.setPartVisible(table, selected);
		showPartSelection();
		refresh();
	}

	/** Makes the check boxes show what the document prints, after the preview toolbar changed it. */
	void showPartSelection(){
		if (printSpreadSheet==null||printGantt==null) return;
		beginUpdate();
		printSpreadSheet.setSelected(document.isShowSpreadsheet());
		printGantt.setSelected(document.isShowGantt());
		endUpdate();
	}

	/** Restores the live preview state when the page setup dialog is cancelled or dismissed. */
	public void cancelDialogChanges(){
		document.setPrintService(initialPrintService,false);
		document.setPageFormat((ExtendedPageFormat)initialPageFormat.clone());
		document.setTotalZoomX(initialZoomX);
		document.setTotalZoomY(initialZoomY);
		document.setScaleToSelected(initialScaleToSelected);
		document.setShowSpreadsheet(initialShowSpreadsheet);
		document.setShowGantt(initialShowGantt);
		document.getRenderer().getParams().setLeftPartVisible(initialLeftPartVisible);
		document.getRenderer().getParams().setRightPartVisible(initialRightPartVisible);
		document.saveZoom();
		document.update();
	}

	private boolean isBigPage(){
		return PageSizes.getInstance().isBigPageSize(paperSize.getSelectedItem());
	}
	private boolean isFitHeightAutomatic(){
		return document.getFitToSettings().isRowsAutomatic();
	}
	private int getRequestedFitToRows(){
		return isFitHeightAutomatic()?FitToSettings.AUTOMATIC:((Number)fitToHeight.getValue()).intValue();
	}
	private void updateFitToHeightControl(){
		boolean automatic=isFitHeightAutomatic();
		fitToHeight.setToolTipText(automatic?Messages.getString("Message.fitToHeightAutomatic"):null);
		fitToHeightLabel.setToolTipText(fitToHeight.getToolTipText());
		JFormattedTextField textField=((JSpinner.DefaultEditor)fitToHeight.getEditor()).getTextField();
		textField.setEditable(!automatic);
		textField.setColumns(automatic?4:textField.getColumns());
	}
	private void validatePageFormat(){
		if (document.getPrintService() instanceof PDFPrintService) return;
		try {
			PrinterJob printerJob=PrinterJob.getPrinterJob();
			printerJob.setPrintService(document.getPrintService());
			document.setPageFormat(document.validatePageFormat(printerJob));
		} catch (PrinterException e) {
			Alert.error(e.getMessage());
		}
	}

	protected void handlePaperSizeChange(){
		Object item=paperSize.getSelectedItem();
		boolean customPaper=PageSizes.getInstance().isCustomPageSize(item);
		boolean bigPage=isBigPage();
		paperWidthLabel.setEnabled(customPaper);
		paperWidth.setEnabled(customPaper);
		paperHeightLabel.setEnabled(customPaper);
		paperHeight.setEnabled(customPaper);

		if (bigPage){
			orientation.setSelectedItem(portrait);
			scaleTo.setSelected(true);
			svgPaperWidth=pageFormat.getPaper().getWidth();
			svgPaperHeight=pageFormat.getPaper().getHeight();
			SVGRenderer renderer=document.getRenderer();
			Dimension d=renderer.getCanvasSize();
			GraphParams params=renderer.getParams();
			double w=pageFormat.getOrientation()==PageFormat.PORTRAIT?d.getWidth():d.getHeight();
			double h=pageFormat.getOrientation()==PageFormat.PORTRAIT?d.getHeight():d.getWidth();
			int footerH=params.getConfiguration().getPrintFooterHeight();
			if (pageFormat.getOrientation()==PageFormat.PORTRAIT) h+=footerH;
			else w+=footerH;
			w=(w*PageSize.INCH)/(PageSize.POINTS_PER_INCH*PageSize.MM); //be sure the pages aren't cut due to the loss of precision
			h=(h*PageSize.INCH)/(PageSize.POINTS_PER_INCH*PageSize.MM);
			double[] margins=pageFormat.getMargins(false);
			double zx=document.getTotalZoomX();
			double zy=document.getTotalZoomY();
			w=Math.ceil(w*zx+margins[0]+margins[1]);
			h=Math.ceil(h*zy+margins[2]+margins[3]);
			updateImageableArea(w,h,ExtendedPageFormat.BIG_PAGE);
		}else{
			Dimension d=PageSizes.getInstance().getPageDimension(item);
			if (d!=null){
				MediaSizeName mediaSizeName=null;
				if (!customPaper&&!bigPage){
					mediaSizeName=((PageSizes.Format)item).getValue();
				}
				if (!updateImageableArea(mediaSizeName, true)) {
					Object previous = PageSizes.getInstance().getPageSize(pageFormat);
					paperSize.setSelectedItem(previous);
					boolean previousCustom = PageSizes.getInstance().isCustomPageSize(previous);
					paperWidthLabel.setEnabled(previousCustom);
					paperWidth.setEnabled(previousCustom);
					paperHeightLabel.setEnabled(previousCustom);
					paperHeight.setEnabled(previousCustom);
					orientation.setEnabled(!PageSizes.getInstance().isBigPageSize(previous));
				}
				updatePageSize(false);
			}
		}
	}


	public void refresh(){
		if (fitTo.isSelected()) updateZoom();
		document.update();
		// Only a preview that exists is repainted; page setup alone must not build one.
		if (document.printPreview!=null) document.printPreview.updatePanel();
	}

	void updateZoom(){
		document.updateZoom(((Number)fitToWidth.getValue()).intValue(),getRequestedFitToRows());
	}


	/** PageSize uses integer micrometers internally. Reject invalid input before mutating it. */
	private static boolean isRepresentablePaperDimension(double mm) {
		double micrometers = (double) (float) mm * MediaSize.MM;
		if (!Double.isFinite(mm) || micrometers < 1.0 || micrometers > Integer.MAX_VALUE) return false;
		// ExtendedPageFormat rounds paper dimensions to whole printer points.
		float roundedMillimeters = Math.round((float) micrometers) / (float) MediaSize.MM;
		return Math.round(roundedMillimeters / 25.4f * PageSize.POINTS_PER_INCH) > 1;
	}

	private void applyCustomPaperDimension(JFormattedTextField control, Object value, boolean width) {
		PageSize current = pageFormat.getSize();
		beginUpdate();
		try {
			if (!(value instanceof Number number) || !isRepresentablePaperDimension(number.doubleValue())) {
				control.setValue(width ? current.getX(MediaSize.MM) : current.getY(MediaSize.MM));
				return;
			}
			double mm = number.doubleValue();
			updateImageableArea(width ? mm : current.getX(MediaSize.MM),
					width ? current.getY(MediaSize.MM) : mm, ExtendedPageFormat.CUSTOM);
			// Keep the editor consistent with the actual representable paper size.
			control.setValue(width ? pageFormat.getSize().getX(MediaSize.MM)
					: pageFormat.getSize().getY(MediaSize.MM));
		} finally {
			endUpdate();
		}
		refresh();
	}

	private record FixedMarginArea(MediaPrintableArea area, boolean marginsChanged) { }

	// ExtendedPageFormat stores printable areas in micrometers and rounds their
	// width and height UP to whole printer points. PrintDocument then subtracts
	// one point when laying out pages, so a one-point extent cannot render.
	private static boolean isRenderableLength(double mm) {
		if (!Double.isFinite(mm) || mm <= 0) return false;
		float storedMicrometers = Math.round((float) mm * MediaSize.MM);
		return Math.ceil(storedMicrometers / PageSize.INCH * PageSize.POINTS_PER_INCH) > 1;
	}

	private static boolean isRenderable(MediaPrintableArea area) {
		return isRenderableLength(area.getWidth(MediaSize.MM))
				&& isRenderableLength(area.getHeight(MediaSize.MM));
	}

	/** Fixed-margin resize policy shared by preset, custom and single-page paper choices. */
	private static FixedMarginArea fixedMarginArea(double[] margins, double w, double h) {
		double left = Math.max(0, margins[0]);
		double right = Math.max(0, margins[1]);
		double top = Math.max(0, margins[2]);
		double bottom = Math.max(0, margins[3]);
		if (!isRenderableLength(w - left - right)) {
			left = Math.floor(w / 4);
			right = left;
		}
		if (!isRenderableLength(h - top - bottom)) {
			top = Math.floor(h / 4);
			bottom = top;
		}
		MediaPrintableArea area = new MediaPrintableArea((float) left, (float) top,
				(float) (w - left - right), (float) (h - top - bottom), MediaSize.MM);
		return new FixedMarginArea(area, left != margins[0] || right != margins[1]
				|| top != margins[2] || bottom != margins[3]);
	}

	private boolean updateImageableArea(MediaSizeName mediaSizeName,boolean verify){ //margin fixed
		var size = MediaSize.getMediaSizeForName(mediaSizeName);
		if (size == null) return false;
		double w = size.getX(MediaSize.MM), h = size.getY(MediaSize.MM);
		double[] margins = pageFormat.getMargins(false);
		FixedMarginArea normalized = fixedMarginArea(margins, w, h);
		MediaPrintableArea area = normalized.area();
		boolean mchanged = normalized.marginsChanged();
		if (verify) {
			boolean pdfService = document.getPrintService() instanceof PDFPrintService;
			MediaPrintableArea adaptedArea = ExtendedPageFormat.adaptMediaPrintableArea(
					area, document.getPrintService(), mediaSizeName, pdfService);
			if (!isRenderable(adaptedArea)) {
				// Retry only the unusable axis, inside the printer's own limits.
				boolean horizontal = isRenderableLength(adaptedArea.getWidth(MediaSize.MM));
				boolean vertical = isRenderableLength(adaptedArea.getHeight(MediaSize.MM));
				var retry = new MediaPrintableArea(horizontal ? adaptedArea.getX(MediaSize.MM) : 0,
						vertical ? adaptedArea.getY(MediaSize.MM) : 0,
						horizontal ? adaptedArea.getWidth(MediaSize.MM) : (float) w,
						vertical ? adaptedArea.getHeight(MediaSize.MM) : (float) h, MediaSize.MM);
				adaptedArea = ExtendedPageFormat.adaptMediaPrintableArea(
						retry, document.getPrintService(), mediaSizeName, pdfService);
			}
			if (!isRenderable(adaptedArea)) return false;
			mchanged |= area != adaptedArea;
			area = adaptedArea;
		}
		if (!isRenderable(area)) return false;
		pageFormat.setSizeName(mediaSizeName);
		pageFormat.setPrintableArea(area);
		if (mchanged) updateOrientation();
		return true;
	}

	private void updateImageableArea(double w,double h,int type){ //margin fixed
		// The single-page sizing path also uses this policy. Never construct or
		// install a page whose dimensions cannot represent a printable area.
		if (!isRepresentablePaperDimension(w) || !isRepresentablePaperDimension(h)) return;
		double[] margins = pageFormat.getMargins(false);
		PageSize size = new PageSize((float) w, (float) h, MediaSize.MM);
		FixedMarginArea normalized = fixedMarginArea(margins, size.getX(MediaSize.MM), size.getY(MediaSize.MM));
		if (!isRenderable(normalized.area())) return;
		pageFormat.setSize(size, type);
		pageFormat.setPrintableArea(normalized.area());
		if (normalized.marginsChanged()) {
			double[] m = pageFormat.getMargins(true);
			marginLeft.setValue(m[0]);
			marginRight.setValue(m[1]);
			marginTop.setValue(m[2]);
			marginBottom.setValue(m[3]);
		}
	}

	private double[] updateImageableArea(double oleft,double oright,double otop, double obottom,int index){ //size fixed
		boolean changed=false;
		int ori=pageFormat.getOrientation();
		double left=oleft;
		double right=oright;
		double top=otop;
		double bottom=obottom;
		switch (ori){
			case PageFormat.LANDSCAPE:
				left=otop;
				right=obottom;
				top=oright;
				bottom=oleft;
				break;
			case PageFormat.REVERSE_LANDSCAPE:
				left=obottom;
				right=otop;
				top=oleft;
				bottom=oright;
				break;
		}

		double[] oldMargins=pageFormat.getMargins(false);
		double oldLeft=oldMargins[0];
		double oldRight=oldMargins[1];
		double oldTop=oldMargins[2];
		double oldBottom=oldMargins[3];
		if (left<0){
			left=oldLeft;
			if (index==0) changed=true;
		}
		if (right<0){
			right=oldRight;
			if (index==1) changed=true;
		}
		if (top<0){
			top=oldTop;
			if (index==2) changed=true;
		}
		if (bottom<0){
			bottom=oldBottom;
			if (index==3) changed=true;
		}

		PageSize oldSize=pageFormat.getSize();
		double w=oldSize.getX(MediaSize.MM),h=oldSize.getY(MediaSize.MM);
		if (isBigPage()){
			w+=left-oldLeft+right-oldRight;
			h+=top-oldTop+bottom-oldBottom;
			if (!isRepresentablePaperDimension(w) || !isRepresentablePaperDimension(h))
				return pageFormat.getMargins(true);
		}else{
			if (!isRenderableLength(w - left - right)){
				left=oldLeft;
				right=oldRight;
				changed=true;
			}
			if (!isRenderableLength(w - left - right)){
				left=Math.floor(w/4);
				right=Math.floor(w/4);
				changed=true;
			}
			if (!isRenderableLength(h - top - bottom)){
				top=oldTop;
				bottom=oldBottom;
				changed=true;
			}
			if (!isRenderableLength(h - top - bottom)){
				top=Math.floor(h/4);
				bottom=Math.floor(h/4);
				changed=true;
			}
		}
		MediaPrintableArea area=new MediaPrintableArea((float)left, (float)top, (float)(w-left-right), (float)(h-top-bottom),MediaSize.MM);
			boolean pdfService = document.getPrintService() instanceof PDFPrintService;
			MediaPrintableArea adaptedArea=ExtendedPageFormat.adaptMediaPrintableArea(area, document.getPrintService(), pageFormat.getSizeName(), pdfService);
			if (!isRenderable(adaptedArea)) return pageFormat.getMargins(true);
			if (isBigPage()) pageFormat.setSize(new PageSize((float)w,(float)h,MediaSize.MM),ExtendedPageFormat.BIG_PAGE);
			pageFormat.setPrintableArea(adaptedArea);
			if (area!=adaptedArea){
				//update margins
				changed=true;
			}
		if (changed){
			double[] m=pageFormat.getMargins(true);
			return new double[]{m[0],m[1],m[2],m[3]};
		} else return null;

	}

	private void updatePageSize(boolean round){ //round for a Linux bug
		PageSize size=pageFormat.getSize();
		paperWidth.setValue(size.getX(MediaSize.MM));
		paperHeight.setValue(size.getY(MediaSize.MM));
	}



	private void updateOrientation(){
		double[] margins=pageFormat.getMargins(true);
		double left=margins[0];
		double right=margins[1];
		double top=margins[2];
		double bottom=margins[3];
		marginLeft.setValue(left);
		marginRight.setValue(right);
		marginTop.setValue(top);
		marginBottom.setValue(bottom);
	}










	public JComponent createContentPanel(boolean bar) {
		initControls();
		JComponent panel = bar ? createVerticalPanel() : createDialogPanel();
		FlatUiSupport.styleDialogComponents(panel);
		return panel;
	}

	private JComponent createDialogPanel(){
		FormLayout layout = new FormLayout("p:grow, 3dlu, p:grow, 3dlu","p, 3dlu,p, 3dlu, p, 3dlu,p,3dlu");
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.setDefaultDialogBorder();
		builder.add(createPrinterPanel(),cc.xyw(1,1,3));
		builder.add(createPaperPanel(),cc.xywh(1,3,1,3));
		builder.add(createOrientationPanel(),cc.xy(3,3));
		builder.add(createMarginsPanel(),cc.xy(3,5));
		builder.add(createScalingPanel(),cc.xyw(1,7,3));
		return builder.getPanel();
	}

	private JComponent createPrinterPanel(){
		FormLayout layout = new FormLayout("p","p, 3dlu");
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.append(printers);
		return builder.getPanel();
	}

	private JComponent createVerticalPanel(){
		FormLayout layout = new FormLayout("p",printSpreadSheet==null?"p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu":"p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu,p,3dlu");
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		builder.append(createFlowPrinterPanel());
		builder.nextLine(2);
		builder.append(createFlowOrientationPanel());
		builder.nextLine(2);
		builder.append(createFlowPaperPanel());
		builder.nextLine(2);
		builder.append(createFlowMarginsPanel());
		builder.nextLine(2);
		if (printSpreadSheet!=null){
			builder.append(createFlowPartPanel());
			builder.nextLine(2);
		}
		builder.append(createFlowScalingPanel());
		builder.nextLine(2);
		builder.append(saveSettings);
		return builder.getPanel();
	}

	private JComponent createFlowPrinterPanel(){
		FormLayout layout = new FormLayout("1dlu,p:grow,1dlu","p, 3dlu");
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.nextColumn();
		builder.append(printers);
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Printers")));
		return panel;
	}

	private JComponent createPaperPanel(){
		return paperPanel("8dlu, p:grow, p:grow, 8dlu", "p, 3dlu:grow,p, 2dlu", 2, createPaperSizePanel());
	}
	private JComponent createFlowPaperPanel(){
		return paperPanel("1dlu, p:grow, p:grow, p:grow, 1dlu", "p, 3dlu:grow, 2dlu", 3, createPaperSizePanel());
	}
	private JComponent paperPanel(String columns, String rows, int sizeSpan, JComponent sizePanel){
		FormLayout layout = new FormLayout(columns, rows);

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.add(sizePanel,cc.xyw(2,1,sizeSpan));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Paper")));
		return panel;
	}
	private JComponent createPaperSizePanel(){
		FormLayout layout = new FormLayout("p:grow, 3dlu, p","p, 3dlu, p, 3dlu, p");
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.add(paperSize,cc.xyw(1, 1, 3));
		builder.add(paperWidthLabel,cc.xy(1,3));
		builder.add(paperWidth,cc.xy(3,3));
		builder.add(paperHeightLabel,cc.xy(1,5));
		builder.add(paperHeight,cc.xy(3,5));
		return builder.getPanel();
	}

	private JComponent createOrientationPanel(){
		return orientationPanel("8dlu, p, 8dlu");
	}
	private JComponent createFlowOrientationPanel(){
		return orientationPanel("1dlu, p:grow, 1dlu");
	}
	private JComponent orientationPanel(String columns){
		FormLayout layout = new FormLayout(columns,"p,2dlu");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.add(orientation,cc.xy(2,1));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Orientation")));
		return panel;
	}


	private JComponent createMarginsPanel(){
		return marginsPanel("8dlu, p, 3dlu, p, 8dlu");
	}
	private JComponent createFlowMarginsPanel(){
		return marginsPanel("1dlu, p, 3dlu, p, 1dlu");
	}
	private JComponent marginsPanel(String columns){
		FormLayout layout = new FormLayout(columns,"p,1dlu,p,3dlu, p,1dlu,p,2dlu");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.add(marginLeftLabel,cc.xy(2,1));
		builder.add(marginLeft,cc.xy(2,3));
		builder.add(marginRightLabel,cc.xy(4,1));
		builder.add(marginRight,cc.xy(4,3));
		builder.add(marginTopLabel,cc.xy(2,5));
		builder.add(marginTop,cc.xy(2,7));
		builder.add(marginBottomLabel,cc.xy(4,5));
		builder.add(marginBottom,cc.xy(4,7));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Margins")));
		return panel;
	}

	private JComponent createFlowPartPanel(){
		FormLayout layout = new FormLayout(
		        "1dlu, p, 1dlu",
				"p,3dlu, p");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		if (printSpreadSheet!=null) builder.add(printSpreadSheet,cc.xy(2,1));
		if (printGantt!=null) builder.add(printGantt,cc.xy(2,3));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.ShowParts")));
		return panel;
	}

	private JComponent createScalingPanel(){
		FormLayout layout = new FormLayout(
				"8dlu, p, 3dlu, p, 3dlu, p, 3dlu, p, 8dlu",
				"p, 3dlu,p,10dlu,p,3dlu,p,3dlu");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		builder.add(scaleTo,cc.xy(2,1));
		builder.add(scaleToWidth,cc.xy(4, 1));
		builder.add(scaleToWidthLabel,cc.xy(6, 1));
		builder.add(constrainProportions,cc.xy(8, 1));
		builder.add(scaleToHeight,cc.xy(4, 3));
		builder.add(scaleToHeightLabel,cc.xy(6, 3));

		builder.add(fitTo,cc.xy(2,5));
		builder.add(fitToWidth,cc.xy(4, 5));
		builder.add(fitToWidthLabel,cc.xy(6, 5));
		builder.add(fitToHeight,cc.xy(4, 7));
		builder.add(fitToHeightLabel,cc.xy(6, 7));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Scaling")));
		return panel;
	}
	/** Breaks a long text into lines, because the panel beside the preview is narrow. The spoken name stays plain text. */
	private JComponent createNarrowProportions(){
		String text=constrainProportions.getText();
		constrainProportions.getAccessibleContext().setAccessibleName(text);
		if (constrainProportions.getFontMetrics(constrainProportions.getFont()).stringWidth(text)>NARROW_TEXT_WIDTH)
			constrainProportions.setText("<html><div style='width:"+Math.round(NARROW_TEXT_WIDTH/1.3f)+"px'>"+MarkupEscape.escapeHtml(text)+"</div></html>");
		return constrainProportions;
	}
	private static final int NARROW_TEXT_WIDTH=140; // Swing draws an HTML width of 1px as 1.3 pixels

	private JComponent createFlowScalingPanel(){
		// Same two columns as the margin fields, so numbers and their names line up with them.
		FormLayout layout = new FormLayout(
				"1dlu, p, 3dlu, p, 1dlu",
				"p, 3dlu,p,3dlu,p,3dlu,p,10dlu,p,3dlu,p,3dlu,p,3dlu");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		CellConstraints cc = new CellConstraints();
		int numberWidth=0;
		for (JComponent margin : new JComponent[]{marginLeftLabel,marginLeft,marginTopLabel,marginTop})
			numberWidth=Math.max(numberWidth,margin.getPreferredSize().width);
		for (JSpinner spinner : new JSpinner[]{scaleToWidth,scaleToHeight,fitToWidth,fitToHeight})
			spinner.setPreferredSize(new Dimension(numberWidth,spinner.getPreferredSize().height));
		builder.add(scaleTo,cc.xyw(2,1,3));
		builder.add(scaleToWidth,cc.xy(2, 3));
		builder.add(scaleToWidthLabel,cc.xy(4, 3));
		builder.add(scaleToHeight,cc.xy(2, 5));
		builder.add(scaleToHeightLabel,cc.xy(4, 5));
		builder.add(createNarrowProportions(),cc.xyw(2,7,3));

		builder.add(fitTo,cc.xyw(2,9,3));
		builder.add(fitToWidth,cc.xy(2, 11));
		builder.add(fitToWidthLabel,cc.xy(4, 11));
		builder.add(fitToHeight,cc.xy(2, 13));
		builder.add(fitToHeightLabel,cc.xy(4, 13));
		JPanel panel=builder.getPanel();
		panel.setBorder(new TitledBorder(Messages.getString("PageSetupDialog.Scaling")));
		return panel;
	}


}

