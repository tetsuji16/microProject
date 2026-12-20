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
package com.microproject.view.configuration;

import com.microproject.formula.TextFormula;


import org.apache.commons.digester3.Digester;

import com.microproject.configuration.Dictionary;

/**
 *
 */
public class ActionLists extends FormulaCatalog<TextFormula, ActionListFactory> {
	public static final String category="ActionListsCategory";
	public String getCategory() {
		return category;
	}

	public ActionLists() {}

	public void addActionList(ActionListFactory factory) {
		register(factory);
	}

	public TextFormula getActionList(String id) {
		return resolve(id);
	}
	public TextFormula getDefaultActionList(){
	    return getActionList("ActionList.default");
	}

	public static void addDigesterEvents(Digester digester){
		// main properties of bar
		digester.addObjectCreate("*/actionLists", "com.microproject.view.configuration.ActionLists");
	    digester.addSetProperties("*/actionLists");
		digester.addSetNext("*/actionLists", "add", "com.microproject.configuration.NamedItem");

		// start section
		digester.addObjectCreate("*/actionLists/actionList", "com.microproject.view.configuration.ActionListFactory");
	    digester.addSetProperties("*/actionLists/actionList");
	    digester.addCallMethod("*/actionLists/actionList/formulaText","setFormulaText",0);
	    digester.addSetNext("*/actionLists/actionList", "addActionList", "com.microproject.view.configuration.ActionListFactory");
	    
	}
	
	
	
	
	
	
	protected static ActionLists instance=null;
	public static ActionLists getInstance(){
	    if (instance==null) instance=(ActionLists)Dictionary.get(category,"default");
	    return instance;
	}
}
