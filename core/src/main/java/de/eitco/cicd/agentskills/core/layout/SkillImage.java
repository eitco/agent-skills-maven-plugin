package de.eitco.cicd.agentskills.core.layout;

import de.eitco.cicd.agentskills.core.SkillBuildException;
import de.eitco.cicd.agentskills.core.oci.OciDescriptor;
import de.eitco.cicd.agentskills.core.oci.OciImageManifest;

import java.nio.file.Path;
import java.util.Set;

/**
 * A verified skill image - no matter if it is stored as OCI image layout or as skill jar.
 */
public interface SkillImage {

    /**
     * @return the descriptor of the manifest - its digest identifies the image
     */
    OciDescriptor manifestDescriptor();

    OciImageManifest manifest();

    /**
     * Writes the files of the skill into the given directory. Executable files get the executable bit, if the file
     * system supports it.
     *
     * @param target the directory to write to - created if missing
     * @return the paths of the executable files relative to the target, separated by {@code /} - on file systems
     * without executable bit (windows) this is the only place to learn about them
     */
    Set<String> extract(Path target) throws SkillBuildException;
}
