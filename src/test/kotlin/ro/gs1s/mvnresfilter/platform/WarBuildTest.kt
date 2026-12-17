package ro.gs1s.mvnresfilter.platform

import com.intellij.maven.testFramework.MavenCompilingTestCase
import com.intellij.openapi.application.edtWriteAction
import com.intellij.openapi.module.ModuleManager
import com.intellij.packaging.artifacts.ArtifactManager
import com.intellij.packaging.elements.PackagingElementFactory
import com.intellij.packaging.impl.artifacts.ArtifactUtil
import com.intellij.packaging.impl.artifacts.JarArtifactType
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile

/**
 * Real IDEA builds (external build process) with the plugin active.
 * IDEA handles most of maven-war-plugin itself; these tests cover both that the plugin
 * leaves those results alone and that it fills the gaps.
 */
class WarBuildTest : MavenCompilingTestCase() {

    private val d = "$"

    private val profiles = """
        <profiles>
            <profile><id>dev</id><properties><env>DEV</env></properties></profile>
            <profile><id>prod</id><properties><env>PROD</env></properties></profile>
        </profiles>
    """

    @Test
    fun testJarContainsValuesOfSelectedProfile() = runBlocking {
        createProjectPom("""
            <groupId>com.test</groupId><artifactId>my-lib</artifactId><version>1</version>
            <build><resources><resource>
                <directory>src/main/resources</directory><filtering>true</filtering>
            </resource></resources></build>
            $profiles
        """)
        createProjectSubFile("src/main/resources/app.properties", "env=$d{env}")

        import("dev")
        val jar = createJarArtifact("my-lib")
        buildArtifacts("my-lib:jar")
        assertEquals("env=DEV", readFromJar(jar, "app.properties"))

        import("prod")
        buildArtifacts("my-lib:jar")
        assertEquals("env=PROD", readFromJar(jar, "app.properties"))
    }

    @Test
    fun testWarWebResourcesOfSelectedProfile() = runBlocking {
        createProjectPom("""
            <groupId>com.test</groupId><artifactId>my-war</artifactId><version>1</version>
            <packaging>war</packaging>
            <build><plugins><plugin>
                <groupId>org.apache.maven.plugins</groupId><artifactId>maven-war-plugin</artifactId>
                <configuration>
                    <filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>
                    <webResources><resource>
                        <directory>overlay/$d{env}</directory><filtering>true</filtering>
                        <targetPath>WEB-INF</targetPath>
                    </resource></webResources>
                </configuration>
            </plugin></plugins></build>
            $profiles
        """)
        createProjectSubFile("src/main/webapp/WEB-INF/web.xml", "<web-app>$d{env}</web-app>")
        createProjectSubFile("src/main/webapp/WEB-INF/jboss-web.xml", "<jboss-web>$d{env}</jboss-web>")
        createProjectSubFile("overlay/DEV/k.json", "dev $d{env}")
        createProjectSubFile("overlay/PROD/k.json", "prod $d{env}")

        for ((profile, value) in listOf("dev" to "DEV", "prod" to "PROD")) {
            import(profile)
            val files = buildWar()
            assertEquals("$profile $value", files["WEB-INF/k.json"])
            assertEquals("<web-app>$value</web-app>", files["WEB-INF/web.xml"])
            assertEquals("<jboss-web>$value</jboss-web>", files["WEB-INF/jboss-web.xml"])
        }
    }


    private val warHead = "<groupId>com.test</groupId><artifactId>my-war</artifactId><version>1</version><packaging>war</packaging>"
    private fun warCfg(c: String) = "<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-war-plugin</artifactId><configuration>$c</configuration></plugin></plugins></build>"
    private fun overlay(dir: String) = "<webResources><resource><directory>$dir</directory><filtering>true</filtering></resource></webResources>"
    private fun explodedWar(name: String? = null) = ArtifactManager.getInstance(project).artifacts
        .filter { it.artifactType.id == "exploded-war" }.single { name == null || it.name == name }

