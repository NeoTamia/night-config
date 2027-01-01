import me.champeau.gradle.japicmp.JapicmpTask

plugins {
	base
	`jacoco-report-aggregation`
	id("me.champeau.gradle.japicmp") version "0.4.2"
}

repositories {
	mavenCentral()
	maven("https://repo.neotamia.re/snapshots")
}

// One coverage report for the whole build. Each module measures only its own classes, so the code of
// core run by the tests of the format modules, or by test-multiple, would be counted as missed. The
// XML is named jacoco.xml so that the Codecov action finds it.
dependencies {
	for (m in listOf("core", "hocon", "json", "toml", "yaml", "test-multiple", "serde-gson", "serde-jackson")) {
		jacocoAggregation(project(":$m"))
	}
}

reporting {
	reports {
		create<JacocoCoverageReport>("testCodeCoverageReport") {
			testSuiteName = "test"
			reportTask {
				// serde-gson runs its tests a second time at the upper bound of Gson: the code only that
				// version reaches is covered there, so its execution data joins the report when it exists
				executionData.from(
					project(":serde-gson").layout.buildDirectory.file("jacoco/gsonUpperBound.exec")
						.map { file -> files(file).filter { it.exists() } },
				)
				mustRunAfter(":serde-gson:gsonUpperBound")
				reports.xml.required = true
				reports.xml.outputLocation = layout.buildDirectory.file("reports/jacoco/aggregate/jacoco.xml")
				reports.html.outputLocation = layout.buildDirectory.dir("reports/jacoco/aggregate/html")
			}
		}
	}
}

tasks.register("test-everything") {
	description = "Runs the tests of every subproject, for all Java versions."
	for (subproject in subprojects) {
		val testTasks = subproject.tasks.withType(Test::class)
		dependsOn(testTasks)
	}
}

// The API compatibility baseline is the last release published on the snapshots repository.
// It can be overridden with -PjapicmpBaselineVersion=<version>.
val japicmpBaseline = configurations.create("japicmpBaseline")
val japicmpBaselineVersion = providers.gradleProperty("japicmpBaselineVersion").orElse("latest.release")
dependencies {
	for (m in listOf("core", "hocon", "json", "toml", "yaml")) {
		japicmpBaseline("re.neotamia.night-config:$m:${japicmpBaselineVersion.get()}")
	}
}

tasks.register<JapicmpTask>("japicmp") {
	val newJars = files(
		project(":core").tasks.named("jar"),
		project(":hocon").tasks.named("jar"),
		project(":json").tasks.named("jar"),
		project(":toml").tasks.named("jar"),
		project(":yaml").tasks.named("jar"),
	)
	val baselineJars = japicmpBaseline.incoming.artifactView {
		componentFilter {
			it is org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
				it.group == "re.neotamia.night-config"
		}
	}.files
	oldArchives.from(baselineJars)
	oldClasspath.from(japicmpBaseline)
	newArchives.from(newJars)
	newClasspath.from(
		project(":yaml").configurations.named("runtimeClasspath"),
		project(":hocon").configurations.named("runtimeClasspath"),
		newJars,
	)
	htmlOutputFile = layout.buildDirectory.file("reports/japicmp.html")
	onlyBinaryIncompatibleModified = true
	failOnSourceIncompatibility = true

	// Backward-compatible changes are OK.
	// See https://github.com/siom79/japicmp/blob/master/japicmp/src/main/java/japicmp/model/JApiCompatibilityChange.java
	val excludedChanges = japicmp.model.JApiCompatibilityChange.values().filter {
		it.isSourceCompatible() && it.isBinaryCompatible()
	}.map {
		it.name
	} + listOf("METHOD_NEW_DEFAULT")

	val excludedClasses = listOf(
		"re.neotamia.nightconfig.core.file.FileConfigBuilder",
		"re.neotamia.nightconfig.core.file.CommentedFileConfigBuilder",
	)
	logger.info("japicmp excluded changes: $excludedChanges")
	logger.info("japicmp excluded classes: $excludedClasses")
	compatibilityChangeExcludes = excludedChanges
	classExcludes = excludedClasses
}
