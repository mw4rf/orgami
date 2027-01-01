import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

plugins {
    application
}

// JavaFX publishes one jar per platform, told apart by the Maven classifier.
val javafxPlatforms = listOf("mac-aarch64", "mac", "linux", "linux-aarch64", "win")
val javafxModules = listOf(libs.javafx.base, libs.javafx.graphics, libs.javafx.controls)
val incubatorModules = listOf(libs.jfx.incubator.input, libs.jfx.incubator.richtext)

val hostOs = providers.systemProperty("os.name").get()
val hostArch = providers.systemProperty("os.arch").get()
val hostPlatform =
    when {
        hostOs == "Mac OS X" && hostArch == "aarch64" -> "mac-aarch64"
        hostOs == "Mac OS X" && hostArch == "x86_64" -> "mac"
        hostOs == "Linux" && hostArch == "amd64" -> "linux"
        hostOs == "Linux" && hostArch == "aarch64" -> "linux-aarch64"
        // "Windows 11", "Windows Server 2025"
        hostOs.startsWith("Windows") && hostArch == "amd64" -> "win"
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
    // The repositories that the tests of the engine make (VersionsStory), for those of the windows.
    testImplementation(files("../engine/build/classes/java/test") { builtBy(":engine:compileTestJava") })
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
    // A program of the user for the questions of ssh takes the place of ours, and would be started.
    environment.keys.removeAll(setOf("SSH_ASKPASS", "GIT_ASKPASS"))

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
    // Asks macOS for the names of EventKit, and for nothing else (EventKitNamesOnThisSystemTest,
    // plan/SAFETY.md §10). Only when it is asked for: no other test calls native code of orgami.
    if (providers.gradleProperty("orgami.native.names").orNull == "ask") {
        systemProperty("orgami.native.names", "ask")
        // The tests and the classes that they test are on the class path.
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        doNotTrackState("The answer is that of the system.")
    }
    // Said here although it is the default: a run that needs more keeps the windows of tests that
    // have ended (ClosedWindowTest). The timer of JavaFX then dies, and every later wait fails.
    maxHeapSize = "512m"

    systemProperty("glass.platform", "headless")
    // The hardware pipelines do not work with the headless platform (JDK-8382148).
    systemProperty("prism.order", "sw")

    // Not that of the user: no test can reach the files of the application or a folder of Org files
    // by a default. HeadlessFx checks it.
    val testHome = layout.buildDirectory.dir("test-home").get().asFile
    systemProperty("user.home", testHome.path)
    // On Windows and on Linux the place of these files comes from the environment first.
    environment("APPDATA", testHome.resolve("AppData/Roaming").path)
    environment("XDG_DATA_HOME", testHome.resolve(".local/share").path)

    // What the test of the exact text of the editor reads (orgami.app.editor.text.ExactTextTest).
    inputs.dir(rootProject.layout.projectDirectory.dir("fixtures")).withPropertyName("fixtures")
    inputs.dir(rootProject.layout.projectDirectory.dir("oracle/cases")).withPropertyName("oracleCases")

    // The pairs of texts that the tests of the engine generate (MarkBuilderTest).
    val examples = rootProject.layout.projectDirectory.dir("plan/examples")
    systemProperty("orgami.oracle.directory", rootProject.file("oracle").path)
    systemProperty("orgami.examples.directory", examples.asFile.path)
    inputs.dir(examples).withPropertyName("examples")

    // Images of the interface for whoever reviews it (orgami.app.testing.Snapshots). Declared, so
    // that the tests run again when the images are missing.
    outputs.dir(layout.buildDirectory.dir("snapshots")).withPropertyName("snapshots")

    // The generated files of ./og package measure, for the measures in the window (PerformanceTest),
    // and what it measured.
    val benchFiles = project(":org-core").layout.buildDirectory.dir("bench-workspace").get().asFile
    dependsOn(":org-core:benchWorkspace")
    inputs.dir(benchFiles).withPropertyName("benchFiles").withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("orgami.bench.workspace", benchFiles.path)
    outputs.dir(layout.buildDirectory.dir("measures")).withPropertyName("measures")

    // Every key of the preferences, which the window must be able to write (PreferencesWindowTest).
    inputs.file("../engine/src/test/resources/orgami/engine/preferences/every-key.toml")
        .withPropertyName("everyKey")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)

    // The icons of the packages, which must be those of the windows (AppIconTest).
    inputs.dir("packaging/icons")
        .withPropertyName("packageIcons")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    // The commands as the user reads about them (DocumentedCommandsTest).
    inputs.file("../docs/keyboard.md")
        .withPropertyName("keyboardPage")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)

    // The tokens of a palette, and the one that the page gives as an example (ColorPaletteTest).
    inputs.file("../docs/configuration.md")
        .withPropertyName("configurationPage")
        .withPathSensitivity(PathSensitivity.NAME_ONLY)

    // Last resort: the waits of the tests have their own, shorter limits. The tests take 20
    // to 35 minutes, the latter when other builds share the machine. A slow machine may give more,
    // see .github/workflows/systems.yml.
    timeout = Duration.ofMinutes(
        providers.environmentVariable("ORGAMI_APP_TEST_MINUTES").map(String::toLong).getOrElse(60L),
    )

    // The output of the test JVM is shown so that no JavaFX warning goes unnoticed.
    testLogging {
        events("passed", "skipped", "failed", "standardOut", "standardError")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// JavaFX loads its native libraries itself, and orgami.app.platform calls those of macOS (DEC-033);
// without this the JDK prints a warning.
val nativeAccess = "--enable-native-access=javafx.graphics,orgami.app"

application {
    mainModule = "orgami.app"
    mainClass = "orgami.app.shell.Main"
    applicationDefaultJvmArgs = listOf(nativeAccess)
}

// Without a bundle macOS would show the icon of Java in the Dock.
if (hostPlatform.startsWith("mac")) {
    tasks.named<JavaExec>("run") { jvmArgs("-Xdock:icon=${file("packaging/icons/orgami.icns")}") }
}

/**
 * Runs the real `Main` in a JVM of its own, on the headless platform and on copies of examples, until
 * its first page is shown. What it needs to stay off the screen and away from the files of the user
 * is fixed here, and `Main` refuses to run this check without the headless platform.
 */
abstract class StartCheck : JavaExec() {
    @get:Inject abstract val fileSystem: FileSystemOperations

    /** Copied to the data directory of the application. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val data: ConfigurableFileCollection

    /** Copied to the folder that is opened; no folder is opened if there are none. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val orgFiles: ConfigurableFileCollection

    /** Copied to the home directory of the user. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val homeFiles: ConfigurableFileCollection

    /** What the line of the report must match. */
    @get:Input abstract val report: Property<String>

    /**
     * What a line of the log file must have. If it is set, `state.toml` is a directory, which cannot
     * be read: a start that goes well logs nothing.
     */
    @get:Input @get:Optional abstract val logged: Property<String>

    @get:OutputDirectory abstract val area: DirectoryProperty

    override fun exec() {
        val root = area.get().asFile
        fileSystem.delete { delete(root) }
        val dataDir = root.resolve("data")
        val workspace = root.resolve("workspace")
        val home = root.resolve("home")
        listOf(dataDir, workspace, home).forEach { it.mkdirs() }
        fileSystem.copy { from(data); into(dataDir) }
        fileSystem.copy { from(orgFiles); into(workspace) }
        fileSystem.copy { from(homeFiles); into(home) }
        val state = dataDir.resolve("state.toml")
        if (logged.isPresent) {
            state.mkdirs()
        }

        systemProperty("glass.platform", "headless")
        // The hardware pipelines do not work with the headless platform (JDK-8382148).
        systemProperty("prism.order", "sw")
        systemProperty("user.home", home.path)
        systemProperty("orgami.data", dataDir.path)
        if (!orgFiles.isEmpty) {
            systemProperty("orgami.workspace", workspace.path)
        }
        setArgs(listOf("--smoke"))
        val output = ByteArrayOutputStream()
        standardOutput = output
        val errors = ByteArrayOutputStream()
        errorOutput = errors
        super.exec()

        val text = output.toString(Charsets.UTF_8).trim()
        val messages = errors.toString(Charsets.UTF_8)
        System.err.print(messages)
        if (!Regex(report.get()).matches(text)) {
            throw GradleException("Unexpected report of the start: $text")
        }
        // The class that logs what is wrong with a stylesheet, such as one that is not found.
        if ("com.sun.javafx.css" in messages) {
            throw GradleException("The start had a problem with a stylesheet")
        }
        if (logged.isPresent) {
            val log = dataDir.resolve("logs/orgami.log")
            if (!log.isFile || log.readLines().none { logged.get() in it }) {
                throw GradleException("The start did not log what it should in $log")
            }
        } else if (!state.isFile) {
            throw GradleException("The start left no state.toml in $dataDir")
        }
        // JavaFX unpacks its native libraries there.
        val expected = homeFiles.files.map { it.name } + ".openjfx"
        val touched = home.list().orEmpty().filter { it !in expected }
        if (touched.isNotEmpty()) {
            throw GradleException("The start wrote in the home directory: $touched")
        }
        logger.quiet(text)
    }
}

fun registerStartCheck(name: String, about: String, configure: StartCheck.() -> Unit) =
    tasks.register<StartCheck>(name) {
        group = "verification"
        description = about
        // Modules on the module path, as in the application image.
        classpath = files(tasks.jar, configurations.runtimeClasspath)
        mainModule = "orgami.app"
        mainClass = "orgami.app.shell.Main"
        jvmArgs(nativeAccess)
        area = layout.buildDirectory.dir(name)
        timeout = Duration.ofMinutes(5)
        configure()
    }

val demoReport = "smoke: phase=Ready files=1 entries=[1-9][0-9]* rows=[0-9]+ problems=[0-9]+"
val demo = rootProject.layout.projectDirectory.dir("fixtures/demo")
val checkStart = registerStartCheck("checkStart", "Starts the application on the demonstration files.") {
    data.from(demo.file("preferences.toml"))
    orgFiles.from(demo.file("demo.org"))
    report = demoReport
}
val checkFirstLaunch =
    registerStartCheck("checkFirstLaunch", "Starts the application where it never ran.") {
        report = "smoke: phase=NoWorkspace files=0 entries=0 rows=0 problems=0"
    }
val stylesheetInput = tasks.register("stylesheetInput") {
    val output = layout.buildDirectory.dir(name)
    outputs.dir(output)
    doLast {
        val root = output.get().asFile
        root.resolve("preferences.toml").writeText("[ui]\nuser_stylesheet = \"~/own.css\"\n")
        root.resolve("own.css").writeText(".root { }\n")
    }
}
val checkStylesheet =
    registerStartCheck("checkStylesheet", "Starts the application with a stylesheet of the user.") {
        data.from(stylesheetInput.map { it.outputs.files.singleFile.resolve("preferences.toml") })
        homeFiles.from(stylesheetInput.map { it.outputs.files.singleFile.resolve("own.css") })
        report = "smoke: phase=NoWorkspace files=0 entries=0 rows=0 problems=0"
    }
// The measurement and the checks read standard output, where the log must never be.
val checkLog =
    registerStartCheck("checkLog", "Starts the application with something to log.") {
        report = "smoke: phase=NoWorkspace files=0 entries=0 rows=0 problems=0"
        logged = "The state of the window was not read: "
    }
tasks.check { dependsOn(checkStart, checkFirstLaunch, checkStylesheet, checkLog) }

// The AOT training run (plan/PACKAGING.md §3). What it opens is prepared here for the application
// image (packaging.gradle.kts) and for the checks below, which make the same run off the screen.
val trainingInput = tasks.register("trainingInput") {
    description = "Prepares the directory in which the AOT training run reads and writes."
    val today = LocalDate.now()
    val output = layout.buildDirectory.dir("training-input")
    inputs.files(demo.file("preferences.toml"), demo.file("demo.org"))
        .withPathSensitivity(PathSensitivity.NAME_ONLY)
    inputs.property("today", today.toString())
    outputs.dir(output)
    val copy = objects.newInstance<Copying>()
    doLast {
        val root = output.get().asFile
        copy.files.delete { delete(root) }
        copy.files.copy { from(demo.file("preferences.toml")); into(root.resolve("data")) }
        copy.files.copy { from(demo.file("demo.org")); into(root.resolve("home/org/agenda")) }
        // The preferences name the folder ~/org: the run must find it here, in its own home.
        // The calendars show the days around today, of which the demonstration knows nothing.
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd EEE", Locale.US)
        val entries = (-3L..3L).joinToString("") { day ->
            val date = stamp.format(today.plusDays(day))
            """
            * TODO Timed $day
            SCHEDULED: <$date 09:30>
            * Meeting $day
            <$date 14:00-15:30>
            * TODO Due $day
            DEADLINE: <$date>
            """.trimIndent() + "\n"
        }
        root.resolve("home/org/agenda/days.org").writeText(entries)
    }
}

interface Copying {
    @get:Inject val files: FileSystemOperations
}

/**
 * Makes the training run in a JVM of its own, on the headless platform, and fails if it writes
 * elsewhere than in its directory, or in the Org files.
 */
abstract class TrainingCheck : JavaExec() {
    @get:Inject abstract val fileSystem: FileSystemOperations

    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val input: DirectoryProperty

    @get:OutputDirectory abstract val area: DirectoryProperty

    @get:OutputFile abstract val cache: RegularFileProperty

    private fun contents(directory: File) =
        directory.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(directory).path to it.readBytes().toList() }

    override fun exec() {
        val root = area.get().asFile
        fileSystem.delete { delete(root, cache) }
        val run = root.resolve("run")
        // Nothing may appear in these two, which the run is not told about.
        val user = root.resolve("user")
        val temporary = root.resolve("tmp")
        listOf(user, temporary).forEach { it.mkdirs() }
        fileSystem.copy { from(input); into(run) }
        val workspace = run.resolve("home/org")
        val before = contents(workspace)

        systemProperty("glass.platform", "headless")
        // The hardware pipelines do not work with the headless platform (JDK-8382148).
        systemProperty("prism.order", "sw")
        systemProperty("user.home", user.path)
        systemProperty("java.io.tmpdir", temporary.path)
        // As in the packaging, where the launcher takes no option for the JVM.
        environment("JAVA_TOOL_OPTIONS", "\"-XX:AOTCacheOutput=${cache.get().asFile.path}\"")
        setArgs(listOf("--aot-training", run.path))
        val output = ByteArrayOutputStream()
        standardOutput = output
        super.exec()

        val text = output.toString(Charsets.UTF_8)
        val report = text.lines().singleOrNull { it.startsWith("training: ") }
            ?: throw GradleException("Unexpected output of the training run:\n$text")
        if (!cache.get().asFile.isFile) {
            throw GradleException("The training run wrote no AOT cache:\n$text")
        }
        if (contents(workspace) != before) {
            throw GradleException("The training run changed the Org files of $workspace")
        }
        // JavaFX unpacks its native libraries in .openjfx; in the application image they are linked.
        val stray =
            user.listFiles().orEmpty().filter { it.name != ".openjfx" } +
                temporary.listFiles().orEmpty() +
                run.listFiles().orEmpty().filter { it.name !in setOf("data", "home") } +
                run.resolve("home").listFiles().orEmpty().filter { it.name != "org" }
        if (stray.isNotEmpty()) {
            throw GradleException("The training run wrote outside its directories: $stray")
        }
        logger.quiet(report)
    }
}

