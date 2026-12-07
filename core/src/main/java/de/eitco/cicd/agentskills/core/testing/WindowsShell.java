package de.eitco.cicd.agentskills.core.testing;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Makes test commands that use a posix shell behave on windows like on linux by running them with the bash of Git
 * for Windows:
 * <ul>
 *     <li>Commands starting with {@code bash} or {@code sh}. A plain {@code bash} is usually resolved to the WSL
 *     launcher ({@code WindowsApps\bash.exe}), which passes the command through another shell that expands all
 *     variables before the script runs - {@code bash -c 'x=1; echo $x'} prints an empty line.</li>
 *     <li>Scripts starting with {@code #!}, which windows cannot execute directly.</li>
 * </ul>
 * Windows passes the arguments of a process as one command line, that the MSYS runtime of Git for Windows splits
 * again. All arguments are quoted, so that quotes, spaces, glob characters and new lines reach the shell unchanged.
 * Symbolic links created by {@code ln -s} are real windows symbolic links ({@code MSYS=winsymlinks:nativestrict})
 * instead of copies.
 */
final class WindowsShell {

    static final String MSYS = "MSYS";
    static final String NATIVE_SYMLINKS = "winsymlinks:nativestrict";

    /**
     * Runs the script given as {@code $0} with the remaining arguments, honoring its {@code #!} line.
     */
    static final String EXEC_SCRIPT = "exec \"$0\" \"$@\"";

    private static final List<String> SHELLS = List.of("bash", "sh");
    private static final List<String> WINDOWS_EXECUTABLES = List.of(".exe", ".com", ".bat", ".cmd");

    private final boolean windows;
    private final Map<String, String> environment;

    /**
     * @param windows     whether the commands run on windows
     * @param environment the environment used to find Git for Windows
     */
    WindowsShell(boolean windows, Map<String, String> environment) {
        this.windows = windows;
        this.environment = environment;
    }

    /**
     * Uses the operating system and environment of the current process.
     */
    static WindowsShell current() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return new WindowsShell(windows, System.getenv());
    }

    /**
     * Returns the command to run with Git for Windows instead of the given one. Empty if not on windows, if the
     * command does not need a posix shell or if Git for Windows is not found.
     *
     * @param command the command, a script must be given with its absolute path
     */
    Optional<List<String>> command(List<String> command) {
        if (!windows || command.isEmpty()) {
            return Optional.empty();
        }
        String shell;
        List<String> arguments = new ArrayList<>();
        Optional<String> name = shellName(command.get(0));
        if (name.isPresent()) {
            shell = name.get();
            arguments.addAll(command.subList(1, command.size()));
        } else if (isScript(command.get(0))) {
            shell = "bash";
            arguments.add("-c");
            arguments.add(EXEC_SCRIPT);
            arguments.addAll(command);
        } else {
            return Optional.empty();
        }
        return gitHome().map(home -> home.resolve("bin").resolve(shell + ".exe"))
                .filter(Files::isRegularFile)
                .map(executable -> {
                    List<String> resolved = new ArrayList<>();
                    resolved.add(executable.toString());
                    arguments.stream().map(WindowsShell::quote).forEach(resolved::add);
                    return resolved;
                });
    }

    /**
     * Configures the environment of a process started with a command returned by {@link #command(List)}. Keeps an
     * already configured {@code MSYS} variable.
     */
    static void configure(Map<String, String> processEnvironment) {
        processEnvironment.putIfAbsent(MSYS, NATIVE_SYMLINKS);
    }

    /**
     * Quotes an argument the way the MSYS runtime (like the microsoft C runtime) splits the command line: inside
     * double quotes, a quote is escaped with a backslash and backslashes are only special in front of a quote. Every
     * argument is quoted, as MSYS expands glob characters and removes single quotes in unquoted arguments.
     */
    static String quote(String argument) {
        StringBuilder quoted = new StringBuilder("\"");
        int backslashes = 0;
        for (char character : argument.toCharArray()) {
            if (character == '\\') {
                backslashes++;
                continue;
            }
            if (character == '"') {
                quoted.append("\\".repeat(backslashes * 2 + 1));
            } else {
                quoted.append("\\".repeat(backslashes));
            }
            quoted.append(character);
            backslashes = 0;
        }
        return quoted.append("\\".repeat(backslashes * 2)).append('"').toString();
    }

    private static Optional<String> shellName(String program) {
        String name = program.toLowerCase(Locale.ROOT);
        if (name.endsWith(".exe")) {
            name = name.substring(0, name.length() - ".exe".length());
        }
        return SHELLS.contains(name) ? Optional.of(name) : Optional.empty();
    }

    /**
     * Whether the program is a file starting with {@code #!} that windows cannot execute itself.
     */
    private static boolean isScript(String program) {
        String name = program.toLowerCase(Locale.ROOT);
        if (WINDOWS_EXECUTABLES.stream().anyMatch(name::endsWith)) {
            return false;
        }
        Optional<Path> file = path(program).filter(Path::isAbsolute).filter(Files::isRegularFile);
        if (file.isEmpty()) {
            return false;
        }
        try (InputStream input = Files.newInputStream(file.get())) {
            return Arrays.equals(input.readNBytes(2), new byte[] {'#', '!'});
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Finds the installation directory of Git for Windows: the parent of the directory containing {@code git.exe}
     * on the path ({@code cmd}, {@code bin} or {@code mingw64/bin}), otherwise the default installation directories.
     */
    private Optional<Path> gitHome() {
        Stream<Path> fromPath = Stream.of(variable("PATH").split(File.pathSeparator))
                .map(WindowsShell::path)
                .flatMap(Optional::stream)
                .filter(directory -> Files.isRegularFile(directory.resolve("git.exe")))
                .map(WindowsShell::installation)
                .flatMap(Optional::stream);
        Stream<Path> defaults = Stream.of(
                        path(variable("ProgramFiles")).map(directory -> directory.resolve("Git")),
                        path(variable("ProgramW6432")).map(directory -> directory.resolve("Git")),
                        path(variable("LOCALAPPDATA")).map(directory -> directory.resolve("Programs").resolve("Git")))
                .flatMap(Optional::stream);
        return Stream.concat(fromPath, defaults)
                .filter(home -> Files.isRegularFile(home.resolve("bin").resolve("bash.exe")))
                .findFirst();
    }

    private static Optional<Path> installation(Path gitDirectory) {
        Path parent = gitDirectory.getParent();
        if (parent != null && "bin".equalsIgnoreCase(String.valueOf(gitDirectory.getFileName()))
                && "mingw64".equalsIgnoreCase(String.valueOf(parent.getFileName()))) {
            parent = parent.getParent();
        }
        return Optional.ofNullable(parent);
    }

    /**
     * Looks up an environment variable ignoring its case, like windows does.
     */
    private String variable(String name) {
        return environment.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("");
    }

    private static Optional<Path> path(String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("\\")) {
            return Optional.empty();
        }
        try {
            return Optional.of(Path.of(trimmed));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
