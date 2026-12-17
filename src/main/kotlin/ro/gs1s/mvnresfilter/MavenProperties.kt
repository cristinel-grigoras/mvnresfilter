package ro.gs1s.mvnresfilter

import com.intellij.openapi.diagnostic.logger
import org.jetbrains.idea.maven.project.MavenProject
import org.jetbrains.idea.maven.project.MavenProjectsManager
import org.jetbrains.idea.maven.utils.MavenUtil
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/** Looks up filtering values in IDEA's Maven model, in the order IDEA's own resource filtering uses. */
class MavenProperties(manager: MavenProjectsManager, private val mavenProject: MavenProject) {

    private val properties = Properties().apply {
        for (file in mavenProject.filterPropertiesFiles) {
            try {
                Files.newInputStream(Path.of(file)).use(::load)
            } catch (e: Exception) {
                logger<MavenProperties>().warn("Cannot read Maven filter file $file", e)
            }
        }
        putAll(mavenProject.properties)
        setProperty("settings.localRepository", mavenProject.localRepositoryPath.toAbsolutePath().toString())
        MavenUtil.getModuleJreHome(manager, mavenProject)?.let { setProperty("java.home", it) }
        MavenUtil.getModuleJavaVersion(manager, mavenProject)?.let { setProperty("java.version", it) }
    }

    fun find(name: String): String? {
        properties.getProperty(name)?.let { return it }
        val field = name.removePrefix("pom.").removePrefix("project.")
        when (field) {
            "basedir" -> return mavenProject.directory
            "parent.groupId" -> return mavenProject.parentId?.groupId
            "parent.artifactId" -> return mavenProject.parentId?.artifactId
            "parent.version" -> return mavenProject.parentId?.version
        }
        if (name.startsWith("env.")) return System.getenv(name.removePrefix("env."))
        return System.getProperty(name) ?: mavenProject.modelMap[field]
    }
}
