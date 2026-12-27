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

import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;

import org.apache.commons.collections4.MapIterator;
import org.apache.commons.collections4.map.HashedMap;
import org.apache.commons.digester3.Digester;

import com.microproject.field.Field;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.util.ClassUtils;
import java.util.logging.Logger;
import java.util.logging.Level;

/**
 * Dictionary of all fields
 */
public class FieldDictionary {
	private static final Logger logger = Logger.getLogger(FieldDictionary.class.getName());
	private HashedMap<String, Field> map = new HashedMap<>();
	private HashMap<String, Field> actionsMap = new HashMap<>();
	public void addField(Field field) {
		field.setClass(clazz);
		if (field.build() || true) {
			if (field.isIndexed()) {
				for (int i=0; i < field.getIndexes(); i++) {
					Field indexField = field.createIndexedField(i);
					logger.fine("adding indexfield " + clazz.getName() + "." +  indexField.getName() + " id " + indexField.getId() + " field "+ indexField);
					map.put(indexField.getId(),indexField);					
					
				}
			} else {
				logger.fine("adding field " + clazz.getName() + "." +  field.getName() + " " + field);
				map.put(field.getId(),field);
				if (field.getAction() != null)
					actionsMap.put(field.getAction(),field);

			}
		} else {
			logger.warning("Field not added" + field.getId());
		}
	}
	
	public Field getActionField(String action) {
		return actionsMap.get(action);
	}
	
	public static FieldDictionary getInstance() {
		return Configuration.getInstance().getFieldDictionary();
	}
	
	public Field getFieldFromId(String id) {
		return map.get(id);
	}
	
	private Class<?> clazz;
	public void setClassName(String className) {
		try {
			clazz = ClassUtils.forName(className);
		} catch (ClassNotFoundException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		}
	}
	
	public void populateListWithFieldsOfType(List<Field> list, Class<?> clazz) {
		populateListWithFieldsOfType(list,new Class<?>[] {clazz});
	}

	/** Fill a collection with all fields that are applicable to one or more types
	 * specified by clazz.  The collection is sorted alpha-numerically by field name.
	 * Lists by type should probably just be cached in static variables.
	 * @param collection - collection to fill
	 * @param clazz - array of class types
	 */
	public void populateListWithFieldsOfType(List<Field> list, Class<?>[] clazz) {
		MapIterator<String, Field> i = map.mapIterator();
		while (i.hasNext()) {
			i.next();
			Field field = i.getValue();
			if (field.isApplicable(clazz))
				list.add(field);
		 }
		list.sort(DISPLAY_ORDER);
	}
	
	Collection<Field> getAllFields() {
  		return map.values();
	}

	private LinkedList<Field> taskFields = new LinkedList<>();
	private LinkedList<Field> resourceFields = new LinkedList<>();
	private LinkedList<Field> assignmentFields = new LinkedList<>();
	private LinkedList<Field> dependencyFields = new LinkedList<>();
	private LinkedList<Field> projectFields = new LinkedList<>();
	private LinkedList<Field> taskAndAssignmentFields = new LinkedList<>();	
	private LinkedList<Field> resourceAndAssignmentFields = new LinkedList<>();	
	
	void setDonePopulating() { 
		taskFields = new LinkedList<>();
		resourceFields = new LinkedList<>();
		assignmentFields = new LinkedList<>();
		dependencyFields = new LinkedList<>();
		projectFields = new LinkedList<>();
		taskAndAssignmentFields = new LinkedList<>();	
		resourceAndAssignmentFields = new LinkedList<>();	

		populateListWithFieldsOfType(taskFields,NormalTask.class);
		populateListWithFieldsOfType(resourceFields,ResourceImpl.class);
		populateListWithFieldsOfType(assignmentFields,Assignment.class);
		populateListWithFieldsOfType(dependencyFields,Dependency.class);
		populateListWithFieldsOfType(projectFields,Project.class);
		populateListWithFieldsOfType(taskAndAssignmentFields,new Class<?>[] {NormalTask.class,Assignment.class});
		populateListWithFieldsOfType(resourceAndAssignmentFields,new Class<?>[] {Resource.class,Assignment.class});
	}

