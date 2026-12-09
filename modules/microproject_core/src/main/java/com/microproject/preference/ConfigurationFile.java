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
package com.microproject.preference;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Locale;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.StringTokenizer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;


public class ConfigurationFile {
	private static final Logger logger = Logger.getLogger(ConfigurationFile.class.getName());
	   
	private static final String[] CONFIGURATION_DIRECTORIES = {".microproject", "microProject", ".projectlibre", "ProjectLibre"};

	public static File getConfDir() {
		String home = System.getProperty("user.home");
		if (home == null) return null;
		for (String name : CONFIGURATION_DIRECTORIES) {
			File directory = new File(home, name);
			if (directory.isDirectory()) return directory;
		}
		return null;
	}

	/** Canonical settings take precedence; legacy configuration is a read-only fallback. */
	static File findConfigurationFile(File home, String name) {
		for (String directory : CONFIGURATION_DIRECTORIES) {
			File file = new File(new File(home, directory), name);
			if (file.isFile()) return file;
		}
		if ("microproject.conf".equals(name)) {
			for (String directory : CONFIGURATION_DIRECTORIES) {
				File file = new File(new File(home, directory), "projectlibre.conf");
				if (file.isFile()) return file;
			}
		}
		return null;
	}

	private static Properties confProps;
	public static String getProperty(String key){
		if ("locale".equals(key)) {
			String locale=Preferences.userNodeForPackage(ConfigurationFile.class).get("locale","default");
			if (!"default".equals(locale)) {
				return locale;
			}
		}
		if (confProps==null){
			String home = System.getProperty("user.home");
			if (home == null) return null;
			File f = findConfigurationFile(new File(home), "microproject.conf");
			if (f == null) return null;
			confProps=new Properties();
			try (FileInputStream in = new FileInputStream(f)) {
				confProps.load(in);
			} catch (IOException e) {
				logger.log(Level.WARNING, "Failed to load configuration from {0}", f);
			}
		}
		return confProps.getProperty(key);
	}
	
	private static Locale locale=null;
	/** The OS locale seen before the application applies its own locale (#2113). */
	private static final Locale PROCESS_DEFAULT_LOCALE=Locale.getDefault();
	public static Locale getLocale(){
		if (locale==null){
			String l=getProperty("locale");
			if (l==null) locale=PROCESS_DEFAULT_LOCALE;
			else locale=getLocale(l);
		}
		return locale;
	}
	/** Parses and caches the locale for a code such as {@code en_US}; an empty or {@code default} code yields the process locale. */
	public static Locale getLocale(String code){
		locale=resolveLocale(code,PROCESS_DEFAULT_LOCALE);
		return locale;
	}
	/**
	 * Resolves a locale code against the process locale without changing the cached locale.
	 * The current JVM locale is not used: an in-session language change must not change what
	 * {@code default} means (#2113).
	 */
	static Locale resolveLocale(String code,Locale processDefault){
		if (code==null||code.isEmpty()||"default".equals(code)) return processDefault;
		String[] codes=getLocaleCodes(code);
		if (codes[0]==null) return processDefault;
		if (codes[1]==null) return new Locale(codes[0],processDefault.getCountry());
		if (codes[2]==null) return new Locale(codes[0],codes[1]);
		return new Locale(codes[0],codes[1],codes[2]);
	}
	/** Splits a locale code into {language, country, variant}; absent parts are {@code null}. Does not touch the cached locale. */
	public static String[] getLocaleCodes(String code){
		String[] codes=new String[3];
		StringTokenizer st=new StringTokenizer(code,"_-");
		for (int i=0;i<codes.length&&st.hasMoreTokens();i++) codes[i]=st.nextToken();
		return codes;
	}
	
	private static Properties runProps;
	public static String getRunProperty(String key){
		if (runProps==null){
			String home = System.getProperty("user.home");
			if (home == null) return null;
			File f = findConfigurationFile(new File(home), "run.conf");
			if (f == null) return null;
			runProps=new Properties();
			try (FileInputStream in = new FileInputStream(f)) {
				runProps.load(in);
			} catch (Exception e) {
				logger.log(java.util.logging.Level.FINE, "Failed to load runtime properties", e);
			}
		}
		return runProps.getProperty(key);
	}
	
	public static File getGeneratedDirectory(String externalDirectory) {
		File directory=new File(externalDirectory,"import");
		return directory.isDirectory()?directory:null;

		//		File directory=null;
//		Preferences pref=Preferences.userNodeForPackage(ConfigurationFile.class);
//		if (pref.getBoolean("useExternalLocales",false)) {
//			String dir=pref.get("externalLocalesDirectory","");
//			directory=new File(dir,"generated");
//			if (!directory.isDirectory())
//				return null;
//		}		
//		return directory;
	}
	
	public static File getExportDirectory(String externalDirectory) {
		File directory=new File(externalDirectory,"export");
		return directory.isDirectory()?directory:null;
	}
	

	
	public static ResourceBundle getDirectoryBundle(String name) {
		File directory=null;
		Preferences pref=Preferences.userNodeForPackage(ConfigurationFile.class);
		if (pref.getBoolean("useExternalLocales",false)) {
			String dir=pref.get("externalLocalesDirectory","");
			directory=new File(dir,"import");
			if (!directory.isDirectory())
				return null;
		}
//		if (directory==null)
//			directory=getConfDir();
		if (directory == null)
			return null;
		try {
			URL[] urls={directory.toURI().toURL()};
			ClassLoader cl=new URLClassLoader(urls);
			ResourceBundle rb=ResourceBundle.getBundle(name, Locale.getDefault(), cl);
			return rb;
		} catch (MalformedURLException e1) {
			logger.log(Level.WARNING, "Failed to load bundle from directory", e1);
		}
		
//			Locale locale=Locale.getDefault();
		return null;
	}


}
