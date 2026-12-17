package ro.gs1s.mvnresfilter

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.compiler.CompileContext
import com.intellij.openapi.compiler.CompileTask
import com.intellij.openapi.compiler.CompilerMessageCategory
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.packaging.artifacts.Artifact
import com.intellij.packaging.impl.compiler.ArtifactCompileScope
import org.jetbrains.idea.maven.project.MavenProjectsManager
import org.jetbrains.idea.maven.utils.MavenUtil
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path

/**
 * Runs after IDEA's own build, on a background thread and before deployment. IDEA already applies most of
 * maven-war-plugin; this corrects only the files IDEA leaves unfiltered. Files are always
 * produced from their source, never filtered in place, so switching profiles is safe.
 */
class MavenOverlayCompileTask : CompileTask {

    override fun execute(context: CompileContext): Boolean {
        val project = context.project
        val manager = MavenProjectsManager.getInstance(project)
        if (!manager.isMavenizedProject || context.getMessageCount(CompilerMessageCategory.ERROR) > 0) return true

        val jobs = ReadAction.compute<List<Job>, RuntimeException> {
            ArtifactCompileScope.getArtifactsToBuild(project, context.compileScope, true).flatMap { artifact ->
                findWebRoots(project, artifact).mapNotNull { root -> createJob(manager, artifact, root) }
            }
        }
        for (job in jobs) {
            try {
                val count = process(context, job)
                if (count > 0) context.addMessage(
                    CompilerMessageCategory.INFORMATION, "Maven Resource Overlay: $count file(s) updated in '${job.artifactName}'", null, -1, -1
                )
            } catch (e: ProcessCanceledException) {
                throw e
            } catch (e: Exception) {
                logger<MavenOverlayCompileTask>().warn("Failed for artifact ${job.artifactName}", e)
                warn(context, "'${job.artifactName}' failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        return true
    }

    /** Everything needed from the IDE, so that the file work can run outside the read action. */
    private class Job(
        val artifactName: String,
        val directory: Path,
        val plan: WarPlan,
        val filter: PlaceholderFilter,
        val charset: Charset,
        /** IDEA applies its own Maven support only to artifacts with the name given by the import. */
        val imported: Boolean
    )

    private fun createJob(manager: MavenProjectsManager, artifact: Artifact, root: WebRoot): Job? {
        val mavenProject = manager.findProject(root.module) ?: return null
        val config = mavenProject.getPluginConfiguration("org.apache.maven.plugins", "maven-war-plugin") ?: return null
        val plan = WarPlan.fromConfiguration(config, Path.of(mavenProject.directory))
        if (!plan.hasFiltering) return null
        return Job(
            artifactName = artifact.name,
            directory = root.directory,
            plan = plan,
            filter = PlaceholderFilter(MavenProperties(manager, mavenProject)::find, plan.escapeString),
            charset = mavenProject.sourceEncoding?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8,
            imported = artifact.name == MavenUtil.getArtifactName("war", root.module.name, true)
        )
    }

    private fun process(context: CompileContext, job: Job): Int {
        if (!Files.isDirectory(job.directory)) return 0
        val existing = Files.walk(job.directory).use { files -> files.filter(Files::isRegularFile).toList() }
            .map { job.directory.relativize(it).toString().replace('\\', '/') }
        var updated = 0
        for (path in job.plan.webResourcePaths() + existing) {
            ProgressManager.checkCanceled()
            val file = job.plan.find(path) ?: continue
            if (job.imported && file.handledByIdea) continue

            val target = job.directory.resolve(path)
            val expected = expectedContent(context, job, path, file)
            if (!Files.exists(target) || !expected.contentEquals(Files.readAllBytes(target))) {
                Files.createDirectories(target.parent)
                Files.write(target, expected)
                updated++
            }
        }
        return updated
    }

    private fun expectedContent(context: CompileContext, job: Job, path: String, file: WarFile): ByteArray {
        val raw = Files.readAllBytes(file.source)
        if (!file.filtered) return raw
        return try {
            job.filter.filter(job.charset.newDecoder().decode(ByteBuffer.wrap(raw)).toString()).toByteArray(job.charset)
        } catch (_: CharacterCodingException) {
            warn(context, "$path is not valid ${job.charset.name()}, copied without filtering")
            raw
        }
    }

    private fun warn(context: CompileContext, text: String) =
        context.addMessage(CompilerMessageCategory.WARNING, "Maven Resource Overlay: $text", null, -1, -1)
}
