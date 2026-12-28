// Test-only module: checks on the repository itself, run by `./og check`.
tasks.test {
    systemProperty("orgami.repositoryRoot", rootDir.path)

    // The tests read the whole repository, which Gradle does not track as an input: without this, a
    // stray file would go unnoticed as long as the module itself is unchanged.
    doNotTrackState("The tests walk the whole repository.")

    // Show the offending paths on the console. The messages never contain file content.
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
}
