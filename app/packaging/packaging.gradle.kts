// Packaging pipeline (plan/PACKAGING.md §1 to §5), applied by app/build.gradle.kts and called by
// ./og package, ./og package link, ./og package dmg and ./og dist. Only packageApp and measureStartup
// show the application, and appImage when orgami.training=screen, which ./og package gives it. All
// the rest, dist and dmg included, starts it on the headless platform only: no window, no Dock icon.
// packageLink starts nothing (AGENTS.md §2, rule 8). On Linux and on Windows ./og package makes an
// archive of the image, and the task packageInstaller the packages of the system, without signature
// or AOT cache; both start the application only on the headless platform. The rest is for macOS.
// `check` runs none of it except checkBundleReplacement and the tasks named beside it at the end of
// this file, which test the plain code on small directories, and make the runs of measureStartup off
// the screen. Everything is written under app/build/package, and ./og dist also writes
// dist/orgami.app.
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

interface Tools {
    @get:Inject val exec: ExecOperations
    @get:Inject val files: FileSystemOperations
}

val tools = objects.newInstance<Tools>()
val mainModule = "orgami.app"
val mainClass = "orgami.app.shell.Main"
val appName = "orgami"
val cacheName = "$appName.aot"

/**
 * The second launcher: what ssh starts to ask the user something (orgami.engine.askpass.Main, M15-T03). The
 * application looks for this name beside its own launcher.
 */
val helperName = "$appName-askpass"
val helperMain = "orgami.engine/orgami.engine.askpass.Main"

/**
 * The helper shows nothing: without the module java.desktop there is neither a window nor a Dock icon.
 * Small and quick besides, as ssh waits for it.
 */
val helperOptions = listOf(
    "--limit-modules=${helperMain.substringBefore('/')}",
    "-Djava.awt.headless=true",
    "-XX:+UseSerialGC",
    "-XX:TieredStopAtLevel=1",
    "-Xmx32m",
)

/**
 * Where jpackage puts the parts of an application image, which each system wants elsewhere. The paths
 * start at the image, but for [libraries].
 *
 * @param libraries where jlink puts the native libraries of a module, in the runtime
 * @param extension that of the native libraries
 */
data class ImageLayout(
    val image: String,
    val launcher: String,
    val app: String,
    val runtime: String,
    val legal: String,
    val libraries: String,
    val extension: String,
) {
    /** The second launcher, beside the first. */
    val helper = launcher.removeSuffix(launcher.substringAfterLast('/')) +
        launcher.substringAfterLast('/').replaceFirst(appName, helperName)
}

val macLayout = ImageLayout(
    image = "$appName.app",
    launcher = "Contents/MacOS/$appName",
    app = "Contents/app",
    runtime = "Contents/runtime/Contents/Home",
    legal = "Contents/Resources/legal",
    libraries = "lib",
    extension = "dylib",
)
val linuxLayout = ImageLayout(
    image = appName,
    launcher = "bin/$appName",
    app = "lib/app",
    runtime = "lib/runtime",
    // Below lib: of a finished image, jpackage takes only bin and lib into a package.
    legal = "lib/legal",
    libraries = "lib",
    extension = "so",
)
val windowsLayout = ImageLayout(
    image = appName,
    launcher = "$appName.exe",
    app = "app",
    runtime = "runtime",
    legal = "legal",
    libraries = "bin",
    extension = "dll",
)

// app/build.gradle.kts has refused every other system.
val hostSystem: String = providers.systemProperty("os.name").get()
val hostLayout = when {
    hostSystem == "Mac OS X" -> macLayout
    hostSystem.startsWith("Windows") -> windowsLayout
    else -> linuxLayout
}
val onMac = hostLayout == macLayout
val onWindows = hostLayout == windowsLayout
val nativeLibraries = "*.${hostLayout.extension}"

val packageDir = layout.buildDirectory.dir("package")
val modularJarsDir = packageDir.map { it.dir("modular-jars") }
val jmodsDir = packageDir.map { it.dir("jmods") }
val runtimeDir = packageDir.map { it.dir("runtime") }
val moduleDepsFile = packageDir.map { it.file("module-deps.txt") }
val imageDir = packageDir.map { it.dir(hostLayout.image) }
val noCacheDir = packageDir.map { it.dir("no-cache") }
val distStagingDir = packageDir.map { it.dir("dist-staging") }
val distDir = rootProject.layout.projectDirectory.dir("dist")

// The version comes from gradle.properties, like the bundle identifier and what follows.
val appVersion = project.version.toString()
val bundleId = providers.gradleProperty("orgami.bundleId")
val copyright = providers.gradleProperty("orgami.copyright")
val minimumSystem = providers.gradleProperty("orgami.minimumSystemVersion")
val category = "public.app-category.productivity"
// jpackage wants the icon in a format of each system.
val iconsDir = file("packaging/icons")
val systemIcon = iconsDir.resolve("$appName.${if (onMac) "icns" else if (onWindows) "ico" else "png"}")
val appVendor = providers.gradleProperty("orgami.vendor")
val appDescription = providers.gradleProperty("orgami.description")
val upgradeCode = providers.gradleProperty("orgami.windowsUpgradeCode")
val legalDir = file("packaging/legal")
val entitlements = file("packaging/$appName.entitlements")
val launcherOptions = (extra["launcherOptions"] as List<*>).map { it.toString() }

fun optionalProperty(name: String) =
    providers.gradleProperty(name).map { it.trim() }.filter { it.isNotEmpty() }

val signingIdentity = optionalProperty("orgami.signing.identity")
val notaryProfile = optionalProperty("orgami.signing.notaryProfile")

/** Where the AOT cache is trained: see [trainingPlatform]. */
val training = optionalProperty("orgami.training")

val javaHome =
    layout.dir(optionalProperty("orgami.packagingJdk").map { File(it) }).orElse(
        extensions.getByType<JavaToolchainService>()
            .launcherFor(extensions.getByType<JavaPluginExtension>().toolchain)
            .map { it.metadata.installationPath },
    )

/** The file of a native command: `java`, or `java.exe`. */
fun command(name: String) = if (onWindows) "$name.exe" else name

fun jdkTool(name: String) = javaHome.get().file("bin/${command(name)}").asFile.path

val runtimeJars = files(tasks.named("jar"), configurations.named("runtimeClasspath"))
val javafxJars = runtimeJars.filter { it.name.startsWith("javafx-") }
val libraryJars =
    configurations.named("runtimeClasspath").get().incoming
        .artifactView { componentFilter { it is ModuleComponentIdentifier } }.files
val applicationJars = runtimeJars.filter { !it.name.startsWith("javafx-") }

/** Of the entries that the build adds to archives: the same input always gives the same bytes. */
val FIXED_DATE = "1980-01-01T00:00:02Z"

/** The jars that end up in the runtime, all with a module descriptor. Needs the task modularJars. */
fun linkedJars(): List<File> =
    modularJarsDir.get().asFile.listFiles { file -> file.extension == "jar" }!!.sorted() + javafxJars

/**
 * Runs a JDK tool and returns its standard output only: with JAVA_TOOL_OPTIONS in the environment,
 * every JVM announces it on the standard error. Fails on a non-zero status.
 */
fun toolOutput(command: List<String>): String {
    val out = ByteArrayOutputStream()
    val err = ByteArrayOutputStream()
    val result = tools.exec.exec {
        commandLine(command)
        standardOutput = out
        errorOutput = err
        isIgnoreExitValue = true
    }
    if (result.exitValue != 0) {
        throw GradleException(
            "Exit status ${result.exitValue}: ${command.joinToString(" ")}\n$out$err",
        )
    }
    return out.toString(Charsets.UTF_8)
}

/** Runs a command and returns its standard output and error, mixed. Fails on a non-zero status. */
fun output(command: List<String>, environment: Map<String, String> = emptyMap()): String {
    val bytes = ByteArrayOutputStream()
    val result = tools.exec.exec {
        commandLine(command)
        environment(environment)
        standardOutput = bytes
        errorOutput = bytes
        isIgnoreExitValue = true
    }
    val text = bytes.toString(Charsets.UTF_8)
    if (result.exitValue != 0) {
        throw GradleException("Exit status ${result.exitValue}: ${command.joinToString(" ")}\n$text")
    }
    return text
}

val requireMacOs = tasks.register("requireMacOs") {
    doLast {
        if (!onMac) {
            throw GradleException("For macOS only (plan/PACKAGING.md §7); here: ./og package")
        }
    }
}

// The JavaFX jars of Maven Central carry their native libraries as resources. Linked as they are,
// JavaFX would extract the libraries to ~/.openjfx at run time. In a JMOD file they have a section
// of their own, which jlink copies to the runtime, where JavaFX looks first: to lib, or on Windows to
// bin.
val javafxJmods = tasks.register("javafxJmods") {
    inputs.files(javafxJars)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.dir(jmodsDir)
    doLast {
        tools.files.delete { delete(jmodsDir) }
        jmodsDir.get().asFile.mkdirs()
        // The jar for Windows also has the C runtime of Microsoft. The JDK has it too, and jlink stops
        // at a file that two modules bring.
        val ofJdk =
            if (onWindows) javaHome.get().dir("bin").asFile.list().orEmpty().toList() else listOf()
        javafxJars.forEach { jar ->
            val classes = temporaryDir.resolve("${jar.name}/classes")
            val libraries = temporaryDir.resolve("${jar.name}/lib")
            tools.files.sync {
                from(zipTree(jar)) { exclude(nativeLibraries, "META-INF/MANIFEST.MF") }
                into(classes)
            }
            tools.files.sync {
                from(zipTree(jar)) { include(nativeLibraries); exclude(ofJdk) }
                into(libraries)
            }
            val jmod = jmodsDir.get().file("${jar.nameWithoutExtension}.jmod").asFile.path
            // A fixed date, so that the same jar always gives the same bytes.
            val command = mutableListOf(jdkTool("jmod"), "create", "--date", FIXED_DATE)
            command += listOf("--class-path", classes.path)
            if (libraries.list().orEmpty().isNotEmpty()) {
                command += listOf("--libs", libraries.path)
            }
            output(command + jmod)
        }
    }
}

/**
 * Adds to [jar], in place, the module descriptor that jdeps derives from its classes: every package
 * exported, and the modules it needs. Fails if a class refers to something that no module has.
 */
fun addModuleDescriptor(jar: File, workDir: File) {
    tools.files.delete { delete(workDir) }
    output(listOf(jdkTool("jdeps"), "--generate-module-info", workDir.path, jar.path))
    val source = workDir.walkTopDown().single { it.name == "module-info.java" }
    val moduleName = source.relativeTo(workDir).invariantSeparatorsPath.substringBefore('/')
    val classes = workDir.resolve("classes")
    output(
        listOf(jdkTool("javac"), "-d", classes.path, "--patch-module", "$moduleName=${jar.path}") +
            source.path,
    )
    output(
        listOf(jdkTool("jar"), "--update", "--file", jar.path, "--date", FIXED_DATE) +
            listOf("-C", classes.path, "module-info.class"),
    )
}

