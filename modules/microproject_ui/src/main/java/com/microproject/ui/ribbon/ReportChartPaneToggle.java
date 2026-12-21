package com.microproject.ui.ribbon;

import java.awt.event.ActionEvent;
import javax.swing.AbstractButton;

/** Only the direct Report-band chart controls toggle an existing detail pane. */
public final class ReportChartPaneToggle {
	private static final String COMMAND = "microproject.reportChartPaneToggle";
	private ReportChartPaneToggle() {}

	static void mark(AbstractButton button, String command) {
		if ("RibbonHistogram".equals(command) || "RibbonCharts".equals(command))
			button.putClientProperty(COMMAND, command);
	}

	public static boolean invokedBy(ActionEvent event) {
		return event != null && event.getSource() instanceof AbstractButton button
			&& event.getActionCommand() != null && event.getActionCommand().equals(button.getClientProperty(COMMAND));
	}
}
