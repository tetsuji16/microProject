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
package com.microproject.util;

import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.StringTokenizer;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.user.ApplicationUser;
import com.microproject.util.ClassLoaderUtils;

public class Environment {
	private static final Logger logger = Logger.getLogger(Environment.class.getName());
	private static boolean clientSide = false;
	private static boolean batchMode = false;
	private static ApplicationUser user = null;
	private static String partnerId = null;
	/**
	 * Whether the current thread is importing or merging a project (#1890). The flag is
	 * per thread, not per process: an import runs on a job thread, and a process-wide
	 * flag made edits on the EDT skip start-date checks and constraint setting while
	 * any import ran, and let the first of two concurrent imports end the other one.
	 * Every reader (Task, NormalTask, Assignment, AssignmentCalendarSupport,
	 * CriticalPath) runs synchronously inside MicrosoftImporter.parse or
	 * ProjectMergeService on the thread that set the flag. Passing the import context
	 * as a value instead belongs to #1876.
	 */
	private static final ThreadLocal<Boolean> importing = new ThreadLocal<>();
	private static boolean ribbonUI = true;
	private static boolean newLook = false;
	private static boolean newLaf = false;
	private static boolean scripting = false;
	private static boolean visible = true;
	private static boolean outOfMemory = false;
	public static int LINUX=1;
	public static int MAC=2;
	private static int os=-1;
	protected static boolean keepExternalLinks=true;
	private static boolean plugin = false;
	public static final boolean isBatchMode() {
		return batchMode;
	}
	public static final void setBatchMode(boolean processingUndoRedo) {
		Environment.batchMode = processingUndoRedo;
	}
	public Environment() {
		super();
	}
	public static final boolean isClientSide() {
		return clientSide;
	}
	public static final void setClientSide(boolean clientSide) {
		Environment.clientSide = clientSide;
	}

	public static float getJavaVersionNumber() {
		String javaVersion = System.getProperty("java.specification.version");
		return Float.parseFloat(javaVersion);
	}
	public static final ApplicationUser getUser() {
		return user;
	}
	public static final void setUser(ApplicationUser user) {
		Environment.user = user;
	}
	public static final boolean isAdministrator() {
		return user != null && user.isAdministrator();
	}
	public static final boolean isExternal() {
		return user != null && user.isExternal();
	}
	public static final String getPartnerId() {
		return partnerId;
	}
	public static final void setPartnerId(String partnerId) {
		Environment.partnerId = partnerId;
	}
	public static final boolean isWindows() {
		return isWindows(System.getProperty("os.name", ""));
	}
	/** Whether an {@code os.name} value names Windows; "Darwin" and other names containing "win" do not. */
	public static boolean isWindows(String osName) {
		return osName != null && osName.toLowerCase(Locale.ROOT).startsWith("windows");
	}
	/** Whether the current thread is importing; see the importing field. */
	public static boolean isImporting() {
		return importing.get() != null;
	}
	/** Sets the importing flag of the current thread only; see the importing field. */
	public static void setImporting(boolean importing) {
		logger.log(Level.INFO, "set importing {0}", importing);
		if (importing)
			Environment.importing.set(Boolean.TRUE);
		else
			Environment.importing.remove();
	}
	public static boolean isNewLook() {
		return newLook;
	}
	public static void setNewLook(boolean newLook) {
		Environment.newLook = newLook;
	}
	public static boolean isNewLaf() {
		return newLaf;
	}
	public static void setNewLaf(boolean newLaf) {
		Environment.newLaf = newLaf;
	}
	public static boolean isScripting() {
		return scripting;
	}
	public static void setScripting(boolean scripting) {
		Environment.scripting = scripting;
	}
	public static boolean isVisible() {
		return visible;
	}
	public static void setVisible(boolean visible) {
		Environment.visible = visible;
	}
	public static int getOs() {
		if (os==-1){
			String osName=System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT);
			if (osName.startsWith("linux")) os=LINUX;
			else if (osName.startsWith("mac os x")) os=MAC;
			else os=0;
		}
		return os;
	}
	public static boolean isMac(){
		return Environment.getOs()==Environment.MAC;
	}

	public static final int DEFAULT_FONT=0;
	public static final int GANTT_ANNOTATIONS_FONT=1;
	public static final int NETWORK_FONT=2;

	private static final ConcurrentHashMap<Integer, String> fonts=new ConcurrentHashMap<>();
	static{
		fonts.put(DEFAULT_FONT, "Dialog PLAIN 12");
		fonts.put(GANTT_ANNOTATIONS_FONT,"Dialog BOLD 11");
		fonts.put(NETWORK_FONT, "Dialog PLAIN 11");
	}
	public static String getFont(int type) {
		String font=fonts.get(type);
		return font==null?fonts.get(DEFAULT_FONT):font;
	}
	public static void setFont(String font,int type) {
		fonts.put(type, font);
	}
	public static void resetFonts(){
		fonts.clear();
	}

	public static boolean isChinese(){
		Locale locale = Locale.getDefault();
		return locale.equals(Locale.SIMPLIFIED_CHINESE) || locale.equals(Locale.TRADITIONAL_CHINESE);
	}

	/**
    * Compares this version with the specified version for order.  Returns a
    * negative integer, zero, or a positive integer as this version is less
    * than, equal to, or greater than the specified version.
    */
	public static int compareJavaVersionTo(String version){
		return ClassLoaderUtils.compareJavaVersionTo(version);
	}
	public static int compareJavaVersion(String version1,String version2){
		return ClassLoaderUtils.compareJavaVersion(version1, version2);
	}
	public static boolean isOutOfMemory() {
		return outOfMemory;
	}
	public static void setOutOfMemory(boolean outOfMemory) {
		Environment.outOfMemory = outOfMemory;
	}
	public static boolean isKeepExternalLinks() {
		return keepExternalLinks;
	}
	public static void setKeepExternalLinks(boolean keepExternalLinks) {
		Environment.keepExternalLinks = keepExternalLinks;
	}
	public static boolean isPlugin() {
		return plugin;
	}
	public static void setPlugin(boolean plugin) {
		Environment.plugin = plugin;
	}
	public static boolean isRibbonUI() {
		return ribbonUI;
	}
	public static void setRibbonUI(boolean ribbonUI) {
		Environment.ribbonUI = ribbonUI;
	}

}
