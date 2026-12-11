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
package com.microproject.ui.frame;

import java.awt.Container;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.logging.Logger;

import javax.swing.JFrame;

import com.microproject.session.FileHelper;
import com.microproject.ui.util.SwingFontUtil;
import com.microproject.util.Environment;

@SuppressWarnings({"deprecation", "unchecked"})
public class ApplicationStartupFactory extends StartupFactory {
	private static final Logger logger = Logger.getLogger(ApplicationStartupFactory.class.getName());

	public ApplicationStartupFactory(String args[]){
		this(ApplicationStartupFactory.extractOpts(args));
	}
	public ApplicationStartupFactory(HashMap<String, Object> opts) {
		this.opts=opts;
		ensureSupportedOptions(opts);
		dumpOpts();

		Object o=opts.get("fileNames");
		List<String> fileNames;
		if (o==null) fileNames=null;
		else if (o instanceof List){
			@SuppressWarnings("unchecked")
			List<String> typedFileNames = (List<String>) o;
			fileNames = typedFileNames;
		}else{
			fileNames=new ArrayList<>(1);
			fileNames.add((String) o);
		}

		if (fileNames!=null) projectUrls=fileNames.toArray(new String[]{});

	}

	/** Applies the existing command-line or vendor font override after Look and Feel, on the EDT. */
	public void applyStartupFont() {
		String font=getOpt("font");
		if (font==null){
			String javaVendor=System.getProperty("java.vendor");
			if (javaVendor.startsWith("IBM")){ //to avoid font bug on SLED with IBM jvm
				font=SwingFontUtil.getValidFont(new String[]{"DejaVu Sans","Andale Sans"}); //Lucida Sans
			}
		}else{
			font=font.replace('_', ' ');
		}
		if (font!=null){
			Environment.resetFonts();
			Environment.setFont(font,Environment.DEFAULT_FONT);
			SwingFontUtil.setUIFont(font);
		}
	}

	private static void ensureSupportedOptions(HashMap<String, Object> options) {
		if (options.containsKey("serverUrl") || options.containsKey("projectId") || options.containsKey("credentials"))
			throw new IllegalArgumentException("Server login and projectId startup options are no longer supported; open a local project file instead.");
	}

	private String getOpt(String name){
		return getOpt(name,0);
	}
	private String getOpt(String name,int index){
		if (index<0) return null;
		Object o=opts.get(name);
		if (o==null) return null;
		else if (o instanceof String) return (index==0)?((String)o):null;
		else if (o instanceof List){
			@SuppressWarnings("unchecked")
			List<String> lopt=(List<String>)o;
			if (index>=lopt.size()) return null;
			return lopt.get(index);
		}
		else return null;
	}

	/** The single argv interpretation used by both application entry points. */
	public static HashMap<String, Object> extractOpts(String[] args) {
		HashMap<String, Object> options = new HashMap<>();
		if (args == null) return options;
		List<String> tokens = Arrays.stream(args).filter(arg -> arg != null && !arg.isEmpty()).toList();
		List<String> files = new ArrayList<>();
		int cursor = 0;
		while (cursor < tokens.size() && !isOption(tokens.get(cursor))) {
			String file = tokens.get(cursor++);
			if (files.isEmpty() && (file.startsWith("http://") || file.startsWith("https://")))
				throw new IllegalArgumentException("Legacy server startup arguments are no longer supported; open a local project file instead.");
			files.add(file);
		}
		boolean positionalFiles = !files.isEmpty();
		while (cursor < tokens.size()) {
			String label = tokens.get(cursor++).substring(2);
			if ("serverUrl".equals(label) || "projectId".equals(label) || "credentials".equals(label))
				throw new IllegalArgumentException("Server login and projectId startup options are no longer supported; open a local project file instead.");
			int start = cursor;
			while (cursor < tokens.size() && !isOption(tokens.get(cursor))) cursor++;
			List<String> values = tokens.subList(start, cursor);
			if ("fileNames".equals(label))
				files.addAll(expandLegacyFileNames(values));
			else if (!values.isEmpty())
				options.put(label, values.size() == 1 ? values.getFirst() : List.copyOf(values));
		}
		if (!files.isEmpty())
			options.put("fileNames", !positionalFiles && files.size() == 1 ? files.getFirst() : List.copyOf(files));
		return options;
	}

	private static boolean isOption(String token) {
		return token.length() > 2 && token.startsWith("--");
	}

	/**
	 * Batch compatibility applies only inside an explicit --fileNames group.
	 * The shell has already removed quotes: treat complete path arguments as
	 * opaque and only recognize a split path from a directory-shaped prefix
	 * and a supported suffix. Do not probe the filesystem or guess across
	 * another path root, a quoted value, a URI or an unsupported suffix.
	 */
	private static List<String> expandLegacyFileNames(List<String> values) {
		List<String> files = new ArrayList<>(values.size());
		int cursor = 0;
		while (cursor < values.size()) {
			String prefix = values.get(cursor);
			if (looksLikeUnfinishedPath(prefix)) {
				for (int end = cursor + 1; end < values.size(); end++) {
					String fragment = values.get(end);
					if (isIndependentPath(fragment)) break;
					if (FileHelper.isFileNameAllowed(fragment, false)) {
						prefix = String.join(" ", values.subList(cursor, end + 1));
						cursor = end;
						break;
					}
					if (FileHelper.getFileExtension(fragment) != null) break;
				}
			}
			files.add(prefix);
			cursor++;
		}
		return files;
	}

	private static boolean looksLikeUnfinishedPath(String value) {
		return (value.contains("/") || value.contains("\\"))
			&& !value.endsWith("/") && !value.endsWith("\\")
			&& !hasWhitespace(value) && !isUri(value)
			&& FileHelper.getFileExtension(value) == null
			&& !FileHelper.isFileNameAllowed(value, false);
	}

	private static boolean isIndependentPath(String value) {
		return hasWhitespace(value) || isUri(value)
			|| value.startsWith("/") || value.startsWith("\\")
			|| value.startsWith("./") || value.startsWith(".\\")
			|| value.startsWith("../") || value.startsWith("..\\")
			|| hasWindowsDrivePrefix(value);
	}

	/** Windows drive-relative paths are independent paths too (for example, D:plan.mpo). */
	private static boolean hasWindowsDrivePrefix(String value) {
		if (value.length() < 2 || value.charAt(1) != ':') return false;
		char drive = value.charAt(0);
		return (drive >= 'A' && drive <= 'Z') || (drive >= 'a' && drive <= 'z');
	}

	private static boolean hasWhitespace(String value) {
		return value.chars().anyMatch(Character::isWhitespace);
	}

	private static boolean isUri(String value) {
		return value.contains("://") || value.regionMatches(true, 0, "file:", 0, "file:".length());
	}

	public void dumpOpts() {
		logger.info("opts:");
		for (String opt : opts.keySet()) {
			logger.info(opt + ":");
			String arg;
			int index=0;
			while ((arg=getOpt(opt,index++))!=null) logger.info("\t" + arg);
		}
	}
	public void doPostInitView(Container container) {
		if (!Environment.isPlugin()) ((JFrame)container).pack();
	}


}