// jlink refuses a jar without module descriptor (an automatic module). Such a library is linked from
// a copy that has one; the build, the tests and ./og run keep using the published jar.
val modularJars = tasks.register("modularJars") {
    inputs.files(applicationJars)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.dir(modularJarsDir)
    doLast {
        tools.files.sync {
            from(applicationJars)
            into(modularJarsDir)
        }
        modularJarsDir.get().asFile.listFiles().orEmpty()
            .filter { jar ->
                zipTree(jar).matching {
                    include("module-info.class", "META-INF/versions/*/module-info.class")
                }.isEmpty
            }
            .forEach { jar -> addModuleDescriptor(jar, temporaryDir.resolve(jar.name)) }
    }
}

// --ignore-missing-deps: javafx.base refers to jdk.jfr, which its descriptor declares optional.
val moduleDeps = tasks.register("moduleDeps") {
    dependsOn(modularJars)
    inputs.files(javafxJars)
    inputs.dir(modularJarsDir)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.file(moduleDepsFile)
    doLast {
        val jars = linkedJars().map { it.path }
        val modules = toolOutput(
            listOf(jdkTool("jdeps"), "--multi-release", "base", "--print-module-deps") +
                listOf("--ignore-missing-deps", "--module-path", jars.joinToString(File.pathSeparator)) +
                jars,
        )
        moduleDepsFile.get().asFile.writeText(modules.trim())
    }
}

val linkRuntime = tasks.register("linkRuntime") {
    dependsOn(modularJars, javafxJmods, moduleDeps)
    inputs.dir(modularJarsDir)
    inputs.dir(jmodsDir)
    inputs.file(moduleDepsFile)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.dir(runtimeDir)
    doLast {
        tools.files.delete { delete(runtimeDir) }
        val modulePath = listOf(modularJarsDir, jmodsDir).map { it.get().asFile.path }
        // On Linux --strip-debug also calls objcopy, which not every machine has.
        val strip =
            if (hostLayout == linuxLayout) "--strip-java-debug-attributes" else "--strip-debug"
        // The native commands stay: the JVM starts bin/java of this runtime to write the AOT cache.
        output(
            listOf(jdkTool("jlink"), "--module-path", modulePath.joinToString(File.pathSeparator)) +
                listOf("--add-modules", "$mainModule,${moduleDepsFile.get().asFile.readText()}") +
                listOf(strip, "--no-header-files", "--no-man-pages") +
                listOf("--output", runtimeDir.get().asFile.path),
        )
    }
}

/** What jpackage writes in a launcher of Linux or Windows and in the packages of both. */
fun packageFacts() =
    listOf("--vendor", appVendor.get(), "--description", appDescription.get()) +
        listOf("--copyright", copyright.get())

// Neither this task nor appImage declares outputs: appImage and packageLink change the image in place.
val linkImage = tasks.register("linkImage") {
    description = "Builds the application image without AOT cache; starts nothing."
    dependsOn(linkRuntime)
    doLast {
        val image = imageDir.get().asFile
        val config = image.resolve("${hostLayout.app}/$appName.cfg")
        tools.files.delete { delete(imageDir) }

        val macOptions = listOf(
            "--mac-package-identifier", bundleId.get(),
            "--mac-app-category", category.substringAfterLast('.'),
        )
        // jpackage refuses a version starting with 0; the real one is put back below.
        val acceptedVersion = appVersion.replace(Regex("^0(?=\\.|$)"), "1")
        // The options are said here, or the helper would have those of the application.
        val helper = temporaryDir.resolve("$helperName.properties")
        helper.writeText(
            "module=$helperMain\njava-options=${helperOptions.joinToString(" ")}\n" +
                // Those of Linux and Windows are not entries of a menu.
                "linux-shortcut=false\nwin-menu=false\nwin-shortcut=false\n",
        )
        output(
            listOf(jdkTool("jpackage"), "--type", "app-image", "--name", appName) +
                listOf("--app-version", acceptedVersion) +
                (if (onMac) listOf("--copyright", copyright.get()) + macOptions else packageFacts()) +
                listOf("--icon", systemIcon.path) +
                listOf("--runtime-image", runtimeDir.get().asFile.path) +
                listOf("--module", "$mainModule/$mainClass") +
                launcherOptions.flatMap { listOf("--java-options", it) } +
                listOf("--add-launcher", "$helperName=${helper.path}") +
                listOf("--dest", packageDir.get().asFile.path),
        )
        for (file in listOf(config, config.resolveSibling("$helperName.cfg"))) {
            val options = file.readText().trimEnd()
                .replace("app-version=$acceptedVersion", "app-version=$appVersion")
            file.writeText("$options\n")
        }
        tools.files.copy { from(legalDir); into(image.resolve(hostLayout.legal)) }
        if (!onMac) {
            // The notice says where the licence of the runtime is.
            val notice = image.resolve("${hostLayout.legal}/NOTICE.txt")
            notice.writeText(notice.readText().replace(macLayout.runtime, hostLayout.runtime))
            return@doLast
        }

        val infoPlist = image.resolve("Contents/Info.plist").path
        imagePlist().forEach { (key, value) ->
            output(listOf("/usr/bin/plutil", "-replace", key, "-string", value, infoPlist))
        }
        // jpackage announces the use of the microphone for every application.
        output(listOf("/usr/bin/plutil", "-remove", "NSMicrophoneUsageDescription", infoPlist))
        plistTexts().forEach { (path, text) ->
            val strings = image.resolve("Contents/Resources/$path")
            strings.parentFile.mkdirs()
            strings.writeText(text)
            output(listOf("/usr/bin/plutil", "-lint", "-s", strings.path))
        }
    }
}

/**
 * macOS shows their text when it asks the user, and ends an application that asks without it: the
 * first of each two from macOS 14 on, the second before.
 */
val calendarKeys = listOf("NSCalendarsFullAccessUsageDescription", "NSCalendarsUsageDescription")
val reminderKeys = listOf("NSRemindersFullAccessUsageDescription", "NSRemindersUsageDescription")

/** Said by macOS when it asks whether orgami may read the calendars (DEC-040). */
val calendarsUsage =
    "orgami shows the events of your calendars beside your entries. " +
        "It only reads them, and writes them nowhere."

/** The same in French: the system chooses by its language. */
val frenchCalendarsUsage =
    "orgami affiche les événements de vos calendriers à côté de vos entrées. " +
        "Il les lit seulement et ne les enregistre nulle part."

/** Said by macOS when it asks whether orgami may read the reminders (DEC-052). */
val remindersUsage =
    "orgami shows your reminders beside your entries. " +
        "It only reads them, and writes them nowhere."

val frenchRemindersUsage =
    "orgami affiche vos rappels à côté de vos entrées. " +
        "Il les lit seulement et ne les enregistre nulle part."

fun usages(calendars: String, reminders: String) =
    calendarKeys.associateWith { calendars } + reminderKeys.associateWith { reminders }

/**
 * The sentences of Info.plist by language, as files of the resources. English has its own, or the
 * system could take the French one for a language that has none.
 */
fun plistTexts() = mapOf(
    "en" to usages(calendarsUsage, remindersUsage),
    "fr" to usages(frenchCalendarsUsage, frenchRemindersUsage),
).entries.associate { (language, texts) ->
    "$language.lproj/InfoPlist.strings" to
        texts.entries.joinToString("") { (key, usage) -> "\"$key\" = \"$usage\";\n" }
}

/** What Info.plist must say, whatever jpackage writes by itself. */
fun imagePlist() = mapOf(
    "CFBundleIdentifier" to bundleId.get(),
    "CFBundleName" to appName,
    "CFBundleExecutable" to appName,
    "CFBundleShortVersionString" to appVersion,
    "CFBundleVersion" to appVersion,
    "NSHumanReadableCopyright" to copyright.get(),
    "LSApplicationCategoryType" to category,
    "LSMinimumSystemVersion" to minimumSystem.get(),
) + usages(calendarsUsage, remindersUsage)

// --- Signature --------------------------------------------------------------

/** Every file of a bundle with native code, links left out. The path says which: nothing is run. */
fun nativeFiles(image: File): List<File> =
    image.walkTopDown()
        .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
        .filter {
            it.extension == "dylib" || it.name == "jspawnhelper" ||
                it.parentFile.name in setOf("bin", "MacOS")
        }
        .sortedBy { it.path }
        .toList()

/**
 * The commands that sign a bundle. Ad hoc without an identity: the files inside have the signature
 * of jpackage and only the seal is made again. With one, everything is signed again from the inside
 * outwards for the hardened runtime, which the notarisation asks for; what can be started gets the
 * entitlements.
 */
fun signingCommands(image: File, identity: String?): List<List<String>> {
    val codesign = listOf("/usr/bin/codesign", "--force", "--sign")
    if (identity == null) {
        return listOf(codesign + listOf("-", image.path))
    }
    val hardened = codesign + listOf(identity, "--timestamp", "--options", "runtime")
    val entitled = hardened + listOf("--entitlements", entitlements.path)
    val launcher = image.resolve("Contents/MacOS/$appName")
    val inside = nativeFiles(image).filter { it != launcher }.map { file ->
        (if (file.extension == "dylib") hardened else entitled) + file.path
    }
    return inside +
        listOf(hardened + image.resolve("Contents/runtime").path, entitled + image.path)
}

fun signImage(image: File, identity: String?) {
    signingCommands(image, identity).forEach { output(it) }
    verifySignature(image.toPath())
}

// --- What the image must hold ------------------------------------------------

/**
 * What an application image must be.
 *
 * @param layout where its parts are
 * @param plist empty but for macOS: keys of Info.plist with their values
 * @param texts files of the resources with their content
 * @param icon that of the bundle; null but for macOS
 * @param main the module and the class that the launcher starts
 * @param options those that the launcher gives to the JVM, in order; the cache is not one of them,
 *     as it is added with the cache itself
 * @param helper as [main], for the second launcher
 * @param helperOptions as [options], for the second launcher
 * @param notices jars that the legal notices must name
 * @param otherClasses top-level classes that are not of the application: tests and prototypes
 * @param forbidden files that may not be in the image, by the hash of their content
 */
class Expected(
    val layout: ImageLayout,
    val plist: Map<String, String>,
    val texts: Map<String, String>,
    val icon: File?,
    val main: String,
    val options: List<String>,
    val helper: String,
    val helperOptions: List<String>,
    val modules: Set<String>,
    val libraries: Set<String>,
    val notices: Set<String>,
    val otherClasses: Set<String>,
    val forbidden: Map<String, String>,
)

/**
 * What the tools of the JDK say of an image, and on macOS those of the system.
 *
 * @param classes a directory with the content of the modules of orgami, one directory for each
 * @param minimumSystems the oldest macOS that each native file accepts
 */
class Actual(
    val image: File,
    val classes: File,
    val modules: Set<String>,
    val minimumSystems: Map<String, String>,
)

fun hash(file: File) =
    MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toHexString()

fun filesOf(directory: File) =
    directory.walkTopDown().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }

