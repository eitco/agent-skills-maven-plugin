package de.eitco.cicd.agentskills.core.testing;

import de.eitco.cicd.agentskills.core.TestSkills;
import de.eitco.cicd.agentskills.core.report.TestCase;
import de.eitco.cicd.agentskills.core.report.TestStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class WindowsShellTest {

    @TempDir
    Path directory;

    /**
     * Creates the layout of a Git for Windows installation.
     */
    private Path gitInstallation(String name) throws IOException {
        Path home = directory.resolve(name);
        for (String file : List.of("cmd/git.exe", "bin/bash.exe", "bin/sh.exe", "mingw64/bin/git.exe")) {
            Path path = home.resolve(file);
            Files.createDirectories(path.getParent());
            Files.writeString(path, "");
        }
        return home;
    }

    private static String path(Path... directories) {
        return String.join(File.pathSeparator, Arrays.stream(directories).map(Path::toString).toList());
    }

    @Test
    void runsBashAndShWithGitForWindowsFoundInThePath() throws Exception {
        Path git = gitInstallation("git");
        WindowsShell shell = new WindowsShell(true, Map.of("Path", path(directory.resolve("other"), git.resolve("cmd"))));

        assertThat(shell.command(List.of("bash", "-c", "echo $x")))
                .contains(List.of(git.resolve("bin/bash.exe").toString(), "\"-c\"", "\"echo $x\""));
        assertThat(shell.command(List.of("SH.exe", "script.sh")))
                .contains(List.of(git.resolve("bin/sh.exe").toString(), "\"script.sh\""));
    }

    @Test
    void runsScriptsWithAShebangLineWithBash() throws Exception {
        Path git = gitInstallation("git");
        Path script = TestSkills.write(directory, "skill/scripts/run.sh", "#!/bin/sh\necho run\n");
        WindowsShell shell = new WindowsShell(true, Map.of("PATH", path(git.resolve("cmd"))));

        assertThat(shell.command(List.of(script.toString(), "a b")))
                .contains(List.of(git.resolve("bin/bash.exe").toString(), "\"-c\"",
                        WindowsShell.quote(WindowsShell.EXEC_SCRIPT), WindowsShell.quote(script.toString()),
                        "\"a b\""));
    }

    @Test
    void keepsWindowsExecutablesAndFilesWithoutShebangLine() throws Exception {
        Path git = gitInstallation("git");
        Path text = TestSkills.write(directory, "skill/scripts/data.txt", "no script");
        Path batch = TestSkills.write(directory, "skill/scripts/run.cmd", "#!not really\n");
        WindowsShell shell = new WindowsShell(true, Map.of("PATH", path(git.resolve("cmd"))));

        assertThat(shell.command(List.of(text.toString()))).isEmpty();
        assertThat(shell.command(List.of(batch.toString()))).isEmpty();
        assertThat(shell.command(List.of("python", "tool.py"))).isEmpty();
        assertThat(shell.command(List.of(directory.resolve("missing.sh").toString()))).isEmpty();
    }

    @Test
    void findsTheInstallationFromTheMingwDirectory() throws Exception {
        Path git = gitInstallation("git");
        WindowsShell shell = new WindowsShell(true, Map.of("PATH", path(git.resolve("mingw64/bin"))));

        assertThat(shell.command(List.of("bash"))).contains(List.of(git.resolve("bin/bash.exe").toString()));
    }

    @Test
    void fallsBackToTheDefaultInstallationDirectory() throws Exception {
        Path git = gitInstallation("Git");
        WindowsShell shell = new WindowsShell(true, Map.of("PATH", "", "ProgramFiles", directory.toString()));

        assertThat(shell.command(List.of("bash"))).contains(List.of(git.resolve("bin/bash.exe").toString()));
    }

    @Test
    void keepsTheCommandIfGitForWindowsIsNotFound() {
        WindowsShell shell = new WindowsShell(true, Map.of("PATH", directory.toString()));

        assertThat(shell.command(List.of("bash", "-c", "true"))).isEmpty();
    }

    @Test
    void keepsTheCommandOutsideOfWindows() throws Exception {
        Path git = gitInstallation("git");
        Path script = TestSkills.write(directory, "skill/scripts/run.sh", "#!/bin/sh\necho run\n");
        WindowsShell shell = new WindowsShell(false, Map.of("PATH", path(git.resolve("cmd"))));

        assertThat(shell.command(List.of("bash", "-c", "true"))).isEmpty();
        assertThat(shell.command(List.of(script.toString()))).isEmpty();
    }

    @Test
    void quotesArgumentsForTheMsysRuntime() {
        assertThat(WindowsShell.quote("")).isEqualTo("\"\"");
        assertThat(WindowsShell.quote("a b")).isEqualTo("\"a b\"");
        assertThat(WindowsShell.quote("say \"hi\"")).isEqualTo("\"say \\\"hi\\\"\"");
        assertThat(WindowsShell.quote("C:\\dir\\")).isEqualTo("\"C:\\dir\\\\\"");
        assertThat(WindowsShell.quote("\\\"")).isEqualTo("\"\\\\\\\"\"");
        assertThat(WindowsShell.quote("'*'")).isEqualTo("\"'*'\"");
    }

    @Test
    void enablesNativeSymbolicLinksUnlessConfigured() {
        Map<String, String> environment = new HashMap<>();
        WindowsShell.configure(environment);
        assertThat(environment).containsEntry(WindowsShell.MSYS, WindowsShell.NATIVE_SYMLINKS);

        Map<String, String> configured = new HashMap<>(Map.of(WindowsShell.MSYS, "winsymlinks:lnk"));
        WindowsShell.configure(configured);
        assertThat(configured).containsEntry(WindowsShell.MSYS, "winsymlinks:lnk");
    }

    private TestCase run(List<String> command, OutputExpectation stdout) throws Exception {
        ScriptTests.ScriptTest test = new ScriptTests.ScriptTest("test", command, null, null, null, null, stdout,
                null);
        return new ScriptTestRunner().run(directory, new ScriptTests(List.of(test)), "suite").cases().get(0);
    }

    /**
     * The WSL launcher {@code bash.exe} expands variables before the script runs and windows splits arguments at
     * quotes - Git for Windows with quoted arguments does neither.
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void runsBashCommandsLikeOnLinux() throws Exception {
        TestCase result = run(List.of("bash", "-c", """
                        x=1
                        echo "x=$x"
                        echo "msys=$MSYS"
                        printf '[%s]\\n' "$@"
                        """, "bash", "a b", "say \"hi\"", "C:\\dir\\", "'*'"),
                new OutputExpectation(null, List.of("^x=1$", "^msys=" + WindowsShell.NATIVE_SYMLINKS + "$",
                        "^\\[a b]$", "^\\[say \"hi\"]$", "^\\[C:\\\\dir\\\\]$", "^\\['\\*']$"), null, null));

        assertThat(result.status()).as(result.message() + "\n" + result.output()).isEqualTo(TestStatus.PASSED);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void runsScriptsDirectly() throws Exception {
        TestSkills.write(directory, "scripts/hello.sh", "#!/bin/sh\necho \"hello $1\"\n");

        TestCase result = run(List.of("scripts/hello.sh", "you and me"),
                new OutputExpectation(null, List.of("^hello you and me$"), null, null));

        assertThat(result.status()).as(result.message() + "\n" + result.output()).isEqualTo(TestStatus.PASSED);
    }

    @Test
    void optionalIsEmptyForEmptyCommands() {
        assertThat(new WindowsShell(true, Map.of()).command(List.of())).isEqualTo(Optional.empty());
    }
}