// As those of the application image, which packaging.gradle.kts gives to the launcher.
val launcherOptions = listOf(
    nativeAccess,
    // A cache made with another collector is refused: the choice is not left to the JVM.
    "-XX:+UseG1GC",
    // Without it the JVM trusts the content of the cache, and a damaged file can make the
    // application fail at startup instead of starting without the cache.
    "-XX:+VerifySharedSpaces",
    // Without it the JDK does not read the proxies of the system, which the calendars that are
    // published at an address are fetched through (HttpFetch asks ProxySelector.getDefault()).
    "-Djava.net.useSystemProxies=true",
)
extra["launcherOptions"] = launcherOptions
extra["demoReport"] = demoReport

val checkTraining = tasks.register<TrainingCheck>("checkTraining") {
    group = "verification"
    description = "Makes the AOT training run off the screen and checks where it writes."
    classpath = files(tasks.jar, configurations.runtimeClasspath)
    mainModule = "orgami.app"
    mainClass = "orgami.app.shell.Main"
    jvmArgs(launcherOptions)
    input = layout.dir(trainingInput.map { it.outputs.files.singleFile })
    area = layout.buildDirectory.dir(name)
    cache = layout.buildDirectory.file("training.aot")
    timeout = Duration.ofMinutes(5)
}

