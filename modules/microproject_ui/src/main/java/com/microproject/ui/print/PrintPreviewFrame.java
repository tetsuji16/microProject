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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.text.NumberFormat;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.ScrollPaneConstants;
import javax.swing.WindowConstants;

import com.microproject.ui.menu.resource.MissingListenerException;

import com.microproject.ui.theme.ThemeColor;
import com.microproject.util.ClassLoaderUtils;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.ProjectMenuActionMap;
import com.microproject.ui.view.IconManager;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.ui.util.FlatLafFrame;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.print.ExtendedPageFormat;
import com.microproject.print.PageSize;


public class PrintPreviewFrame extends FlatLafFrame implements  ProjectMenuActionMap, MenuActionConstants{
	private static final long serialVersionUID = -1475474564268149868L;

   private static final Logger logger = Logger.getLogger(PrintPreviewFrame.class.getName());

   private PagePanel pagePanel;
   private JScrollPane pageScrollPane;

   protected GraphPageable document;
   private int pageIndex = 0;
   private double zoom;
   /** The page is as wide as the window until the user chooses a zoom. */
   private boolean fitWidth=true;
   private final JLabel pageStatus=new JLabel();
   private final JLabel zoomStatus=new JLabel();
   private static final double MIN_FIT_ZOOM=1.0, MAX_FIT_ZOOM=2.0;

    public PrintPreviewFrame (GraphPageable document) {
       super ();
      this.document = document;
      zoom=1.0;
      init ();
      HelpUtil.addDocHelp(this,"Print_Preview");
   }

    public double getZoomX(){
    	return zoom;
    }
    public double getZoomY(){
    	return zoom;
    }

	/** Report pages have no renderer: their size and content come from the report itself. */
	private boolean isReport() {
		return document.getReportPrintable() != null;
	}

	public void correctPageIndex() {
		int pageCount=document.getNumberOfPages();
		if (pageIndex==0) return;
		if (pageIndex>=pageCount) pageIndex=pageCount-1;
	}

