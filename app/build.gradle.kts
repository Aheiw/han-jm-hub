import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.dualdeck.hanjm"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.dualdeck.hanjm"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.2.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").assets.srcDir(rootProject.file("licenses"))

    packaging.jniLibs.useLegacyPackaging = true
    buildTypes {
        debug {
            ndk.abiFilters.add("x86_64")
        }
        release {
            ndk.abiFilters.add(providers.gradleProperty("hanjmAbi").orElse("arm64-v8a").get())
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (providers.gradleProperty("localUpgrade").isPresent) signingConfig = signingConfigs.getByName("debug")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(files("mpv-android-lite-0.1.7.aar"))
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("io.github.jukomu:jmcomic-android-support:v1.1.15") {
        exclude(module = "webp-imageio")
    }
    implementation("cn.mucute:compose-avatar-cropper:1.0.0") {
        isTransitive = false
    }
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20180813")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    androidTestImplementation(kotlin("stdlib"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}

val mpvAndroidAar = layout.projectDirectory.file("mpv-android-lite-0.1.7.aar").asFile
val mpvAndroidAarSha256 = "8147b35968f88c3e31f4e8d099a13224c2f399f894cd5ae7939b7e452369e374"
val mpvAndroidAarUrl =
    "https://raw.githubusercontent.com/misaka10032w/Han1meViewer/" +
        "4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122/app/libs/mpv-android-lite-0.1.7.aar"

val prepareMpvAndroidAar = tasks.register("prepareMpvAndroidAar") {
    outputs.file(mpvAndroidAar)
    outputs.upToDateWhen { false }

    doLast {
        fun sha256(file: java.io.File): String =
            MessageDigest.getInstance("SHA-256")
                .digest(file.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        if (!mpvAndroidAar.exists()) {
            val temporaryFile = mpvAndroidAar.resolveSibling("${mpvAndroidAar.name}.download")
            try {
                var downloadFailure: java.io.IOException? = null
                for (attempt in 1..3) {
                    try {
                        val connection = URL(mpvAndroidAarUrl).openConnection().apply {
                            connectTimeout = 20_000
                            readTimeout = 120_000
                            setRequestProperty("User-Agent", "Hanjm-Gradle-Build")
                            setRequestProperty("Accept", "application/octet-stream")
                        }
                        connection.getInputStream().use { input ->
                            temporaryFile.outputStream().buffered().use { output -> input.copyTo(output) }
                        }
                        downloadFailure = null
                        break
                    } catch (error: java.io.IOException) {
                        temporaryFile.delete()
                        downloadFailure = error
                        if (attempt < 3) Thread.sleep(attempt * 1_000L)
                    }
                }
                check(temporaryFile.isFile) {
                    "Could not download the pinned MPV artifact: ${downloadFailure?.message}"
                }
                check(sha256(temporaryFile) == mpvAndroidAarSha256) {
                    "Downloaded MPV artifact did not match the pinned SHA-256."
                }
                Files.move(temporaryFile.toPath(), mpvAndroidAar.toPath())
            } finally {
                temporaryFile.delete()
            }
        }

        check(sha256(mpvAndroidAar) == mpvAndroidAarSha256) {
            "MPV artifact is present but does not match the pinned SHA-256."
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(prepareMpvAndroidAar)
}
