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
package com.microproject.ui.dialog;

import javax.swing.table.JTableHeader;
import java.awt.event.MouseEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileFilter;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.Map;
import java.util.function.Function;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.ListCellRenderer;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileSystemView;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyleContext;
import javax.swing.text.rtf.RTFEditorKit;

import com.formdev.flatlaf.util.SystemFileChooser;
import org.apache.commons.lang3.StringEscapeUtils;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.configuration.Settings;
import com.microproject.ui.menu.MenuManager;
import com.microproject.preference.ConfigurationFile;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;

@SuppressWarnings("deprecation")
public final class LocaleDialog extends AbstractDialog {
	private static final Logger logger = Logger.getLogger(LocaleDialog.class.getName());
	private static final long serialVersionUID = 1L;
	JComboBox<String> languageCombo;
	JComboBox<String> countryCombo;
	private String initialLocaleSelection;
	JCheckBox externalCheckbox=new JCheckBox(Messages.getString("Text.ExternalLocaleUse"));
	JTextField directoryField=new JTextField();
	{
		// File paths read left to right in every language.
		com.microproject.ui.util.LocaleOrientation.keepLeftToRight(directoryField);
	}
	JButton directorySetButton=new JButton(Messages.getString("Text.ExternalLocaleDirectorySet"));
	JButton directoryUpdateButton=new JButton(Messages.getString("Text.ExternalLocaleDirectoryUpdate"));
	JButton directoryExportButton=new JButton(Messages.getString("Text.ExternalLocaleDirectoryExport"));
	JTextPane messageArea;
	JTable externalList;
	AbstractTableModel externalListModel;
	private static final String[] EXTERNAL_LIST_COLUMN_KEYS = { "LocaleDialog.ColumnCode", "LocaleDialog.ColumnClient", "LocaleDialog.ColumnMenu" };
	/** The file behind each column, shown as the tip of its heading. */
	private static final String[] EXTERNAL_LIST_COLUMN_FILES = { null, "client.properties", "menu.properties" };
	
	ArrayList<LanguageProperties> files=new ArrayList<>();
	
	public enum FileStatus {
		OK("LocaleDialog.FileStatusOk"),
		MISSING("LocaleDialog.FileStatusMissing"),
		ERROR("LocaleDialog.FileStatusFormatError");

		private final String key;

		FileStatus(String key) {
			this.key = key;
		}

		@Override
		public String toString() {
			return Messages.getString(key);
		}
	}

	// Keep stable codes in the model even when two translated labels are identical.
	static JComboBox<String> codeCombo(Function<String, String> label) {
		JComboBox<String> combo = new JComboBox<>();
		ListCellRenderer<? super String> renderer = combo.getRenderer();
		combo.setRenderer((list, code, index, selected, focus) ->
			renderer.getListCellRendererComponent(list, code == null ? "" : label.apply(code), index, selected, focus));
		return combo;
	}

	static String countryLabel(String code) {
		return code.isEmpty() ? "" : Locale.of("", code).getDisplayCountry();
	}

	static String languageLabel(String code) {
		if (ConfigurationFile.SYSTEM_DEFAULT_LOCALE.equals(code))
			return Messages.getString("Text.DefaultLocale");
		// Both the legacy kh bundle and the ISO km bundle contain Khmer.
		Locale language = Locale.forLanguageTag("kh".equals(code) ? "km" : code.replace('_', '-'));
		String name = language.getDisplayName(language);
		return name.isBlank() || name.equalsIgnoreCase(code) ? code : name + " (" + code + ")";
	}

	class LanguageProperties implements Comparable<String>{
		String code;
		File client;
		FileStatus clientStatus;
		File menu;
		FileStatus menuStatus;

		
		/**
		 * @param code
		 * @param client
		 * @param clientStatus
		 * @param menu
		 * @param menuStatus
		 */
		public LanguageProperties(String code, File client, FileStatus clientStatus, File menu, FileStatus menuStatus) {
			super();
			this.code = code;
			this.client = client;
			this.clientStatus = clientStatus;
			this.menu = menu;
			this.menuStatus = menuStatus;
		}
		
