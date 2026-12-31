dependencies {
    // Their types are in the API: documents come in, entries, spans and write requests go out.
    api(project(":org-core"))
    api(project(":store"))
    implementation(libs.tomlj)
}

tasks.test {
    // A program of the user for the questions of ssh takes the place of ours, and would be started.
    environment.keys.removeAll(setOf("SSH_ASKPASS", "GIT_ASKPASS"))

    // The dumps of Emacs that the semantics are compared with (oracle/README.md, "Agenda family").
    val agendaCases = rootProject.layout.projectDirectory.dir("oracle/cases/agenda")
    systemProperty("orgami.agenda.directory", agendaCases.asFile.path)
    inputs.dir(agendaCases)

    // The cases that the operations are replayed on (oracle/README.md, "Operations family").
    val oracle = rootProject.layout.projectDirectory.dir("oracle")
    systemProperty("orgami.oracle.directory", oracle.asFile.path)
    inputs.dir(oracle.dir("cases"))
    val examples = rootProject.layout.projectDirectory.dir("plan/examples")
    systemProperty("orgami.examples.directory", examples.asFile.path)
    inputs.dir(examples)

    // The documentation for the user, and the source of what it describes (DocumentedPreferencesTest).
    systemProperty("orgami.repository.directory", rootDir.path)
    inputs.dir(rootProject.layout.projectDirectory.dir("docs"))
}

/** Not part of any check; "--args=parallel" shares the files between the processors. */
tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "How long it takes to open a workspace, step by step"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "orgami.engine.bench.WorkspaceBenchmark"
}

// Not a part of check: it runs as long as it is told to (plan/TESTING.md §11).
tasks.register<JavaExec>("fuzzOperations") {
    group = "verification"
    description = "Operations on generated files, through the gate (./og fuzz --target operations)"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "orgami.engine.operations.OperationFuzz"
    systemProperty("orgami.oracle.directory", rootProject.file("oracle").path)
    systemProperty("orgami.examples.directory", rootProject.file("plan/examples").path)
    systemProperty("orgami.fuzz.directory", layout.buildDirectory.dir("fuzz").get().asFile.path)
}
