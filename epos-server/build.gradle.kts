// SPDX-FileCopyrightText: 2026 Claudi Martí Rovira and WooW Noves Tecnologies SL
// SPDX-License-Identifier: Apache-2.0

// Servidor HTTP de ePOS y cola de impresión, sin dependencias de Android.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.animalsniffer)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

animalsniffer {
    // Solo el código de producción se ejecuta en Android.
    sourceSets = listOf(project.sourceSets.main.get())
    // Los hashCode(valor) estáticos que Kotlin genera en las data class son
    // de API 24, pero D8 los sustituye al compilar la app.
    ignore = listOf("java.lang.Boolean", "java.lang.Integer", "java.lang.Long")
}

dependencies {
    api(project(":epos-core"))
    // Ni Java ni Android permiten crear certificados X.509 con su API pública.
    implementation(libs.bouncycastle.pkix)
    // Detecta llamadas a clases de Java que no existen en Android 5 (API 21).
    signature(libs.android.api21.signature) { artifact { type = "signature" } }
    testImplementation(libs.junit)
}

tasks.test {
    val testData = rootProject.layout.projectDirectory.dir("testdata")
    inputs.dir(testData)
    systemProperty("testdata", testData.asFile.absolutePath)
}
