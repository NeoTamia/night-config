plugins {
    id("night-config-lib")
    id("me.champeau.mrjar") version "0.1.1"
}

multiRelease {
    targetVersions(21)
}

dependencies {
    api(project(":core"))
    // Jackson 3.x (packages `tools.jackson`) is a dependency of the module: unlike Gson, it is not
    // provided by Minecraft, so it is transitive for the projects that choose this module.
    api(libs.jacksonDatabind)
    compileOnly(libs.jetbrainsAnnotations)

    testImplementation(project(":test-serde"))
    testCompileOnly(libs.jetbrainsAnnotations)
}

// Get JUnit5 version from `libs.versions.toml`.
val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val junitVersion = versionCatalog.findVersion("junit5")
    .orElseThrow{ RuntimeException("missing version in libs.versions.toml: junit5") }
    .requiredVersion

testing {
    suites {
		named<JvmTestSuite>("test") {
			useJUnitJupiter(junitVersion)
		}
	}
}
