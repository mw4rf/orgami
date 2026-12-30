dependencies {
    implementation(project(":org-core"))
}

// On Windows, two paths that differ by their letter case only are equal. These tests run once more
// with such paths, so that what that breaks is seen on the machine of whoever pushes.
val testIgnoringCase =
    tasks.register<Test>("testIgnoringCase") {
        group = "verification"
        description = "Runs the tests of the operations on files with paths that ignore the letter case"
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        systemProperty(
            "java.nio.file.spi.DefaultFileSystemProvider",
            "orgami.store.PathsIgnoringCase",
        )
        systemProperty("orgami.paths", "ignoring-case")
        // There, `test` does it with the paths of the system.
        onlyIf { !System.getProperty("os.name").startsWith("Windows") }
        filter {
            listOf(
                "PathsIgnoringCaseTest",
                "MemoryFileOpsTest",
                "OrderedFileOpsTest",
                "FaultyFileOpsTest",
                "RealFileOpsTest",
                "FileCommandsTest",
                "FileOperationsEveryStepTest",
                "RecoveryTest",
                "WindowsLikeTest",
                "WorkspaceTest",
            ).forEach { includeTestsMatching("orgami.store.$it") }
        }
    }

tasks.check { dependsOn(testIgnoringCase) }
