import java.time.Duration

plugins {
    application
}

// JavaFX publishes one jar per platform, told apart by the Maven classifier.
val javafxPlatforms = listOf("mac-aarch64", "linux", "linux-aarch64")
val javafxModules = listOf(libs.javafx.base, libs.javafx.graphics, libs.javafx.controls)
val incubatorModules = listOf(libs.jfx.incubator.input, libs.jfx.incubator.richtext)

val hostOs = providers.systemProperty("os.name").get()
val hostArch = providers.systemProperty("os.arch").get()
val hostPlatform =
    when {
        hostOs == "Mac OS X" && hostArch == "aarch64" -> "mac-aarch64"
        hostOs == "Linux" && hostArch == "amd64" -> "linux"
        hostOs == "Linux" && hostArch == "aarch64" -> "linux-aarch64"
        else -> throw GradleException("No JavaFX platform configured for $hostOs $hostArch")
    }

// Not on any class path. Writing gradle/verification-metadata.xml resolves every configuration, so
// this one makes a single host record the artifacts of all supported platforms.
val javafxAllPlatforms = configurations.create("javafxAllPlatforms") {
    isCanBeConsumed = false
}

// Not transitive: the POMs also pull in the jars without classifier, which are empty and would put
// automatic modules on the module path. All modules are therefore listed.
fun addJavafx(
    configuration: String,
    platform: String,
    modules: List<Provider<MinimalExternalModuleDependency>> = javafxModules,
) =
    modules.forEach { module ->
        dependencies.addProvider(
            configuration,
            dependencies.variantOf(module) { classifier(platform) },
            Action<ExternalModuleDependency> { isTransitive = false },
        )
    }

addJavafx("implementation", hostPlatform)
javafxPlatforms.forEach {
    addJavafx(javafxAllPlatforms.name, it)
    addJavafx(javafxAllPlatforms.name, it, incubatorModules)
}

dependencies {
    implementation(project(":org-core"))
    implementation(project(":store"))
    implementation(project(":engine"))
}

// Prototypes (M0-T05, M0-T07). A source set of its own, which the main one does not know: nothing in
// it, and none of its libraries, reaches the jar or the application image. It sees JavaFX and the
// stylesheets of the application; the tests see it, so `check` compiles it with the rules of the
// other sources.
val spike = sourceSets.create("spike")
addJavafx(spike.implementationConfigurationName, hostPlatform)
addJavafx(spike.implementationConfigurationName, hostPlatform, incubatorModules)
configurations.testImplementation {
    extendsFrom(configurations[spike.implementationConfigurationName])
}

dependencies {
    add(spike.implementationConfigurationName, libs.richtextfx)
    add(spike.runtimeOnlyConfigurationName, sourceSets.main.get().output)
    testImplementation(spike.output)
}

val spikeModules = "javafx.controls,jfx.incubator.richtext"

/** JavaFX supports only the module path and warns when it is loaded from the class path. */
fun isJavafxJar(file: File) =
    file.name.startsWith("javafx-") || file.name.startsWith("jfx-incubator-")

/** Runs a prototype with JavaFX on the module path and the rest on the class path. */
fun registerSpike(name: String, main: String, about: String) =
    tasks.register<JavaExec>(name) {
        group = "verification"
        description = "$about; --args=--help lists the options."
        val spikeClasspath = spike.runtimeClasspath
        val javafxJars = spikeClasspath.filter(::isJavafxJar)
        classpath = spikeClasspath.filter { !isJavafxJar(it) }
        inputs.files(javafxJars)
            .withPropertyName("javafx")
            .withNormalizer(ClasspathNormalizer::class)
        jvmArgumentProviders.add(
            CommandLineArgumentProvider {
                listOf("--module-path", javafxJars.asPath, "--add-modules", spikeModules)
            },
        )
        jvmArgs("--enable-native-access=javafx.graphics")
        mainClass = main
    }

registerSpike(
    "timeGridSpike",
    "orgami.app.spike.timegrid.TimeGridSpike",
    "Time grid prototype (M0-T05)",
)
registerSpike(
    "noteEditorSpike",
    "orgami.app.spike.editor.NoteEditorSpike",
    "Note editor prototype (M0-T07)",
)

// UI tests run on the headless platform of JavaFX: no window, no display needed (M0-T06).
tasks.test {
    // The module orgami.app itself stays on the class path with its tests, as in the other modules.
    val testClasspath = classpath
    val javafxJars = testClasspath.filter(::isJavafxJar)
    classpath = testClasspath.filter { !isJavafxJar(it) }
    inputs.files(javafxJars).withPropertyName("javafx").withNormalizer(ClasspathNormalizer::class)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("--module-path", javafxJars.asPath, "--add-modules", spikeModules)
        },
    )
    jvmArgs("--enable-native-access=javafx.graphics")

    systemProperty("glass.platform", "headless")
    // The hardware pipelines do not work with the headless platform (JDK-8382148).
    systemProperty("prism.order", "sw")

    // Not that of the user: no test can reach the files of the application or a folder of Org files
    // by a default. HeadlessFx checks it.
    systemProperty("user.home", layout.buildDirectory.dir("test-home").get().asFile.path)

    // Images of the interface for whoever reviews it (orgami.app.testing.Snapshots). Declared, so
    // that the tests run again when the images are missing.
    outputs.dir(layout.buildDirectory.dir("snapshots")).withPropertyName("snapshots")

    // Last resort: the waits of the tests have their own, shorter limits.
    timeout = Duration.ofMinutes(5)

    // The output of the test JVM is shown so that no JavaFX warning goes unnoticed.
    testLogging {
        events("passed", "skipped", "failed", "standardOut", "standardError")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

application {
    mainModule = "orgami.app"
    mainClass = "orgami.app.shell.Main"
    // JavaFX loads its native libraries itself; without this the JDK prints a warning.
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

apply(from = "packaging/packaging.gradle.kts")
