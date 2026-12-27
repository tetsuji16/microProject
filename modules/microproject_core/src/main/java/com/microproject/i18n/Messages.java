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
package com.microproject.i18n;

import java.text.MessageFormat;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

import com.microproject.preference.ConfigurationFile;
import com.microproject.util.ClassLoaderUtils;

/**
 *
 */
public class Messages {
	private static final Logger logger = Logger.getLogger(Messages.class.getName());
	private static final String META_BUNDLE_NAME = "com.microproject.configuration.meta"; //$NON-NLS-1$
	private static volatile ResourceBundle metaBundle = null;

	public static void setMetaBundle(String bundleName) {
		metaBundle = ResourceBundle.getBundle(bundleName,Locale.getDefault(),ClassLoaderUtils.getLocalClassLoader());
	}

	public static String getMetaString(String key) {
		ResourceBundle meta = metaBundle;
		if (meta==null){
			lock.lock(); //use lock to avoid useless synchronized when it's already initialized
			try{
				meta = metaBundle;
				if (meta==null){ //if it hasn't been initialized by an other thread
					meta=ResourceBundle.getBundle(META_BUNDLE_NAME,Locale.getDefault(),ClassLoaderUtils.getLocalClassLoader());
					metaBundle=meta;
				}
			}finally{
				lock.unlock();
			}
		}
		return meta.getString(key);
	}

	static volatile LinkedList<ResourceBundle> bundles = null;
	static Lock lock=new ReentrantLock();
	private static volatile long generation = 0L;

	private static String getStringFromBundles(String key) {
		if (key==null)
			return null;
		LinkedList<ResourceBundle> current = bundles;
		if (current==null) {
			lock.lock(); //use lock to avoid useless synchronized when it's already initialized
			try {
				current = bundles;
				if (current==null){ //if it hasn't been initialized by an other thread
					LinkedList<ResourceBundle> buns = new LinkedList<>();
					LinkedList<String> foundBundles = new LinkedList<>();
					String bundleNames[] = getMetaString("ResourceBundles").split(";", -1);
					String directoryBundleNames[] = getMetaString("DirectoryResourceBundles").split(";", -1);

					for (int i =0; i < directoryBundleNames.length;i++) {
						try {
							ResourceBundle bundle=ConfigurationFile.getDirectoryBundle(directoryBundleNames[i]);
							if (bundle==null)
								continue;
							buns.add(bundle);
							foundBundles.add("com.microproject.i18n."+directoryBundleNames[i]);
						}catch (Exception e) {
							logger.log(java.util.logging.Level.WARNING, "Failed to load directory bundle " + directoryBundleNames[i], e);
						}
					}

					for (int i =bundleNames.length-1; i >=0; i--) { // reverse order since the later ones should be searched first
						String bname=bundleNames[i];
						
						//find right position to insert in bundles

						int pos=0;
						boolean found=false;
						for (String b : foundBundles){
							if (bname.equals(b)) {
								found=true;
								break;
							}
							pos++;
						}
						if (!found) { 
							buns.add(pos,ResourceBundle.getBundle(bname,Locale.getDefault(),ClassLoaderUtils.getLocalClassLoader()));
							foundBundles.add(pos,bname);
						}
					}
					// publish only a fully built list; on failure the field stays null and the next call retries
					bundles = buns;
					current = buns;
				}
			} finally {
				lock.unlock();
			}
		}
		for (ResourceBundle bundle : current) {
			try {
				return bundle.getString(key);
			} catch (MissingResourceException e) {
			}
		}
		return null;
	}

	/**
	 * @param key
	 * @return
	 */
	public static String getString(String key) {

		if (key==null) return null;
		String result = getStringFromBundles(key);
		if (result == null)
			result = '!' + key + '!';
		return result;
	}
	public static String getStringOrSelf(String key) {
		if (key==null)
			return null;
		String result = getStringFromBundles(key);
		if (result == null)
			result = key;
		return result;

	}

	public static void reset() {
		lock.lock();
		try {
			bundles = null;
			metaBundle = null;
			generation++;
			ResourceBundle.clearCache(ClassLoaderUtils.getLocalClassLoader());
		} finally {
			lock.unlock();
		}
	}

	/** Increases whenever {@link #reset()} drops the cached bundles. */
	public static long generation() {
		return generation;
	}
    public static Properties getTipProperties() {
    	ResourceBundle bundle;
    	try {
			bundle = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.getDefault(), ClassLoaderUtils.getLocalClassLoader());
    	} catch (MissingResourceException e) {
    		if (bundles != null && bundles.size() > 1) {
    			bundle = bundles.get(1);
    		} else {
    			return new Properties();
    		}
    	}
    	return getProperties(bundle);
    }
    public static Properties getProperties(ResourceBundle bundle) {
        Properties properties = new Properties();

        for (Enumeration<String> keys = bundle.getKeys(); keys.hasMoreElements();) {
            String key = keys.nextElement();
            properties.put(key, bundle.getString(key));
        }
        return properties;
    }

	public static String getStringWithParam(String key, String param) {
		return MessageFormat.format(getString(key),new Object[] {param});
	}
	public static String getStringWithParam(String key, Object[] params) {
		return MessageFormat.format(getString(key),params);
	}

	/**
	 * Formats a localized message template.  Keep the template in the resource
	 * bundle so translations can choose their own word order.
	 */
	public static String format(String key, Object... params) {
		return MessageFormat.format(getString(key), params);
	}


	public static String getContextString(String key) {
		if ("Text.ApplicationTitle".equals(key) || "Text.ShortTitle".equals(key)) {
			return "microProject";
		}
		return getStringFromBundles(key);
	}

}
