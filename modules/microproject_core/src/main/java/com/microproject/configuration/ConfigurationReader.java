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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

import org.apache.commons.digester3.Digester;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import java.util.logging.Logger;
import java.util.logging.Level;


/**
 * Reads configuration xml file using the digester
 */
public class ConfigurationReader {
	private static final Logger logger = Logger.getLogger(ConfigurationReader.class.getName());

	public static ProvidesDigesterEvents read(String configurationUrl, ProvidesDigesterEvents root) {
		URL url = ConfigurationReader.class.getClassLoader().getResource(configurationUrl);
		if (url == null) {
			logger.log(Level.SEVERE, "could not find xml configuration file: " + configurationUrl);
			return null;
		}
		ProvidesDigesterEvents result = null;
		try {
			result = readStream(url.openStream(), root);
		} catch (IOException e) {
			logger.log(Level.SEVERE, "Could not read field xml configuration file " + url, e);
		}
		return result;
	}

	/** Loads a required resource, preserving missing, transport, and XML failures for startup. */
	static void readRequired(String name, String expectedRoot, ProvidesDigesterEvents root) {
		URL url = ConfigurationReader.class.getClassLoader().getResource(name);
		if (url == null)
			throw new IllegalStateException("Missing required configuration resource: " + name);
		try (InputStream stream = url.openStream()) {
			Digester digester = new Digester() {
				private boolean hasDocumentRoot;

				@Override
				public void startElement(String namespace, String localName, String qualifiedName, Attributes attributes)
						throws SAXException {
					if (!hasDocumentRoot) {
						hasDocumentRoot = true;
						if (!namespace.isEmpty() || !expectedRoot.equals(localName))
							throw new SAXException("Expected <" + expectedRoot + "> but found <" + qualifiedName + ">");
					}
					super.startElement(namespace, localName, qualifiedName, attributes);
				}
			};
			configureDigester(digester, root).parse(stream);
		} catch (IOException | SAXException exception) {
			throw new IllegalStateException("Could not read required configuration resource: " + name, exception);
		}
	}

	public static ProvidesDigesterEvents readString(String str, ProvidesDigesterEvents root) {
		if (str == null)
			return root;
	    ByteArrayInputStream in=new ByteArrayInputStream(str.getBytes());
		return ConfigurationReader.readStream(in,root);
	}

	public static ProvidesDigesterEvents readStream(InputStream stream, ProvidesDigesterEvents root) {
		ProvidesDigesterEvents result = null;
		Digester digester = configureDigester(new Digester(), root);
		try {
			result = (ProvidesDigesterEvents) digester.parse(stream);
		} catch (Exception e1) { //claur
			logger.log(Level.SEVERE, "Error parsing reading/parsing field xml configuration file.", e1);
		}
		return result;
	}

	private static Digester configureDigester(Digester digester, ProvidesDigesterEvents root) {
		digester.setNamespaceAware(true);
		digester.setValidating(false);
		digester.push(root);
		root.addDigesterEvents(digester);
		return digester;
	}
}
