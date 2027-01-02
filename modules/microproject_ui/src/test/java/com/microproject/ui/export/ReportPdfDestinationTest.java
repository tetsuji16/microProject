/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import com.microproject.field.Field;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.ui.print.GraphPageable;

class ReportPdfDestinationTest {
    @TempDir Path directory;

    @Test void posixReadOnlyTargetIsNotReplacedAndWritableTargetKeepsModeOwnerAndGroup() throws Exception {
        assumeTrue(Files.getFileStore(directory).supportsFileAttributeView("posix"));
        Path ro=directory.resolve("read-only.pdf"), rw=directory.resolve("writable.pdf");
        Files.writeString(ro,"original read-only"); Files.writeString(rw,"original writable");
        var readOnly=PosixFilePermissions.fromString("r--r--r--");
        var writable=PosixFilePermissions.fromString("rw-r--r--");
        Files.setPosixFilePermissions(ro,readOnly);Files.setPosixFilePermissions(rw,writable);
        var owner=Files.getOwner(rw); var group=Files.readAttributes(rw,java.nio.file.attribute.PosixFileAttributes.class).group();
        assertThrows(java.io.IOException.class,()->write(ro,"supported",ignored->{}));
        assertEquals("original read-only",Files.readString(ro));
        assertEquals(readOnly,Files.getPosixFilePermissions(ro));
        write(rw,"supported",ignored->{});
        assertTrue(extract(rw).contains("supported"));
        assertEquals(writable,Files.getPosixFilePermissions(rw));
        assertEquals(owner,Files.getOwner(rw));
        assertEquals(group,Files.readAttributes(rw,java.nio.file.attribute.PosixFileAttributes.class).group());
        assertNoTemporary();
    }

    @Test void dosReadOnlyTargetAndWritableTargetAttributesAreRespected() throws Exception {
        Path ro=directory.resolve("read-only.pdf"), rw=directory.resolve("writable.pdf");
        Files.writeString(ro,"original read-only"); Files.writeString(rw,"original writable");
        var roView=Files.getFileAttributeView(ro,DosFileAttributeView.class); var rwView=Files.getFileAttributeView(rw,DosFileAttributeView.class);
        assumeTrue(roView!=null && rwView!=null);
        try {
            roView.setReadOnly(true);
            rwView.setHidden(true);
        } catch(java.io.IOException failure) { assumeTrue(false,"DOS attributes unsupported: "+failure); }
        try {
            assertThrows(java.io.IOException.class,()->write(ro,"supported",ignored->{}));
            assertEquals("original read-only",Files.readString(ro)); assertTrue(roView.readAttributes().isReadOnly());
            write(rw,"supported",ignored->{});
            assertTrue(extract(rw).contains("supported"));
            var after=rwView.readAttributes(); assertTrue(after.isHidden());
            assertNoTemporary();
        } finally {
            roView.setReadOnly(false); rwView.setHidden(false);
        }
    }

