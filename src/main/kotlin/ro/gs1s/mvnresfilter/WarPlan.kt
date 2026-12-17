package ro.gs1s.mvnresfilter

import org.jdom.Element
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/** Where a file of the exploded WAR comes from, following maven-war-plugin rules. */
class WarFile(
    val source: Path,
    val filtered: Boolean,
    /** IDEA produces this file correctly by itself in artifacts imported from Maven. */
    val handledByIdea: Boolean
)

/**
 * The effective maven-war-plugin configuration. It comes from IDEA's Maven model, so profiles,
 * parents, pluginManagement and placeholders in paths are already applied.
 */
class WarPlan private constructor(
    private val webResources: List<WebResource>,
    private val webappDirectory: Path,
    private val filterDescriptors: Boolean,
    private val nonFilteredExtensions: Set<String>,
    val escapeString: String?
) {
    private class WebResource(
        val directory: Path,
        val targetPath: String,
        val filtering: Boolean,
        val includes: List<AntPattern>,
        val excludes: List<AntPattern>
    ) {
        fun find(relativePath: String): Path? {
            if (!relativePath.startsWith(targetPath)) return null
            val path = relativePath.removePrefix(targetPath)
            if (includes.isNotEmpty() && includes.none { it.matches(path) }) return null
            if (excludes.any { it.matches(path) }) return null
            return directory.resolve(path).takeIf(Files::isRegularFile)
        }

        fun relativePaths(): List<String> {
            if (!Files.isDirectory(directory)) return emptyList()
            return Files.walk(directory).use { files -> files.filter(Files::isRegularFile).toList() }
                .map { targetPath + directory.relativize(it).toString().replace('\\', '/') }
                .filter { find(it) != null }
        }
    }

    val hasFiltering: Boolean get() = filterDescriptors || webResources.any { it.filtering }

    /** Paths in the WAR of all files that come from web resources. */
    fun webResourcePaths(): Set<String> = webResources.flatMapTo(LinkedHashSet()) { it.relativePaths() }

    /** Maven copies web resources first, in order, and never overwrites; the webapp folder comes last. */
    fun find(relativePath: String): WarFile? {
        for (resource in webResources) {
            val source = resource.find(relativePath) ?: continue
            return WarFile(source, resource.filtering && canFilter(source), isReadByIdea(resource.directory))
        }
        val source = webappDirectory.resolve(relativePath).takeIf(Files::isRegularFile) ?: return null
        val filtered = filterDescriptors && relativePath in DESCRIPTORS
        return WarFile(source, filtered, handledByIdea = !filtered || relativePath == WEB_XML)
    }

    /** IDEA keeps one setting per folder, so it gets folders that are configured more than once wrong. */
    private fun isReadByIdea(directory: Path) =
        directory != webappDirectory && webResources.count { it.directory == directory } == 1

    private fun canFilter(file: Path) = file.extension.lowercase() !in nonFilteredExtensions

    companion object {
        private const val WEB_XML = "WEB-INF/web.xml"

        /**
         * Files filtered by `filteringDeploymentDescriptors`. Maven itself only does web.xml; the server
         * descriptors are this plugin's addition. Other XML files are not touched, because `${...}` in
         * them may be meant for the application at runtime (for example Spring).
         */
        private val DESCRIPTORS = setOf(
            WEB_XML,
            "WEB-INF/jboss-web.xml", "WEB-INF/jboss-deployment-structure.xml", "WEB-INF/jboss-ejb3.xml",
            "WEB-INF/jboss-webservices.xml", "WEB-INF/jboss-all.xml", "WEB-INF/ejb-jar.xml",
            "WEB-INF/glassfish-web.xml", "WEB-INF/payara-web.xml", "WEB-INF/sun-web.xml",
            "WEB-INF/weblogic.xml", "WEB-INF/ibm-web-bnd.xml", "WEB-INF/ibm-web-ext.xml",
            "WEB-INF/jetty-web.xml", "WEB-INF/resin-web.xml",
            "META-INF/context.xml", "META-INF/jboss-all.xml"
        )

        /** Always excluded by Maven's filtering component. */
        private val BINARY_EXTENSIONS = setOf("jpg", "jpeg", "gif", "bmp", "png")

        fun fromConfiguration(config: Element, baseDirectory: Path): WarPlan {
            fun directory(path: String) = baseDirectory.resolve(path).normalize()
            return WarPlan(
                webResources = config.getChild("webResources")?.children.orEmpty().mapNotNull { resource ->
                    val path = resource.text("directory") ?: return@mapNotNull null
                    val target = resource.text("targetPath").orEmpty().replace('\\', '/').trim('/')
                    WebResource(
                        directory = directory(path),
                        targetPath = if (target.isEmpty() || target == ".") "" else "$target/",
                        filtering = resource.text("filtering").toBoolean(),
                        includes = resource.list("includes").map(::AntPattern),
                        excludes = resource.list("excludes").map(::AntPattern)
                    )
                },
                webappDirectory = directory(config.text("warSourceDirectory") ?: "src/main/webapp"),
                filterDescriptors = config.text("filteringDeploymentDescriptors").toBoolean(),
                nonFilteredExtensions = BINARY_EXTENSIONS + config.list("nonFilteredFileExtensions").map { it.lowercase() },
                escapeString = config.text("escapeString")
            )
        }

        private fun Element.text(name: String) = getChildTextTrim(name)?.takeIf { it.isNotEmpty() }
        private fun Element.list(name: String) =
            getChild(name)?.children.orEmpty().map { it.textTrim }.filter { it.isNotEmpty() }
    }
}