		public String getCode() {
			return code;
		}
		public void setCode(String code) {
			this.code = code;
		}
		public File getClient() {
			return client;
		}
		public void setClient(File client) {
			this.client = client;
		}
		public File getMenu() {
			return menu;
		}
		public void setMenu(File menu) {
			this.menu = menu;
		}
	
		public FileStatus getClientStatus() {
			return clientStatus;
		}
		public void setClientStatus(FileStatus clientStatus) {
			this.clientStatus = clientStatus;
		}
		public FileStatus getMenuStatus() {
			return menuStatus;
		}
		public void setMenuStatus(FileStatus menuStatus) {
			this.menuStatus = menuStatus;
		}
		@Override
		public int compareTo(String o) {
			return code.compareTo(o);
		}	
		
	}
	
	
	private final String[] languages = Settings.LANGUAGES.split(";", -1);


	protected boolean bind(boolean get) {
		Preferences pref=Preferences.userNodeForPackage(ConfigurationFile.class);
		if (get) {
			updateLocales(true);
			initialLocaleSelection = selectedLocaleChoice();
			syncCountryChoice();
			boolean custom=pref.getBoolean("useExternalLocales",false);
			externalCheckbox.setSelected(custom);
			syncExternalControls();
			
			directoryField.setText(pref.get("externalLocalesDirectory",""));
		} else {
			String choice = selectedLocaleChoice();
			String saved = pref.get("locale", null);
			// A format-only Apply must not replace an inherited or more specific
			// stored locale. Repair a previously written default-country key on Apply.
			boolean legacySystemDefault = saved != null && ConfigurationFile.SYSTEM_DEFAULT_LOCALE.equals(choice)
				&& !choice.equals(saved) && choice.equals(ConfigurationFile.canonicalLocaleChoice(saved));
			if (!choice.equals(initialLocaleSelection) || legacySystemDefault) pref.put("locale", choice);
			pref.putBoolean("useExternalLocales", externalCheckbox.isSelected());
			pref.put("externalLocalesDirectory", directoryField.getText());
		}
		return true;
	}
	
	private void syncExternalControls() {
		boolean enabled = externalCheckbox.isSelected();
		directoryField.setEnabled(enabled);
		directorySetButton.setEnabled(enabled);
		directoryUpdateButton.setEnabled(enabled);
		directoryExportButton.setEnabled(enabled);
	}

	private String selectedLanguageChoice() {
		String selected = (String) languageCombo.getSelectedItem();
		return ConfigurationFile.canonicalLocaleChoice(selected);
	}

	private String selectedLocaleChoice() {
		return localeChoice(selectedLanguageChoice(), (String) countryCombo.getSelectedItem());
	}

	// Imported bundles may already include a country and a variant, e.g. pt_BR or en_US_POSIX.
	private static boolean acceptsCountry(String language) {
		return !ConfigurationFile.SYSTEM_DEFAULT_LOCALE.equals(language)
			&& !language.contains("_") && !language.contains("-");
	}

	static String localeChoice(String language, String country) {
		return acceptsCountry(language) && country != null && !country.isEmpty()
			? language + "_" + country : language;
	}

	private void syncCountryChoice() {
		countryCombo.setEnabled(acceptsCountry(selectedLanguageChoice()));
	}

	public void updateLocales(boolean init) {
		String selected = selectedLanguageChoice();
		if (init) {
			String[] codes = ConfigurationFile.getLocaleCodes(ConfigurationFile.getLocaleChoice());
			selected = ConfigurationFile.canonicalLocaleChoice(codes[0]);
			String country = codes[1] == null ? "" : codes[1];
			TreeSet<String> countries = new TreeSet<>(Arrays.asList(Locale.getISOCountries()));
			countries.add("");
			countries.add(country);
			countryCombo.removeAllItems();
			countries.forEach(countryCombo::addItem);
			countryCombo.setSelectedItem(country);
		}

		TreeSet<String> choices = new TreeSet<>(Arrays.asList(languages));
		for (LanguageProperties file : files) {
			if (file.getClientStatus() == FileStatus.OK || file.getMenuStatus() == FileStatus.OK)
				choices.add(file.code);
		}
		choices.add(selected);
		choices.remove("");
		languageCombo.removeAllItems();
		if (choices.remove(ConfigurationFile.SYSTEM_DEFAULT_LOCALE))
			languageCombo.addItem(ConfigurationFile.SYSTEM_DEFAULT_LOCALE);
		choices.forEach(languageCombo::addItem);
		languageCombo.setSelectedItem(selected);
	}

