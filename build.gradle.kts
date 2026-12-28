// Shared configuration of all modules. It lives here rather than in a build-logic build so that
// the only plugin to resolve, lock and verify is the formatter.

buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    alias(libs.plugins.spotless)
}

val javaVersion = libs.versions.java.get().toInt()
val junitBom = libs.junit.bom
val junitJupiter = libs.junit.jupiter
val junitLauncher = libs.junit.platform.launcher

allprojects {
    dependencyLocking {
        lockAllConfigurations()
        lockMode = LockMode.STRICT
    }
}

subprojects {
    apply(plugin = "java-library")

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(javaVersion)
        }
    }

    // Test resources only: the main class path of the modules carries no fixture.
    extensions.configure<SourceSetContainer> {
        named(SourceSet.TEST_SOURCE_SET_NAME) {
            resources.srcDir(rootProject.layout.projectDirectory.dir("fixtures"))
        }
    }

    dependencies {
        "testImplementation"(platform(junitBom))
        "testImplementation"(junitJupiter)
        "testRuntimeOnly"(junitLauncher)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release = javaVersion
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}

// The pattern stays inside the module directories: `**` would also match the worktrees that
// agents create under .claude/.
spotless {
    lineEndings = com.diffplug.spotless.LineEnding.UNIX
    java {
        target("*/src/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get())
    }
}