/** The files of the repository that may never be shipped: demonstrations and test data. */
fun privateFiles(directories: List<File>): Map<String, String> =
    directories.flatMap { filesOf(it) }.filter { it.length() > 0 }.associate { hash(it) to it.name }

/** The top-level classes of the source sets that are not packaged, as `orgami/app/shell/MainTest`. */
fun classesOutsideMain(modules: List<File>): Set<String> =
    modules.flatMap { module -> module.resolve("src").listFiles().orEmpty().toList() }
        .filter { it.isDirectory && it.name != "main" }
        .map { it.resolve("java") }
        .flatMap { root ->
            root.walkTopDown().filter { it.extension == "java" }
                .map { it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".java") }
        }
        .toSet()

/** The keys of the first level of a property list; a value that is not a text gives its type. */
fun plistKeys(file: File): Map<String, String> {
    val factory = DocumentBuilderFactory.newDefaultInstance()
    // The document names a DTD of Apple, which would be fetched.
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    val dict = factory.newDocumentBuilder().parse(file).documentElement
        .getElementsByTagName("dict").item(0).childNodes
    val elements = (0..<dict.length).map { dict.item(it) }.filterIsInstance<Element>()
    return elements.chunked(2).associate { (key, value) ->
        key.textContent to (if (value.tagName == "string") value.textContent else value.tagName)
    }
}

/** Compares two versions of macOS, number by number. */
fun isLater(version: String, limit: String): Boolean {
    fun numbers(text: String) = text.split('.').map { it.toInt() } + listOf(0, 0, 0)
    return numbers(version).zip(numbers(limit)).firstOrNull { (a, b) -> a != b }
        ?.let { (a, b) -> a > b } ?: false
}

/** Returns what is wrong with an image in what only a bundle of macOS has. */
fun bundleProblems(expected: Expected, actual: Actual): List<String> {
    val image = actual.image
    val problems = mutableListOf<String>()
    fun expect(condition: Boolean, problem: () -> String) {
        if (!condition) problems += problem()
    }

    val plist = plistKeys(image.resolve("Contents/Info.plist"))
    expected.plist.forEach { (key, value) ->
        expect(plist[key] == value) { "Info.plist: $key is ${plist[key]}, not $value" }
    }
    val uses = plist.keys.filter { it.endsWith("UsageDescription") } - expected.plist.keys
    expect(uses.isEmpty()) { "Info.plist asks for what orgami does not use: $uses" }
    val untold = expected.texts.filter { (path, text) ->
        val file = image.resolve("Contents/Resources/$path")
        !file.isFile || file.readText() != text
    }
    expect(untold.isEmpty()) { "not the texts of Info.plist: ${untold.keys}" }
    val icon = plist["CFBundleIconFile"]
    val shown = image.resolve("Contents/Resources/$icon")
    if (icon == null || !shown.isFile) {
        problems += "no icon $icon"
    } else {
        // Without its option jpackage puts the icon of Java there.
        expect(hash(shown) == expected.icon?.let(::hash)) { "$icon is not the icon of ${expected.icon}" }
    }

    val system = expected.plist.getValue("LSMinimumSystemVersion")
    val later = actual.minimumSystems.filterValues { isLater(it, system) }
    expect(later.isEmpty()) { "files that need more than macOS $system: $later" }
    return problems
}

/** Returns everything that is wrong with an image. It starts nothing and changes nothing. */
fun imageProblems(expected: Expected, actual: Actual): List<String> {
    val image = actual.image
    val layout = expected.layout
    val problems = mutableListOf<String>()
    fun expect(condition: Boolean, problem: () -> String) {
        if (!condition) problems += problem()
    }

    if (layout == macLayout) {
        problems += bundleProblems(expected, actual)
    }
    // A directory that was renamed would leave nothing to look for.
    expect(expected.otherClasses.isNotEmpty() && expected.forbidden.isNotEmpty()) {
        "no test classes or no examples are known"
    }
    val configs = image.resolve(layout.app).listFiles().orEmpty().filter { it.extension == "cfg" }.sorted()
    fun checkLauncher(name: String, path: String, config: File?, main: String, options: List<String>) {
        val launcher = image.resolve(path)
        expect(launcher.isFile && launcher.canExecute()) { "no $name" }
        val lines = config?.readLines().orEmpty()
        fun values(key: String) =
            lines.filter { it.startsWith("$key=") }.map { it.substringAfter('=') }
        expect(values("app.mainmodule") == listOf(main)) {
            "the $name starts ${values("app.mainmodule")}, not $main"
        }
        expect(values("java-options") == options) {
            "the $name has the options ${values("java-options")}, not $options"
        }
    }
    val (ofHelper, others) = configs.partition { it.nameWithoutExtension == helperName }
    expect(others.size < 2) { "more launchers than two: ${others.map { it.name }}" }
    checkLauncher("launcher", layout.launcher, others.firstOrNull(), expected.main, expected.options)
    checkLauncher(
        "helper", layout.helper, ofHelper.singleOrNull(), expected.helper, expected.helperOptions,
    )

    val missing = expected.modules - actual.modules
    val unexpected = actual.modules - expected.modules
    expect(missing.isEmpty()) { "missing modules: $missing" }
    expect(unexpected.isEmpty()) { "modules that nothing needs: $unexpected" }

    val content = filesOf(actual.classes).toList()
    val paths = content.map { it.relativeTo(actual.classes).invariantSeparatorsPath }
    for (main in listOf(expected.main, expected.helper)) {
        // In the module directory: orgami.app/orgami/app/shell/Main.class
        val mainFile = "${main.replaceAfter('/', "")}${main.substringAfter('/').replace('.', '/')}.class"
        expect(mainFile in paths) { "no class $mainFile" }
    }
    // orgami.app/orgami/app/shell/Main$Opening.class is of orgami/app/shell/Main.
    val unwanted = paths.filter { path ->
        path.substringAfter('/').removeSuffix(".class").substringBefore('$') in expected.otherClasses
    }
    expect(unwanted.isEmpty()) { "classes of tests or prototypes: ${unwanted.take(5)}" }

    val shipped = filesOf(image).toList() + content
    val copies = shipped.filter { it.extension == "org" || hash(it) in expected.forbidden }
    expect(copies.isEmpty()) {
        "files of fixtures/ or plan/examples/: ${copies.map { it.name }}"
    }

    val home = image.resolve(layout.runtime)
    val lost = expected.libraries.filter { !home.resolve("${layout.libraries}/$it").isFile }
    expect(expected.libraries.isNotEmpty() && lost.isEmpty()) { "missing JavaFX libraries: $lost" }

    val legal = image.resolve(layout.legal)
    val notice = legal.resolve("NOTICE.txt")
    val lines = if (notice.isFile) notice.readLines().map { it.trim() } else listOf()
    val unnamed = expected.notices.filter { jar ->
        lines.none { it.isNotEmpty() && (jar == "$it.jar" || jar.startsWith("$it-")) }
    }
    expect(unnamed.isEmpty()) { "NOTICE.txt does not name $unnamed" }
    // The texts that the notice refers to.
    val texts = lines.mapNotNull { Regex("\\S+\\.txt$").find(it)?.value }.map { legal.resolve(it) } +
        home.resolve("legal/java.base/LICENSE")
    val absent = texts.filter { !it.isFile || it.length() == 0L }.map { it.name }
    expect(absent.isEmpty()) { "missing licences: $absent" }
    return problems
}

/** Runs a `java` that prints modules and returns their names. */
fun moduleNames(vararg command: String) =
    toolOutput(command.toList()).lines().filter { it.isNotBlank() }.map { it.substringBefore('@') }

fun minimumOf(file: File): String {
    val build = toolOutput(listOf("/usr/bin/vtool", "-show-build", file.path))
    return Regex("(?:minos|version) (\\S+)").find(build)?.groupValues?.get(1)
        ?: throw GradleException("No minimum system version in $file")
}

/**
 * The libraries that native code takes from outside the bundle and the system, from `otool -L`. A
 * library names itself too, by the place where it was built, which nobody looks at.
 */
fun outsideLibraries(listing: String): List<String> {
    val itself = listing.lines().first().removeSuffix(":").substringAfterLast('/')
    return listing.lines().drop(1).map { it.trim().substringBefore(" (") }
        .filter { path ->
            path.startsWith("/") && !path.startsWith("/usr/lib/") && !path.startsWith("/System/") &&
                path.substringAfterLast('/') != itself
        }
}

fun foreignLibraries(image: File): Map<String, List<String>> =
    nativeFiles(image)
        .associate { it.name to outsideLibraries(toolOutput(listOf("/usr/bin/otool", "-L", it.path))) }
        .filterValues { it.isNotEmpty() }

/** Fails before anything is built when the properties of a distribution contradict each other. */
fun requireConsistent(identity: String?, notary: String?) {
    if (notary != null && identity == null) {
        throw GradleException(
            "orgami.signing.notaryProfile needs orgami.signing.identity: " +
                "an application signed ad hoc cannot be notarised",
        )
    }
}

/**
 * The options of a JVM that shows nothing. The hardware pipelines do not work with the headless
 * platform (JDK-8382148).
 */
val headlessPlatform = listOf("-Dglass.platform=headless", "-Dprism.order=sw")

/**
 * The options that choose the platform of the training run, by the property orgami.training:
 * `headless`, also when it is absent, or `screen`. A cache trained off the screen lacks the Metal and
 * macOS windowing classes (plan/PACKAGING.md §3, rule 6).
 */
fun trainingPlatform(training: String?): List<String> = when (training) {
    null, "headless" -> headlessPlatform
    "screen" -> listOf()
    else -> throw GradleException("orgami.training is headless or screen, not $training")
}

/** The options of the JVM for the training run, which writes [cache]. */
fun trainingOptions(cache: File, home: File, training: String?): List<String> =
    listOf("-XX:AOTCacheOutput=${cache.path}", "-Duser.home=${home.path}") + trainingPlatform(training)

val releaseSettings = tasks.register("releaseSettings") {
    description = "Checks the optional properties of the training, the signature and the notarisation."
    dependsOn(requireMacOs)
    doLast {
        requireConsistent(signingIdentity.orNull, notaryProfile.orNull)
        trainingPlatform(training.orNull)
    }
}
linkImage { mustRunAfter(releaseSettings) }

