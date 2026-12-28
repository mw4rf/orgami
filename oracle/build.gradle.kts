// Test-only module: the Emacs oracle harness and its cases (M0-T09). The tests compare with the
// committed expectations and never start Emacs; ./og oracle does.
dependencies {
    testImplementation(project(":engine"))
}

tasks.test {
    systemProperty("orgami.oracle.directory", projectDir.path)

    // Read through the property above, so Gradle has to be told that they matter.
    inputs.dir("cases")
    inputs.dir("profiles")
    inputs.file("org-defaults.txt")

    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
}
