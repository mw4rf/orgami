plugins {
    application
}

// JavaFX publishes one jar per platform, told apart by the Maven classifier.
val javafxPlatforms = listOf("mac-aarch64", "linux", "linux-aarch64")
val javafxModules = listOf(libs.javafx.base, libs.javafx.graphics, libs.javafx.controls)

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
// automatic modules on the module path. All three modules are therefore listed.
fun addJavafx(configuration: String, platform: String) =
    javafxModules.forEach { module ->
        dependencies.addProvider(
            configuration,
            dependencies.variantOf(module) { classifier(platform) },
            Action<ExternalModuleDependency> { isTransitive = false },
        )
    }

addJavafx("implementation", hostPlatform)
javafxPlatforms.forEach { addJavafx(javafxAllPlatforms.name, it) }

dependencies {
    implementation(project(":org-core"))
    implementation(project(":store"))
    implementation(project(":engine"))
}

application {
    mainModule = "orgami.app"
    mainClass = "orgami.app.shell.Main"
    // JavaFX loads its native libraries itself; without this the JDK prints a warning.
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

apply(from = "packaging/packaging.gradle.kts")