   protected MenuManager menuManager;
	public void init() {
		setIconImage(IconManager.getImage("application.icon")); //$NON-NLS-1$
		setExtendedState(getExtendedState()|MAXIMIZED_BOTH);
		setTitle(Messages.getString("PrintPreviewFrame.PrintPreview")); //$NON-NLS-1$
		setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		addWindowListener(new WindowAdapter() {
			public void windowClosing(WindowEvent e) {
				if (pageSetup!=null) pageSetup.saveDialogSettings();
			}
			@Override public void windowClosed(WindowEvent e) {
				document.previewClosed();
			}
		});

		menuManager = MenuManager.getInstance(this);
		JToolBar toolBar = menuManager.getToolBar(MenuManager.PRINT_PREVIEW_TOOL_BAR);
		FlatUiSupport.styleToolBar(toolBar);
		pageStatus.setName("printPreview.pageStatus");
		zoomStatus.setName("printPreview.zoomStatus");
		zoomStatus.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 12));
		toolBar.add(Box.createHorizontalGlue());
		toolBar.add(pageStatus);
		toolBar.add(zoomStatus);
        getContentPane().add(toolBar, BorderLayout.BEFORE_FIRST_LINE);
         actionsMap.setEnabledDocumentMenuActions(true);

         pagePanel=new PagePanel();
         updateSize();
		pageScrollPane=new JScrollPane(pagePanel,ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
		FlatUiSupport.applyViewportSurface(pageScrollPane.getViewport());
		FlatUiSupport.applyPanelSurface(pageScrollPane);
		getContentPane().add(pageScrollPane,BorderLayout.CENTER);
		pageScrollPane.getViewport().addComponentListener(new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) {
				if (fitWidth) updatePanel();
			}
		});

		addFormatPanel();
		FlatUiSupport.applyWorkspaceSurface((JComponent) getContentPane());
	}


   protected MenuActionsMap actionsMap;
	public void addHandlers() {
		actionsMap = new MenuActionsMap(menuManager);
		actionsMap.addHandler(ACTION_PRINTPREVIEW_PRINT, new PrintAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_PDF, new PDFAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_FORMAT, new FormatAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_BACK, new BackAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_FORWARD, new ForwardAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_UP, new UpAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_DOWN, new DownAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_FIRST, new FirstAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_LAST, new LastAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_ZOOMIN, new ZoomInAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_ZOOMOUT, new ZoomOutAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_ZOOMRESET, new ZoomResetAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_LEFT_VIEW, new LeftViewAction());
		actionsMap.addHandler(ACTION_PRINTPREVIEW_RIGHT_VIEW, new RightViewAction());
	}
	public Action getAction(String key) throws MissingListenerException {
		if (actionsMap == null)
			addHandlers();

		return actionsMap.requireAction(key, "PrintPreviewFrame", getClass().getName()); //$NON-NLS-1$
	}
	public String getStringFromAction(Action action) throws MissingListenerException {
		if (actionsMap == null)
			addHandlers();
		return actionsMap.getStringFromAction(action);
	}

	public class PrintAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 7518192435006597180L;

		public void actionPerformed(ActionEvent arg0) {
			if (!isReport() && document.getPrintService() instanceof PDFPrintService){
				Alert.error(Messages.getString("PageSetupDialog.NotValidPrinter"),PrintPreviewFrame.this);
				return;
			}
			document.print();
		}
	}
	public class PDFAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 111883064509001919L;

		public void actionPerformed(ActionEvent arg0) {
			try {
				Class<?> generator=ClassLoaderUtils.forName("com.microproject.ui.export.ImageExport");
				generator.getMethod("export", GraphPageable.class, Component.class).invoke(null, document, PrintPreviewFrame.this);
			} catch (Exception e) {
				logger.log(Level.WARNING, "Failed to export PDF preview", e);
			}
		}
	}
	public class FormatAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 39040672022956959L;

		public void actionPerformed(ActionEvent arg0) {
			toggleFormatPanel();
		}
		protected boolean needsDocument() {return true;} //otherwise allowed won't be checked
		protected boolean allowed(boolean enable){
			return !isReport();
		}
	}

	protected PageSetup pageSetup;
	protected JComponent pageSetupComponent;
	public void toggleFormatPanel(){
		if (pageSetupComponent==null) return;
		boolean visible=!pageSetupComponent.isVisible();
		pageSetupComponent.setVisible(visible);
	}
	public void addFormatPanel(){
		// Report pages are laid out by the report: paper, orientation, margins and scaling would have no effect.
		if (pageSetup==null && !isReport()){
			pageSetup=PageSetup.getInstance(document);
			pageSetupComponent=new JScrollPane(pageSetup.createContentPanel(true)) {
				private static final long serialVersionUID = 1L;

				/** Leaves room for the vertical scroll bar, which must not cover the right end of the settings. */
				@Override public Dimension getPreferredSize() {
					Dimension size=super.getPreferredSize();
					size.width+=getVerticalScrollBar().getPreferredSize().width;
					return size;
				}
			};
			FlatUiSupport.styleDialogComponents(pageSetupComponent);
			FlatUiSupport.applyViewportSurface(((JScrollPane) pageSetupComponent).getViewport());
			getContentPane().add(pageSetupComponent,BorderLayout.EAST);
		}

	}
	public class BackAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1660224565965862098L;

		public void actionPerformed(ActionEvent arg0) {
			previousPage();
		}
	}
	public class ForwardAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = -1546558805151951710L;

		public void actionPerformed(ActionEvent arg0) {
			nextPage();
		}
	}
	public class UpAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = -8084376057581605187L;

		public void actionPerformed(ActionEvent arg0) {
			upperPage();
		}
		protected boolean needsDocument() {return true;} //otherwise allowed won't be checked
		protected boolean allowed(boolean enable){
			return !isReport(); // A report is one column of pages: nothing is above or below.
		}
	}
	public class DownAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = -2729237719860139270L;

		public void actionPerformed(ActionEvent arg0) {
			lowerPage();
		}
		protected boolean needsDocument() {return true;} //otherwise allowed won't be checked
		protected boolean allowed(boolean enable){
			return !isReport(); // A report is one column of pages: nothing is above or below.
		}
	}
	public class FirstAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = -1037255310075880798L;

		public void actionPerformed(ActionEvent arg0) {
			firstPage();
		}
	}
	public class LastAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 6294328307748324703L;

		public void actionPerformed(ActionEvent arg0) {
			lastPage();
		}
	}
	public class ZoomInAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 2313463747134946960L;

		public void actionPerformed(ActionEvent arg0) {
			zoomIn();
		}
	}
	public class ZoomResetAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 3886990790342074220L;

		public void actionPerformed(ActionEvent arg0) {
			zoomReset();
		}
	}
	public class ZoomOutAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 2970671217764475859L;

		public void actionPerformed(ActionEvent arg0) {
			zoomOut();
		}
	}
	public class LeftViewAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 8292956066351271266L;

		public void actionPerformed(ActionEvent arg0) {
			toggleLeftView();
		}
		protected boolean needsDocument() {return true;} //otherwise allowed won't be checked
		protected boolean allowed(boolean enable){
			if (isReport()) return false;
			GraphPageable gp=document;
			return gp.getRenderer().getParams().isSupportLeftAndRightParts();
		}
	}
	public class RightViewAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 7455554173246680553L;

		public void actionPerformed(ActionEvent arg0) {
			toggleRightView();
		}
		protected boolean needsDocument() {return true;} //otherwise allowed won't be checked
		protected boolean allowed(boolean enable){
			if (isReport()) return false;
			GraphPageable gp=document;
			return gp.getRenderer().getParams().isSupportLeftAndRightParts();
		}
	}
	public double getZoom () {
		return zoom;
	}


	public void nextPage () {
		 correctPageIndex();
		if (pageIndex < document.getNumberOfPages() - 1){
			pageIndex++;
			updatePanel();
		}
	}
	public void previousPage () {
		 correctPageIndex();
		if (pageIndex > 0){
			pageIndex--;
			updatePanel();
		}
	}
	public void lowerPage () {
		 correctPageIndex();
		if (pageIndex < document.getNumberOfPages() - document.getColumnCount()){
			pageIndex+=document.getColumnCount();
			updatePanel();
		}
	}
	public void upperPage () {
		 correctPageIndex();
		if (pageIndex >= document.getColumnCount()){
			pageIndex-=document.getColumnCount();
			updatePanel();
		}
	}
	public void firstPage () {
		 correctPageIndex();
		if (pageIndex!=0){
			pageIndex = 0;
			updatePanel();
		}
	}
	public void lastPage () {
		 correctPageIndex();
		if (pageIndex!=document.getNumberOfPages()  - 1){
			pageIndex = document.getNumberOfPages()  - 1;
			updatePanel();
		}
	}
	public void print () {
		document.print ();
	}

	protected void update () {
		document.update();
		updatePanel();
	}
	protected void updatePanel () {
		updateSize();
		pagePanel.repaint();
	}
	protected void updateSize () {
		Dimension d=new Dimension();
		correctPageIndex();
		if (fitWidth) fitPageWidth();
		updateStatus();
		if (isReport()) {
			PageFormat format=document.getPageFormat(pageIndex);
			d.setSize(format.getWidth()*zoom, format.getHeight()*zoom);
			setPageSize(d);
			return;
		}
		ExtendedPageFormat p=document.getPageFormat();
		PageSize size=p.getSize();
		if (p.getOrientation() == PageFormat.PORTRAIT){
			d.setSize(Math.round(size.getX(PageSize.INCH)*PageSize.POINTS_PER_INCH)*zoom,Math.round(size.getY(PageSize.INCH)*PageSize.POINTS_PER_INCH)*zoom);
		}else d.setSize(Math.round(size.getY(PageSize.INCH)*PageSize.POINTS_PER_INCH)*zoom,Math.round(size.getX(PageSize.INCH)*PageSize.POINTS_PER_INCH)*zoom);
		setPageSize(d);
	}

	private void fitPageWidth() {
		if (pageScrollPane==null) return;
		int available=pageScrollPane.getViewport().getWidth()-2*PAPER_EDGE;
		PageFormat format=isReport()?document.getPageFormat(pageIndex):document.getPageFormat();
		if (available>0 && format.getWidth()>0)
			zoom=Math.max(MIN_FIT_ZOOM,Math.min(MAX_FIT_ZOOM,Math.floor(100*available/format.getWidth())/100));
	}

	private void updateStatus() {
		pageStatus.setText(Messages.format("PrintPreviewFrame.PageStatus", String.valueOf(pageIndex+1), //$NON-NLS-1$
			String.valueOf(Math.max(1,document.getNumberOfPages()))));
		zoomStatus.setText(NumberFormat.getPercentInstance().format(zoom));
	}

	private void setPageSize(Dimension page) {
		page.setSize(page.width+2*PAPER_EDGE, page.height+2*PAPER_EDGE);
		pagePanel.setPreferredSize(page);
		pagePanel.revalidate();
	}

	private static final int PAPER_EDGE=1;

	/**
	 * Draws one previewed page: the paper, what print and PDF output put on it, and
	 * a frame around the paper that exists on screen only.
	 */
	static void renderPage(Graphics2D g2, GraphPageable document, int pageIndex, AffineTransform paper,
			double width, double height) {
		AffineTransform screen=g2.getTransform();
		Color color=g2.getColor();
		g2.transform(paper);
		// The page itself is intentionally white: this represents printable
		// paper, not an application surface, and must remain theme-independent.
		g2.setColor(Color.WHITE);
		g2.fill(new Rectangle2D.Double(0.0,0.0,width,height));
		g2.setColor(color);
		try {
			document.printWithDefault(g2, pageIndex);
		} catch (PrinterException e) {
			logger.log(Level.WARNING, "Failed to render print preview page", e);
		}
		g2.setTransform(screen);
		Rectangle bounds=paper.createTransformedShape(new Rectangle2D.Double(0.0,0.0,width,height)).getBounds();
		// Read at paint time so the frame follows a theme change.
		g2.setColor(FlatUiSupport.color("Component.borderColor", Color.GRAY));
		g2.drawRect(bounds.x-PAPER_EDGE, bounds.y-PAPER_EDGE, bounds.width+PAPER_EDGE, bounds.height+PAPER_EDGE);
	}

	protected void zoomIn() {
		fitWidth=false;
		zoom*=1.25;
		updatePanel();
	}
	protected void zoomOut() {
		fitWidth=false;
		zoom/=1.25;
		updatePanel();
	}
	protected void zoomReset() {
		fitWidth=false;
		zoom=1.0;
		updatePanel();
	}

	protected void toggleLeftView(){
		if (!isReport() && document instanceof GraphPageable gp){
			boolean visible=gp.getRenderer().getParams().isLeftPartVisible();
			gp.getRenderer().getParams().setLeftPartVisible(!visible);
			if (visible) gp.getRenderer().getParams().setRightPartVisible(true);
			pageIndex=0;
			updateButtons();
			update();
		}
	}
	protected void toggleRightView(){
		if (!isReport() && document instanceof GraphPageable gp){
			boolean visible=gp.getRenderer().getParams().isRightPartVisible();
			gp.getRenderer().getParams().setRightPartVisible(!visible);
			if (visible) gp.getRenderer().getParams().setLeftPartVisible(true);
			pageIndex=0;
			updateButtons();
			update();
		}
	}

	protected void updateButtons(){
		if (!isReport() && document instanceof GraphPageable gp){

			boolean visible=gp.getRenderer().getParams().isLeftPartVisible();
			List<?> buttons = menuManager.getToolBarFactory().getButtonsFromId("PrintPreviewLeftView");
			if (buttons!=null&&buttons.size()==1){
				JButton b=(JButton)buttons.get(0);
				b.setIcon(IconManager.getIcon(visible?"print.leftView":"print.leftViewHidden"));
			}
			menuManager.setActionSelected(ACTION_PRINTPREVIEW_LEFT_VIEW,visible);

			visible=gp.getRenderer().getParams().isRightPartVisible();
			buttons = menuManager.getToolBarFactory().getButtonsFromId("PrintPreviewRightView");
			if (buttons!=null&&buttons.size()==1){
				JButton b=(JButton)buttons.get(0);
				b.setIcon(IconManager.getIcon(visible?"print.rightView":"print.rightViewHidden"));
			}
			menuManager.setActionSelected(ACTION_PRINTPREVIEW_RIGHT_VIEW,visible);
		}
	}







