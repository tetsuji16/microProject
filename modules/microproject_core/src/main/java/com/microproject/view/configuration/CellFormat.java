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

/**
 * Cell display configuration produced by the configuration XML and by scripted cell styles.
 * <p>
 * Only the stored values are kept here: color keys such as {@code TAN} and the font
 * specification the AWT font decoder accepts. The Swing renderers in the UI module
 * convert them, so this core class holds no AWT or Swing rendering types. Scripted cell styles
 * keep assigning these properties by name, and {@link #reset()} keeps clearing them.
 */
public class CellFormat {
	protected String font;
	protected boolean bold;
	protected boolean italic;
	protected String background;
	protected String foreground;
	protected boolean compositeIcon;

	public CellFormat() {
	}

	public String getBackground() {
		return background;
	}
	public void setBackground(String background) {
		this.background = background;
	}
	public boolean isCompositeIcon() {
		return compositeIcon;
	}
	public void setCompositeIcon(boolean compositeIcon) {
		this.compositeIcon = compositeIcon;
	}
	public String getFont() {
		return font;
	}
	public void setFont(String font) {
		this.font = font;
	}
	public String getForeground() {
		return foreground;
	}
	public void setForeground(String foreground) {
		this.foreground = foreground;
	}

	public boolean isBold() {
		return bold;
	}
	public void setBold(boolean bold) {
		this.bold = bold;
	}
	public boolean isItalic() {
		return italic;
	}
	public void setItalic(boolean italic) {
		this.italic = italic;
	}

	public void reset(){
		font=null;
		bold=false;
		italic=false;
		background=null;
		foreground=null;
		compositeIcon=false;
	}
}
