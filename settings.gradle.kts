pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "Aerobuds"
// pairfree: brands taken from the PairFree project, see pairfree/README.md. headsets: how each brand talks, without any Android code. app: screens, Bluetooth sockets and services.
include(":app", ":headsets", ":pairfree:protocol", ":pairfree:core")
