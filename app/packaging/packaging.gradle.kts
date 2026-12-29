// Packaging pipeline (plan/PACKAGING.md §1 to §5), applied by app/build.gradle.kts and called by
// ./og package, ./og package link and ./og dist. The application is started only by appImage (the AOT
// training run), packageApp, dist and measureStartup; packageLink depends on none of them, because
// agents run it (AGENTS.md §2, rule 8). macOS only; `check` runs none of it except checkBundleReplacement,
// which needs no bundle. Everything is written under app/build/package, and ./og dist also writes
// dist/orgami.app.
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

interface Tools {
    @get:Inject val exec: ExecOperations
    @get:Inject val files: FileSystemOperations
}

val tools = objects.newInstance<Tools>()
val mainModule = "orgami.app"
val mainClass = "orgami.app.shell.Main"
val appName = "orgami"
val cacheName = "$appName.aot"

val launcherOptions = (extra["launcherOptions"] as List<*>).map { it.toString() }

val packageDir = layout.buildDirectory.dir("package")
val modularJarsDir = packageDir.map { it.dir("modular-jars") }
val jmodsDir = packageDir.map { it.dir("jmods") }
val runtimeDir = packageDir.map { it.dir("runtime") }
val moduleDepsFile = packageDir.map { it.file("module-deps.txt") }
val imageDir = packageDir.map { it.dir("$appName.app") }
val noCacheDir = packageDir.map { it.dir("no-cache") }
val distStagingDir = packageDir.map { it.dir("dist-staging") }
val distDir = rootProject.layout.projectDirectory.dir("dist")

val javaHome =
    extensions.getByType<JavaToolchainService>()
        .launcherFor(extensions.getByType<JavaPluginExtension>().toolchain)
        .map { it.metadata.installationPath }

fun jdkTool(name: String) = javaHome.get().file("bin/$name").asFile.path

val runtimeJars = files(tasks.named("jar"), configurations.named("runtimeClasspath"))
val javafxJars = runtimeJars.filter { it.name.startsWith("javafx-") }
val applicationJars = runtimeJars.filter { !it.name.startsWith("javafx-") }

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
    val hostOs = providers.systemProperty("os.name")
    doLast {
        if (hostOs.get() != "Mac OS X") {
            throw GradleException("Packaging is implemented for macOS only (plan/PACKAGING.md §7)")
        }
    }
}