val appImage = tasks.register("appImage") {
    description = "Trains the AOT cache of the application image, off the screen by default, and signs it."
    // checkImageStart: the start without a cache.
    dependsOn(linkImage, releaseSettings, "trainingInput", "checkImageStart")
    doLast {
        val image = imageDir.get().asFile
        val launcher = image.resolve("Contents/MacOS/$appName").path
        val config = image.resolve("Contents/app/$appName.cfg")
        val cache = image.resolve("Contents/app/$cacheName")
        val options = config.readText().trimEnd()

        // All that the run reads and writes is in this directory, a new copy each time. The JVM
        // gets a home directory which does not exist: a run that asked for it would find no files.
        val area = temporaryDir.resolve("run")
        tools.files.sync { from(tasks.named("trainingInput")); into(area) }
        // Training goes through the launcher, so it has the JVM options of the launcher.
        val toolOptions = trainingOptions(cache, area.resolve("user"), training.orNull)
        val said = output(
            listOf(launcher, "--aot-training", area.path),
            mapOf("JAVA_TOOL_OPTIONS" to toolOptions.joinToString(" ") { "\"$it\"" }),
        )
        if (!cache.isFile || said.lines().none { it.startsWith("training: ") }) {
            throw GradleException("The training run wrote no AOT cache:\n$said")
        }
        // Only now: the JVM refuses AOTCache and AOTCacheOutput together.
        config.writeText("$options\njava-options=-XX:AOTCache=\$APPDIR/$cacheName\n")

        // jpackage signed the image; the changes above invalidated the seal.
        val foreign = foreignLibraries(image)
        if (signingIdentity.isPresent && foreign.isNotEmpty()) {
            throw GradleException(
                "Not for distribution, libraries from outside the image: $foreign; " +
                    "package another JDK with orgami.packagingJdk (plan/PACKAGING.md §2)",
            )
        }
        signImage(image, signingIdentity.orNull)
    }
}

/**
 * Checks the content of an application image, as linked or taken out of a package, and returns the
 * names of its modules. Fails with everything that is wrong. Starts nothing of the application.
 *
 * @param classes a directory for the content of its modules, replaced
 */
fun checkImage(image: File, classes: File): List<String> {
    val home = image.resolve(hostLayout.runtime)
    // bin/java of the runtime prints the names and exits; it loads no class of the application.
    val modules = moduleNames(home.resolve("bin/${command("java")}").path, "--list-modules")
    // What jdeps found is not repeated with what it needs itself: the JDK completes it.
    val needed = moduleDepsFile.get().asFile.readText()
    val system = moduleNames(jdkTool("java"), "--limit-modules", needed, "--list-modules")
    // First line of the description: name[@version] location.
    val packed = linkedJars().map { jar ->
        toolOutput(listOf(jdkTool("jar"), "--describe-module", "--file", jar.path))
            .substringBefore(' ').substringBefore('@')
    }
    tools.files.delete { delete(classes) }
    output(
        listOf(jdkTool("jimage"), "extract", "--dir", classes.path) +
            listOf("--include", "regex:/orgami\\..*", home.resolve("lib/modules").path),
    )
    val native = if (onMac) nativeFiles(image) else listOf()
    val problems = imageProblems(
        Expected(
            layout = hostLayout,
            plist = if (onMac) imagePlist() else mapOf(),
            texts = if (onMac) plistTexts() else mapOf(),
            icon = if (onMac) systemIcon else null,
            main = "$mainModule/$mainClass",
            options = listOf("-Djpackage.app-version=$appVersion") + launcherOptions,
            helper = helperMain,
            helperOptions = listOf("-Djpackage.app-version=$appVersion") + helperOptions,
            modules = (system + packed).toSet(),
            libraries = javafxJars.flatMap { jar ->
                zipTree(jar).matching { include(nativeLibraries) }.map { it.name }
            }.toSet(),
            notices = libraryJars.map { it.name }.toSet(),
            otherClasses = classesOutsideMain(rootProject.subprojects.map { it.projectDir }),
            forbidden = privateFiles(
                listOf("fixtures", "plan/examples").map { rootProject.file(it) },
            ),
        ),
        Actual(image, classes, modules.toSet(), native.associate { it.relativeTo(image).path to minimumOf(it) }),
    )
    if (problems.isNotEmpty()) {
        throw GradleException("${image.path}:\n  ${problems.joinToString("\n  ")}")
    }
    return modules
}

tasks.register("packageLink") {
    group = "distribution"
    description = "Builds the application image without its AOT cache and checks it unstarted."
    dependsOn(linkImage)
    doLast {
        val image = imageDir.get().asFile
        val home = image.resolve(hostLayout.runtime)

        // The copy belongs to an earlier image; without it, measureStartup refuses to run.
        tools.files.delete { delete(noCacheDir) }
        val modules = checkImage(image, temporaryDir.resolve("classes"))

        // Always ad hoc: this task never asks for a certificate.
        if (onMac) signImage(image, identity = null)

        fun megabytes(directory: File) =
            directory.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_000_000
        logger.quiet("Launchers: ${hostLayout.launcher}, ${hostLayout.helper}")
        logger.quiet("Modules (${modules.size}): ${modules.joinToString(" ")}")
        logger.quiet("JDK: ${javaHome.get().asFile.path}")
        val foreign = if (onMac) foreignLibraries(image) else mapOf()
        if (foreign.isNotEmpty()) {
            logger.quiet("For this machine only, libraries from outside the image: $foreign")
        }
        logger.quiet("Size: image ${megabytes(image)} MB, of which runtime ${megabytes(home)} MB")
        logger.quiet("Signature: ${if (onMac) "ad hoc, verified" else "none"}")
        logger.quiet("Linked, never started, without AOT cache: ${image.path}")
    }
}

/**
 * Makes one smoke start with [command], off the screen and away from the files of the user: on the
 * demonstration file, everything under [area]. Returns the line of its report, or null without one.
 *
 * @param cacheExpected fails if the JVM refuses its AOT cache
 */
fun headlessStart(command: List<String>, area: File, cacheExpected: Boolean = false): String? {
    val data = area.resolve("data")
    val workspace = area.resolve("workspace")
    val home = area.resolve("home")
    tools.files.delete { delete(area) }
    listOf(data, workspace, home).forEach { it.mkdirs() }
    val demo = rootProject.file("fixtures/demo")
    tools.files.copy { from(demo.resolve("preferences.toml")); into(data) }
    tools.files.copy { from(demo.resolve("demo.org")); into(workspace) }
    // The launcher takes no option for the JVM.
    val options = headlessPlatform + listOf(
        "-Duser.home=${home.path}",
        "-Dorgami.data=${data.path}",
        "-Dorgami.workspace=${workspace.path}",
    )
    val text = output(
        command + "--smoke",
        mapOf("JAVA_TOOL_OPTIONS" to options.joinToString(" ") { "\"$it\"" }),
    )
    fun expect(condition: Boolean, what: String) {
        if (!condition) throw GradleException("$what: ${command.joinToString(" ")}\n$text")
    }
    expect("WARNING:" !in text, "The start had a warning")
    // The JVM says there why it refuses a cache, and goes on without it.
    expect(!cacheExpected || "[aot]" !in text, "The JVM refused the AOT cache")
    // Written at the end of a start that went well.
    expect(data.resolve("state.toml").isFile, "The start left no state.toml in $data")
    // JavaFX unpacks its native libraries there when it does not find them in the runtime.
    val touched = home.list().orEmpty().toList()
    expect(touched.isEmpty(), "The start wrote in the home directory: $touched")
    val line = text.lines().singleOrNull { it.startsWith("smoke: ") }
    val report = Regex(extra["demoReport"].toString())
    expect(line == null || report.matches(line), "Unexpected report")
    return line
}

/** Starts the launcher of a finished bundle of macOS off the screen: the JVM must accept its cache. */
fun startWithCache(bundle: File, area: File) {
    val launcher = bundle.resolve(macLayout.launcher).path
    val line = headlessStart(listOf(launcher), area, cacheExpected = true)
        ?: throw GradleException("$launcher started without a report")
    logger.quiet("Off the screen, cache accepted: $line")
}

// First the JVM of the image, which says on its output what is wrong, then the launcher. On macOS too
// the launcher shows nothing: on the headless platform its bundle gets no window and no Dock icon.
val checkImageStart = tasks.register("checkImageStart") {
    group = "verification"
    description = "Starts what packageLink linked, on the headless platform: no window is shown."
    dependsOn("packageLink")
    // On Windows a launcher that fails may wait for a click in a message box.
    timeout = java.time.Duration.ofMinutes(5)
    doLast {
        val java = runtimeDir.get().asFile.resolve("bin/${command("java")}").path
        val run = temporaryDir.resolve("run")
        val line = headlessStart(
            listOf(java) + launcherOptions + listOf("--module", "$mainModule/$mainClass"),
            run,
        ) ?: throw GradleException("The JVM of the image started without a report")
        logger.quiet("JVM of the image: $line")

        val launcher = imageDir.get().asFile.resolve(hostLayout.launcher).path
        val said = headlessStart(listOf(launcher), run)
        // That of Windows is not a program of the console: its output may be lost.
        if (said == null && !onWindows) {
            throw GradleException("$launcher started without a report")
        }
        logger.quiet("Launcher: ${said ?: "status 0, no output"}")
    }
}

// The start without a cache is that of checkImageStart, before the training.
val checkAppImage = tasks.register("checkAppImage") {
    group = "verification"
    description = "Starts the application image with its AOT cache, on the headless platform."
    dependsOn(appImage)
    timeout = java.time.Duration.ofMinutes(5)
    doLast { startWithCache(imageDir.get().asFile, temporaryDir.resolve("run")) }
}

// What is given to users of Linux and Windows. A zip file made here would not keep what may be
// executed, so Linux has a tar file.
val archiveSystem = when (hostLayout) {
    macLayout -> "macos"
    windowsLayout -> "windows"
    else -> "linux"
}
val archiveArch = providers.systemProperty("os.arch").get().replace("amd64", "x64")

fun AbstractArchiveTask.packsImage() {
    description = "Puts the image for this system in an archive."
    dependsOn(checkImageStart)
    destinationDirectory = packageDir
    archiveFileName = "$appName-$appVersion-$archiveSystem-$archiveArch.${archiveExtension.get()}"
    from(imageDir) { into(appName) }
    // Gradle would give every file the same ones, and nothing could be executed.
    useFileSystemPermissions()
    doLast { logger.quiet("Archive: ${archiveFile.get().asFile.path}") }
}

if (onWindows) {
    tasks.register<Zip>("packageArchive") { packsImage() }
} else if (!onMac) {
    tasks.register<Tar>("packageArchive") {
        compression = Compression.GZIP
        archiveExtension = "tar.gz"
        packsImage()
    }
}

// --- Packages of Linux and Windows -------------------------------------------

/** The desktop entry that jpackage makes for the menu of Linux, below lib. */
val menuEntry = "$appName-$appName.desktop"

/** Where the packages of Linux put the application: the default of jpackage. */
val linuxDirectory = "/opt/$appName"

/**
 * The command that makes a package from a finished image, whose launcher and options stay as they
 * are. The application gets an entry in the menu of the system. No file association: .org files keep
 * the program that the user has chosen.
 *
 * @param type `deb`, `rpm` or `msi`
 * @param icon for Linux, `orgami.png`, in a directory where jpackage finds nothing else for a package
 */
