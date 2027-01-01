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
}
