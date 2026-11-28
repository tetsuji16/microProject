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
package com.microproject.script;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

class ScriptRunnerApiContractTest {

	@Test
	void getProjectDescriptorsReturnsRawListAndConstantValuesAreFixed() throws Exception {
		Method method = ScriptRunner.class.getMethod("getProjectDescriptors");
		Type genericReturnType = method.getGenericReturnType();
		assertEquals(List.class, genericReturnType, "getProjectDescriptors must return raw List");

		assertEquals(100, ScriptRunner.PROJECT_DESCRIPTOR);
		assertEquals(101, ScriptRunner.PROJECT_DESCRIPTOR_AS_TASK);
		assertEquals(102, ScriptRunner.RESOURCE_AS_TASK);
		assertEquals(103, ScriptRunner.RESOURCE_USAGE);
	}

	@Test
	void getUsersReturnsRawListAndConstantValuesAreFixed() throws Exception {
		Method method = ScriptRunner.class.getMethod("getUsers");
		Type genericReturnType = method.getGenericReturnType();
		assertEquals(List.class, genericReturnType, "getUsers must return raw List");

		assertEquals(200, ScriptRunner.USER);
	}

	@Test
	void getContextsReturnsRawListAndTypeConstantsAreFixed() throws Exception {
		Method method = ScriptRunner.class.getMethod("getContexts", int.class);
		Type genericReturnType = method.getGenericReturnType();
		assertEquals(List.class, genericReturnType, "getContexts must return raw List");

		assertEquals(1, ScriptRunner.TASK);
		assertEquals(2, ScriptRunner.RESOURCE);
		assertEquals(3, ScriptRunner.PROJECT);
		assertEquals(4, ScriptRunner.ASSIGNMENT);
	}

	@Test
	void portfolioAndUsageProjectIdConstantsAreFixed() {
		assertEquals(100000L, ScriptRunner.PORTFOLIO_PROJECT_ID);
		assertEquals(200000L, ScriptRunner.RESOURCE_USAGE_PROJECT_ID);
		assertEquals(1000000000000000L, ScriptRunner.RESOURCE_ASSIGNMENT_PROJECT_ID);
	}

	@Test
	void allPublicMethodSignaturesAndThrowsClauseAreUnchanged() {
		Set<String> expectedSignatures = Set.of(
			"close()->void throws java.lang.Exception",
			"closeProject(java.lang.Long[])->void throws java.lang.Exception",
			"closeProject(long)->void throws java.lang.Exception",
			"createProject(java.lang.String)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"getCharts(int)->java.lang.Object[] throws java.lang.Exception",
			"getChildrenResource(long,long)->java.util.List<com.microproject.script.object.LiteResource> throws java.lang.Exception",
			"getChildrenTasks(long,long)->java.util.List<com.microproject.script.object.LiteTask> throws java.lang.Exception",
			"getContexts(int)->java.util.List throws java.lang.Exception",
			"getDefaultFieldArray(long)->java.util.List<com.microproject.script.object.LiteField> throws java.lang.Exception",
			"getFieldArray(com.microproject.script.ConverterContext)->java.util.List<com.microproject.script.object.LiteField> throws java.lang.Exception",
			"getFieldArrays(long,int)->java.util.List<java.lang.String> throws java.lang.Exception",
			"getProject(long,com.microproject.script.ConverterContext)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"getProjectDescriptors()->java.util.List throws java.lang.Exception",
			"getReport(java.lang.String,java.lang.String)->com.microproject.script.object.ReportData throws java.lang.Exception",
			"getResource(long,long)->com.microproject.script.object.LiteResource throws java.lang.Exception",
			"getTask(long,long)->com.microproject.script.object.LiteTask throws java.lang.Exception",
			"getUsers()->java.util.List throws java.lang.Exception",
			"indent(long,java.lang.Long[])->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"insertBefore(long,int,long,boolean)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"link(long,java.lang.Long[],int)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"outdent(long,java.lang.Long[])->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"ping(java.lang.String)->java.lang.String throws java.lang.Exception",
			"remove(long,int,long,boolean)->java.util.List<java.lang.Long> throws java.lang.Exception",
			"saveProject(long)->void throws java.lang.Exception",
			"saveProjectAs(long,java.lang.String)->void throws java.lang.Exception",
			"setCompleted(long,long,long,boolean)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"setFieldArray(long,int,java.lang.String)->void throws java.lang.Exception",
			"setInterval(long,long,long,long,long,long,boolean)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"setValue(long,java.lang.String,int,long,java.lang.String,boolean)->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"translateWindow(long,int,int,float,boolean)->java.lang.Object throws java.lang.Exception",
			"unlink(long,java.lang.Long[])->com.microproject.script.object.LiteProject throws java.lang.Exception",
			"zoomTimeScale(long,int,int,float,boolean)->java.lang.Object throws java.lang.Exception");

		Set<String> actualSignatures = Arrays.stream(ScriptRunner.class.getDeclaredMethods())
			.map(ScriptRunnerApiContractTest::signatureOf)
			.collect(Collectors.toSet());
		assertEquals(expectedSignatures, actualSignatures,
			"ScriptRunner method names, generic signatures and declared exceptions are public API");
	}

	private static String signatureOf(Method method) {
		String parameters = Arrays.stream(method.getGenericParameterTypes())
			.map(Type::getTypeName)
			.collect(Collectors.joining(","));
		String exceptions = Arrays.stream(method.getGenericExceptionTypes())
			.map(Type::getTypeName)
			.collect(Collectors.joining(","));
		return method.getName() + "(" + parameters + ")->" + method.getGenericReturnType().getTypeName()
			+ " throws " + exceptions;
	}
}
