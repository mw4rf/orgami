// Packaging pipeline (plan/PACKAGING.md §1 to §5), applied by app/build.gradle.kts and called by
// ./og package. macOS only; never part of `check`. Everything is written under app/build/package.
import java.io.ByteArrayOutputStream

interface Tools {
    @get:Inject val exec: ExecOperations
    @get:Inject val files: FileSystemOperations
}

val tools = objects.newInstance<Tools>()
val mainModule = "orgami.app"
val mainClass = "orgami.app.shell.Main"
val appName = "orgami"
val cacheName = "$appName.aot"

val packageDir = layout.buildDirectory.dir("package")
val jmodsDir = packageDir.map { it.dir("jmods") }
val runtimeDir = packageDir.map { it.dir("runtime") }
val moduleDepsFile = packageDir.map { it.file("module-deps.txt") }
val imageDir = packageDir.map { it.dir("$appName.app") }
val noCacheDir = packageDir.map { it.dir("no-cache") }

val javaHome =
    extensions.getByType<JavaToolchainService>()
        .launcherFor(extensions.getByType<JavaPluginExtension>().toolchain)
        .map { it.metadata.installationPath }

fun jdkTool(name: String) = javaHome.get().file("bin/$name").asFile.path

val runtimeJars = files(tasks.named("jar"), configurations.named("runtimeClasspath"))
val javafxJars = runtimeJars.filter { it.name.startsWith("javafx-") }
val applicationJars = runtimeJars.filter { !it.name.startsWith("javafx-") }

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

// --ignore-missing-deps: javafx.base refers to jdk.jfr, which its descriptor declares optional.
val moduleDeps = tasks.register("moduleDeps") {
    dependsOn(requireMacOs)
    inputs.files(runtimeJars)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.file(moduleDepsFile)
    doLast {
        val jars = runtimeJars.map { it.path }
        val modules = output(
            listOf(jdkTool("jdeps"), "--multi-release", "base", "--print-module-deps") +
                listOf("--ignore-missing-deps", "--module-path", jars.joinToString(":")) + jars,
        )
        moduleDepsFile.get().asFile.writeText(modules.trim())
    }
}

val linkRuntime = tasks.register("linkRuntime") {
    dependsOn(javafxJmods, moduleDeps)
    inputs.files(applicationJars)
    inputs.dir(jmodsDir)
    inputs.file(moduleDepsFile)
    inputs.property("jdk", javaHome.map { it.asFile.path })
    outputs.dir(runtimeDir)
    doLast {
        tools.files.delete { delete(runtimeDir) }
        val modulePath = applicationJars.map { it.path } + jmodsDir.get().asFile.path
        // The native commands stay: the JVM starts bin/java of this runtime to write the AOT cache.
        output(
            listOf(jdkTool("jlink"), "--module-path", modulePath.joinToString(":")) +
                listOf("--add-modules", "$mainModule,${moduleDepsFile.get().asFile.readText()}") +
                listOf("--strip-debug", "--no-header-files", "--no-man-pages") +
                listOf("--output", runtimeDir.get().asFile.path),
        )
    }
}

// One task, because every step after jpackage changes the image in place.
val appImage = tasks.register("appImage") {
    description = "Builds the signed application image with its trained AOT cache."
    dependsOn(linkRuntime)
    val appVersion = project.version.toString()
    val bundleId = providers.gradleProperty("orgami.bundleId")
    doLast {
        val image = imageDir.get().asFile
        val launcher = image.resolve("Contents/MacOS/$appName").path
        val config = image.resolve("Contents/app/$appName.cfg")
        val cache = image.resolve("Contents/app/$cacheName")
        tools.files.delete { delete(imageDir) }

        // VerifySharedSpaces: without it the JVM trusts the content of the cache, and a damaged file
        // can make the application fail at startup instead of starting without the cache.
        // jpackage refuses a version starting with 0; the real one is put back below.
        val acceptedVersion = appVersion.replace(Regex("^0(?=\\.|$)"), "1")
        output(
            listOf(jdkTool("jpackage"), "--type", "app-image", "--name", appName) +
                listOf("--app-version", acceptedVersion) +
                listOf("--mac-package-identifier", bundleId.get()) +
                listOf("--runtime-image", runtimeDir.get().asFile.path) +
                listOf("--module", "$mainModule/$mainClass") +
                listOf("--java-options", "--enable-native-access=javafx.graphics") +
                listOf("--java-options", "-XX:+VerifySharedSpaces") +
                listOf("--dest", packageDir.get().asFile.path),
        )
        val infoPlist = image.resolve("Contents/Info.plist").path
        listOf("CFBundleShortVersionString", "CFBundleVersion").forEach { key ->
            output(listOf("/usr/bin/plutil", "-replace", key, "-string", appVersion, infoPlist))
        }
        val options = config.readText().trimEnd()
            .replace("app-version=$acceptedVersion", "app-version=$appVersion")
        config.writeText("$options\n")

        // Training goes through the launcher, so it has the JVM options of the launcher.
        val training = output(
            listOf(launcher, "--smoke"),
            mapOf("JAVA_TOOL_OPTIONS" to "\"-XX:AOTCacheOutput=${cache.path}\""),
        )
        if (!cache.isFile) {
            throw GradleException("The training run wrote no AOT cache:\n$training")
        }
        // Only now: the JVM refuses AOTCache and AOTCacheOutput together.
        config.writeText("$options\njava-options=-XX:AOTCache=\$APPDIR/$cacheName\n")

        // jpackage signed the image; the changes above invalidated the seal.
        output(listOf("/usr/bin/codesign", "--force", "--sign", "-", image.path))
        output(listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", image.path))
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
