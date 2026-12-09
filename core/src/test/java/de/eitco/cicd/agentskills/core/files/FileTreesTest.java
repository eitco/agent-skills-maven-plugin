package de.eitco.cicd.agentskills.core.files;

import de.eitco.cicd.agentskills.core.TestSkills;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileTreesTest {

    @TempDir
    Path tempDirectory;

    @Test
    void deletesReadOnlyFiles() throws Exception {
        // like the objects of a git repository - windows refuses to delete read only files
        Path tree = tempDirectory.resolve("tree");
        Path file = TestSkills.write(tree, ".git/objects/ab/cdef", "object");
        assertThat(file.toFile().setReadOnly()).isTrue();

        FileTrees.deleteRecursively(tree);

        assertThat(tree).doesNotExist();
    }
}
