import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Signature de la version « release » : si un fichier signature/signature.properties existe
// (non versionné), il est utilisé ; sinon la clé de débogage locale sert à signer l'APK.
val proprietesSignature = Properties().apply {
    val fichier = rootProject.file("signature/signature.properties")
    if (fichier.exists()) fichier.inputStream().use { load(it) }
}

android {
    namespace = "fr.memovocal"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.memovocal"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            // Téléphones Android (ARM). Réduit la taille de l'APK (bibliothèques Vosk natives).
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (proprietesSignature.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(proprietesSignature.getProperty("storeFile"))
                storePassword = proprietesSignature.getProperty("storePassword")
                keyAlias = proprietesSignature.getProperty("keyAlias")
                keyPassword = proprietesSignature.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (proprietesSignature.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // JNA (utilisé par Vosk) charge les bibliothèques natives depuis le disque.
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/*.kotlin_module",
                "META-INF/native-image/**",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Isole les tests des éventuels identifiants Anthropic présents sur la machine de build.
            val maisonVide = layout.buildDirectory.dir("maison-tests").get().asFile.apply { mkdirs() }
            test.environment("HOME", maisonVide.absolutePath)
            test.environment("XDG_CONFIG_HOME", maisonVide.absolutePath)
            test.systemProperty("user.home", maisonVide.absolutePath)
            // Captures d'écran (Roborazzi) écrites dans build/captures.
            test.systemProperty("roborazzi.test.record", "true")
            test.systemProperty("captures.dossier", layout.buildDirectory.dir("captures").get().asFile.absolutePath)
            listOf("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_BASE_URL", "ANTHROPIC_PROFILE").forEach {
                test.environment.remove(it)
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Transcription hors ligne
    implementation(libs.vosk.android)
    implementation("${libs.jna.get()}@aar")

    // Résumé avec Claude (SDK officiel Anthropic)
    implementation(libs.anthropic.java)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
