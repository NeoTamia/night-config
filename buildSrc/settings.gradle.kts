// Share the dependencies of the main build's version catalog with `buildSrc`,
// so that the convention plugins use the same versions.
dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
