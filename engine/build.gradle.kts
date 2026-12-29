dependencies {
    // Its types are in the API: documents come in, entries and spans go out.
    api(project(":org-core"))
    implementation(project(":store"))
    implementation(libs.tomlj)
}

tasks.test {
    // The dumps of Emacs that the semantics are compared with (oracle/README.md, "Agenda family").
    val agendaCases = rootProject.layout.projectDirectory.dir("oracle/cases/agenda")
    systemProperty("orgami.agenda.directory", agendaCases.asFile.path)
    inputs.dir(agendaCases)
}
