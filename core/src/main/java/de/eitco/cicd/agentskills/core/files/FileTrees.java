package de.eitco.cicd.agentskills.core.files;

import de.eitco.cicd.agentskills.core.SkillBuildException;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;

/**
 * Helpers for whole directory trees. Symbolic links are never followed.
 */
public final class FileTrees {

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
            .startsWith("windows");

    private FileTrees() {
    }

    /**
     * Deletes the given file or directory with all its content. Does nothing if it does not exist.
     */
    public static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                try {
                    Files.delete(file);
                } catch (AccessDeniedException e) {
                    // windows does not delete read only files, e.g. the objects of a git repository
                    DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class,
                            LinkOption.NOFOLLOW_LINKS);
                    if (dos == null || !dos.readAttributes().isReadOnly()) {
                        throw e;
                    }
                    dos.setReadOnly(false);
                    Files.delete(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException exception) throws IOException {
                if (exception != null) {
                    throw exception;
                }
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * Copies the content of {@code source} into {@code target}, keeping the executable bit of files.
     */
    public static void copyRecursively(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws IOException {
                Files.createDirectories(target.resolve(source.relativize(directory).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Path copy = target.resolve(source.relativize(file).toString());
                Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /**
     * Resolves the path of an archive entry against the directory it is extracted to.
     *
     * @param root the normalized, absolute directory to extract to
     * @param path the relative path of the entry, separated by {@code /}
     * @throws SkillBuildException if the path is absolute or points out of the directory
     */
    public static Path resolveEntry(Path root, String path) throws SkillBuildException {
        if (path.isEmpty() || path.startsWith("/")) {
            throw new SkillBuildException("entry '" + path + "' is not a relative path");
        }
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new SkillBuildException("entry " + path + " points out of the target directory");
        }
        return resolved;
    }

    /**
     * Sets the permissions to {@code rwxr-xr-x} or {@code rw-r--r--}. On file systems without posix permissions only
     * the executable bit is changed. Does nothing on windows.
     */
    public static void setExecutable(Path file, boolean executable) throws IOException {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(executable ? "rwxr-xr-x" : "rw-r--r--"));
        } catch (UnsupportedOperationException e) {
            if (WINDOWS) {
                // windows has no executable bit: File.setExecutable(false) always fails there
                return;
            }
            if (!file.toFile().setExecutable(executable)) {
                throw new IOException("cannot change the permissions of " + file);
            }
        }
    }
}