    /** Builds the exploded WAR and returns relative path -> content, without the generated manifest. */
    private fun buildWar(name: String? = null): Map<String, String> {
        val artifact = explodedWar(name)
        buildArtifacts(artifact.name)
        return filesOf(Path.of(artifact.outputPath!!))
    }

    private fun filesOf(out: Path): Map<String, String> {
        return Files.walk(out).use { s ->
            s.filter(Files::isRegularFile).filter { !it.endsWith("MANIFEST.MF") }.toList()
        }.associate { out.relativize(it).toString().replace('\\', '/') to String(Files.readAllBytes(it)) }
    }

    @Test
    fun testWarConfigInsideProfileAndNoStaleFiles() = runBlocking {
        createProjectPom(warHead + "<profiles>" + listOf("dev", "prod").joinToString("") {
            "<profile><id>$it</id><properties><env>$it</env></properties>" +
                warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>" + overlay("profiles/$it")) + "</profile>"
        } + "</profiles>")
        createProjectSubFile("src/main/webapp/WEB-INF/web.xml", "<web-app>$d{env}</web-app>")
        createProjectSubFile("src/main/webapp/same.txt", "base")
        createProjectSubFile("profiles/dev/same.txt", "dev $d{env}")
        createProjectSubFile("profiles/prod/same.txt", "prod $d{env}")
        createProjectSubFile("profiles/dev/only-dev.txt", "dev")
        import("dev")
        assertEquals(mapOf("WEB-INF/web.xml" to "<web-app>dev</web-app>", "same.txt" to "dev dev", "only-dev.txt" to "dev"), buildWar())
        import("prod")
        assertEquals(mapOf("WEB-INF/web.xml" to "<web-app>prod</web-app>", "same.txt" to "prod prod"), buildWar())
    }

