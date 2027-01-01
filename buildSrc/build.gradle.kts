plugins {
    `kotlin-dsl`
}

repositories {
    // Use Maven Central for resolving dependencies.
    mavenCentral()
}

 java {
     toolchain {
         languageVersion = JavaLanguageVersion.of(21)
     }
 }

dependencies {
    // Used by the `night-config-lib` convention plugin to publish to Maven Central.
    implementation(libs.vanniktechMavenPublish)
    // Used by the `night-config-lib` convention plugin to format the Java sources (see CONTRIBUTING.md).
    implementation(libs.spotlessGradlePlugin)

    // The fence of the Spotless configuration (`SpotlessFence`) is plain Kotlin, so it is unit tested
    // here: `./gradlew -p buildSrc test`, which the Lint workflow runs.
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
