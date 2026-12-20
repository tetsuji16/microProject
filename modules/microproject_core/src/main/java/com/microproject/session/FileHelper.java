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
package com.microproject.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class FileHelper {
	public static final String POD_FILE_EXTENSION = "pod";
	public static final String MPO_FILE_EXTENSION = "mpo";
	public static final String DEFAULT_FILE_EXTENSION = MPO_FILE_EXTENSION;
	public static final int POD_FILE_TYPE=1;
	public static final int MPO_FILE_TYPE=2;
	public static final int MSP_FILE_TYPE=101;
	private static final List<String> INTERCHANGE_OPEN_EXTENSIONS = List.of("xml", "xlsx", "planner", "mpp", "mpx");
	private static final List<String> PROJECT_OPEN_EXTENSIONS = projectOpenFormats();

	private static List<String> projectOpenFormats() {
		List<String> extensions = new ArrayList<>(List.of(MPO_FILE_EXTENSION, POD_FILE_EXTENSION));
		extensions.addAll(INTERCHANGE_OPEN_EXTENSIONS);
		return List.copyOf(extensions);
	}

	/** Extensions advertised by the ordinary desktop Open chooser and accepted by the local loader. */
	public static List<String> projectOpenExtensions() {
		return PROJECT_OPEN_EXTENSIONS;
	}


	/** Identity observed inside the actual native archive transaction. */
	public record NativeArchiveStamp(Path path, Object fileKey, FileTime modified, long size) {
		public static NativeArchiveStamp read(Path path) {
			try {
				BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
				return attrs.isRegularFile()
					? new NativeArchiveStamp(path, attrs.fileKey(), attrs.lastModifiedTime(), attrs.size()) : null;
			} catch (IOException | SecurityException unavailable) {
				return null;
			}
		}
		public boolean isCurrent() { return equals(read(path)); }
	}

	private static boolean hasExtension(String fileName, String extension) {
		if (fileName == null || extension == null) {
			return false;
		}
		String normalized = fileName.toLowerCase(Locale.ROOT);
		String suffix = "." + extension.toLowerCase(Locale.ROOT);
		return normalized.endsWith(suffix);
	}

	/**
	 * Returns whether the name identifies the legacy native POD format.
	 *
	 * <p>The format is POD; it is not tied to the product name.  Keep this
	 * distinction because {@link #isNativeFile(String)} also accepts MPO.</p>
	 */
	public static boolean isPodFile(String fileName) {
		return hasExtension(fileName, POD_FILE_EXTENSION);
	}

	/**
	 * Returns whether the name identifies the open mpo container format.
	 */
	public static boolean isMpoFile(String fileName) {
		return hasExtension(fileName, MPO_FILE_EXTENSION);
	}

	public static boolean isNativeFile(String fileName) {
		return isPodFile(fileName) || isMpoFile(fileName);
	}

	public static boolean isMicrosoftProjectFile(String fileName) {
		return INTERCHANGE_OPEN_EXTENSIONS.stream().anyMatch(extension -> hasExtension(fileName, extension));
	}

    public static boolean isFileNameAllowed(String fileName,boolean save) {
    	if (save) {
			return isMpoFile(fileName) || hasExtension(fileName, "xml") || hasExtension(fileName, "xlsx") || hasExtension(fileName, "mpp");
		}
		return PROJECT_OPEN_EXTENSIONS.stream().anyMatch(extension -> hasExtension(fileName, extension));
	}

	/** Returns whether saving to this file name is a data export that must not rename the document. */
	public static boolean isExportOnlyFile(String fileName) {
		return fileName != null && (hasExtension(fileName, "xlsx") || hasExtension(fileName, "mpp"));
	}

	/** Returns whether an existing local path cannot be used for an ordinary save. */
	public static boolean requiresSaveAs(String fileName) {
		// An Excel workbook holds table data only, so it is an export target and
		// never the document's own file.
		return fileName != null && (!isFileNameAllowed(fileName, true) || isExportOnlyFile(fileName));
	}

	/**
	 * Returns the native target suggested by Save As for an external or legacy source.
	 * The flag remains for source compatibility with existing callers; POD is a
	 * frozen import format and therefore always migrates to MPO for Save As.
	 */
	public static String defaultNativeSaveAsFileName(String fileName, boolean migrateLegacyPod) {
		if (fileName == null) return null;
		if (isMpoFile(fileName)) return fileName;
		if (isPodFile(fileName) || isMicrosoftProjectFile(fileName) || hasExtension(fileName, "xlsx"))
			return changeFileExtension(fileName, MPO_FILE_TYPE);
		return fileName;
	}

    /**
     * Returns the index of the dot that starts the extension of the last path element,
     * or -1 when that element has none. Dots in folder names and a leading dot
     * (as in {@code .hidden}) do not count.
     */
    public static int extensionSeparatorIndex(String fileName) {
		if (fileName == null) return -1;
		int nameStart = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1;
		int i = fileName.lastIndexOf('.');
		return i > nameStart ? i : -1;
    }
    public static String getFileExtension(String fileName) {
		if (fileName == null) return null;
        int i=extensionSeparatorIndex(fileName);
		if (i>0&&i<fileName.length()-1) return fileName.substring(i+1).toLowerCase(Locale.ROOT);
        return null;
    }
    /** Returns the lower-case extension, or {@code defaultExtension} when the name has none (or ends in a dot). */
    public static String getFileExtension(String fileName, String defaultExtension) {
		String extension = getFileExtension(fileName);
		return extension == null ? defaultExtension : extension;
    }
    public static String changeFileExtension(String fileName,int fileType) {
    	return changeFileExtension(fileName, getFileExtension(fileType));
    }
    public static String changeFileExtension(String fileName,String extension) {
    	if( fileName==null) return null;
        int i=extensionSeparatorIndex(fileName);
        if (i<=0) return fileName+"."+extension;
        else return fileName.substring(0,i)+"."+extension;
    }

    public static String getFileExtension(int fileType){
    	switch (fileType) {
		case FileHelper.POD_FILE_TYPE: return POD_FILE_EXTENSION;
		case FileHelper.MPO_FILE_TYPE: return MPO_FILE_EXTENSION;
		case FileHelper.MSP_FILE_TYPE: return "xml";
		default:
			return DEFAULT_FILE_EXTENSION;
		}
    }

    public static int getFileType(String fileName){
    	if (fileName==null) return 0;
		if (isPodFile(fileName))
			return POD_FILE_TYPE;
		if (isMpoFile(fileName))
			return MPO_FILE_TYPE;
    	if (isMicrosoftProjectFile(fileName))
    			return MSP_FILE_TYPE;
    	return 0;
    }
    
}
