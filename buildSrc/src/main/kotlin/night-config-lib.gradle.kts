import com.vanniktech.maven.publish.DeploymentValidation
import com.vanniktech.maven.publish.JavaLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
    `java-library`
	jacoco
    // Applies `maven-publish`; `signAllPublications()` applies `signing`. Unlike `com.vanniktech.maven.publish`,
    // the base plugin does nothing by itself: `mavenCentralPublishing`, `SONATYPE_HOST` or
    // `RELEASE_SIGNING_ENABLED` cannot enable Central or signing, only the `mavenPublishing` block below.
    id("com.vanniktech.maven.publish.base")
    id("com.diffplug.spotless")
}

repositories {
    mavenCentral()
}

// The Java sources are formatted by the Eclipse formatter with `config/eclipse-formatter.xml`: 160 columns,
// and a line wrapped by hand is joined back when it fits. The fork follows the upstream night-config, so
// two rules keep the upstream code as it is written, and a port of an upstream change applies cleanly:
// - the ratchet: only the files changed against `dev` (at their merge-base) are formatted and checked;
// - the files that come from upstream are never formatted, even when the fork changes them. Their list,
//   `config/spotless/upstream-files.txt`, is written by `scripts/upstream/formatter-excludes.sh`.
// `-PspotlessRatchetFrom=<ref>` changes the reference, for a clone whose remote is not called `origin`.
// `-Pspotless.enforceCheck=false` takes `spotlessCheck` out of `check`: the shared build workflow passes
// it, because its shallow checkout has no `dev` to ratchet from; the Lint workflow checks instead.
val upstreamFiles = rootProject.file("config/spotless/upstream-files.txt")
    .readLines()
    .filter(String::isNotBlank)
    .map(rootProject::file)

// The ratchet needs the reference and the history down to its merge-base with HEAD. Spotless resolves
// it as soon as a task is created, so a tree without them (a shallow or single-branch clone, a remote
// not called `origin`, a source archive without `.git`, a machine without git) would fail every build,
// `tasks` and the IDE sync included. There, Spotless is switched off with a warning rather than run on
// every file: formatting the whole tree would reformat code nobody changed.
// The tree must also be a repository of its own: a source archive extracted inside another repository
// would find that repository, its `origin/dev` included, and see every file of the tree as new.
val ratchetRef = providers.gradleProperty("spotlessRatchetFrom").getOrElse("origin/dev")

