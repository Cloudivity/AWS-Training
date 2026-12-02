buildscript {
    repositories {
        google()
    }
    dependencies {
        // R8 plus récent que celui livré avec AGP 8.13 : nécessaire pour lire les métadonnées Kotlin 2.4.
        classpath("com.android.tools:r8:9.5.34")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
