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
package com.microproject.configuration;

import java.util.ArrayList;

import org.apache.commons.digester3.Digester;

import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.i18n.Messages;

/**
 * Holds the definition of a report read in from the view config
 */
public class ReportDefinition implements NamedItem {
	
	private String name = null;
	private String id = null;
	private boolean timeBased = false;

	private int collectionType = 0;
	/**
	 * @return Returns the collectionType.
	 */
	public int getCollectionType() {
		return collectionType;
	}
	/**
	 * @param collectionType The collectionType to set.
	 */
	public void setCollectionType(int collectionType) {
		this.collectionType = collectionType;
	}
	/**
	 * @return Returns the columnsList.
	 */
	public ArrayList<ReportColumns> getColumnsList() {
		return columnsList;
	}
	private ArrayList<ReportColumns> columnsList = new ArrayList<>();

	
	/**
	 * @return Returns the timeBased.
	 */
	public boolean isTimeBased() {
		return timeBased;
	}
	/**
	 * @param timeBased The timeBased to set.
	 */
	public void setTimeBased(boolean timeBased) {
		this.timeBased = timeBased;
	}
	public static final String CATEGORY="Report";
	public String getName() {
		return name;
	}

	/** The name to show. The stored name stays the same in every language, because saved views refer to it. */
	public String getDisplayName() {
		String key = "Report.name." + name.replace(" ", "");
		String text = Messages.getStringOrSelf(key);
		return text.equals(key) ? name : text;
	}

	public String getCategory() {
		return CATEGORY;
	}

	public final void setName(String name) {
		this.name = name;
	}
	public final String getId() {
		return id;
	}
	public final void setId(String id) {
		this.id = id;
		if (name == null)
			name = Messages.getString(id);
	}
    public static void addDigesterEvents(Digester digester){
		digester.addObjectCreate("*/reports/report", "com.microproject.configuration.ReportDefinition");
		digester.addObjectCreate("*/reports/report/columns", "com.microproject.configuration.ReportColumns");
	    digester.addSetProperties("*/reports/report");
	    digester.addSetProperties("*/reports/report/columns");
		digester.addSetNext("*/reports/report", "add", "com.microproject.configuration.NamedItem");
		digester.addSetNext("*/reports/report/columns", "add", "com.microproject.configuration.ReportColumns");
	    
	}
	
	public void add(ReportColumns columns) {
		columnsList.add(columns);
	}
	
	public String getMainSpreadsheetCategory() {
		if (columnsList.size() == 0)
			return null;
		return columnsList.get(columnsList.size()-1).getCategorySpreadSheet();
	}
	
	public SpreadSheetFieldArray getMainFieldArray() {
		if (columnsList.size() == 0)
			return null;
		return columnsList.get(columnsList.size()-1).getFieldArray();
		
	}
	public String toString() {
		return getDisplayName();
	}
}