// The JavaFX jars of Maven Central carry their native libraries as resources. Linked as they are,
// JavaFX would extract the libraries to ~/.openjfx at run time. In a JMOD file they have a section
// of their own, which jlink copies to the lib directory of the runtime, where JavaFX looks first.
val javafxJmods = tasks.register("javafxJmods") {
    dependsOn(requireMacOs)
    inputs.files(javafxJars)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.dir(jmodsDir)
    doLast {
        tools.files.delete { delete(jmodsDir) }
        jmodsDir.get().asFile.mkdirs()
        javafxJars.forEach { jar ->
            val classes = temporaryDir.resolve("${jar.name}/classes")
            val libraries = temporaryDir.resolve("${jar.name}/lib")
            tools.files.sync {
                from(zipTree(jar)) { exclude("*.dylib", "META-INF/MANIFEST.MF") }
                into(classes)
            }
            tools.files.sync {
                from(zipTree(jar)) { include("*.dylib") }
                into(libraries)
            }
            val jmod = jmodsDir.get().file("${jar.nameWithoutExtension}.jmod").asFile.path
            val command = mutableListOf(jdkTool("jmod"), "create", "--class-path", classes.path)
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
    // A fixed date, so that the same jar always gives the same bytes.
    output(
        listOf(jdkTool("jar"), "--update", "--file", jar.path, "--date", "1980-01-01T00:00:02Z") +
            listOf("-C", classes.path, "module-info.class"),
    )
}

// jlink refuses a jar without module descriptor (an automatic module). Such a library is linked from
// a copy that has one; the build, the tests and ./og run keep using the published jar.
val modularJars = tasks.register("modularJars") {
    dependsOn(requireMacOs)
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
                listOf("--ignore-missing-deps", "--module-path", jars.joinToString(":")) + jars,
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
        // The native commands stay: the JVM starts bin/java of this runtime to write the AOT cache.
        output(
            listOf(jdkTool("jlink"), "--module-path", modulePath.joinToString(":")) +
                listOf("--add-modules", "$mainModule,${moduleDepsFile.get().asFile.readText()}") +
                listOf("--strip-debug", "--no-header-files", "--no-man-pages") +
                listOf("--output", runtimeDir.get().asFile.path),
        )
    }
}

// Neither this task nor appImage declares outputs: appImage and packageLink change the image in place.
val linkImage = tasks.register("linkImage") {
    description = "Builds the application image without AOT cache; starts nothing."
    dependsOn(linkRuntime)
    val appVersion = project.version.toString()
    val bundleId = providers.gradleProperty("orgami.bundleId")
    doLast {
        val image = imageDir.get().asFile
        val config = image.resolve("Contents/app/$appName.cfg")
        tools.files.delete { delete(imageDir) }

        // jpackage refuses a version starting with 0; the real one is put back below.
        val acceptedVersion = appVersion.replace(Regex("^0(?=\\.|$)"), "1")
        output(
            listOf(jdkTool("jpackage"), "--type", "app-image", "--name", appName) +
                listOf("--app-version", acceptedVersion) +
                listOf("--mac-package-identifier", bundleId.get()) +
                listOf("--runtime-image", runtimeDir.get().asFile.path) +
                listOf("--module", "$mainModule/$mainClass") +
                launcherOptions.flatMap { listOf("--java-options", it) } +
                listOf("--dest", packageDir.get().asFile.path),
        )
        val infoPlist = image.resolve("Contents/Info.plist").path
        listOf("CFBundleShortVersionString", "CFBundleVersion").forEach { key ->
            output(listOf("/usr/bin/plutil", "-replace", key, "-string", appVersion, infoPlist))
        }
        val options = config.readText().trimEnd()
            .replace("app-version=$acceptedVersion", "app-version=$appVersion")
        config.writeText("$options\n")
    }
}

fun signImage(image: File) {
    output(listOf("/usr/bin/codesign", "--force", "--sign", "-", image.path))
    output(listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", image.path))
}

val appImage = tasks.register("appImage") {
    description = "Trains the AOT cache of the application image, which it starts, and signs it."
    dependsOn(linkImage, "trainingInput")
    doLast {
        val image = imageDir.get().asFile
        val launcher = image.resolve("Contents/MacOS/$appName").path
        val config = image.resolve("Contents/app/$appName.cfg")
        val cache = image.resolve("Contents/app/$cacheName")
        val options = config.readText().trimEnd()

        // All that the run reads and writes is in this directory, a new copy each time. The home
        // directory is given too, although the application does not ask for it in this mode.
        val area = temporaryDir.resolve("run")
        tools.files.sync { from(tasks.named("trainingInput")); into(area) }
        // Training goes through the launcher, so it has the JVM options of the launcher.
        val toolOptions = listOf("-XX:AOTCacheOutput=${cache.path}", "-Duser.home=$area/home")
        val training = output(
            listOf(launcher, "--aot-training", area.path),
            mapOf("JAVA_TOOL_OPTIONS" to toolOptions.joinToString(" ") { "\"$it\"" }),
        )
        if (!cache.isFile || training.lines().none { it.startsWith("training: ") }) {
            throw GradleException("The training run wrote no AOT cache:\n$training")
        }
        // Only now: the JVM refuses AOTCache and AOTCacheOutput together.
        config.writeText("$options\njava-options=-XX:AOTCache=\$APPDIR/$cacheName\n")

        // jpackage signed the image; the changes above invalidated the seal.
        signImage(image)
    }
}

tasks.register("packageLink") {
    group = "distribution"
    description = "Builds the application image without its AOT cache and checks it unstarted."
    dependsOn(linkImage)
    doLast {
        val image = imageDir.get().asFile
        val home = image.resolve("Contents/runtime/Contents/Home")

        fun expect(condition: Boolean, what: String) {
            if (!condition) throw GradleException("${image.path}: $what")
        }

        // The copy belongs to an earlier image; without it, measureStartup refuses to run.
        tools.files.delete { delete(noCacheDir) }

        // bin/java of the runtime prints the names and exits; it loads no class of the application.
        val modules = toolOutput(listOf(home.resolve("bin/java").path, "--list-modules"))
            .lines().filter { it.isNotBlank() }.map { it.substringBefore('@') }
        // First line of the description: name[@version] location.
        val packed = linkedJars().map { jar ->
            toolOutput(listOf(jdkTool("jar"), "--describe-module", "--file", jar.path))
                .substringBefore(' ').substringBefore('@')
        }
        val expected = moduleDepsFile.get().asFile.readText().split(',') + packed
        expect(modules.containsAll(expected), "missing modules: ${expected - modules.toSet()}")

        val content = toolOutput(
            listOf(jdkTool("jimage"), "list", "--include", "regex:/$mainModule/.*") +
                home.resolve("lib/modules").path,
        )
        val mainFile = "${mainClass.replace('.', '/')}.class"
        expect(content.lines().any { it.trim() == mainFile }, "no class $mainClass")

        val libraries = javafxJars.flatMap { jar ->
            zipTree(jar).matching { include("*.dylib") }.map { it.name }
        }
        val missing = libraries.filter { !home.resolve("lib/$it").isFile }
        expect(libraries.isNotEmpty() && missing.isEmpty(), "missing JavaFX libraries: $missing")

        expect(image.resolve("Contents/MacOS/$appName").canExecute(), "no launcher")
        val config = image.resolve("Contents/app/$appName.cfg").readText()
        expect("app.mainmodule=$mainModule/$mainClass" in config, "wrong main class in $appName.cfg")

        signImage(image)

        fun megabytes(directory: File) =
            directory.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_000_000
        logger.quiet("Modules (${modules.size}): ${modules.joinToString(" ")}")
        logger.quiet("Size: image ${megabytes(image)} MB, of which runtime ${megabytes(home)} MB")
        logger.quiet("Signature: ad hoc, verified")
        logger.quiet("Linked, never started, without AOT cache: ${image.path}")
    }
}

/** Starts the packaged application and checks whether the JVM complained about its AOT cache. */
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
    description = "Builds the application image and starts it with and without its AOT cache."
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
    description = "Puts the application built by packageApp in dist/, replacing the previous one."
    dependsOn("packageApp")
    doLast {
        val staged = distStagingDir.get().file("$appName.app").asFile.toPath()
        deleteTree(distStagingDir.get().asFile.toPath())
        // ditto keeps symbolic links, extended attributes, permissions and modification times.
        output(listOf("/usr/bin/ditto", imageDir.get().asFile.path, staged.toString()))
        verifySignature(staged)
        replaceBundle(staged, distDir.asFile.toPath()) { bundle ->
            verifySignature(bundle)
            smoke(bundle.toFile(), cacheExpected = true)
        }
        logger.quiet("Application: ${distDir.file("$appName.app").asFile.path}")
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

tasks.named("check") { dependsOn(checkBundleReplacement) }

tasks.register<Exec>("measureStartup") {
    group = "verification"
    description = "Measures the time to the first frame; needs the output of packageApp."
    dependsOn(requireMacOs, "jar")
    val runs = providers.gradleProperty("runs").orElse("10")
    val script = file("packaging/measure-startup.sh")
    executable = script.path
    doFirst {
        args(
            runs.get(),
            jdkTool("java"),
            runtimeJars.joinToString(":") { it.path },
            "$mainModule/$mainClass",
            noCacheDir.get().file("$appName.app/Contents/MacOS/$appName").asFile.path,
            imageDir.get().file("Contents/MacOS/$appName").asFile.path,
        )
    }
}