	public static LocaleDialog getInstance(GraphicManager graphicManager) {
		LocaleDialog dialog = new LocaleDialog(graphicManager.getFrame());
		dialog.setTitle(Messages.getString("Text.LocaleDialog"));
		dialog.addDocHelp("Locale_Dialog");
		return dialog;
	}

	/** Creates the existing locale controls for inclusion in Preferences. */
	public static LocaleDialog createPreferencesSection(Frame owner) {
		LocaleDialog dialog = new LocaleDialog(owner);
		dialog.addDocHelp("Locale_Dialog");
		return dialog;
	}

	public JComponent createPreferencesContent() {
		JPanel content = new JPanel(new BorderLayout());
		content.add(createContentPanel(), BorderLayout.CENTER);
		JPanel helpPanel = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING));
		helpPanel.add(getHelpButton());
		content.add(helpPanel, BorderLayout.SOUTH);
		return content;
	}

	/** Whether {@link #savePreferencesContent()} would change the display language, and so rebuild the screens. */
	boolean changesLocale() {
		return !selectedLocaleChoice().equals(initialLocaleSelection);
	}

	public boolean savePreferencesContent() {
		return bind(false);
	}

	private LocaleDialog(Frame owner) {
		super(owner, "", true);
		languageCombo = codeCombo(LocaleDialog::languageLabel);
		countryCombo = codeCombo(LocaleDialog::countryLabel);
		
		messageArea=new JTextPane();
		messageArea.setBackground(null);

		
		externalList = new JTable() {
			private static final long serialVersionUID = 1L;
			@Override protected JTableHeader createDefaultTableHeader() {
				return new JTableHeader(columnModel) {
					private static final long serialVersionUID = 1L;
					@Override public String getToolTipText(MouseEvent event) {
						int column = columnAtPoint(event.getPoint());
						return column < 0 ? null : EXTERNAL_LIST_COLUMN_FILES[columnModel.getColumn(column).getModelIndex()];
					}
				};
			}
		};
	}

	
	protected void displayMessage(String message) {
		displayMessage(message, FlatUiSupport.errorForeground());
	}

	private void displayMessage(String message, Color foreground) {
        StyleContext sc = StyleContext.getDefaultStyleContext();
        AttributeSet attr = sc.addAttribute(SimpleAttributeSet.EMPTY, StyleConstants.Foreground, foreground);
        attr = sc.addAttribute(attr, StyleConstants.Alignment, StyleConstants.ALIGN_JUSTIFIED);
        attr = sc.addAttribute(attr, StyleConstants.Italic, true);


        messageArea.setCaretPosition(0);
        messageArea.selectAll();
        messageArea.setCharacterAttributes(attr, false);
        messageArea.replaceSelection(message);
	}
	protected void displayChangeMessage() {
		displayMessage(Messages.getString("Message.localeChange"), FlatUiSupport.infoForeground());
	}

	protected void initControls() {
		bind(true);
        languageCombo.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				syncCountryChoice();
				displayChangeMessage();
			}
		});
        countryCombo.addActionListener(new ActionListener() {			
			@Override
			public void actionPerformed(ActionEvent e) {
				displayChangeMessage();
			}
		});
		externalCheckbox.addActionListener(event -> {
			syncExternalControls();
			displayChangeMessage();
		});
        directoryField.getDocument().addDocumentListener(new DocumentListener() {
			
			@Override
			public void removeUpdate(DocumentEvent e) {
				displayChangeMessage();
			}
			
			@Override
			public void insertUpdate(DocumentEvent e) {
				displayChangeMessage();
			}
			
			@Override
			public void changedUpdate(DocumentEvent e) {
				displayChangeMessage();
			}
		});
        
        directorySetButton.addActionListener(new ActionListener() {		
			@Override
			public void actionPerformed(ActionEvent e) {
				
				String spath=directoryField.getText();
				File path;
				if (spath==null || spath.isEmpty())
					path=FileSystemView.getFileSystemView().getHomeDirectory();
				else {
					path=new File(spath);
					if (!path.isDirectory())
						path=FileSystemView.getFileSystemView().getHomeDirectory();
				}
				SystemFileChooser fileChooser = com.microproject.ui.util.NativeFileDialogs.create(path);
				fileChooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
		        if (fileChooser.showOpenDialog(LocaleDialog.this) == SystemFileChooser.APPROVE_OPTION) {
		        	displayChangeMessage();
		            File selectedFile = fileChooser.getSelectedFile();
		            directoryField.setText(selectedFile.getPath());
		            refreshFiles();
		        }
		        
			}
		});
        
        directoryUpdateButton.addActionListener(new ActionListener() {		
			@Override
			public void actionPerformed(ActionEvent e) {
		        	displayChangeMessage();
		        	refreshFiles();
			}
		});
        
        directoryExportButton.addActionListener(new ActionListener() {		
 			@Override
 			public void actionPerformed(ActionEvent e) {
 		        	displayChangeMessage();
 		        	refreshExportFiles();
 			}
 		});
        
        externalListModel=new AbstractTableModel() {
			@Override
        	public String getColumnName(int col) {
				return Messages.getString(EXTERNAL_LIST_COLUMN_KEYS[col]);
        	}
        	
			@Override
			public Object getValueAt(int row, int col) {
				if (row<0 || 
						col<0 ||
						row>=getRowCount() ||
						col>=getColumnCount())
					return null;
				LanguageProperties prop=files.get(row);
				if (col==0)
					return prop.getCode();
				else if (col==1)
					return prop.getClientStatus();
				else return prop.getMenuStatus();
			}
			
			@Override
			public int getRowCount() {
				return files.size();
			}
			
			@Override
			public int getColumnCount() {
				return 3;
			}
		};
        externalList.setModel(externalListModel);
        externalList.setEnabled(false);
	}
	
	/** Copies the bundled resource to {@code target}; throws if the resource is missing or the copy fails. */
	static void copyResource(InputStream in, File target) throws IOException {
		if (in == null)
			throw new FileNotFoundException();
		byte[] bytes = in.readAllBytes();
		Files.write(target.toPath(), bytes);
	}

	private void reportExportFailure(String file, IOException e) {
		logger.log(Level.WARNING, "Failed to export locale resource " + file, e);
		displayMessage(Messages.getString("Message.badLocaleDirectory"));
	}

	/** @return true when the resource was written; failures are logged and shown in the dialog. */
	public boolean exportResourceFile(Class<?> sibling, String file) {
		File generatedDir=ConfigurationFile.getGeneratedDirectory(directoryField.getText());
		if (generatedDir==null)
			return false;

		try (InputStream in = sibling.getResourceAsStream(file+".properties")) {
			copyResource(in, new File(generatedDir,file+".properties"));
			return true;
		} catch (IOException e) {
			reportExportFailure(file, e);
			return false;
		}
	}
	/** @return true when the resource was written; failures are logged and shown in the dialog. */
	public boolean exportResourceFileUTF8(Class<?> sibling, String file) {
		File generatedDir=ConfigurationFile.getExportDirectory(directoryField.getText());
		if (generatedDir==null)
			return false;

		try (InputStream in = sibling.getResourceAsStream(file+".properties")) {
			if (in == null)
				throw new FileNotFoundException();

			String text=getFileContent(in, "ISO-8859-1",true);
			File target = new File(generatedDir,file+".txt");
			try (FileWriter out = new FileWriter(target)) {
				out.write(text);
			}
			return true;
		} catch (IOException e) {
			reportExportFailure(file, e);
			return false;
		}
	}
	
	public void refreshFiles() {
		files.clear();
		
		File directory=new File(directoryField.getText());
		if (!directory.isDirectory()) {
			displayMessage(Messages.getString("Message.badLocaleDirectory"));
			if (externalListModel!=null)
				externalListModel.fireTableDataChanged();
			return;
		}
		
		File generated=new File(directory, "import");
		if (generated.exists()) {
			if (!generated.isDirectory()) {
				displayMessage(Messages.getString("Message.badLocaleDirectory"));
				if (externalListModel!=null)
					externalListModel.fireTableDataChanged();
				return;				
			}
		}else {
			if (!generated.mkdir()) {
				displayMessage(Messages.getString("Message.badLocaleDirectory"));
				if (externalListModel!=null)
					externalListModel.fireTableDataChanged();
				return;								
			}
		}


		final Pattern clientPattern = Pattern.compile("client_([^_]{2,3}(_[^_]{2,3})?(_[^_]{2,3})?)(\\.(properties|txt|rtf))$");
		final Pattern menuPattern = Pattern.compile(    "menu_([^_]{2,3}(_[^_]{2,3})?(_[^_]{2,3})?)(\\.(properties|txt|rtf))$");
		
		
		File[] clientFiles=directory.listFiles(new FileFilter() {			
			@Override
			public boolean accept(File f) {
				if (f.isFile() &&
						clientPattern.matcher(f.getName()).matches())
					return true;
				return false;
			}
		});
		File[] menuFiles=directory.listFiles(new FileFilter() {			
			@Override
			public boolean accept(File f) {
				if (f.isFile() &&
						menuPattern.matcher(f.getName()).matches())
					return true;
				return false;
			}
		});
		
		
		exportResourceFile(Messages.class,"client");
		
		Map<String, LanguageProperties> fileMap=new TreeMap<>();
		collectImportedFiles(fileMap, clientFiles, clientPattern, "client", generated, true);
		
		exportResourceFile(MenuManager.class,"menu");
		
		collectImportedFiles(fileMap, menuFiles, menuPattern, "menu", generated, false);
		
		files.addAll(fileMap.values());
		
		updateLocales(false);
		
		externalListModel.fireTableDataChanged();
	
			
	}

	
	/** Converts each listed client_/menu_ file and records it under its language code. */
	private void collectImportedFiles(Map<String, LanguageProperties> fileMap, File[] listed, Pattern pattern,
			String prefix, File generated, boolean client) {
		for (File file:listed) {
			Matcher m = pattern.matcher(file.getName());
			if(!m.matches())
				continue;
			String code=m.group(1);
			String extension=m.group(5);
			if (extension==null)
				continue;
			File generatedFile=convertToPropertyFile(file,new File(generated,prefix+"_"+code+".properties"),extension);
			if (generatedFile==null)
				continue;
			LanguageProperties p=fileMap.get(code);
			if (p==null)
				fileMap.put(code, client
					? new LanguageProperties(code, file, FileStatus.OK, null, FileStatus.MISSING)
					: new LanguageProperties(code, null, FileStatus.MISSING, file, FileStatus.OK));
			else if (client) {
				p.setClient(file);
				p.setClientStatus(FileStatus.OK);
			} else {
				p.setMenu(file);
				p.setMenuStatus(FileStatus.OK);
			}
		}
	}

	public void refreshExportFiles() {
		File directory=new File(directoryField.getText());
		if (!directory.isDirectory()) {
			displayMessage(Messages.getString("Message.badLocaleDirectory"));
			if (externalListModel!=null)
				externalListModel.fireTableDataChanged();
			return;
		}
		
		File export=new File(directory, "export");
		if (export.exists()) {
			if (!export.isDirectory()) {
				displayMessage(Messages.getString("Message.badLocaleDirectory"));
				if (externalListModel!=null)
					externalListModel.fireTableDataChanged();
				return;				
			}
		}else {
			if (!export.mkdir()) {
				displayMessage(Messages.getString("Message.badLocaleDirectory"));
				if (externalListModel!=null)
					externalListModel.fireTableDataChanged();
				return;								
			}
		}
		exportResourceFileUTF8(Messages.class,"client");
		exportResourceFileUTF8(MenuManager.class,"menu");
		for (String locale:languages) {
			if ("default".equals(locale))
				continue;
			exportResourceFileUTF8(Messages.class,"client_"+locale);
			exportResourceFileUTF8(MenuManager.class,"menu_"+locale);
		}
	}

	public static String getFileContent(InputStream in,String encoding ,boolean unescape) throws IOException {
		BufferedReader br =new BufferedReader( new InputStreamReader(in, encoding ));
		StringBuilder sb = new StringBuilder();
		String line;
		while(( line = br.readLine()) != null ) {
			sb.append( unescape?unescape(line):line );
			sb.append( '\n' );
		}
		return sb.toString();
	}

	
	public static String escapeProperties(String text) {
	    CharsetEncoder targetEncoder = Charset.forName("ISO-8859-1").newEncoder();
	    final StringBuilder result = new StringBuilder();
	    for (Character character : text.toCharArray()) {
	        if (targetEncoder.canEncode(character)) {
	            result.append(character);
	        } else {
	            result.append("\\u");
	            result.append(Integer.toHexString(0x10000 | character).substring(1).toUpperCase(Locale.ROOT));
	        }
	    }
	    return result.toString();
	 }
	
	public static String unescape(String text) {
		text = StringEscapeUtils.unescapeJava(text);
		return text;
	 }
	
	public File convertToPropertyFile(File file, File newFile, String type) {
		try (FileInputStream in = new FileInputStream(file)) {
			String text=null;
			
			if ("rtf".equals(type)) {
				try {
					RTFEditorKit kit = new RTFEditorKit();
					DefaultStyledDocument doc = new DefaultStyledDocument();
					kit.read(in, doc, 0);
					text = doc.getText(0, doc.getLength());
					text=escapeProperties(text);
				} catch (BadLocationException e) {
					logger.log(Level.WARNING, "Failed to read RTF locale file", e);
				}
			} else if ("txt".equals(type)) {
				text=getFileContent(in, "UTF-8",false);
				text=escapeProperties(text);
			} else {
				text=getFileContent(in, "ISO-8859-1", false);
			}
			if (text==null)
				return null;
			
			byte[] outputData = text.getBytes();
			
			
			try (FileOutputStream out = new FileOutputStream(newFile)) {
				out.write(outputData);
			}
			
			return newFile;
		} catch (FileNotFoundException e) {
			logger.log(Level.WARNING, "Locale property file not found", e);
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed to convert locale property file", e);
		}
		return null;
	}
	
	



	public JComponent createContentPanel() {
		initControls();
		FormLayout dLayout = new FormLayout("default, 3dlu, fill:80dlu:grow, 3dlu, default", "p"); 
		DefaultFormBuilder dbuilder = new DefaultFormBuilder(dLayout);
		dbuilder.setDefaultDialogBorder();
		dbuilder.append(Messages.getString("Text.ExternalLocaleDirectory"));
		dbuilder.append(directoryField);
		dbuilder.append(directorySetButton);
		JComponent directoryPanel=dbuilder.getPanel();

		FormLayout layout = new FormLayout("default, 3dlu, default, 3dlu, default, 3dlu, fill:80dlu:grow", 
				"p, 3dlu, p, 3dlu, p, 3dlu, p, 3dlu, p, 3dlu, p, 3dlu, 100dlu, 20dlu, p");

		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.append(Messages.getString("Text.Language"));
		builder.append(languageCombo);
		builder.nextLine(2);
		builder.append(Messages.getString("Text.Country"));
		builder.append(countryCombo);
		builder.nextLine(2);
		builder.addSeparator(Messages.getString("Text.ExternalLocale")); 
		builder.nextLine();

		builder.add(externalCheckbox,cc.xyw(builder.getColumn(), builder
				.getRow(), 7)); 
		builder.nextLine(2);
		builder.add(directoryPanel,cc.xyw(builder.getColumn(), builder
				.getRow(), 7));
		builder.nextLine(2);
		builder.append(Messages.getString("Text.Locales"));
		builder.append(directoryUpdateButton);
		builder.append(directoryExportButton);
		builder.nextLine(2);
		builder.add(new JScrollPane(externalList),cc.xyw(builder.getColumn(), builder
				.getRow(), 7));
		builder.nextLine(2);
		builder.add(messageArea,cc.xyw(builder.getColumn(), builder
				.getRow(), 7)); 
		return builder.getPanel();
	}
}
