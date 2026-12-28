// No dependency, ever (plan/DEPENDENCIES.md §1).

tasks.test {
    // The dumps of Emacs that the parser is compared with (oracle/README.md, "Syntax family").
    val syntaxCases = rootProject.layout.projectDirectory.dir("oracle/cases/syntax")
    systemProperty("orgami.syntax.directory", syntaxCases.asFile.path)
    inputs.dir(syntaxCases)
}