    @Test
    fun testWebXmlFilteredWithoutWebResources() = runBlocking {
        createProjectPom(warHead + warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>") + profiles)
        createProjectSubFile("src/main/webapp/WEB-INF/web.xml", "<web-app>$d{env}</web-app>")
        import("dev")
        assertEquals("<web-app>DEV</web-app>", buildWar()["WEB-INF/web.xml"])
    }

    /** IDEA binds its Maven settings to the imported artifact name only. */
    @Test
    fun testArtifactWithOwnNameIsFiltered() = runBlocking {
        createProjectPom(warHead + warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>" + overlay("overlay")) + profiles)
        createProjectSubFile("src/main/webapp/WEB-INF/web.xml", "<web-app>$d{env}</web-app>")
        createProjectSubFile("overlay/k.txt", "$d{env}")
        import("dev")
        createExplodedCopy("custom")
        assertEquals(mapOf("WEB-INF/web.xml" to "<web-app>DEV</web-app>", "k.txt" to "DEV"), buildWar("custom"))
        import("prod")
        assertEquals(mapOf("WEB-INF/web.xml" to "<web-app>PROD</web-app>", "k.txt" to "PROD"), buildWar("custom"))
    }

    /** Standard Maven way to filter any webapp file; IDEA keeps the raw copy when descriptors are filtered too. */
    @Test
    fun testFilteredWebResourceOnWebappFolder() = runBlocking {
        createProjectPom(warHead + warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors><webResources><resource><directory>src/main/webapp</directory><filtering>true</filtering>" +
            "<includes><include>js/**/*.js</include></includes></resource></webResources>") + profiles)
        createProjectSubFile("src/main/webapp/js/a.js", "a=$d{env}")
        createProjectSubFile("src/main/webapp/js/deep/b.js", "b=@env@")
        createProjectSubFile("src/main/webapp/other.txt", "$d{env}")
        import("dev")
        assertEquals(mapOf("js/a.js" to "a=DEV", "js/deep/b.js" to "b=DEV", "other.txt" to "$d{env}"), buildWar())
        import("prod")
        assertEquals(mapOf("js/a.js" to "a=PROD", "js/deep/b.js" to "b=PROD", "other.txt" to "$d{env}"), buildWar())
    }

    /** IDEA looks settings up by folder, so the second entry for the same folder is lost. */
    @Test
    fun testTwoWebResourcesOnSameFolder() = runBlocking {
        fun res(filtering: Boolean, file: String) = "<resource><directory>shared</directory><filtering>$filtering</filtering>" +
            "<includes><include>$file</include></includes></resource>"
        createProjectPom(warHead + warCfg("<webResources>" + res(false, "raw.txt") + res(true, "filtered.txt") + "</webResources>") + profiles)
        createProjectSubFile("src/main/webapp/index.html", "x")
        createProjectSubFile("shared/raw.txt", "$d{env}")
        createProjectSubFile("shared/filtered.txt", "$d{env}")
        import("dev")
        assertEquals(mapOf("index.html" to "x", "raw.txt" to "$d{env}", "filtered.txt" to "DEV"), buildWar())
    }

    @Test
    fun testOwnWarSourceDirectory() = runBlocking {
        createProjectPom(warHead + warCfg("<warSourceDirectory>www</warSourceDirectory>" +
            "<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>") + profiles)
        createProjectSubFile("www/WEB-INF/jboss-web.xml", "$d{env}")
        createProjectSubFile("www/META-INF/context.xml", "$d{env}")
        import("dev")
        assertEquals(mapOf("WEB-INF/jboss-web.xml" to "DEV", "META-INF/context.xml" to "DEV"), buildWar())
    }

    /** $d{...} in other XML files may belong to the application (e.g. Spring), so they stay as they are. */
    @Test
    fun testOnlyKnownDescriptorsAreFilteredByDefault() = runBlocking {
        createProjectPom(warHead + warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>") + profiles)
        createProjectSubFile("src/main/webapp/WEB-INF/applicationContext.xml", "$d{env}")
        createProjectSubFile("src/main/webapp/WEB-INF/jboss-deployment-structure.xml", "$d{env}")
        import("dev")
        assertEquals(mapOf("WEB-INF/applicationContext.xml" to "$d{env}", "WEB-INF/jboss-deployment-structure.xml" to "DEV"), buildWar())
    }

    @Test
    fun testNothingFilteredWhenNotConfigured() = runBlocking {
        createProjectPom(warHead + profiles)
        createProjectSubFile("src/main/webapp/WEB-INF/jboss-web.xml", "$d{env}")
        import("dev")
        assertEquals(mapOf("WEB-INF/jboss-web.xml" to "$d{env}"), buildWar())
    }

    /** A descriptor supplied by an overlay folder wins over the one in the webapp folder. */
    @Test
    fun testOverlayDescriptorWins() = runBlocking {
        createProjectPom(warHead + warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>" + overlay("overlay")) + profiles)
        createProjectSubFile("src/main/webapp/WEB-INF/jboss-web.xml", "webapp $d{env}")
        createProjectSubFile("overlay/WEB-INF/jboss-web.xml", "overlay $d{env}")
        import("dev")
        assertEquals(mapOf("WEB-INF/jboss-web.xml" to "overlay DEV"), buildWar())
    }

    @Test
    fun testWarInsideExplodedEar() = runBlocking {
        createProjectPom("<groupId>com.test</groupId><artifactId>par</artifactId><version>1</version><packaging>pom</packaging>" +
            "<modules><module>web</module><module>app</module></modules>" + profiles)
        val parent = "<parent><groupId>com.test</groupId><artifactId>par</artifactId><version>1</version></parent>"
        createModulePom("web", parent + "<artifactId>web</artifactId><packaging>war</packaging>" +
            warCfg("<filteringDeploymentDescriptors>true</filteringDeploymentDescriptors>" + overlay("overlay")))
        createModulePom("app", parent + "<artifactId>app</artifactId><packaging>ear</packaging><dependencies><dependency>" +
            "<groupId>com.test</groupId><artifactId>web</artifactId><version>1</version><type>war</type></dependency></dependencies>" +
            "<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-ear-plugin</artifactId><configuration><modules>" +
            "<webModule><groupId>com.test</groupId><artifactId>web</artifactId><unpack>true</unpack></webModule></modules></configuration></plugin></plugins></build>")
        createProjectSubFile("web/src/main/webapp/WEB-INF/jboss-web.xml", "$d{env}")
        createProjectSubFile("web/overlay/k.txt", "$d{env}")
        import("dev")
        val ear = ArtifactManager.getInstance(project).artifacts.single { it.artifactType.id == "exploded-ear" }
        buildArtifacts(ear.name)
        val files = filesOf(Path.of(ear.outputPath!!))
        println("EAR $files")
        assertEquals("DEV", files.entries.single { it.key.endsWith("WEB-INF/jboss-web.xml") }.value)
        assertEquals("DEV", files.entries.single { it.key.endsWith("k.txt") }.value)
    }

    @Test
    fun testParentPomPluginManagementAndFilterFiles() = runBlocking {
        createProjectPom("<groupId>com.test</groupId><artifactId>par</artifactId><version>1</version><packaging>pom</packaging>" +
            "<modules><module>web</module></modules><properties><fromParent>P</fromParent><a>$d{b}</a><b>$d{fromParent}</b></properties>" +
            "<build><pluginManagement><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-war-plugin</artifactId><configuration>" +
            overlay("overlay/$d{env}") + "</configuration></plugin></plugins></pluginManagement></build>" + profiles)
        createModulePom("web", "<parent><groupId>com.test</groupId><artifactId>par</artifactId><version>1</version></parent>" +
            "<artifactId>web</artifactId><packaging>war</packaging>" +
            "<build><filters><filter>f/$d{env}.properties</filter></filters><resources><resource><directory>src/main/resources</directory><filtering>true</filtering></resource></resources></build>")
        createProjectSubFile("web/f/DEV.properties", "ff=FILTER")
        createProjectSubFile("web/src/main/webapp/index.html", "x")
        createProjectSubFile("web/src/main/resources/r.properties", "$d{env} $d{a} $d{ff} @env@ $d{project.parent.artifactId}")
        createProjectSubFile("web/overlay/DEV/k.txt", "$d{env} $d{a} $d{ff} @env@")
        import("dev")
        val files = buildWar()
        assertEquals("DEV P FILTER DEV", files["k.txt"])
        assertEquals("DEV P FILTER DEV par", files["WEB-INF/classes/r.properties"])
    }

    private suspend fun createExplodedCopy(name: String) = edtWriteAction {
        val manager = ArtifactManager.getInstance(project)
        val original = explodedWar()
        val copy = manager.addArtifact(name, original.artifactType, ArtifactUtil.copyFromRoot(original.rootElement, project))
        val model = manager.createModifiableModel()
        model.getOrCreateModifiableArtifact(copy).outputPath = projectPath.resolve("out/$name").toString()
        model.commit()
    }

    private suspend fun import(vararg ids: String) = doImportProjectsAsync(listOf(projectPom), true, *ids)

    private suspend fun createJarArtifact(moduleName: String): Path {
        val output = projectPath.resolve("out/artifacts")
        edtWriteAction {
            val module = ModuleManager.getInstance(project).findModuleByName(moduleName)!!
            val factory = PackagingElementFactory.getInstance()
            val root = factory.createArchive("$moduleName.jar")
            root.addOrFindChild(factory.createModuleOutput(module))
            ArtifactManager.getInstance(project).addArtifact("$moduleName:jar", JarArtifactType.getInstance(), root)
                .let { artifact ->
                    val model = ArtifactManager.getInstance(project).createModifiableModel()
                    model.getOrCreateModifiableArtifact(artifact).outputPath = output.toString()
                    model.commit()
                }
        }
        return output.resolve("$moduleName.jar")
    }

    private fun readFromJar(jar: Path, entry: String): String = ZipFile(jar.toFile()).use { zip ->
        zip.getInputStream(zip.getEntry(entry)).readBytes().decodeToString()
    }
}
