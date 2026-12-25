pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "Aerobuds"
// headsets: how each brand talks, without any Android code. app: screens, Bluetooth sockets and services.
include(":app", ":headsets")