	// Compare a single display key consistently, rather than switching comparison
	// rules based on the pair's indexed field group. This keeps sorting transitive
	// even when a user alias puts an indexed field among otherwise unrelated names.
	private static final java.util.Comparator<Field> DISPLAY_ORDER =
		java.util.Comparator.comparing(Field::getName,
			java.util.Comparator.nullsFirst(FieldDictionary::compareDisplayNames))
			.thenComparing(Field::getId, java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()))
			.thenComparingInt(Field::getIndex);

	/** Shared presentation order for field pickers and filters. */
	public static java.util.Comparator<Field> displayOrder() {
		return DISPLAY_ORDER;
	}

	private static int compareDisplayNames(String left, String right) {
		int l = 0, r = 0;
		while (l < left.length() && r < right.length()) {
			char a = left.charAt(l), b = right.charAt(r);
			if (a >= '0' && a <= '9' && b >= '0' && b <= '9') {
				int le = l, re = r;
				while (le < left.length() && left.charAt(le) >= '0' && left.charAt(le) <= '9') le++;
				while (re < right.length() && right.charAt(re) >= '0' && right.charAt(re) <= '9') re++;
				int ls = l, rs = r;
				while (ls < le - 1 && left.charAt(ls) == '0') ls++;
				while (rs < re - 1 && right.charAt(rs) == '0') rs++;
				int digits = Integer.compare(le - ls, re - rs);
				if (digits != 0) return digits;
				int number = left.substring(ls, le).compareTo(right.substring(rs, re));
				if (number != 0) return number;
				int width = Integer.compare(le - l, re - r);
				if (width != 0) return width;
				l = le;
				r = re;
			} else {
				if (a != b) return Character.compare(a, b);
				l++;
				r++;
			}
		}
		return Integer.compare(left.length() - l, right.length() - r);
	}

	/** The dictionary retains field identities, but presentation order follows the current names.
	 * Return a sorted copy rather than mutating an earlier caller's list after a language switch. */
	private static LinkedList<Field> currentNameOrder(List<Field> fields) {
		var sorted = new LinkedList<>(fields);
		sorted.sort(DISPLAY_ORDER);
		return sorted;
	}

	/**
	 * @return Returns the assignmentFields.
	 */
	public LinkedList<Field> getAssignmentFields() {
		return currentNameOrder(assignmentFields);
	}
	/**
	 * @return Returns the dependencyFields.
	 */
	public LinkedList<Field> getDependencyFields() {
		return currentNameOrder(dependencyFields);
	}
	/**
	 * @return Returns the projectFields.
	 */
	public LinkedList<Field> getProjectFields() {
		return currentNameOrder(projectFields);
	}
	/**
	 * @return Returns the resourceFields.
	 */
	public LinkedList<Field> getResourceFields() {
		return currentNameOrder(resourceFields);
	}
	/**
	 * @return Returns the taskAndAssignmentFields.
	 */
	public LinkedList<Field> getTaskAndAssignmentFields() {
		return currentNameOrder(taskAndAssignmentFields);
	}
	/**
	 * @return Returns the taskFields.
	 */
	public LinkedList<Field> getTaskFields() {
		return currentNameOrder(taskFields);
	}
	/**
	 * @return Returns the resourceAndAssignmentFields.
	 */
	public LinkedList<Field> getResourceAndAssignmentFields() {
		return currentNameOrder(resourceAndAssignmentFields);
	}

