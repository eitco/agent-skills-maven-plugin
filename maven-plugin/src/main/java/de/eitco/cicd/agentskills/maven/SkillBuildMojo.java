package de.eitco.cicd.agentskills.maven;

import de.eitco.cicd.agentskills.core.SkillBuildException;
import de.eitco.cicd.agentskills.core.SkillBuildRequest;
import de.eitco.cicd.agentskills.core.SkillBuildResult;
import de.eitco.cicd.agentskills.core.SkillImageBuilder;
import de.eitco.cicd.agentskills.core.SkillValidationException;
import de.eitco.cicd.agentskills.core.files.FileSelection;
import de.eitco.cicd.agentskills.core.skillcard.SkillCardSettings;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Builds every skill directory below {@code skillsDirectory} into an OCI image layout. The status of an image is
 * {@code published} unless the frontmatter of the skill's {@code SKILL.md} sets {@code status} to {@code draft} or
 * {@code testing}. The {@code skill.yaml} of each
 * image is generated from the frontmatter of the skill's {@code SKILL.md} and the plugin configuration. The results are written to
 * {@code <outputDirectory>/<skill directory name>} and are the input of {@code agent-skills:push}. No registry configuration
 * or credentials are needed.
 */
@Mojo(name = "build", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public class SkillBuildMojo extends AbstractSkillContentMojo {

    /**
     * The directory the generated files are written to - one subdirectory per skill, named like the skill directory,
     * containing the generated {@code skill.yaml} and the {@code SKILL.md} with {@code namespace} and {@code version}
     * added to its frontmatter. Both are put into the image instead of the source files.
     */
    @Parameter(property = "skill.generatedSkillsDirectory",
            defaultValue = "${project.build.directory}/generated-skills", required = true)
    private File generatedSkillsDirectory;

    /**
     * The start time of the maven build - used for all timestamps of the images.
     */
    @Parameter(defaultValue = "${session.request.startTime}", readonly = true, required = true)
    private Date buildStartTime;

    /**
     * The URL of the source repository of the skills - written as {@code org.opencontainers.image.source} to the
     * manifest. GHCR uses it to link the package to the source repository. Not set by default - the value of
     * {@code project.scm.url} is not usable here because Maven appends the artifactId of child modules to it. Left out
     * if not set.
     */
    @Parameter(property = "skill.sourceRepository")
    private String sourceRepository;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        Instant timestamp = buildStartTime.toInstant();
        FileSelection selection = fileSelection();
        SkillCardSettings settings = skillCardSettings();
        List<Path> skills = skills();
        for (Path skill : skills) {
            build(new SkillBuildRequest(skill, outputDirectory(skill), selection, null, timestamp, settings,
                    generatedDirectory(skill), sourceRepository));
        }
        getLog().info("Built " + skills.size() + " skill image" + (skills.size() == 1 ? "" : "s"));
    }

    private Path generatedDirectory(Path skill) {
        return generatedSkillsDirectory.toPath().resolve(name(skill));
    }

    private void build(SkillBuildRequest request) throws MojoExecutionException, MojoFailureException {
        try {
            SkillBuildResult result = new SkillImageBuilder().build(request);
            getLog().info("Built skill image " + result.skillCard().metadata().namespace() + "/"
                    + result.skillCard().metadata().name() + ":" + result.tag() + " (" + result.status().value() + ") in "
                    + result.outputDirectory());
            getLog().info("  generated " + request.generatedDirectory());
            getLog().info("  manifest " + result.manifest().digest() + " (" + result.manifest().size() + " bytes)");
            getLog().info("  config   " + result.config().digest() + " (" + result.config().size() + " bytes)");
            getLog().info("  layer    " + result.layer().digest() + " (" + result.layer().size() + " bytes), diffID "
                    + result.diffId());
        } catch (SkillValidationException e) {
            throw new MojoFailureException(e.getMessage(), e);
        } catch (SkillBuildException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }
}