    @Test void parentSymlinkAndDotDotUseTheSameDestinationAsOrdinaryFileAccess() throws Exception {
        Path nested=Files.createDirectories(directory.resolve("physical/nested"));
        Path link=directory.resolve("link");
        createSymlinkOrSkip(link,nested);

        // Direct parent symlink follows the physical directory on both platforms.
        Path direct=nested.resolve("direct.pdf"), directDecoy=directory.resolve("direct.pdf");
        Files.writeString(direct,"direct original");Files.writeString(directDecoy,"direct decoy");
        Path directRequested=link.resolve("direct.pdf");
        assertTrue(Files.isSameFile(directRequested,direct));
        assertFalse(Files.isSameFile(directRequested,directDecoy));
        write(directRequested,"direct supported",ignored->{});
        assertTrue(extract(direct).contains("direct supported"));
        assertEquals("direct decoy",Files.readString(directDecoy));

        // Win32 resolves '..' lexically even after a symlink; Unix traverses it physically.
        // Independently establish the selected file using the original stream-based access,
        // not the production destination resolver or the same toRealPath calculation.
        Path actual=directory.resolve("physical/dest.pdf"), lexical=directory.resolve("dest.pdf");
        Files.writeString(actual,"physical original");Files.writeString(lexical,"lexical original");
        Path requested=link.resolve("../dest.pdf");
        String selectedOriginal;
        try(var stream=new java.io.FileInputStream(requested.toFile())) {
            selectedOriginal=new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
        assertEquals(selectedOriginal,Files.readString(requested));
        assertTrue(List.of("physical original","lexical original").contains(selectedOriginal),selectedOriginal);
        Path selected=selectedOriginal.equals("physical original")?actual:lexical;
        Path untouched=selected.equals(actual)?lexical:actual;
        String untouchedOriginal=Files.readString(untouched);
        assertTrue(Files.isSameFile(requested,selected));
        assertFalse(Files.isSameFile(requested,untouched));
        assertFalse(Files.isSameFile(actual,lexical));
        write(requested,"supported",ignored->{});
        assertTrue(extract(selected).contains("supported"));
        assertTrue(extract(requested).contains("supported"));
        assertEquals(untouchedOriginal,Files.readString(untouched));
        assertNoTemporary();
    }

    @Test void destinationSymlinkIsRefusedWithoutReplacingEitherEntry() throws Exception {
        Path target=directory.resolve("dest.pdf"), targetLink=directory.resolve("target-link.pdf");
        Files.writeString(target,"original");
        createSymlinkOrSkip(targetLink,target);
        assertTrue(Files.isSymbolicLink(targetLink));
        assertTrue(Files.isSameFile(targetLink,target));
        var failure=assertThrows(ReportPdfPublicationFailure.class,()->write(targetLink,"supported",ignored->{}));
        assertEquals(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,failure.reason());
        assertTrue(Files.isSymbolicLink(targetLink));
        assertEquals(target,Files.readSymbolicLink(targetLink));
        assertEquals("original",Files.readString(target));
        assertNoTemporary();
    }

    private static void createSymlinkOrSkip(Path link,Path target) throws Exception {
        try { Files.createSymbolicLink(link,target); }
        catch(UnsupportedOperationException | java.nio.file.AccessDeniedException failure) {
            assumeTrue(false,"symlink creation unavailable: "+failure);
        } catch(java.nio.file.FileSystemException failure) {
            // Windows reports ERROR_PRIVILEGE_NOT_HELD as FileSystemException, not
            // AccessDeniedException. Do not skip unexpected fixture I/O errors.
            skipIfPrivilegeMissing(failure,windowsPrivilegeNotHeldText());
        }
    }

    @Test void missingSymlinkPrivilegeSkipsOnAnyWindowsLanguage() {
        for(String system:List.of("A required privilege is not held by the client.\r\n",
                "\u30af\u30e9\u30a4\u30a2\u30f3\u30c8\u306f\u8981\u6c42\u3055\u308c\u305f\u7279\u6a29\u3092\u4fdd\u6709\u3057\u3066\u3044\u307e\u305b\u3093\u3002\r\n")) {
            var failure=new java.nio.file.FileSystemException("link","target",system.substring(0,system.length()-3));
            assertThrows(org.opentest4j.TestAbortedException.class,()->skipIfPrivilegeMissing(failure,system));
        }
        var posix=new java.nio.file.FileSystemException("link","target","Operation not permitted");
        assertThrows(org.opentest4j.TestAbortedException.class,()->skipIfPrivilegeMissing(posix,null));
    }

    @Test void otherSymlinkFailuresAreRethrown() {
        String system="A required privilege is not held by the client.";
        for(var failure:List.of(new java.nio.file.FileSystemException("link","target","The device is not ready"),
                new java.nio.file.FileSystemException("link","target",null),
                new java.nio.file.NoSuchFileException("link","target",system))) {
            assertSame(failure,assertThrows(java.nio.file.FileSystemException.class,
                    ()->skipIfPrivilegeMissing(failure,system)));
        }
    }

    /** Skips the test only for a missing symlink privilege; {@code windowsText} is null outside Windows. */
    private static void skipIfPrivilegeMissing(java.nio.file.FileSystemException failure,String windowsText)
            throws java.nio.file.FileSystemException {
        String reason=failure.getReason();
        boolean missing=failure.getClass()==java.nio.file.FileSystemException.class && reason!=null
                && ("Operation not permitted".equals(reason)
                        || windowsText!=null && withoutEnding(reason).equals(withoutEnding(windowsText)));
        if(!missing) throw failure;
        assumeTrue(false,"symlink creation unavailable: "+failure);
    }

    private static String withoutEnding(String message) {
        return message.strip().replaceFirst("[.\u3002]$","");
    }

    /** The system's own wording of ERROR_PRIVILEGE_NOT_HELD (1314), in the language the JDK reports it. */
    private static String windowsPrivilegeNotHeldText() {
        if(!System.getProperty("os.name").startsWith("Windows")) return null;
        try(var arena=Arena.ofConfined()) {
            var linker=Linker.nativeLinker();
            var formatMessage=linker.downcallHandle(
                    SymbolLookup.libraryLookup("kernel32",arena).find("FormatMessageW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT,ValueLayout.JAVA_INT,ValueLayout.ADDRESS,
                            ValueLayout.JAVA_INT,ValueLayout.JAVA_INT,ValueLayout.ADDRESS,ValueLayout.JAVA_INT,
                            ValueLayout.ADDRESS));
            var buffer=arena.allocate(ValueLayout.JAVA_CHAR,512);
            int fromSystemIgnoringInserts=0x1000|0x200;
            int length=(int)formatMessage.invokeExact(fromSystemIgnoringInserts,MemorySegment.NULL,1314,0,
                    buffer,512,MemorySegment.NULL);
            if(length==0) throw new AssertionError("Windows has no text for error 1314");
            return new String(buffer.asSlice(0,2L*length).toArray(ValueLayout.JAVA_CHAR));
        } catch(Throwable failure) {
            throw new AssertionError("Cannot read the Windows error text",failure);
        }
    }

    @Test void hardLinkTargetIsRefusedInsteadOfBreakingAliases() throws Exception {
        assumeTrue(Files.getFileStore(directory).supportsFileAttributeView("unix"));
        Path target=directory.resolve("target.pdf"), alias=directory.resolve("alias.pdf");
        Files.writeString(target,"original");
        try { Files.createLink(alias,target); }
        catch(UnsupportedOperationException | java.io.IOException failure) { assumeTrue(false,"hard link unavailable: "+failure); }
        assertThrows(java.io.IOException.class,()->write(target,"supported",ignored->{}));
        assertTrue(Files.isSameFile(target,alias)); assertEquals("original",Files.readString(alias));assertNoTemporary();
    }

    @Test void destinationChangedOrCreatedDuringPagePaintIsNeverOverwritten() throws Exception {
        for(boolean existing:List.of(false,true)) {
            Path target=directory.resolve("changed-"+existing+".pdf");
            if(existing) Files.writeString(target,"original");
            assertThrows(java.io.IOException.class,()->write(target,"supported",progress->{
                try { Files.writeString(target,"newer different user contents"); }
                catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
            }));
            assertEquals("newer different user contents",Files.readString(target));
        }
        assertNoTemporary();
    }

    @Test void sameLengthAndRestoredTimestampStillCannotOverwriteNewerContents() throws Exception {
        Path target=directory.resolve("same-length.pdf");
        Files.writeString(target,"ORIGINAL");
        var timestamp=Files.getLastModifiedTime(target);
        var fileKey=Files.readAttributes(target,java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        var observedFailure=assertThrows(ReportPdfPublicationFailure.class,()->write(target,"supported",progress->{
            try {
                Files.writeString(target,"NEW DATA");
                Files.setLastModifiedTime(target,timestamp);
                assertEquals(timestamp,Files.getLastModifiedTime(target));
                assertEquals(fileKey,Files.readAttributes(target,java.nio.file.attribute.BasicFileAttributes.class).fileKey());
                assertEquals(8,Files.size(target));
            } catch(java.io.IOException failure) {throw new java.io.UncheckedIOException(failure);}
        }));
        assertEquals(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,observedFailure.reason());
        assertTrue(observedFailure.userMessage(Locale.JAPAN).contains("置き換えていません"));
        assertEquals("NEW DATA",Files.readString(target));
        assertEquals(timestamp,Files.getLastModifiedTime(target));
        assertNoTemporary();
    }

    @Test void largeExistingDestinationStreamsFingerprintAndPreservesNewerMiddleByte() throws Exception {
        Path target=directory.resolve("large-existing.pdf");
        long size=128L*1024*1024;
        try(var file=new java.io.RandomAccessFile(target.toFile(),"rw")) {
            file.setLength(size);file.seek(0);file.writeByte(11);file.seek(size-1);file.writeByte(22);
        }
        var timestamp=Files.getLastModifiedTime(target);
        var observedFailure=assertThrows(ReportPdfPublicationFailure.class,()->write(target,"supported",progress->{
            try(var file=new java.io.RandomAccessFile(target.toFile(),"rw")) {
                file.seek(size/2);file.writeByte(55);
                Files.setLastModifiedTime(target,timestamp);
            } catch(java.io.IOException failure){throw new java.io.UncheckedIOException(failure);}
        }));
        assertEquals(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,observedFailure.reason());
        assertEquals(size,Files.size(target));assertEquals(timestamp,Files.getLastModifiedTime(target));
        try(var file=new java.io.RandomAccessFile(target.toFile(),"r")) {
            assertEquals(11,file.readUnsignedByte());file.seek(size/2);assertEquals(55,file.readUnsignedByte());
            file.seek(size-1);assertEquals(22,file.readUnsignedByte());
        }
        assertNoTemporary();
        // Ordinary overwrite of an unchanged large existing file remains usable.
        write(target,"supported",ignored->{});
        assertTrue(extract(target).contains("supported"));assertNoTemporary();
    }

    @ParameterizedTest @ValueSource(ints={9,0x200c,0x200d,0x200e,0x200f,0x202a,0x2066,0xfe0f,0xfe0e})
    void nonPrintingControlsDoNotInvalidateSupportedVisibleText(int control) throws Exception {
        Path target=directory.resolve("control.pdf");
        write(target,"Left"+new String(Character.toChars(control))+"Right",ignored->{});
        String normalized=extract(target).replaceAll("[\\s\\p{Z}\\p{Cf}\\uFE0E\\uFE0F]","");
        assertTrue(normalized.contains("LeftRight"),normalized);
        // No claim that the existing renderer preserves shaping or selectable invisible controls.
        assertNoTemporary();
    }

    @ParameterizedTest @ValueSource(ints={0x202f,0x1f600,0x20bd,0x0378})
    void visibleUnsupportedCharactersAndSpacingAreNotSilentlyOmitted(int cp) throws Exception {
        Path target=directory.resolve("unsupported.pdf"); Files.writeString(target,"original");
        String value = "Left" + new String(Character.toChars(cp)) + "Right";
        try {
            write(target, value, ignored -> {});
            String text = extract(target);
            assertTrue(text.contains(new String(Character.toChars(cp))), text);
            assertTrue(text.contains("Left") && text.contains("Right"), text);
        } catch (UnsupportedReportPdfGlyph failure) {
            assertTrue(cp != 0x20bd, "Rouble must be available");
            assertTrue(failure.getMessage().contains(String.format(Locale.ROOT, "U+%04X", cp)));
            assertEquals("original", Files.readString(target));
        }
        assertNoTemporary();
    }

    private void assertNoTemporary() throws Exception {
        try(var files=Files.walk(directory)){assertFalse(files.anyMatch(path->path.getFileName().toString().startsWith(".microproject-report-")));}
    }
    private static String extract(Path file) throws Exception {
        try(var reader=new PdfReader(Files.readAllBytes(file))){return new PdfTextExtractor(reader).getTextFromPage(1);}
    }
    private static void write(Path target,String text,java.util.function.DoubleConsumer progress) throws Exception {
        Field field=new Field();field.setId("Field.name");field.setName("Name");field.setColumnWidth(400);
        var model=new ReportModel("Report",List.of(field),List.of(List.of(text)),new int[]{400},-1,
            Arrays.asList((Object)null),"Project",false,false,true,List.of("Name"),List.of(),Locale.US);
        new PageablePdfWriter().write(new GraphPageable(new ReportPrintable(model),false),target.toFile(),progress);
    }
}
