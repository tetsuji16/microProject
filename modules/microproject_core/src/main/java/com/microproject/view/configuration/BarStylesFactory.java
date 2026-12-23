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

import org.apache.commons.digester3.AbstractObjectCreationFactory;
import org.xml.sax.Attributes;

import com.microproject.configuration.Dictionary;
import com.microproject.i18n.Messages;

/**
 * Factory that ensures that the digester uses a singleton instance of the Bar Styles.
 * <p>
 * It is a configuration-file binding rather than a rendering class: core parses the
 * {@code <bar><styles>} elements of view.xml, so the factory stays in core while the Gantt
 * renderers in the UI module consume the resulting {@link BarStyles}. The element and
 * property names, and therefore the saved bar style IDs, must not change.
 */
public class BarStylesFactory extends AbstractObjectCreationFactory<Object>  {
	public Object createObject(Attributes att) { //claur
		String id = att.getValue("id");
		String name = Messages.getString(id);
		
		BarStyles barStyles = (BarStyles) Dictionary.get(BarStyles.category, name);
		if (barStyles == null)
			barStyles = new BarStyles();
		return barStyles;
	}

}