/** Starts the application with the options of the launcher and a cache that may be missing. */
fun registerCacheCheck(name: String, about: String, cache: Provider<RegularFile>, output: String) =
    registerStartCheck(name, about) {
        data.from(demo.file("preferences.toml"))
        orgFiles.from(demo.file("demo.org"))
        jvmArgs(launcherOptions)
        jvmArgumentProviders.add(
            CommandLineArgumentProvider { listOf("-XX:AOTCache=${cache.get().asFile.path}") },
        )
        report = output
    }

val checkStartWithCache =
    registerCacheCheck(
        "checkStartWithCache",
        "Starts the application with the cache of checkTraining, which the JVM must accept.",
        checkTraining.flatMap { it.cache },
        // Nothing else: the JVM would say here why it refuses a cache.
        demoReport,
    )
checkStartWithCache { inputs.file(checkTraining.flatMap { it.cache }) }
val checkStartWithoutCache =
    registerCacheCheck(
        "checkStartWithoutCache",
        "Starts the application whose cache is missing.",
        layout.buildDirectory.file("no-such-cache.aot"),
        "(?s).*\\[aot\\].*\n$demoReport",
    )
tasks.check { dependsOn(checkTraining, checkStartWithCache, checkStartWithoutCache) }

apply(from = "packaging/packaging.gradle.kts")
