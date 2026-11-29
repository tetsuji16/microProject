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
package com.microproject.exchange.serialize;

import com.microproject.persistence.data.DataObjectConstants;
import com.microproject.persistence.data.SerializedDataObject;
import com.microproject.persistence.data.SerializedDataObjectFactory;



/**
 * Company record of a persisted enterprise data stream.
 *
 * <p>The record carries no fields of its own: the identity and the company values live in
 * {@link SerializedDataObject}, and {@link #getType()} selects the record kind. The class
 * name, the {@code serialVersionUID} and the {@link #FACTORY} registration are part of the
 * persisted stream, so they must not change.</p>
 */
public class CompanyData extends SerializedDataObject {
	static final long serialVersionUID = 26373748392111L;

    public static final SerializedDataObjectFactory FACTORY=new SerializedDataObjectFactory(){
        public SerializedDataObject createSerializedDataObject(){
            return new CompanyData();
        }
    };
    
    
    public int getType(){
        return DataObjectConstants.COMPANY_TYPE;
    }
    
}
