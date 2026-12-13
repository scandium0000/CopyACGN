// Modified by CopyACGN V1-A (2026-12-09): add AndroidX Media3 and Compose playback UI dependencies.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Explicit JUnit 4 API for Android instrumentation tests.
    androidTestImplementation("junit:junit:4.13.2")
    implementation(projects.shared)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.compose.foundation)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource)
    implementation(libs.media3.database)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.ui)
    implementation(libs.androidx.work.runtime)
    implementation(libs.multiplatform.settings.no.arg)

    // Android instrumentation test runner and JUnit 4 integration.
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")

    // UI Automator 2.4.1 provides the Kotlin uiAutomator { } test DSL.
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
}

abstract class CopyLauncherIconTask : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copyIcon() {
        val output = outputDirectory.file("drawable-nodpi/copyacgn_icon.png").get().asFile
        output.parentFile.mkdirs()
        source.get().asFile.copyTo(output, overwrite = true)
    }
}

val copyLauncherIcon = tasks.register<CopyLauncherIconTask>("copyLauncherIcon") {
    source.set(rootProject.file("docs/copyacgn-icon.png"))
    outputDirectory.set(layout.buildDirectory.dir("generated/res/launcher"))
}

android {
    namespace = "com.copyacgn"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.copyacgn"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents.onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(
        copyLauncherIcon,
        CopyLauncherIconTask::outputDirectory,
    )
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
