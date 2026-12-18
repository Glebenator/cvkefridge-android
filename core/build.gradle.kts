// Build the Kotlin core and run the tests with the shared specification.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    val specDir = rootProject.layout.projectDirectory.dir("spec")
    inputs.dir(specDir)
    systemProperty("spec.dir", specDir.asFile.absolutePath)
}