public PagePanel getPagePanel() {
	return pagePanel;
}
	public class PagePanel extends JPanel implements MouseListener,MouseMotionListener{
		protected AffineTransform transform=null;
		protected double w,h;

		public PagePanel(){
			super();
			document.update();
			addMouseListener(this);
			addMouseMotionListener(this);
		}

		public AffineTransform updateTransform(){
			Dimension size = getSize ();
			double pw=size.getWidth();
			double ph=size.getHeight();
			double zX=getZoomX();
			double zY=getZoomY();
			correctPageIndex();
			PageFormat pageFormat=isReport()?document.getPageFormat(pageIndex):document.getPageFormat();
			w=pageFormat.getWidth();
			h=pageFormat.getHeight();
			double w_=w*zX;
			double h_=h*zY;
			// Never closer than the 1px paper edge to the panel's own edge.
			double dw=Math.max(PAPER_EDGE,(pw-w_)/2);
			double dh=Math.max(PAPER_EDGE,(ph-h_)/2);
			transform=new AffineTransform(zX,0.0,0.0,zY,dw,dh);
			return transform;
		}

		public void paint (Graphics g) {

			super.paint (g);

			setBackground(ThemeColor.of(FlatUiSupport::panelBackground));

			Dimension size = getSize ();
			double pw=size.getWidth();
			double ph=size.getHeight();



			BufferedImage doubleBuffer = new BufferedImage (size.width, size.height, BufferedImage.TYPE_INT_RGB);
			Graphics2D g2 = (Graphics2D) doubleBuffer.getGraphics ();

			g2.setColor(FlatUiSupport.panelBackground());
			g2.fill(new Rectangle2D.Double(0.0,0.0, pw,ph));

			updateTransform();
			renderPage(g2, document, pageIndex, transform, w, h);

			if (doubleBuffer != null)
				g.drawImage (doubleBuffer, 0, 0, this);
		}

		private double fx,fy;
		public void mousePressed(MouseEvent e) {
	    	Rectangle visibleRect=getVisibleRect();
			fx=e.getX()-visibleRect.getX();
			fy=e.getY()-visibleRect.getY();
	    }
		public void mouseClicked(MouseEvent e) {}
		public void mouseReleased(MouseEvent e) {}
		public void mouseEntered(MouseEvent e) {}
		public void mouseExited(MouseEvent e) {}


		public void mouseDragged(MouseEvent e){
			Rectangle visibleRect=getVisibleRect();
			double x=e.getX()-visibleRect.getX();
			double y=e.getY()-visibleRect.getY();
			double ox=visibleRect.getX()-x+fx;
			double oy=visibleRect.getY()-y+fy;
			fx=x;
			fy=y;
			Dimension size=getSize();
			if (ox<0.0) ox=0.0;
			else if (ox+visibleRect.getWidth()>size.getWidth()) ox=size.getWidth()-visibleRect.getWidth();
			if (oy<0.0) oy=0.0;
			else if (oy+visibleRect.getHeight()>size.getHeight()) oy=size.getHeight()-visibleRect.getHeight();
			visibleRect.setFrame(ox,oy,visibleRect.getWidth(),visibleRect.getHeight());
			scrollRectToVisible(visibleRect);

		}
	    private Point point=new Point();
	    private Cursor defaultCursor=null;
	    public void mouseMoved(MouseEvent e){
	    	if (transform==null) return;
	    	try {
				transform.inverseTransform(e.getPoint(),point);
				if (point.getX()>=0.0&&point.getX()<=w&&point.getY()>=0.0&&point.getY()<=h){
					if (defaultCursor==null){
						defaultCursor=getCursor();
						setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
					}
				}else{
					if (defaultCursor!=null){
						setCursor(defaultCursor);
						defaultCursor=null;
					}
				}
			} catch (NoninvertibleTransformException e1) {
				if (defaultCursor != null) {
					setCursor(defaultCursor);
					defaultCursor = null;
				}
			}
	    }
	}
}




















