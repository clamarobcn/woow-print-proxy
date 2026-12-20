// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Firma de la versión publicable: `keystore.properties` en la raíz (fuera de
// git) o, en CI, las variables EPOS_KEYSTORE_FILE, EPOS_KEYSTORE_PASSWORD,
// EPOS_KEY_ALIAS y EPOS_KEY_PASSWORD. Sin ellas la APK sale sin firmar: así no
// se puede repartir por error una que los terminales rechazarían.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

fun signingValue(property: String, variable: String): String? =
    keystoreProperties.getProperty(property) ?: providers.environmentVariable(variable).orNull?.ifBlank { null }

val keystoreFile = signingValue("storeFile", "EPOS_KEYSTORE_FILE")?.let { rootProject.file(it) }

android {
    namespace = "es.woow.eposproxy.app"
    compileSdk = 36

    defaultConfig {
        // Identificador público: definitivo desde la primera subida a Google Play.
        applicationId = "cat.woow.printproxy"
        minSdk = 21
        targetSdk = 36
        versionCode = providers.gradleProperty("appVersionCode").get().toInt()
        versionName = providers.gradleProperty("appVersionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystoreFile != null && keystoreFile.exists()) {
            create("release") {
                storeFile = keystoreFile
                storePassword = signingValue("storePassword", "EPOS_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "EPOS_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "EPOS_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug { applicationIdSuffix = ".debug" }
    }

    androidResources { localeFilters += listOf("es", "ca", "en") }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/**", "/org/bouncycastle/**")
            // Licencia de BouncyCastle: idéntica en sus tres JAR y debe ir en la APK.
            pickFirsts += "/META-INF/LICENSE.md"
        }
    }
    // Los tests del dispositivo usan los mismos fixtures que los de JVM.
    sourceSets["androidTest"].assets.srcDir(rootProject.file("testdata"))
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":epos-server"))
    implementation(project(":printer-core"))
    implementation(project(":printer-sunmi"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp)
}