/**
 * Extract fields that have extra status, and also optionally that have validOnOjbectCreate status
 */
	public static LinkedList<Field> extractExtraFields(Collection<Field> from, final boolean mustBeValidOnObjectCreate) {
		LinkedList<Field> result = new LinkedList<>();
		if (from != null)
			from.stream()
					.filter(field -> field.isExtra() && (!mustBeValidOnObjectCreate || field.isValidOnObjectCreate()))
					.forEach(result::add);
		return result;
	}

	public static void addDigesterEvents(Digester digester){
		digester.addFactoryCreate("*/fieldDictionary", "com.microproject.configuration.FieldDictionaryFactory");
		digester.addSetNext("*/fieldDictionary", "setFieldDictionary", "com.microproject.configuration.FieldDictionary");	//TODO can we do this more easily
	    digester.addSetProperties("*/fieldDictionary/class","name","className"); // object is field dictionary
		digester.addObjectCreate("*/fieldDictionary/class/field", "com.microproject.field.Field");
		digester.addSetProperties("*/fieldDictionary/class/field");
		digester.addSetNext("*/fieldDictionary/class/field", "addField", "com.microproject.field.Field");

		digester.addObjectCreate("*/field/select", "com.microproject.field.StaticSelect"); // create a select
		// NOTE: Select implements java.util.Map, so digester's SetPropertiesRule routes the
		// "name" attribute through commons-beanutils' Map-bean path and calls put("name", <value>)
		// instead of setName(...). That spurious entry became the first dropdown item of every
		// static select (constraintType, taskType, earnedValueMethod, ...). Use an explicit
		// call-method rule so setName is invoked directly and no bogus option is injected.
		digester.addCallMethod("*/field/select", "setName", 1, new Class<?>[] { String.class });
		digester.addCallParam("*/field/select", 0, "name");
		digester.addSetNext("*/field/select", "setSelect", "com.microproject.field.StaticSelect"); // attach to field
		

		digester.addObjectCreate("*/field/choice", "com.microproject.field.DynamicSelect"); // create a choice
		// Use explicit call-method rules instead of addSetProperties: the DynamicSelect
		// choice attributes (list/finder/allowNull) were not applied by SetPropertiesRule,
		// leaving listMethod null and the combo empty. CallMethodRule resolves setters by
		// reflection directly and works regardless of any BeanInfo on Select.
		digester.addCallMethod("*/field/choice", "setList", 1, new Class<?>[] { String.class });
		digester.addCallParam("*/field/choice", 0, "list");
		digester.addCallMethod("*/field/choice", "setFinder", 1, new Class<?>[] { String.class });
		digester.addCallParam("*/field/choice", 0, "finder");
		digester.addCallMethod("*/field/choice", "setAllowNull", 1, new Class<?>[] { boolean.class });
		digester.addCallParam("*/field/choice", 0, "allowNull");
		digester.addSetNext("*/field/choice", "setSelect", "com.microproject.field.DynamicSelect"); // attach to field
		
		digester.addObjectCreate("*/field/select/option","com.microproject.field.SelectOption"); // create an option when seeing one
		digester.addSetProperties("*/field/select/option"); // get key and value properties
		digester.addSetNext("*/field/select/option","addOption","com.microproject.field.SelectOption"); // add option to select

		digester.addObjectCreate("*/field/range","com.microproject.field.Range"); // create an option when seeing one
		digester.addSetProperties("*/field/range"); // get key and value properties
		digester.addSetNext("*/field/range","setRange","com.microproject.field.Range"); // add option to select

		//non intrusive method to reduce role options, otherwise Select should be modified to depend on a specific object
		digester.addObjectCreate("*/field/filter","com.microproject.field.OptionsFilter"); 
		digester.addSetProperties("*/field/filter"); 
		digester.addSetNext("*/field/filter","setFilter","com.microproject.field.OptionsFilter");

		String fieldAccessibleClass = Messages.getMetaString("FieldAccessible");
		digester.addObjectCreate("*/field/permission",fieldAccessibleClass); 
		digester.addSetProperties("*/field/permission"); 
		digester.addSetNext("*/field/permission","setAccessControl","com.microproject.field.FieldAccessible");

	}
	private static void tabbedStringToHtmlRow(StringBuilder result,String colString, boolean header) {
		result.append("<tr>");
		String [] cols= colString.split("\t", -1);
		for (String col : cols)
			result.append(header ? "<th>" : "<td>").append(col).append(header ? "</th>" : "</td>");
		result.append("</tr>");
	}

	private static void fieldsToHtmlTable(final StringBuilder result,String title,Collection<Field> fields) {
		result.append("<p><b>").append(title).append("</b><br />");
		result.append("<table border='1'>");
		tabbedStringToHtmlRow(result,Field.getMetadataStringHeader(),true);
		for (Field field : fields)
			tabbedStringToHtmlRow(result, field.getMetadataString(), false);
		result.append("</table>");
		result.append("</p>");
	}
	public static void generateFieldDoc(String fileName) {
		StringBuilder result = new StringBuilder();
		result.append("<html><body>");
		fieldsToHtmlTable(result,"Project Fields",FieldDictionary.getInstance().getProjectFields());
		fieldsToHtmlTable(result,"Resource Fields",FieldDictionary.getInstance().getResourceFields());
		fieldsToHtmlTable(result,"Task Fields",FieldDictionary.getInstance().getTaskFields());
		fieldsToHtmlTable(result,"Assignment Fields",FieldDictionary.getInstance().getAssignmentFields());
		fieldsToHtmlTable(result,"Dependency Fields",FieldDictionary.getInstance().getDependencyFields());
		result.append("</body></html>");
		
		try (FileOutputStream fos = new FileOutputStream(fileName)) {
			fos.write(result.toString().getBytes());
		} catch (FileNotFoundException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		} catch (IOException e) {
			logger.log(Level.SEVERE, "Unexpected error", e);
		}
	}
	public static void main(String args[]) {
		generateFieldDoc("d:/pod/fields.html");
	}
	
	public static HashMap<String, String> getAliasMap() {
		FieldDictionary dictionary = getInstance();
		HashMap<String, String> aliasMap = HashMap.newHashMap(dictionary.map.size());
		MapIterator<String, Field> i = dictionary.map.mapIterator();
		while (i.hasNext()) {
			i.next();
			Field field = i.getValue();
			if (field.getAlias() != null)
				aliasMap.put(field.getId(), field.getAlias());
		}
		return aliasMap;
	}

	public static void setAliasMap(HashMap<String, String> aliasMap) {
		if (aliasMap == null)
			return;
		for (String fieldId : aliasMap.keySet()) {
			Field f = Configuration.getFieldFromId(fieldId);
			if (f != null)
				f.setAlias(aliasMap.get(fieldId));
		}
	}

}
