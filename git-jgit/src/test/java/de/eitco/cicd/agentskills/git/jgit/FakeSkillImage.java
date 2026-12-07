package de.eitco.cicd.agentskills.git.jgit;

import de.eitco.cicd.agentskills.core.SkillBuildException;
import de.eitco.cicd.agentskills.core.files.FileTrees;
import de.eitco.cicd.agentskills.core.layout.SkillImage;
import de.eitco.cicd.agentskills.core.oci.OciDescriptor;
import de.eitco.cicd.agentskills.core.oci.OciImageManifest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * A skill image that only knows its files - files below {@code scripts/} are executable.
 */
record FakeSkillImage(Map<String, String> files) implements SkillImage {

    @Override
    public OciDescriptor manifestDescriptor() {
        return null;
    }

    @Override
    public OciImageManifest manifest() {
        return null;
    }

    @Override
    public Set<String> extract(Path target) throws SkillBuildException {
        try {
            Set<String> executables = new TreeSet<>();
            for (Map.Entry<String, String> entry : files.entrySet()) {
                Path file = target.resolve(entry.getKey());
                Files.createDirectories(file.getParent());
                Files.writeString(file, entry.getValue());
                if (entry.getKey().startsWith("scripts/")) {
                    FileTrees.setExecutable(file, true);
                    executables.add(entry.getKey());
                }
            }
            return executables;
        } catch (IOException e) {
            throw new SkillBuildException("extracting failed: " + e, e);
        }
    }
}
