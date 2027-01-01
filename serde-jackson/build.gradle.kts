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

		// The jar of the module, compiled and tested against Jackson 3.3.0, run again against the
		// latest Jackson 3.x release, as serde-gson does with the upper bound of Gson.
		register<JvmTestSuite>("jacksonUpperBound") {
			useJUnitJupiter(junitVersion)
			sources {
				java.setSrcDirs(listOf("src/test/java"))
			}
			dependencies {
				implementation(project())
				implementation(libs.jacksonDatabindUpperBound)
				implementation(project(":test-serde"))
				compileOnly(libs.jetbrainsAnnotations)
			}
		}
	}
}

// A cycle written as the first failure of a JVM is a case of its own: JacksonCycleTest runs alone,
// in a fresh JVM, at both bounds of Jackson, and never in the JVM of the other tests.
val cycleTest = "*JacksonCycleTest"
for (suite in listOf("test", "jacksonUpperBound")) {
	tasks.named<Test>(suite) {
		filter { excludeTestsMatching(cycleTest) }
	}
}
val coldCycleTasks = mapOf("coldCycle" to "test", "coldCycleUpperBound" to "jacksonUpperBound")
	.map { (name, sourceSet) ->
		tasks.register<Test>(name) {
			description = "Runs JacksonCycleTest alone in a fresh JVM, with the classpath of $sourceSet."
			group = "verification"
			testClassesDirs = sourceSets[sourceSet].output.classesDirs
			classpath = sourceSets[sourceSet].runtimeClasspath
			useJUnitPlatform()
			filter { includeTestsMatching(cycleTest) }
			// the coverage agent fails to instrument a class while Jackson overflows the stack,
			// and a fresh JVM without agent is the case under test
			extensions.configure<JacocoTaskExtension> { isEnabled = false }
		}
	}

tasks.named("check") {
	dependsOn(testing.suites.named("jacksonUpperBound"))
	dependsOn(coldCycleTasks)
}