fun installerCommand(type: String, image: File, icon: File, target: File): List<String> {
    // For a finished image jpackage 25 ignores --icon, without a word, and puts the icon of Java over that
    // of the image; but it takes a file with the name of the launcher from its directory of resources.
    val linux = listOf("--resource-dir", icon.parentFile.path) +
        listOf("--linux-package-name", appName, "--linux-shortcut") +
        // Categories of the desktop entry.
        listOf("--linux-menu-group", "Office;Calendar;")
    val own = when (type) {
        // jpackage finds the packages that the libraries need, by those of the machine it runs on.
        "deb" -> linux
        // For rpm it does so only on a system with rpm packages. By the names of the libraries, as
        // those of the packages differ from one distribution to the other. GTK brings Pango.
        "rpm" -> linux + "--linux-package-deps" + listOf(
            "libgtk-3.so.0", "libXtst.so.6", "libXxf86vm.so.1", "libGL.so.1",
        ).joinToString(", ") { "$it()(64bit)" }
        // For one user: it asks for no rights of an administrator.
        "msi" -> listOf("--win-per-user-install", "--win-menu", "--win-menu-group", appName) +
            listOf("--win-upgrade-uuid", upgradeCode.get())
        else -> throw GradleException("No package of the type $type")
    }
    return listOf(jdkTool("jpackage"), "--verbose", "--type", type, "--name", appName) +
        listOf("--app-version", appVersion, "--app-image", image.path) +
        packageFacts() + own + listOf("--dest", target.path)
}

/** Returns which main parts of the application the list of files of a package does not name. */
fun unlisted(listing: String, layout: ImageLayout, directory: String): List<String> {
    val paths = listing.lines().map { line -> line.trim().substringAfterLast(' ').removePrefix(".") }
    val parts = listOf(layout.launcher, layout.helper, "${layout.app}/$appName.cfg") +
        listOf("${layout.app}/$helperName.cfg", "${layout.runtime}/lib/modules")
    return parts.map { "$directory/$it" }.filter { it !in paths }
}

/**
 * Returns what is wrong with the entry in the menu of Linux.
 *
 * @param image the application taken out of the package
 * @param scripts those that the package runs when it is installed
 */
fun menuProblems(image: File, scripts: String, icon: File): List<String> {
    val problems = mutableListOf<String>()
    val file = image.resolve("lib/$menuEntry")
    val entry = if (file.isFile) file.readLines() else listOf()
    listOf(
        "Name=$appName",
        "Exec=$linuxDirectory/bin/$appName",
        "Icon=$linuxDirectory/lib/$appName.png",
        "Categories=Office;Calendar;",
    ).filter { it !in entry }.forEach { problems += "the desktop entry has no line $it" }
    val shown = image.resolve("lib/$appName.png")
    if (!shown.isFile) {
        val others = image.walkTopDown().filter { it.extension == "png" }
            .map { it.relativeTo(image).invariantSeparatorsPath }.toList()
        problems += "no icon $shown; the .png files of the package: $others"
    } else if (!shown.readBytes().contentEquals(icon.readBytes())) {
        problems += "not the icon of $appName: $shown has ${shown.length()} bytes and the hash " +
            "${hash(shown)}, $icon has ${icon.length()} bytes and the hash ${hash(icon)}"
    }
    if ("xdg-desktop-menu install $linuxDirectory/lib/$menuEntry" !in scripts) {
        problems += "nothing installs the desktop entry"
    }
    return problems
}

fun requireNone(what: String, problems: List<String>) {
    if (problems.isNotEmpty()) {
        throw GradleException("$what:\n  ${problems.joinToString("\n  ")}")
    }
}

/**
 * Takes the application out of a package without installing it, checks what the package says of
 * itself and its entry in the menu, and returns the directory of the application.
 */
fun unpackInstaller(type: String, installer: File, area: File): File {
    val files = area.resolve("files")
    tools.files.delete { delete(area) }
    files.mkdirs()
    val path = installer.path
    val icon = systemIcon
    val linuxImage = files.resolve(linuxDirectory.removePrefix("/"))
    when (type) {
        "deb" -> {
            logger.quiet(output(listOf("dpkg-deb", "--info", path)).trimEnd())
            requireNone(path, unlisted(output(listOf("dpkg-deb", "--contents", path)), linuxLayout, linuxDirectory))
            fun field(name: String) = output(listOf("dpkg-deb", "--field", path, name)).trim()
            val said = "${field("Package")} ${field("Version")}"
            if (said != "$appName $appVersion") throw GradleException("$path is of $said")
            // Without it jpackage did not find what the libraries need, and only said so.
            if ("libgtk-3" !in field("Depends")) throw GradleException("$path does not ask for GTK 3")
            val control = area.resolve("control")
            output(listOf("dpkg-deb", "--control", path, control.path))
            output(listOf("dpkg-deb", "--extract", path, files.path))
            requireNone(path, menuProblems(linuxImage, control.resolve("postinst").readText(), icon))
            return linuxImage
        }
        "rpm" -> {
            val query = listOf("rpm", "--query", "--package")
            logger.quiet(output(query + listOf("--info", path)).trimEnd())
            logger.quiet("Requires:\n${output(query + listOf("--requires", path)).trimEnd()}")
            requireNone(path, unlisted(output(query + listOf("--list", path)), linuxLayout, linuxDirectory))
            val said = toolOutput(query + listOf("--queryformat", "%{NAME} %{VERSION}", path)).trim()
            if (said != "$appName $appVersion") throw GradleException("$path is of $said")
            val archive = area.resolve("files.tgz")
            archive.outputStream().use { archived ->
                tools.exec.exec {
                    commandLine("rpm2archive", path)
                    standardOutput = archived
                }
            }
            output(listOf("tar", "-xzf", archive.path, "-C", files.path))
            val scripts = output(query + listOf("--scripts", path))
            requireNone(path, menuProblems(linuxImage, scripts, icon))
            return linuxImage
        }
        "msi" -> {
            val facts = output(
                listOf("powershell", "-NoLogo", "-NoProfile", "-NonInteractive") +
                    listOf("-ExecutionPolicy", "Bypass", "-File", msiFacts.path, path),
            )
            logger.quiet(facts.trimEnd())
            requireNone(path, msiProblems(facts))
            if (files.path.any { it.isWhitespace() }) {
                throw GradleException("msiexec takes no blank here in the path ${files.path}")
            }
            // An administrative installation: the files only, no registry and no menu.
            val log = area.resolve("msiexec.log")
            try {
                output(listOf("msiexec", "/a", path, "/qn", "/l*v", log.path, "TARGETDIR=${files.path}"))
            } catch (e: GradleException) {
                val said = if (log.isFile) log.readText(Charsets.UTF_16).lines().takeLast(60) else listOf()
                throw GradleException("${e.message}\n${said.joinToString("\n")}")
            }
            // Below a directory which stands for that of the user's programs.
            return files.walkTopDown().filter { it.isFile && it.name == windowsLayout.launcher }.toList()
                .singleOrNull()?.parentFile
                ?: throw GradleException("Not one ${windowsLayout.launcher} in $path")
        }
        else -> throw GradleException("No package of the type $type")
    }
}

/** Prints the properties and the shortcuts of an .msi file, which it opens for reading. */
val msiFacts = file("packaging/msi-facts.ps1")

/** Returns what is wrong with an .msi file, by what the script [msiFacts] prints of it. */
fun msiProblems(facts: String): List<String> {
    val lines = facts.lines().map { it.trim() }
    val problems = listOf(
        "ProductName=$appName",
        "ProductVersion=$appVersion",
        "UpgradeCode={${upgradeCode.get()}}",
    ).filter { fact -> lines.none { it.equals(fact, ignoreCase = true) } }.map { "no property $it" }
    // A name is short|long when the short one differs.
    val shortcuts = lines.filter { it.startsWith("Shortcut=") }.map { it.substringAfterLast('|').substringAfter('=') }
    return problems +
        (if (shortcuts == listOf(appName)) listOf() else listOf("the shortcuts are $shortcuts"))
}

/** Whether [file] has [part] somewhere. */
fun contains(file: File, part: ByteArray) =
    // One character for each byte.
    file.readText(Charsets.ISO_8859_1).contains(part.toString(Charsets.ISO_8859_1))

/** Makes one package from what packageLink linked, and keeps it only if its checks go well. */
fun registerInstaller(type: String) =
    tasks.register("package${type.replaceFirstChar(Char::uppercase)}") {
        description = "Makes the .$type package, takes the application out of it and starts it unseen."
        dependsOn(checkImageStart)
        // On Windows a launcher that fails may wait for a click in a message box.
        timeout = java.time.Duration.ofMinutes(12)
        doLast {
            val fresh = temporaryDir.resolve("made")
            tools.files.delete {
                delete(fresh)
                delete(packageDir.get().asFileTree.matching { include("*.$type") })
            }
            fresh.mkdirs()
            val icon = systemIcon
            val said = output(installerCommand(type, imageDir.get().asFile, icon, fresh))
            logger.info(said)
            // On Windows the version of WiX.
            said.lines().filter { "Detected [" in it }.forEach { logger.quiet(it.trim()) }
            val installer = fresh.listFiles().orEmpty().singleOrNull { it.extension == type }
                ?: throw GradleException("jpackage made no .$type:\n$said")

            val application = unpackInstaller(type, installer, temporaryDir.resolve("unpacked"))
            checkImage(application, temporaryDir.resolve("classes"))
            val launcher = application.resolve(hostLayout.launcher)
            // The largest image, as the resources of a program have it.
            val image = iconsDir.resolve("$appName.png").readBytes()
            if (onWindows && !contains(launcher, image)) {
                throw GradleException("${launcher.name} has not the icon of $appName")
            }
            val line = headlessStart(listOf(launcher.path), temporaryDir.resolve("run"))
            if (line == null && !onWindows) {
                throw GradleException("$launcher started without a report")
            }
            logger.quiet("Launcher of the package: ${line ?: "status 0, no output"}")

            val kept = packageDir.get().file(installer.name).asFile
            Files.move(installer.toPath(), kept.toPath(), StandardCopyOption.REPLACE_EXISTING)
            logger.quiet("Package, not signed: ${kept.path}")
        }
    }

val installers = when (hostLayout) {
    macLayout -> listOf()
    windowsLayout -> listOf("msi")
    else -> listOf("deb", "rpm")
}.map(::registerInstaller)

tasks.register("packageInstaller") {
    group = "distribution"
    description = "Makes the packages of this system: .deb and .rpm on Linux, .msi on Windows."
    dependsOn(installers)
    doLast {
        // jpackage is not run here: macOS has its own tasks, dist and dmg.
        if (onMac) {
            throw GradleException(
                "Packages for Linux and Windows are made on these systems; " +
                    "for macOS run ./og dist or ./og package dmg (plan/PACKAGING.md §1)",
            )
        }
    }
}

/**
 * Starts the packaged application on the screen and checks whether the JVM complained about its AOT
 * cache. For packageApp only: whatever else starts a bundle uses [startWithCache].
 */
fun smoke(image: File, cacheExpected: Boolean) {
    val command = listOf(image.resolve("Contents/MacOS/$appName").path, "--smoke")
    // The first start of new binaries is slower; the figure of the second one is comparable.
    output(command)
    val text = output(command)
    val line = text.lines().singleOrNull { it.startsWith("smoke: ") }
    val cacheAccepted = "[aot]" !in text
    if (line == null || cacheAccepted != cacheExpected || "WARNING:" in text) {
        throw GradleException("Unexpected output of ${image.path}:\n$text")
    }
    logger.quiet("${if (cacheExpected) "with cache:   " else "without cache:"} $line")
}

