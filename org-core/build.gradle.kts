// No dependency, ever (plan/DEPENDENCIES.md §1).

tasks.test {
    // The dumps of Emacs that the parser is compared with (oracle/README.md, "Syntax family").
    val syntaxCases = rootProject.layout.projectDirectory.dir("oracle/cases/syntax")
    systemProperty("orgami.syntax.directory", syntaxCases.asFile.path)
    inputs.dir(syntaxCases)
}

/** Runs a tool that lives with the tests of this module and shares their generators. */
fun registerTool(name: String, main: String, about: String) =
    tasks.register<JavaExec>(name) {
        group = "verification"
        description = about
        classpath = sourceSets.test.get().runtimeClasspath
        mainClass = main
    }

registerTool("fuzz", "orgami.orgcore.fuzz.FuzzMain", "Round-trip and tiling fuzzing (./og fuzz)")
    .configure {
        systemProperty("orgami.fuzz.directory", layout.buildDirectory.dir("fuzz").get().asFile.path)
    }

// The files that ./og package measure opens (app/packaging/packaging.gradle.kts).
registerTool(
    "benchWorkspace",
    "orgami.orgcore.bench.SyntheticWorkspace",
    "Writes the generated workspace of ./og package measure",
).configure {
    val workspace = layout.buildDirectory.dir("bench-workspace")
    outputs.dir(workspace)
    // The generator needs no home directory: this one does not exist.
    systemProperty("user.home", temporaryDir.resolve("no-home").path)
    argumentProviders.add(CommandLineArgumentProvider { listOf(workspace.get().asFile.path) })
}

registerTool("bench", "orgami.orgcore.bench.ParserBenchmark", "Parser benchmark (./og bench)")
