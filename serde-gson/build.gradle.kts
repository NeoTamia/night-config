plugins {
    id("night-config-lib")
    id("me.champeau.mrjar") version "0.1.1"
}

multiRelease {
    targetVersions(21)
}

dependencies {
    api(project(":core"))
    // Gson is provided by the runtime environment (Minecraft, server): it is compiled against
    // 2.10.1 and never published, neither in the POM nor in the Gradle metadata.
    compileOnly(libs.gson)
    compileOnly(libs.jetbrainsAnnotations)

    // The tests run at the lower bound, and again at the upper bound in the `gsonUpperBound` suite.
    testImplementation(libs.gson)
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

		// The jar of the module, compiled against Gson 2.10.1, run against Gson 2.15.0: it is the
		// binary compatibility with the Gson of the newest Minecraft that matters for a user.
		register<JvmTestSuite>("gsonUpperBound") {
			useJUnitJupiter(junitVersion)
			sources {
				java.setSrcDirs(listOf("src/test/java"))
			}
			dependencies {
				implementation(project())
				implementation(libs.gsonUpperBound)
				implementation(project(":test-serde"))
				compileOnly(libs.jetbrainsAnnotations)
			}
		}
	}
}

tasks.named("check") {
	dependsOn(testing.suites.named("gsonUpperBound"))
}