tasks.register("packageApp") {
    group = "distribution"
    description = "Builds the application image and shows it with and without its AOT cache."
    dependsOn(appImage)
    doLast {
        val image = imageDir.get().asFile
        val copy = noCacheDir.get().dir("$appName.app").asFile
        tools.files.delete { delete(noCacheDir) }
        noCacheDir.get().asFile.mkdirs()
        output(listOf("/bin/cp", "-R", image.path, copy.path))
        tools.files.delete { delete(copy.resolve("Contents/app/$cacheName")) }

        smoke(image, cacheExpected = true)
        smoke(copy, cacheExpected = false)
        logger.quiet("Application image: ${image.path}")
    }
}

/** Deletes a file or a directory tree. A symbolic link is removed, never what it points to. */
fun deleteTree(path: Path) {
    tools.files.delete {
        delete(path.toFile())
        setFollowSymlinks(false)
    }
}

/**
 * Moves the bundle [fresh] into the directory [dist], in place of the entry of the same name; no
 * other entry of [dist] is touched. The previous bundle waits beside [fresh] until [accept] has
 * returned for the new one, and is put back when it throws. Both directories must be on the same
 * volume: a rename either happens completely or not at all.
 */
fun replaceBundle(fresh: Path, dist: Path, accept: (Path) -> Unit) {
    if (Files.isSymbolicLink(dist)) {
        throw GradleException("$dist is a symbolic link; remove it first")
    }
    Files.createDirectories(dist)
    val target = dist.resolve(fresh.fileName)
    val previous = fresh.resolveSibling("${fresh.fileName}.previous")
    deleteTree(previous)
    val replaces = Files.exists(target, LinkOption.NOFOLLOW_LINKS)
    if (replaces) {
        Files.move(target, previous, StandardCopyOption.ATOMIC_MOVE)
    }
    try {
        Files.move(fresh, target, StandardCopyOption.ATOMIC_MOVE)
        accept(target)
    } catch (e: Exception) {
        deleteTree(target)
        if (replaces) {
            Files.move(previous, target, StandardCopyOption.ATOMIC_MOVE)
        }
        throw e
    }
    deleteTree(previous)
}

