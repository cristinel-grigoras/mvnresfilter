package ro.gs1s.mvnresfilter

import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.packaging.artifacts.Artifact
import com.intellij.packaging.artifacts.ArtifactManager
import com.intellij.packaging.elements.PackagingElement
import com.intellij.packaging.impl.artifacts.ArtifactUtil
import com.intellij.packaging.impl.artifacts.PackagingElementPath
import com.intellij.packaging.impl.artifacts.PackagingElementProcessor
import com.intellij.packaging.impl.elements.ArchivePackagingElement
import com.intellij.packaging.impl.elements.FacetBasedPackagingElement
import java.nio.file.Path

/** An unpacked web application inside an artifact's output and the module it comes from. */
data class WebRoot(val module: Module, val directory: Path)

/**
 * Finds web applications by the artifact's layout instead of its name, so own artifacts and
 * WARs unpacked inside an EAR work too. Packed archives are skipped. Needs a read action.
 */
fun findWebRoots(project: Project, artifact: Artifact): List<WebRoot> {
    val output = artifact.outputPath?.takeIf { it.isNotEmpty() } ?: return emptyList()
    if (artifact.rootElement is ArchivePackagingElement) return emptyList()
    val context = ArtifactManager.getInstance(project).resolvingContext
    val roots = LinkedHashSet<WebRoot>()
    ArtifactUtil.processPackagingElements(artifact, null, object : PackagingElementProcessor<PackagingElement<*>>() {
        override fun process(element: PackagingElement<*>, path: PackagingElementPath): Boolean {
            if (element is FacetBasedPackagingElement && path.parents.none { it is ArchivePackagingElement }) {
                element.findFacet(context)?.let { facet ->
                    roots += WebRoot(facet.module, Path.of(output).resolve(path.pathString.trim('/')))
                }
            }
            return true
        }
    }, context, true)
    return roots.toList()
}
