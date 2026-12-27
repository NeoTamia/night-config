plugins {
    `java-library`
}

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}

dependencies {
    // The models and the shared suites of the conversion engines: every format of the fork, plus
    // the JUnit API the suites are written against.
    api(project(":core"))
    api(project(":json"))
    api(project(":toml"))
    api(project(":yaml"))
    api(project(":hocon"))
    api(libs.junitJupiterApi)
    api(libs.junitJupiterParams)
}

// Use Java 21.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

// Get JUnit5 version from `libs.versions.toml`.
val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val junitVersion = versionCatalog.findVersion("junit5")
    .orElseThrow{ RuntimeException("missing version in libs.versions.toml: junit5") }
    .requiredVersion

// Use JUnit5.
testing {
    suites {
		named<JvmTestSuite>("test") {
			useJUnitJupiter(junitVersion)
		}
	}
}