fun verifySignature(bundle: Path) {
    output(listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", bundle.toString()))
}

tasks.register("dist") {
    group = "distribution"
    description = "Builds the application and puts it in dist/, replacing the previous one; shows nothing."
    dependsOn(checkAppImage)
    doLast {
        val staged = distStagingDir.get().file("$appName.app").asFile.toPath()
        deleteTree(distStagingDir.get().asFile.toPath())
        // ditto keeps symbolic links, extended attributes, permissions and modification times.
        output(listOf("/usr/bin/ditto", imageDir.get().asFile.path, staged.toString()))
        verifySignature(staged)
        replaceBundle(staged, distDir.asFile.toPath()) { bundle ->
            verifySignature(bundle)
            startWithCache(bundle.toFile(), temporaryDir.resolve("run"))
        }
        logger.quiet("Application: ${distDir.file("$appName.app").asFile.path}")
    }
}

// --- Installer --------------------------------------------------------------

val dmgFile = packageDir.map { it.file("$appName-$appVersion.dmg") }
val dmgStagingDir = packageDir.map { it.dir("dmg-staging") }

/** The command that makes the installer from a directory. Nothing is attached or opened. */
fun dmgCommand(source: File, target: File) =
    listOf("/usr/bin/hdiutil", "create", "-volname", "$appName $appVersion") +
        listOf("-srcfolder", source.path, "-format", "UDZO", "-ov", target.path)

/**
 * What a distribution adds to the installer: nothing without an identity, the signature with one,
 * and the notarisation, which sends the installer to Apple and waits, with a profile as well.
 */
fun releaseCommands(dmg: File, identity: String?, notary: String?): List<List<String>> {
    requireConsistent(identity, notary)
    val sign = identity?.let {
        listOf("/usr/bin/codesign", "--force", "--sign", it, "--timestamp", dmg.path)
    }
    val notarise = notary?.let {
        listOf("/usr/bin/xcrun", "notarytool", "submit", dmg.path, "--keychain-profile", it, "--wait")
    }
    val staple = notary?.let { listOf("/usr/bin/xcrun", "stapler", "staple", dmg.path) }
    val validate = notary?.let { listOf("/usr/bin/xcrun", "stapler", "validate", dmg.path) }
    return listOfNotNull(sign, notarise, staple, validate)
}

tasks.register("dmg") {
    group = "distribution"
    description = "Builds the application and makes its installer; shows nothing by default."
    dependsOn(checkAppImage)
    doLast {
        val staging = dmgStagingDir.get().asFile
        deleteTree(staging.toPath())
        staging.mkdirs()
        val app = staging.resolve("$appName.app")
        output(listOf("/usr/bin/ditto", imageDir.get().asFile.path, app.path))
        verifySignature(app.toPath())
        // To drag the application on, in the window of the installer.
        Files.createSymbolicLink(staging.resolve("Applications").toPath(), Path.of("/Applications"))

        val target = dmgFile.get().asFile
        tools.files.delete { delete(target) }
        output(dmgCommand(staging, target))
        output(listOf("/usr/bin/hdiutil", "verify", target.path))
        releaseCommands(target, signingIdentity.orNull, notaryProfile.orNull).forEach { output(it) }
        deleteTree(staging.toPath())

        val signature = if (signingIdentity.isPresent) "Developer ID" else "ad hoc, this machine only"
        val notarised = if (notaryProfile.isPresent) "notarised" else "not notarised"
        logger.quiet("Signature: $signature; $notarised")
        logger.quiet("Installer: ${target.path}")
    }
}

// Runs replaceBundle on small directories, so that `check` covers it without building a bundle.
val checkBundleReplacement = tasks.register("checkBundleReplacement") {
    group = "verification"
    description = "Checks that ./og dist replaces its own bundle and nothing else."
    doLast {
        val root = temporaryDir.toPath()

        fun write(path: Path, text: String) {
            Files.createDirectories(path.parent)
            Files.writeString(path, text)
        }

        fun expect(condition: Boolean, what: String) {
            if (!condition) throw GradleException("Bundle replacement: $what")
        }

        /** Runs [body] on a new bundle, a dist path not created yet and a directory outside it. */
        fun case(name: String, body: (fresh: Path, dist: Path, outside: Path) -> Unit) {
            val dir = root.resolve(name)
            val outside = dir.resolve("outside")
            val fresh = dir.resolve("staging/a.app")
            deleteTree(dir)
            write(outside.resolve("kept"), "outside")
            write(fresh.resolve("Contents/new"), "new")
            Files.createSymbolicLink(fresh.resolve("Contents/link"), Path.of("new"))
            body(fresh, dir.resolve("dist"), outside)
            expect(Files.readString(outside.resolve("kept")) == "outside", "$name: outside changed")
        }

        fun populate(dist: Path, outside: Path) {
            write(dist.resolve("other.txt"), "other")
            write(dist.resolve("b.app/Contents/file"), "other")
            write(dist.resolve("a.app/Contents/old"), "old")
            Files.createSymbolicLink(dist.resolve("a.app/Contents/outside"), outside)
        }

        fun expectOthersKept(dist: Path) {
            expect(Files.readString(dist.resolve("other.txt")) == "other", "other file changed")
            expect(Files.readString(dist.resolve("b.app/Contents/file")) == "other", "b.app changed")
        }

        fun expectNew(bundle: Path) {
            val names = Files.list(bundle.resolve("Contents")).use { entries ->
                entries.map { it.fileName.toString() }.sorted().toList()
            }
            expect(!Files.isSymbolicLink(bundle), "the bundle is a link")
            expect(names == listOf("link", "new"), "the bundle contains $names")
            expect(Files.isSymbolicLink(bundle.resolve("Contents/link")), "a link was not kept")
        }

        fun fails(action: () -> Unit) =
            try {
                action()
                false
            } catch (e: GradleException) {
                true
            }

        case("first") { fresh, dist, _ ->
            replaceBundle(fresh, dist) { expectNew(it) }
            expectNew(dist.resolve("a.app"))
        }
        case("replace") { fresh, dist, outside ->
            populate(dist, outside)
            replaceBundle(fresh, dist) {}
            expectNew(dist.resolve("a.app"))
            expectOthersKept(dist)
            expect(fresh.parent.toFile().list()?.isEmpty() == true, "staging is not empty")
        }
        case("bundle-is-link") { fresh, dist, outside ->
            Files.createDirectories(dist)
            Files.createSymbolicLink(dist.resolve("a.app"), outside)
            replaceBundle(fresh, dist) {}
            expectNew(dist.resolve("a.app"))
        }
        case("dist-is-link") { fresh, dist, outside ->
            write(outside.resolve("a.app/Contents/old"), "old")
            Files.createSymbolicLink(dist, outside)
            expect(fails { replaceBundle(fresh, dist) {} }, "a linked dist was accepted")
            expect(Files.exists(outside.resolve("a.app/Contents/old")), "deleted through the link")
        }
        case("rejected") { fresh, dist, outside ->
            populate(dist, outside)
            val failed = fails { replaceBundle(fresh, dist) { throw GradleException("rejected") } }
            expect(failed, "the failure was hidden")
            expect(Files.exists(dist.resolve("a.app/Contents/old")), "previous bundle not restored")
            expect(!Files.exists(dist.resolve("a.app/Contents/new")), "rejected bundle left behind")
            expectOthersKept(dist)
        }
        case("first-rejected") { fresh, dist, _ ->
            fails { replaceBundle(fresh, dist) { throw GradleException("rejected") } }
            expect(dist.toFile().list()?.isEmpty() == true, "rejected bundle left behind")
        }
    }
}

// Runs imageProblems on a small directory that looks like an image, right and then wrong in one way
// at a time, and compares the commands of the signature and of the installer with what they must be.
// Nothing is started.
val checkPackagingRules = tasks.register("checkPackagingRules") {
    group = "verification"
    description = "Checks what ./og package link refuses, and the commands of the signature."
    doLast {
        val image = temporaryDir.resolve("$appName.app")
        val classes = temporaryDir.resolve("classes")
        val examples = temporaryDir.resolve("examples")

        fun expect(condition: Boolean, what: String) {
            if (!condition) throw GradleException("Packaging rules: $what")
        }

        fun write(file: File, text: String) {
            file.parentFile.mkdirs()
            file.writeText(text)
        }

        val usage = "NSCalendarsUsageDescription"
        val plist =
            mapOf("CFBundleExecutable" to "a", "LSMinimumSystemVersion" to "11.0", usage to "why")
        fun writePlist(keys: Map<String, String>) {
            val body = keys.entries.joinToString("") { (key, value) ->
                "<key>$key</key><string>$value</string>\n"
            }
            write(
                image.resolve("Contents/Info.plist"),
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "https://nowhere.invalid/a.dtd">
                <plist version="1.0"><dict><key>NSHighResolutionCapable</key><true/>
                """.trimIndent() + "\n$body</dict></plist>\n",
            )
        }

        val icon = "CFBundleIconFile" to "a.icns"
        val drawn = temporaryDir.resolve("drawn.icns")
        write(drawn, "icon")
        // That of the system which each turn below is about.
        var layout = macLayout
        fun launcher() = image.resolve(layout.launcher)
        fun config() = image.resolve("${layout.app}/a.cfg")
        fun helper() = image.resolve(layout.helper)
        fun helperConfig() = image.resolve("${layout.app}/$helperName.cfg")
        fun home() = image.resolve(layout.runtime)
        fun library() = home().resolve("${layout.libraries}/libfx.${layout.extension}")
        fun legal() = image.resolve(layout.legal)
        fun prepare() {
            listOf(image, classes, examples).forEach { deleteTree(it.toPath()) }
            if (layout == macLayout) {
                writePlist(plist + icon)
                write(image.resolve("Contents/Resources/a.icns"), "icon")
                write(image.resolve("Contents/Resources/fr.lproj/a.strings"), "why")
            }
            write(launcher(), "launcher")
            launcher().setExecutable(true)
            write(config(), "[Application]\napp.mainmodule=m/p.Main\n[JavaOptions]\njava-options=-Xa\n")
            write(helper(), "helper")
            helper().setExecutable(true)
            write(helperConfig(), "app.mainmodule=m/p.Helper\njava-options=-Xh\n")
            write(classes.resolve("m/p/Helper.class"), "helper")
            write(library(), "library")
            write(home().resolve("legal/java.base/LICENSE"), "licence")
            write(legal().resolve("NOTICE.txt"), "Library\n  lib-1.0\n  Its licence: Its.txt\n")
            write(legal().resolve("Its.txt"), "licence")
            write(classes.resolve("m/p/Main.class"), "main")
            write(examples.resolve("sample.toml"), "sample")
            write(examples.resolve("src/main/java/p/Main.java"), "source")
            write(examples.resolve("src/test/java/p/ATest.java"), "source")
            write(examples.resolve("src/spike/java/p/spike/A.java"), "source")
        }

        fun problems(modules: Set<String> = setOf("java.base", "m"), system: String = "11.0") =
            imageProblems(
                Expected(
                    layout = layout,
                    plist = if (layout == macLayout) plist else mapOf(),
                    texts = if (layout == macLayout) mapOf("fr.lproj/a.strings" to "why") else mapOf(),
                    icon = if (layout == macLayout) drawn else null,
                    main = "m/p.Main",
                    options = listOf("-Xa"),
                    helper = "m/p.Helper",
                    helperOptions = listOf("-Xh"),
                    modules = setOf("java.base", "m"),
                    libraries = setOf(library().name),
                    notices = setOf("lib-1.0.jar"),
                    otherClasses = classesOutsideMain(listOf(examples)),
                    forbidden = privateFiles(listOf(examples)),
                ),
                Actual(image, classes, modules, mapOf(library().name to system)),
            )

        /** Checks that a fault is found, and nothing else. */
        fun refused(problem: String, find: () -> List<String> = { problems() }, fault: () -> Unit) {
            prepare()
            fault()
            val found = find()
            expect(found.size == 1 && problem in found.single(), "'$problem' expected, found $found")
        }

        // By name: the others here are taken from the lists that they check.
        expect(
            imagePlist().keys.filter { it.endsWith("UsageDescription") }.toSet() ==
                setOf(
                    "NSCalendarsFullAccessUsageDescription",
                    "NSCalendarsUsageDescription",
                    "NSRemindersFullAccessUsageDescription",
                    "NSRemindersUsageDescription",
                ),
            "the usage keys of the image",
        )

        // What every system must have, then below what is the same code for all or for macOS only.
        for (each in listOf(linuxLayout, windowsLayout, macLayout)) {
            layout = each
            prepare()
            expect(problems().isEmpty(), "a good image is refused: ${problems()}")
            refused("no launcher") { launcher().delete() }
            refused("the launcher has the options []") {
                write(config(), "app.mainmodule=m/p.Main\n")
            }
            refused("no helper") { helper().delete() }
            // It would load the toolkits with those of the application.
            refused("the helper has the options [-Xa]") {
                write(helperConfig(), "app.mainmodule=m/p.Helper\njava-options=-Xa\n")
            }
            refused("libraries: [${library().name}]") { library().delete() }
            refused("missing licences: [Its.txt]") { legal().resolve("Its.txt").delete() }
            refused("missing licences: [LICENSE]") {
                home().resolve("legal/java.base/LICENSE").delete()
            }
        }
        refused("Info.plist: LSMinimumSystemVersion is null") {
            writePlist(plist - "LSMinimumSystemVersion" + icon)
        }
        refused("Info.plist: LSMinimumSystemVersion is 10.11, not 11.0") {
            writePlist(plist + icon + ("LSMinimumSystemVersion" to "10.11"))
        }
        refused("[NSMicrophoneUsageDescription]") {
            writePlist(plist + icon + ("NSMicrophoneUsageDescription" to "why"))
        }
        refused("Info.plist: $usage is null") { writePlist(plist - usage + icon) }
        refused("texts of Info.plist: [fr.lproj/a.strings]") {
            write(image.resolve("Contents/Resources/fr.lproj/a.strings"), "other")
        }
        refused("no icon a.icns") { image.resolve("Contents/Resources/a.icns").delete() }
        refused("a.icns is not the icon") { write(image.resolve("Contents/Resources/a.icns"), "java") }
        // Windows has no such permission.
        if (!onWindows) {
            refused("no launcher") { launcher().setExecutable(false) }
        }
        refused("the launcher starts [m/p.Other]") {
            write(config(), config().readText().replace("p.Main", "p.Other"))
        }
        refused("the launcher has the options [-Xa, -Xb]") { config().appendText("java-options=-Xb\n") }
        refused("missing modules: [m]", { problems(modules = setOf("java.base")) }) {}
        refused("nothing needs: [x]", { problems(modules = setOf("java.base", "m", "x")) }) {}
        refused("the helper starts [m/p.Main]") {
            write(helperConfig(), helperConfig().readText().replace("p.Helper", "p.Main"))
        }
        refused("more launchers than two: [a.cfg, b.cfg]") { write(config().resolveSibling("b.cfg"), "") }
        refused("no class m/p/Helper.class") { classes.resolve("m/p/Helper.class").delete() }
        refused("no class m/p/Main.class") { classes.resolve("m/p/Main.class").delete() }
        refused("prototypes: [m/p/spike/A.class]") { write(classes.resolve("m/p/spike/A.class"), "a") }
        refused("prototypes: [m/p/ATest\$B.class]") { write(classes.resolve("m/p/ATest\$B.class"), "a") }
        refused("plan/examples/: [copy.txt]") { write(image.resolve("Contents/app/copy.txt"), "sample") }
        refused("plan/examples/: [copy.bin]") { write(classes.resolve("m/copy.bin"), "sample") }
        refused("no test classes") {
            listOf("src/test", "src/spike").forEach { deleteTree(examples.resolve(it).toPath()) }
        }
        refused("plan/examples/: [a.org]") { write(classes.resolve("m/a.org"), "other") }
        refused("NOTICE.txt does not name [lib-1.0.jar]") {
            write(legal().resolve("NOTICE.txt"), "lib-0.9\nIts.txt\n")
        }
        refused("more than macOS 11.0", { problems(system = "26.0") }) {}
        expect(!isLater("11", "11.0") && !isLater("10.15", "11.0") && isLater("11.1", "11"), "versions")

        val listing = "/x/liba.dylib:\n\t/built/liba.dylib (compat)\n\t@rpath/libc.dylib (compatibility version 1.0.0)\n" +
            "\t/usr/lib/libz.1.dylib (compatibility version 1.0.0)\n\t/opt/b/libb.dylib (compat)\n"
        expect(outsideLibraries(listing) == listOf("/opt/b/libb.dylib"), "outside libraries")

        prepare()
        write(home().resolve("bin/java"), "java")
        val adHoc = signingCommands(image, null)
        expect(
            adHoc == listOf(listOf("/usr/bin/codesign", "--force", "--sign", "-", image.path)),
            "without an identity the signature is $adHoc",
        )
        val signed = signingCommands(image, "Someone")
        expect(signed.all { "Someone" in it && "--timestamp" in it && "runtime" in it }, "$signed")
        // From the inside outwards: a seal covers what is under it.
        val order = listOf(helper(), home().resolve("bin/java"), library()) +
            listOf(image.resolve("Contents/runtime"), image)
        expect(signed.map { it.last() } == order.map { it.path }, "order of the signatures: $signed")
        val entitled = signed.filter { "--entitlements" in it }.map { it.last() }
        expect(entitled == listOf(order[0].path, order[1].path, image.path), "entitlements on $entitled")

        val dmg = temporaryDir.resolve("a.dmg")
        expect(releaseCommands(dmg, null, null).isEmpty(), "something is done without properties")
        expect(releaseCommands(dmg, "Someone", null).size == 1, "signature of the installer")
        val release = releaseCommands(dmg, "Someone", "profile")
        expect(release.map { it[2] } == listOf("--sign", "submit", "staple", "validate"), "$release")
        val refusedAlone = try {
            releaseCommands(dmg, null, "profile")
            false
        } catch (e: GradleException) {
            true
        }
        expect(refusedAlone, "a notarisation without identity was accepted")
        expect("attach" !in dmgCommand(image, dmg), "the installer is attached")
    }
}

// The commands of the packages of Linux and Windows, and what is found in them, on any system: jpackage
// does not run.
val checkInstallerRules = tasks.register("checkInstallerRules") {
    group = "verification"
    description = "Checks the commands of packageInstaller and what it refuses, without making anything."
    doLast {
        fun expect(condition: Boolean, what: String) {
            if (!condition) throw GradleException("Packages: $what")
        }

        fun write(path: String, text: String) =
            temporaryDir.resolve(path).also { it.parentFile.mkdirs() }.writeText(text)

        val image = temporaryDir.resolve("image")
        val target = temporaryDir.resolve("made")
        write("icons/$appName.png", "icon")
        val icon = temporaryDir.resolve("icons/$appName.png")
        val commands = listOf("deb", "rpm", "msi").associateWith { installerCommand(it, image, icon, target) }
        commands.forEach { (type, command) ->
            fun value(option: String) = command[command.indexOf(option) + 1]
            expect(value("--type") == type && value("--app-image") == image.path, "$command")
            expect(value("--app-version") == appVersion, "the version of the .$type")
            // The launcher of the image has them; and nothing takes the .org files.
            val foreign = listOf("--java-options", "--module", "--file-associations", "--arguments")
            expect(command.none { it in foreign }, "$command")
            expect(("--linux-shortcut" in command) == (type != "msi"), "menu entry of the .$type")
            // Ignored with --app-image.
            expect("--icon" !in command, "the icon of the .$type")
            expect(type == "msi" || value("--resource-dir") == icon.parent, "the icon of the .$type")
        }
        val msi = commands.getValue("msi")
        expect(listOf("--win-menu", "--win-per-user-install").all { it in msi }, "$msi")
        expect(java.util.UUID.fromString(upgradeCode.get()).toString() == upgradeCode.get(), "upgrade code")

        val listing = "drwxr-xr-x root/root 0 2026-01-01 00:00 ./opt/orgami/\n" +
            "-rwxr-xr-x root/root 9 2026-01-01 00:00 ./opt/orgami/bin/orgami\n" +
            "/opt/orgami/lib/app/orgami.cfg\n/opt/orgami/lib/app/orgami-askpass.cfg\n"
        val absent = unlisted(listing, linuxLayout, linuxDirectory)
        val missing = listOf("/opt/orgami/bin/orgami-askpass", "/opt/orgami/lib/runtime/lib/modules")
        expect(absent == missing, "list of a package: $absent")

        val menu = temporaryDir.resolve("menu")
        val lines = "[Desktop Entry]\nName=orgami\nExec=/opt/orgami/bin/orgami\n" +
            "Icon=/opt/orgami/lib/orgami.png\nCategories=Office;Calendar;\n"
        val script = "xdg-desktop-menu install /opt/orgami/lib/orgami-orgami.desktop\n"
        write("menu/lib/orgami-orgami.desktop", lines)
        write("menu/lib/orgami.png", "icon")
        expect(menuProblems(menu, script, icon).isEmpty(), "a good menu entry is refused")
        expect(menuProblems(menu, "", icon).size == 1, "a menu entry that nothing installs")
        write("menu/lib/orgami.png", "other")
        val other = menuProblems(menu, script, icon)
        expect(other.size == 1 && "5 bytes" in other.single(), "another icon: $other")
        write("menu/lib/java.png", "icon")
        menu.resolve("lib/orgami.png").delete()
        val none = menuProblems(menu, script, icon)
        expect(none.size == 1 && "[lib/java.png]" in none.single(), "no icon: $none")
        write("menu/lib/orgami.png", "icon")
        write("menu/lib/orgami-orgami.desktop", lines.replace("bin/orgami", "bin/other"))
        expect(menuProblems(menu, script, icon).size == 1, "a menu entry of another program")

        val facts = "ProductName=orgami\r\nProductVersion=$appVersion\r\n" +
            "UpgradeCode={${upgradeCode.get().uppercase()}}\r\n"
        for (name in listOf("orgami", "abc123|orgami")) {
            val found = msiProblems("${facts}Shortcut=$name\r\n")
            expect(found.isEmpty(), "a good .msi is refused: $found")
        }
        expect(msiProblems(facts).size == 1, "an .msi without shortcut")
        expect(msiProblems("Shortcut=orgami\n").size == 3, "an .msi of something else")
    }
}

// What ./og package measure opens: a generated workspace of the size in the budget of
// plan/ARCHITECTURE.md §8, and the small one of the training run, both under the preferences of that.
val benchWorkspace = ":org-core:benchWorkspace"
val benchFiles = project(":org-core").layout.buildDirectory.dir("bench-workspace")
val measureInputs = listOf(benchWorkspace, "trainingInput")
val measureScript = file("packaging/measure-startup.sh")

/** Prepares a new directory for the script: two areas of AotTraining.Area, generated and sample. */
fun prepareMeasure(area: File) {
    tools.files.delete { delete(area) }
    val sample = tasks.named("trainingInput").get().outputs.files.singleFile
    tools.files.copy { from(sample); into(area.resolve("sample")) }
    tools.files.copy { from(sample.resolve("data")); into(area.resolve("generated/data")) }
    tools.files.copy { from(benchFiles); into(area.resolve("generated/home/org/agenda")) }
}

/** The arguments of the script, given the launchers without and with the cache. */
fun measureArguments(runs: String, quietSeconds: Int, area: File, launchers: List<File>) =
    listOf(
        runs,
        quietSeconds.toString(),
        area.path,
        jdkTool("java"),
        runtimeJars.joinToString(":") { it.path },
        "$mainModule/$mainClass",
    ) + launchers.map { it.path }

// The script itself, with the headless platform and without an image: a stand-in for its launchers
// starts the plain JVM. Its figures say nothing of a start on a screen.
val checkMeasure = tasks.register("checkMeasure") {
    group = "verification"
    description = "Makes the runs of ./og package measure off the screen and checks where they write."
    val hostOs = providers.systemProperty("os.name")
    onlyIf("the script is for macOS") { hostOs.get() == "Mac OS X" }
    dependsOn("jar", measureInputs)
    inputs.files(measureScript, runtimeJars, benchFiles, tasks.named("trainingInput"))
    val directory = layout.buildDirectory.dir(name)
    outputs.dir(directory)
    timeout = java.time.Duration.ofMinutes(10)
    doLast {
        fun contents(files: File) =
            files.walkTopDown().filter { it.isFile }
                .associate { it.relativeTo(files).path to it.readBytes().toList() }

        val root = directory.get().asFile
        tools.files.delete { delete(root) }
        val area = root.resolve("area")
        // Nothing may appear in these two: the script has a home of its own for the JVM.
        val user = root.resolve("user")
        val temporary = root.resolve("tmp")
        listOf(user, temporary).forEach { it.mkdirs() }
        val javaOptions = listOf(
            "-Dglass.platform=headless",
            // The hardware pipelines do not work with the headless platform (JDK-8382148).
            "-Dprism.order=sw",
            "-Duser.home=$user",
            "-Djava.io.tmpdir=$temporary",
        )
        val environment = mapOf(
            "JAVA_TOOL_OPTIONS" to javaOptions.joinToString(" ") { "\"$it\"" },
            "TMPDIR" to temporary.path,
        )
        logger.quiet(output(listOf(measureScript.path, "--self-test"), environment).trim())

        prepareMeasure(area)
        val workspaces = listOf("generated", "sample").map { area.resolve("$it/home/org") }
        val before = workspaces.map(::contents)
        val launcher = root.resolve("launcher")
        launcher.writeText(
            """
            #!/bin/sh
            exec '${jdkTool("java")}' ${launcherOptions.joinToString(" ")} \
              --module-path '${runtimeJars.joinToString(":") { it.path }}' \
              --module $mainModule/$mainClass "$@"
            """.trimIndent() + "\n",
        )
        launcher.setExecutable(true)
        // The second of rest shows that the application stays until its input ends.
        val arguments = measureArguments("1", 1, area, listOf(launcher, launcher))
        val text = output(listOf(measureScript.path) + arguments, environment)

        fun expect(condition: Boolean, problem: String) {
            if (!condition) throw GradleException("./og package measure: $problem\n$text")
        }
        val milliseconds = "[1-9][0-9]*(\\.5)? ms \\([1-9][0-9]* to [1-9][0-9]*\\)"
        val memory = "[1-9][0-9]* MB \\([1-9][0-9]* to [1-9][0-9]*\\)"
        val rows = text.lines().filter { it.startsWith("| ") }.drop(1)
        val names = listOf("Generated", "Sample").flatMap { workspace ->
            listOf(
                "Plain JVM, module path",
                "Application image, cache missing",
                "Application image, with cache",
            ).map { "| $workspace | $it |" }
        }
        expect(rows.size == names.size, "not one row for each workspace and condition")
        rows.zip(names).forEach { (row, name) ->
            val figures = Regex(" $milliseconds \\| $milliseconds \\| $memory \\|")
            expect(row.startsWith(name) && figures.matches(row.removePrefix(name)), "row $row")
        }
        expect(
            Regex("(?m)^Generated: 200 files, [1-9][0-9]{4} entries, 200000 lines, [1-9][0-9]{6,} bytes$")
                .containsMatchIn(text),
            "not the size of the budget",
        )
        expect(workspaces.map(::contents) == before, "the runs changed the Org files")

        // The state of the window is saved, so the runs did have their data in the area.
        val areas = listOf("generated", "sample").map(area::resolve)
        expect(areas.all { it.resolve("data/state.toml").isFile }, "no state.toml in the areas")
        fun others(files: File, vararg expected: String) =
            files.listFiles().orEmpty().filter { it.name !in expected }
        val stray =
            others(user) + others(temporary) + others(root, "area", "user", "tmp", "launcher") +
                others(area, "generated", "sample", "user", "results") +
                others(area.resolve("user"), ".openjfx") +
                areas.flatMap { others(it, "data", "home") + others(it.resolve("home"), "org") }
        expect(stray.isEmpty(), "written outside the areas: $stray")
        logger.info(text)
    }
}

// What ./og dist and ./og package dmg start, by the tasks they depend on, and the platform of the
// training run, by its options. Nothing is run.
val checkUnseenPackaging = tasks.register("checkUnseenPackaging") {
    group = "verification"
    description = "Checks that ./og dist and ./og package dmg start nothing on the screen."
    doLast {
        fun expect(condition: Boolean, what: String) {
            if (!condition) throw GradleException("Packaging off the screen: $what")
        }

        for (name in listOf("dist", "dmg")) {
            val found = mutableSetOf<Task>()
            val left = ArrayDeque(listOf(tasks.getByName(name)))
            while (left.isNotEmpty()) {
                val task = left.removeFirst()
                if (found.add(task)) left += task.taskDependencies.getDependencies(task)
            }
            val names = found.map { it.name }
            val shown = names.filter { it in setOf("packageApp", "measureStartup") }
            expect(shown.isEmpty(), "$name depends on $shown")
            expect("checkAppImage" in names, "$name does not depend on checkAppImage")
        }

        fun platform(training: String?) =
            trainingOptions(File("a.aot"), File("user"), training).filter {
                it == "-Dglass.platform=headless" || it == "-Dprism.order=sw"
            }
        expect(platform(null).size == 2, "by default the training has the options ${platform(null)}")
        expect(platform("headless").size == 2, "headless gives the options ${platform("headless")}")
        expect(platform("screen").isEmpty(), "screen gives the options ${platform("screen")}")
        val refused = try {
            platform("other")
            false
        } catch (e: GradleException) {
            true
        }
        expect(refused, "another value of orgami.training was accepted")
    }
}

tasks.named("check") {
    dependsOn(checkBundleReplacement, checkPackagingRules, checkInstallerRules, checkMeasure)
    dependsOn(checkUnseenPackaging)
}

tasks.register<Exec>("measureStartup") {
    group = "verification"
    description = "Measures the start of the output of packageApp: times and memory."
    dependsOn(requireMacOs, "jar", measureInputs)
    val runs = providers.gradleProperty("runs").orElse("10")
    val area = layout.buildDirectory.dir("measure")
    executable = measureScript.path
    doFirst {
        prepareMeasure(area.get().asFile)
        val launchers = listOf(
            noCacheDir.get().file("$appName.app/Contents/MacOS/$appName"),
            imageDir.get().file("Contents/MacOS/$appName"),
        ).map { it.asFile }
        args(measureArguments(runs.get(), quietSeconds = 5, area.get().asFile, launchers))
    }
}
