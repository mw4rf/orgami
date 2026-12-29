// Test-only module: checks on the repository itself, run by `./og check`.

// The compiled production classes that the architecture tests parse. They are passed as paths, not
// looked up on the class path. The inputs also make Gradle compile them before the tests.
val productionClasses =
    listOf("org-core", "store", "engine", "app", "cli").associateWith { module ->
        val sourceSets = project(":$module").extensions.getByType<SourceSetContainer>()
        sourceSets[SourceSet.MAIN_SOURCE_SET_NAME].output.classesDirs
    }

dependencies {
    // Its preferences decoder and its Org parser read the samples of the generality guard.
    testImplementation(project(":engine"))
}

tasks.test {
    systemProperty("orgami.repositoryRoot", rootDir.path)

    inputs.files(productionClasses.values)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            productionClasses.map { (module, directories) ->
                "-Dorgami.classes.$module=${directories.asPath}"
            }
        },
    )

    // The tests read the whole repository, which Gradle does not track as an input: without this, a
    // stray file would go unnoticed as long as the module itself is unchanged.
    doNotTrackState("The tests walk the whole repository.")

    // Show the offending paths on the console. The messages never contain file content.
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
}
