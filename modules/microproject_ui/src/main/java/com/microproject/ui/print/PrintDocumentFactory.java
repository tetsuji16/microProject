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
package com.microproject.ui.print;

import javax.print.PrintService;

import com.microproject.ui.export.svg.GanttSVGRenderer;
import com.microproject.ui.export.svg.NetworkSVGRenderer;
import com.microproject.ui.export.svg.SVGRenderer;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.ProjectView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.TreeView;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.model.task.Portfolio;

public class PrintDocumentFactory {
	protected static PrintDocumentFactory instance;
	public static synchronized PrintDocumentFactory getInstance(){
		if (instance==null) instance=new PrintDocumentFactory();
		return instance;
	}
	public GraphPageable createDocument(DocumentFrame frame,boolean printOnly,boolean pdfAsDefault){
		return createDocument(frame,printOnly,pdfAsDefault,
				PrintDocument.lookupRealPrintServices(),PrintDocument.lookupDefaultRealPrintService());
	}
	/** Builds the document from printers the caller already resolved off the event thread. */
	public GraphPageable createDocument(DocumentFrame frame,boolean printOnly,boolean pdfAsDefault,
			PrintService[] resolvedServices,PrintService resolvedDefaultService){
		return createDocumentForView(frame,frame.getActiveTopView(),printOnly,pdfAsDefault,
				resolvedServices,resolvedDefaultService);
	}

	public GraphPageable createGanttPreview(DocumentFrame frame,PrintService[] services,PrintService defaultService){
		return ganttDocument(frame, frame.getGanttViewIfInitialized(), false, false, services, defaultService);
	}

	/** A pageable owns its projection. Never mutate the registered OfflineGantt template. */
	private GraphPageable ganttDocument(DocumentFrame frame, GanttView source, boolean printOnly,
			boolean pdfAsDefault, PrintService[] services, PrintService defaultService) {
		var cache = new com.microproject.ui.view.model.cache.ViewNodeModelCache(frame.getReferenceCache(true),
			"OfflineGantt", null, com.microproject.node.transform.ViewConfiguration.createLocalView("OfflineGantt"));
		try {
			var renderer = new GanttSVGRenderer();
			if (source != null) copyProjection(source.getCache(), cache);
			renderer.init(frame.getProject(), cache,
				source == null ? frame.getProject().getFieldArray() : source.getSpreadSheet().getFieldArrayWithWidths(null),
				null, source == null ? -1 : source.getScale(), true);
			renderer.getParams().setSupportLeftAndRightParts(true);
			if (source != null && source.getGantt() != null) {
				renderer.setViewSettings(source.getGantt().getViewSettings());
				renderer.setRowHeights(source.getGantt().getRowHeights());
			}
			renderer.prepareWrappedGeometry();
			return ownedSheetPageable(renderer, cache, printOnly, pdfAsDefault, services, defaultService);
		} catch (RuntimeException | Error failure) {
			releasePreviewCache(cache);
			throw failure;
		}
	}

	/** The sheet renderer borrows its cache; the pageable owns it until the last output finishes. */
	private static GraphPageable ownedSheetPageable(GanttSVGRenderer renderer, NodeModelCache cache,
			boolean printOnly, boolean pdfAsDefault, PrintService[] services, PrintService defaultService) {
		return new GraphPageable(renderer, printOnly, pdfAsDefault, services, defaultService) {
			@Override protected void releaseResources() {
				try { super.releaseResources(); } finally { releasePreviewCache(cache); }
			}
		};
	}

	private GraphPageable sheetDocument(DocumentFrame frame, BaseView view, boolean printOnly,
			boolean pdfAsDefault, PrintService[] services, PrintService defaultService) {
		var renderer = new GanttSVGRenderer();
		SpreadSheet sp = frame.getActiveSpreadSheet();
		SpreadSheetFieldArray fields = sp.getFieldArrayWithWidths(null);
		NodeModelCache cache;
		if (view instanceof ResourceView) {
			cache = NodeModelCacheFactory.getInstance().createFilteredCache(
					frame.getReferenceCache(false), "OfflineResources", null);
		} else {
			Portfolio portfolio = frame.getGraphicManager().getProjectFactory().getPortfolio();
			cache = NodeModelCacheFactory.getInstance().createDefaultCache(
					portfolio.getNodeModel(), portfolio, NodeModelCache.PROJECT_TYPE, "OfflineProjects", null);
		}
		try {
			renderer.init(frame.getProject(), cache, fields, null, frame.getScale(), false);
			copyProjection(view.getCache(), cache);
			cache.update();
			renderer.prepareWrappedGeometry();
			return ownedSheetPageable(renderer, cache, printOnly, pdfAsDefault, services, defaultService);
		} catch (RuntimeException | Error failure) {
			releasePreviewCache(cache);
			throw failure;
		}
	}

	private static void releasePreviewCache(NodeModelCache cache) {
		// The projection is private, but its document reference's view/listener lists belong to the EDT.
		if (javax.swing.SwingUtilities.isEventDispatchThread()) cache.close();
		else javax.swing.SwingUtilities.invokeLater(cache::close);
	}

	private static void copyProjection(NodeModelCache source, NodeModelCache target) {
		ViewTransformer from = ((NodeCacheTransformer) source.getVisibleNodes().getTransformer()).getTransformer();
		ViewTransformer to = ((NodeCacheTransformer) target.getVisibleNodes().getTransformer()).getTransformer();
		to.showLike(from);
	}

	private GraphPageable createDocumentForView(DocumentFrame frame,BaseView view,boolean printOnly,
			boolean pdfAsDefault,PrintService[] resolvedServices,PrintService resolvedDefaultService){
		GraphPageable specializedDocument = view.createPrintDocument(printOnly, pdfAsDefault,
				resolvedServices,resolvedDefaultService);
		if (specializedDocument != null) return specializedDocument;
		SVGRenderer renderer;
		NodeModelCache cache;
		if (view instanceof GanttView ganttView)
			return ganttDocument(frame, ganttView, printOnly, pdfAsDefault, resolvedServices, resolvedDefaultService);
		if (view instanceof ResourceView || view instanceof ProjectView)
			return sheetDocument(frame, view, printOnly, pdfAsDefault, resolvedServices, resolvedDefaultService);
		if (view instanceof PertView){
			renderer=new NetworkSVGRenderer();
			cache=NodeModelCacheFactory.getInstance().createFilteredCache(frame.getReferenceCache(true),"Network",null);
			((NetworkSVGRenderer)renderer).init(frame.getProject(),cache,NetworkSVGRenderer.PERT,frame.getScale());
		}else if (view instanceof TreeView treeView){
			renderer=new NetworkSVGRenderer();
			if ("WBS".equals(treeView.getViewName())){
				cache=NodeModelCacheFactory.getInstance().createFilteredCache(frame.getReferenceCache(true),"WBS",null);
				((NetworkSVGRenderer)renderer).init(frame.getProject(),cache,NetworkSVGRenderer.WBS,frame.getScale());
			}else{
				cache=NodeModelCacheFactory.getInstance().createFilteredCache(frame.getReferenceCache(false),"RBS",null);
				((NetworkSVGRenderer)renderer).init(frame.getProject(),cache,NetworkSVGRenderer.RBS,frame.getScale());
			}
		}else return null;
		copyProjection(view.getCache(), cache);
		cache.update();
		GraphPageable document=new GraphPageable(renderer, printOnly, pdfAsDefault,
				resolvedServices,resolvedDefaultService);
		return document;
	}
}
