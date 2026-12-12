import me.champeau.gradle.japicmp.JapicmpTask

plugins {
	id("me.champeau.gradle.japicmp") version "0.4.2"
}

repositories {
	mavenCentral()
	maven("https://repo.neotamia.re/snapshots")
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
