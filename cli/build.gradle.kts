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
