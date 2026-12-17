plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.2.20"
    id("org.jetbrains.intellij.platform") version "2.10.2"
}

group = "ro.gs1.idea"
version = "2.0.0"

repositories {
    mavenCentral()
    maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies")
    intellijPlatform {
        defaultRepositories()
    }
}

// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    intellijPlatform {
        intellijIdeaUltimate("2025.2.1")
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Plugin.Maven)

        bundledPlugin("com.intellij.java")
        bundledPlugin("org.jetbrains.idea.maven")
        bundledPlugin("com.intellij.javaee")
        bundledPlugin("com.intellij.javaee.web")
    }

    testImplementation("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "252.25557"
        }

        // Change notes are in plugin.xml <change-notes>
    }

    pluginVerification {
        ides {
            recommended()
        }
    }

    publishing {
        token = providers.gradleProperty("intellijPublishToken")
    }
}

tasks {
    // Set the JVM compatibility versions
    withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

// Tests under **/platform/** run real IDEA builds and need a separate, slower task.
tasks.test { exclude("**/platform/**") }

intellijPlatformTesting {
    testIde {
        register("integrationTest") {
            task {
                description = "Runs platform tests with real IDEA builds"
                group = "verification"
                // Adds the Platform and Maven test frameworks declared above
                classpath += configurations["intellijPlatformTestDependencies"]
                include("**/platform/**")
                // The IDE itself logs errors unrelated to this plugin; don't fail or skip tests because of them
                systemProperty("intellij.testFramework.rethrow.logged.errors", "false")
                testLogging { events("passed", "skipped", "failed") }
            }
        }
    }
}

tasks.check { dependsOn("integrationTest") }
