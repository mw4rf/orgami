dependencies {
    // Their types are in the API: documents come in, entries, spans and write requests go out.
    api(project(":org-core"))
    api(project(":store"))
    implementation(libs.tomlj)
}

tasks.test {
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
}

/** Not part of any check; "--args=parallel" shares the files between the processors. */
tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "How long it takes to open a workspace, step by step"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "orgami.engine.bench.WorkspaceBenchmark"
}
