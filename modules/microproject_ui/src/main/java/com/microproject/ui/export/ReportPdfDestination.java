/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Capture the exact existing report destination before rendering; never gain write access by replacing it. */
final class ReportPdfDestination {
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private final Path target;
    private final BasicFileAttributes original;
    private final Set<PosixFilePermission> permissions;
    private final UserPrincipal owner;
    private final GroupPrincipal group;
    private final List<AclEntry> acl;
    private final DosFlags dos;
    private final byte[] digest;

    private record DosFlags(boolean hidden, boolean system) { }

    private ReportPdfDestination(Path target, BasicFileAttributes original, Set<PosixFilePermission> permissions,
            UserPrincipal owner, GroupPrincipal group, List<AclEntry> acl, DosFlags dos, byte[] digest) {
        this.target=target; this.original=original; this.permissions=permissions; this.owner=owner;
        this.group=group; this.acl=acl; this.dos=dos; this.digest=digest;
    }

    static ReportPdfDestination capture(Path requested) throws IOException {
        // Resolve the parent through the filesystem provider before appending the final name.
        // Unix traverses symlink/.. physically; Win32 resolves .. lexically. Do not impose
        // either platform's path semantics on the other by calling Path.normalize().
        Path absolute=requested.toAbsolutePath();
        if (absolute.getParent() == null || absolute.getFileName() == null)
            throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination is not a file path");
        Path target=absolute.getParent().toRealPath().resolve(absolute.getFileName());
        var basic=readBasic(target);
        if (basic == null) return new ReportPdfDestination(target,null,null,null,null,null,null,null);
        if (!basic.isRegularFile() || basic.isSymbolicLink())
            throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination is not an ordinary regular file");
        rejectHardLinks(target);
        UserPrincipal owner=null;
        GroupPrincipal group=null;
        Set<PosixFilePermission> permissions=null;
        List<AclEntry> acl=null;
        DosFlags dos=null;
        var posix=Files.getFileAttributeView(target,PosixFileAttributeView.class,NOFOLLOW);
        if(posix!=null) {
            var attrs=posix.readAttributes();
            owner=attrs.owner(); group=attrs.group(); permissions=Set.copyOf(attrs.permissions());
            if(!permissions.contains(PosixFilePermission.OWNER_WRITE)
                    && !permissions.contains(PosixFilePermission.GROUP_WRITE)
                    && !permissions.contains(PosixFilePermission.OTHERS_WRITE))
                throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination has no write permission");
        }
        var aclView=Files.getFileAttributeView(target,AclFileAttributeView.class,NOFOLLOW);
        if(aclView!=null) { owner=aclView.getOwner(); acl=List.copyOf(aclView.getAcl()); }
        if(owner==null) {
            var ownerView=Files.getFileAttributeView(target,FileOwnerAttributeView.class,NOFOLLOW);
            if(ownerView!=null) owner=ownerView.getOwner();
        }
        var dosView=Files.getFileAttributeView(target,DosFileAttributeView.class,NOFOLLOW);
        if(dosView!=null) {
            var attrs=dosView.readAttributes();
            if(attrs.isReadOnly()) throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination is read-only");
            dos=new DosFlags(attrs.isHidden(),attrs.isSystem());
        }
        // Same effective write check as the old output stream, but do not truncate before rendering.
        if(!Files.isWritable(target)) throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination is not writable");
        try (var channel=FileChannel.open(target,Set.of(StandardOpenOption.WRITE,NOFOLLOW))) {
            if (channel.size()!=basic.size())
                throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,"Report PDF destination changed before fingerprinting");
        }
        byte[] digest=hash(target);
        if (!sameBasic(basic,readBasic(target)))
            throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,"Report PDF destination changed while reading it");
        return new ReportPdfDestination(target,basic,permissions,owner,group,acl,dos,digest);
    }

    Path target() { return target; }

    void prepareReplacement(Path temporary) throws IOException {
        if(original==null) { verifyUnchanged(); return; }
        // Keep existing owner, access rights and DOS attributes. Do not silently discard any
        // exposed ACL, or make an existing file more permissive/private through temp defaults.
        if(owner!=null && !owner.equals(Files.getOwner(temporary,NOFOLLOW))) Files.setOwner(temporary,owner);
        if(permissions!=null) {
            var view=Files.getFileAttributeView(temporary,PosixFileAttributeView.class,NOFOLLOW);
            if(!group.equals(view.readAttributes().group())) view.setGroup(group);
            view.setPermissions(permissions);
            var after=view.readAttributes();
            if(!permissions.equals(after.permissions()) || !owner.equals(after.owner()) || !group.equals(after.group()))
                throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Unable to preserve report PDF destination permissions");
        }
        if(acl!=null) {
            var view=Files.getFileAttributeView(temporary,AclFileAttributeView.class,NOFOLLOW);
            view.setAcl(acl);
            if(!acl.equals(view.getAcl())) throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Unable to preserve report PDF destination ACL");
        }
        if(dos!=null) {
            var view=Files.getFileAttributeView(temporary,DosFileAttributeView.class,NOFOLLOW);
            view.setHidden(dos.hidden()); view.setSystem(dos.system());
            // Archive is a changed-file marker, not an access permission. Leave the provider
            // to assign it for the newly written file.
            var after=view.readAttributes();
            if(after.isHidden()!=dos.hidden() || after.isSystem()!=dos.system())
                throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Unable to preserve report PDF destination DOS attributes");
        }
        // Last check after all temporary attributes are applied, immediately before publication.
        verifyUnchanged();
    }

    private void verifyUnchanged() throws IOException {
        var current=capture(target);
        if (!sameAs(current)) throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,"Report PDF destination changed during rendering");
        // A final metadata check detects a further observed change after the hash/permission read.
        // The subsequent provider rename is atomic, not a filesystem compare-and-swap.
        if (!sameBasic(current.original, readBasic(target)))
            throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_CHANGED,"Report PDF destination changed before publication");
    }

    private boolean sameAs(ReportPdfDestination other) {
        if(!target.equals(other.target)) return false;
        return sameBasic(original,other.original)
            && Objects.equals(owner,other.owner) && Objects.equals(group,other.group)
            && Objects.equals(permissions,other.permissions) && Objects.equals(acl,other.acl)
            && Objects.equals(dos,other.dos)
            && java.util.Arrays.equals(digest,other.digest);
    }

    private static boolean sameBasic(BasicFileAttributes before,BasicFileAttributes after) {
        if(before==null || after==null) return before==null && after==null;
        return before.isRegularFile() && after.isRegularFile()
            && !before.isSymbolicLink() && !after.isSymbolicLink()
            && Objects.equals(before.fileKey(),after.fileKey())
            && before.size()==after.size()
            && before.lastModifiedTime().equals(after.lastModifiedTime());
    }

    private static byte[] hash(Path target) throws IOException {
        // Fixed 64 KiB buffer: even a large existing report is never read into a single byte array.
        var digest=sha256();
        try(var input=Files.newInputStream(target,StandardOpenOption.READ,NOFOLLOW)) {
            var buffer=new byte[64*1024];
            for(int count;(count=input.read(buffer))!=-1;) digest.update(buffer,0,count);
        }
        return digest.digest();
    }

    private static java.security.MessageDigest sha256() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static BasicFileAttributes readBasic(Path target) throws IOException {
        try { return Files.readAttributes(target,BasicFileAttributes.class,NOFOLLOW); }
        catch (NoSuchFileException gone) { return null; }
    }

    private static void rejectHardLinks(Path target) throws IOException {
        // The Unix provider exposes the link count. Replacing a multiply-linked file
        // would update only one directory entry instead of its existing alias(es).
        if(Files.getFileStore(target).supportsFileAttributeView("unix")) {
            int count=((Number)Files.getAttribute(target,"unix:nlink",NOFOLLOW)).intValue();
            if(count!=1) throw new ReportPdfPublicationFailure(ReportPdfPublicationFailure.Reason.DESTINATION_UNAVAILABLE,"Report PDF destination has hard-link aliases");
        }
    }
}
