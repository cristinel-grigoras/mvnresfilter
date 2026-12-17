package ro.gs1s.mvnresfilter

import org.jdom.input.SAXBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.StringReader
import java.nio.file.Files

class WarPlanTest {
    @get:Rule val tmp = TemporaryFolder()
    private val base get() = tmp.root.toPath()

    private fun file(path: String) = base.resolve(path).also { Files.createDirectories(it.parent); Files.writeString(it, path) }
    private fun plan(config: String) =
        WarPlan.fromConfiguration(SAXBuilder().build(StringReader("<configuration>$config</configuration>")).rootElement, base)
    private fun res(dir: String, extra: String = "") = "<resource><directory>$dir</directory>$extra</resource>"

    @Test fun `first web resource wins, webapp folder is last`() {
        file("a/x.txt"); file("b/x.txt"); file("b/y.txt"); file("src/main/webapp/x.txt"); file("src/main/webapp/z.txt")
        val plan = plan("<webResources>${res("a")}${res("b")}</webResources>")
        assertEquals(base.resolve("a/x.txt"), plan.find("x.txt")!!.source)
        assertEquals(base.resolve("b/y.txt"), plan.find("y.txt")!!.source)
        assertEquals(base.resolve("src/main/webapp/z.txt"), plan.find("z.txt")!!.source)
        assertNull(plan.find("missing.txt"))
    }

    @Test fun `target path, includes and excludes are applied`() {
        file("a/in.txt"); file("a/out.txt")
        val plan = plan("<webResources>" + res("a", "<targetPath>/WEB-INF/</targetPath><includes><include>*.txt</include></includes>" +
            "<excludes><exclude>out.txt</exclude></excludes>") + "</webResources>")
        assertEquals(base.resolve("a/in.txt"), plan.find("WEB-INF/in.txt")!!.source)
        assertNull(plan.find("WEB-INF/out.txt"))
        assertNull(plan.find("in.txt"))
        assertEquals(setOf("WEB-INF/in.txt"), plan.webResourcePaths())
    }

    @Test fun `binary extensions are never filtered`() {
        file("a/i.PNG"); file("a/f.woff"); file("a/t.txt")
        val plan = plan("<nonFilteredFileExtensions><e>woff</e></nonFilteredFileExtensions><webResources>" +
            res("a", "<filtering>true</filtering>") + "</webResources>")
        assertFalse(plan.find("i.PNG")!!.filtered)
        assertFalse(plan.find("f.woff")!!.filtered)
        assertTrue(plan.find("t.txt")!!.filtered)
    }

    @Test fun `no work without filtering configuration`() {
        assertFalse(plan("").hasFiltering)
        assertFalse(plan("<webResources>${res("a")}</webResources>").hasFiltering)
        assertTrue(plan("<webResources>${res("a", "<filtering>true</filtering>")}</webResources>").hasFiltering)
        assertTrue(plan("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>").hasFiltering)
    }

    @Test fun `knows which files IDEA already handles in imported artifacts`() {
        file("solo/s.txt"); file("twice/t.txt"); file("src/main/webapp/WEB-INF/web.xml"); file("src/main/webapp/WEB-INF/jboss-web.xml")
        val f = "<filtering>true</filtering>"
        val plan = plan("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors><webResources>" +
            res("solo", f) + res("twice", f) + res("twice") + "</webResources>")
        assertTrue(plan.find("s.txt")!!.handledByIdea)
        assertFalse(plan.find("t.txt")!!.handledByIdea)
        assertTrue(plan.find("WEB-INF/web.xml")!!.handledByIdea)
        assertFalse(plan.find("WEB-INF/jboss-web.xml")!!.handledByIdea)
    }
}