fun git(vararg args: String): String? = try {
    val run = providers.exec {
        commandLine("git", *args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }
    if (run.result.get().exitValue == 0) run.standardOutput.asText.get().trim() else null
} catch (_: Exception) {
    null // no git on the PATH
}

// Why the ratchet cannot work here, or null when it can: the warning names the cause.
val ratchetProblem: String? = run {
    val toplevel = git("rev-parse", "--show-toplevel")
    when {
        toplevel == null -> "no git repository here, or no git on the PATH"
        // A Cygwin or MSYS git prints `/c/...` paths that do not name the build root either.
        File(toplevel).canonicalFile != rootDir.canonicalFile ->
            "git rev-parse --show-toplevel gives '$toplevel', not the build root '$rootDir' (a tree inside " +
                "another repository, or a git that prints paths of its own such as Cygwin or MSYS)"
        git("merge-base", "HEAD", ratchetRef) == null ->
            "no merge-base between HEAD and '$ratchetRef' (shallow or single-branch clone, or missing reference)"
        else -> null
    }
}
val ratchetResolves = ratchetProblem == null

if (!ratchetResolves) {
    // `onlyIf` and not `enabled = false`: Spotless sets `enabled` again when it registers its check and
    // apply tasks, and `spotlessJavaApply` would then copy a stale output of `spotlessJava` over the sources.
    tasks.matching { it.name.startsWith("spotless") }.configureEach {
        onlyIf("the ratchet reference has a merge-base with HEAD") { false }
    }
    // One warning for the build, not one per module.
    val warned = "nightConfigSpotlessSkipWarned"
    if (!rootProject.extra.has(warned)) {
        rootProject.extra[warned] = true
        logger.warn(
            "Spotless is skipped: $ratchetProblem. Fetch the reference, or pass -PspotlessRatchetFrom=<ref>; " +
                "-Pspotless.enforceCheck=false also takes spotlessCheck out of check.",
        )
    }
}

spotless {
    if (ratchetResolves) {
        ratchetFrom(ratchetRef)
    }
    isEnforceCheck = providers.gradleProperty("spotless.enforceCheck").map(String::toBoolean).getOrElse(true)
    lineEndings = com.diffplug.spotless.LineEnding.UNIX

    java {
        // `@formatter:off` regions and Javadoc `<pre>` blocks are kept as written: see `SpotlessFence`.
        toggleOffOnRegex(SpotlessFence.REGEX)
        // One call: a second `targetExclude` replaces the first instead of adding to it.
        targetExclude(fileTree(projectDir) { include("src/test*/**") }, files(upstreamFiles))
        eclipse().configFile(rootProject.file("config/eclipse-formatter.xml"))
        // After Eclipse: it cannot tell a type annotation from a declaration one, so it puts `@Nullable` on
        // a line of its own above `C serialize(...)` as it does for `@Override`. This step joins the known
        // type annotations (`@Nullable`, `@NotNull`...) back onto the type, and leaves `@Override` alone.
        formatAnnotations()
    }
}

// Get JUnit5 version from `libs.versions.toml`.
val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val junitVersion = versionCatalog.findVersion("junit5")
    .orElseThrow{ RuntimeException("missing version in libs.versions.toml: junit5") }
    .requiredVersion

// Use JUnit5 for all tests (that support the Gradle "JVM test suite" API, see further)
testing {
    suites {
		named<JvmTestSuite>("test") {
			useJUnitJupiter(junitVersion)
		}
	}
}

// When building the JAR, also build some additional jars.
// The publications get them from the `java` component, see the `mavenPublishing` block below.
java {
    withJavadocJar()
    withSourcesJar()
}

// Add Automatic-Module-Name for JPMS support, and some other attributes for OSGI
tasks.jar {
	manifest {
		attributes["Automatic-Module-Name"] = "re.neotamia.nightconfig.${project.name}"
		attributes["Bundle-SymbolicName"] = "re.neotamia.nightconfig.${project.name}"
		attributes["Bundle-Name"] = "night-config:${project.name}"
		attributes["Bundle-Version"] = "${project.version}"
	}
}

project.afterEvaluate {
	// Enable logging for test tasks and fix mrjar tests.
	// This should be done through the "test suite" API, but it's not supported by the mrjar plugin yet.
	tasks.withType(Test::class).configureEach {
		if (this.name != "test") {
			// Since this test isn't in the JvmTestSuite, we must enable JUnit 5 "manually"
			useJUnitPlatform()
		}
		testLogging {
			events(TestLogEvent.SKIPPED, TestLogEvent.FAILED, TestLogEvent.PASSED)
		}
        finalizedBy(tasks.jacocoTestReport)
	}

	// Configure Jacoco with the multi-release Java versions
	tasks.withType(Test::class).filter { it.name.matches("java([0-9]+)Test".toRegex()) }.forEach {
		// it.name is a String like "java17Test"
		val prefix = it.name.removeSuffix("Test")
		val jVersion = prefix.removePrefix("java")

		val versionSpecificTestTask = it
		val versionSpecificSourceSet = project.sourceSets.getByName(prefix)
		val commonSourceSet = project.sourceSets.main.get()
		val commonTestTask = project.tasks.test.get()

		// NOTE: also run the java 11 tests, even in java 12+, because I use java 11 to write most "standard" tests
		// intended to test the common Java 8 source (because it's tedious to write java 8 in 2024).
		val java11TestTask = tasks.getByName("java11Test")

		tasks.register<JacocoReport>(prefix + "JacocoTestReport") {
			group = "Verification"
			description = "Generates coverage report for the Java ${jVersion} tests (+common, +java11)."
			dependsOn(commonTestTask, versionSpecificTestTask, java11TestTask)
			executionData(commonTestTask, versionSpecificTestTask, java11TestTask)
			//sourceSets(commonSourceSet, versionSpecificSourceSet)
			// ^^^^^^^^^ Doesn't work because jacoco doesn't understand multi-release jars.
			// Workaround: we manually add the classes without the duplicate ones (see below)

			// Fix sources

			val versionSpecificSourceDir = versionSpecificSourceSet.java.srcDirs.filter { it.name == prefix }.single() // src/main/java11, not src/java11/java
			val commonSourceDir = commonSourceSet.java.sourceDirectories.singleFile
			val versionSpecificSourceOverridesRelative = versionSpecificSourceSet.java.files.map { it.toRelativeString(versionSpecificSourceDir) }
			val fixedCommonSource = versionSpecificSourceSet.java + commonSourceSet.java.filterNot { versionSpecificSourceOverridesRelative.contains(it.toRelativeString(commonSourceDir)) }

			// Fix classes
			val versionSpecificClassDir = versionSpecificSourceSet.output.classesDirs.singleFile
			val commonClassDir = commonSourceSet.output.classesDirs.singleFile
			val versionSpecificClassOverridesRelative = versionSpecificSourceSet.output.classesDirs.asFileTree.files.map { it.toRelativeString(versionSpecificClassDir) }
			val fixedCommonClasses = files(versionSpecificSourceSet.output.classesDirs) + files(commonSourceSet.output.classesDirs.asFileTree.filterNot { versionSpecificClassOverridesRelative.contains(it.toRelativeString(commonClassDir)) })

			sourceDirectories = files(fixedCommonSource)
			classDirectories = files(fixedCommonClasses)

//			logger.warn("${sourceDirectories.files}")
//			logger.warn("${classDirectories.files}")
//			sourceDirectories = (versionSpecificSourceSet.java + commonSourceSet.java)
//			classDirectories = (versionSpecificSourceSet.output.classesDirs + commonSourceSet.output.classesDirs)
		}
	}
	tasks.jacocoTestReport {
		dependsOn(tasks.test)
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
	}
}

group = "re.neotamia.night-config"
version = findProperty("version")!!

// Publishing to Maven Central is opt-in: only the release workflow passes `-PmavenCentral=true`, together
// with the Central credentials and the signing key as `ORG_GRADLE_PROJECT_*` variables. Credentials alone
// never enable it, so a developer who happens to have a Central token in `~/.gradle/gradle.properties`
// still publishes locally, or to repo.neotamia.re, with a plain `./gradlew publish`.
val mavenCentralEnabled = providers.gradleProperty("mavenCentral")
    .map(String::toBoolean)
    .getOrElse(false)
val signingKey = providers.gradleProperty("signingInMemoryKey")

// Maven Central rejects snapshots, so catch that at configuration time rather than after the upload.
require(!mavenCentralEnabled || !version.toString().endsWith("-SNAPSHOT")) {
    "Maven Central does not accept snapshots: version is $version. " +
        "Remove -PmavenCentral=true or publish a release version."
}

mavenPublishing {
    // The coordinates are the project ones: groupId `re.neotamia.night-config`,
    // artifactId `<module>`, version from `gradle.properties`.
    //
    // The `-sources` and `-javadoc` jars come from the `java` component (see `java { ... }` above), so that
    // the Gradle module metadata keeps its `sourcesElements` and `javadocElements` variants; the plugin must
    // not add its own jars on top of them.
    configure(JavaLibrary(javadocJar = JavadocJar.None(), sourcesJar = SourcesJar.Sources()))

    if (mavenCentralEnabled) {
        // Wait until Central has validated the deployment, so that a rejection fails the build
        // instead of only showing up on central.sonatype.com.
        publishToMavenCentral(automaticRelease = true, validateDeployment = DeploymentValidation.VALIDATED)
    }
    // CI passes empty secrets as empty environment variables, so a blank key must not enable signing.
    if (!signingKey.getOrNull().isNullOrBlank()) {
        signAllPublications()
    }

    pom {
        name = "NightConfig ${project.name}"
        description = "A multi-format configuration library, ${project.name} module."
        url = "https://github.com/NeoTamia/night-config"

        licenses {
            license {
                name = "GNU Lesser General Public License v3.0"
                url = "https://www.gnu.org/licenses/lgpl-3.0.txt"
            }
        }
        developers {
            developer {
                id = "TheElectronWill"
                name = "TheElectronWill"
                url = "https://github.com/TheElectronWill"
            }
            developer {
                id = "NeoTamia"
                name = "NeoTamia"
                url = "https://github.com/NeoTamia"
            }
        }
        scm {
            connection = "scm:git:https://github.com/NeoTamia/night-config.git"
            developerConnection = "scm:git:ssh://git@github.com:NeoTamia/night-config.git"
            url = "https://github.com/NeoTamia/night-config"
        }
    }
}

publishing {
    repositories {
        mavenLocal()
        maven {
            var repository = System.getProperty("repository.name", "snapshots")
            name = "neotamia${repository.replaceFirstChar(Char::titlecase)}"
            url = uri("https://repo.neotamia.re/${repository}")
            credentials(PasswordCredentials::class) {
                username = (findProperty("${name}Username") ?: System.getenv("MAVEN_USERNAME")) as String?
                password = (findProperty("${name}Password") ?: System.getenv("MAVEN_PASSWORD")) as String?
            }
        }
    }
}
