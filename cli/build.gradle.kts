plugins {
    application
}

dependencies {
    implementation(project(":org-core"))
    implementation(project(":store"))
    implementation(project(":engine"))
}

application {
    mainModule = "orgami.cli"
    mainClass = "orgami.cli.Main"
}

tasks.test {
    // The cases that some operations are replayed on (oracle/README.md, "Operations family").
    val oracle = rootProject.layout.projectDirectory.dir("oracle")
    systemProperty("orgami.oracle.directory", oracle.asFile.path)
    inputs.dir(oracle.dir("cases"))
    val examples = rootProject.layout.projectDirectory.dir("plan/examples")
    systemProperty("orgami.examples.directory", examples.asFile.path)
    inputs.dir(examples)
}

/**
 * For ./og apply, ./og history and ./og settings, which start the installed command itself: through Gradle, an
 * argument cannot have both kinds of quotes, and the exit status is lost.
 */
tasks.register("installForOg") {
    group = "application"
    description = "Installs the command and prints the home of the Java that runs it"
    dependsOn("installDist")
    val home = javaToolchains.launcherFor(java.toolchain).map { it.metadata.installationPath.asFile.path }
    doLast { println(home.get()) }
}
