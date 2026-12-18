// Configure the Android build, signing, shared food tables and tests.
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val keystoreProperties = providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText
    .map { text -> Properties().apply { load(text.reader()) } }

fun uploadKeySetting(property: String, variable: String): String? = providers.environmentVariable(variable)
    .orElse(keystoreProperties.map { it.getProperty(property, "") }).orNull?.takeIf { it.isNotBlank() }

val uploadStoreFile = uploadKeySetting("storeFile", "CVKE_UPLOAD_STORE_FILE")

android {
    namespace = "com.cvke.fridge"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.cvke.fridge"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "com.cvke.fridge.DeviceTestRunner"
    }

    signingConfigs {
        if (uploadStoreFile != null) {
            create("upload") {
                fun required(property: String, variable: String) = uploadKeySetting(property, variable)
                    ?: error("Set $property in keystore.properties or $variable for the upload key.")
                storeFile = rootProject.file(uploadStoreFile)
                storePassword = required("storePassword", "CVKE_UPLOAD_STORE_PASSWORD")
                keyAlias = required("keyAlias", "CVKE_UPLOAD_KEY_ALIAS")
                keyPassword = required("keyPassword", "CVKE_UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

abstract class CopySpecTables : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDir.get().asFile
        target.listFiles()?.forEach { it.deleteRecursively() }
        sources.forEach { it.copyTo(target.resolve(it.name), overwrite = true) }
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopySpecTables>("copy${variant.name.replaceFirstChar(Char::uppercase)}SpecTables") {
            sources.from(
                rootProject.layout.projectDirectory.file("spec/foods.json"),
                rootProject.layout.projectDirectory.file("spec/storage-hints.json"),
                rootProject.layout.projectDirectory.file("spec/before-date-tips.json"),
            )
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopySpecTables::outputDir)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.datastore.core)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
