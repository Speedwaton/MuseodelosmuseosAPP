import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application) // Es una aplicación Android
    alias(libs.plugins.kotlin.android)      // Escrita en Kotlin
    alias(libs.plugins.kotlin.compose)      // Que usa Jetpack Compose
    alias(libs.plugins.kotlin.kapt)         // Procesador de anotaciones para Room
    jacoco                                  // Mide la cobertura de las pruebas unitarias
}

android {
    namespace = "cl.triskeledu.museo"
    compileSdk = 36

    defaultConfig {
        applicationId = "cl.triskeledu.museo"
        minSdk = 26        // Android 8.0 Oreo, igual que los ejemplos
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // Registra qué líneas ejecutan las pruebas unitarias (para el reporte de cobertura).
        debug {
            enableUnitTestCoverage = true
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true // Activa Jetpack Compose
    }

    // Los esquemas que exporta Room se usan en la prueba de migración (androidTest).
    sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)

    // Room / SQLite
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    kapt(libs.androidx.room.compiler)

    // Mapa OpenStreetMap
    implementation(libs.osmdroid.android)

    // Escáner QR de Google: abre su propia pantalla de cámara y devuelve el texto leído.
    implementation(libs.play.services.code.scanner)
    // Generador de imágenes QR para probar los códigos de cada ficha.
    implementation(libs.zxing.core)

    // Retrofit + Gson: consume la API REST de los 3 microservicios (Spring Boot).
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.mockk)                    // Simula la API y el repositorio
    testImplementation(libs.kotest.assertions)        // shouldBe
    testImplementation(libs.kotlinx.coroutines.test)  // runTest y setMain
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // Pruebas de pantalla con Compose (PantallaAccesoTest): dibujan la pantalla y revisan lo que se ve.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
}

kapt {
    correctErrorTypes = true
    arguments {
        // Room exporta aquí un JSON por cada versión de la base (necesario para migraciones).
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

// ---------------------------------------------------------------- Cobertura de las pruebas (JaCoCo)
// Solo cuenta la lógica de la app: ViewModel, reglas (model) y la capa de datos (repositorios).
// Las pantallas de Compose, el código que genera Room y las utilidades de Android no son lógica de negocio.
val clasesDeLogica = listOf(
    "cl/triskeledu/museo/ViewModel*",
    "cl/triskeledu/museo/model/**",
    "cl/triskeledu/museo/data/Repositorio*",
    "cl/triskeledu/museo/data/remote/ApiRepositorio*",
)

fun JacocoReportBase.datosDeCobertura() {
    dependsOn("testDebugUnitTest")
    classDirectories.setFrom(fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) { include(clasesDeLogica) })
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(fileTree(layout.buildDirectory) { include("outputs/unit_test_code_coverage/debugUnitTest/*.exec") })
}

// gradlew.bat coberturaLogica -> reporte HTML en <carpeta de compilación>/app/reports/jacoco/coberturaLogica/html/index.html
tasks.register<JacocoReport>("coberturaLogica") {
    group = "verification"
    description = "Reporte HTML de cobertura de la lógica de la app."
    datosDeCobertura()
    reports { html.required.set(true); xml.required.set(true) }
}

// gradlew.bat verificarCobertura -> falla si las pruebas cubren menos del 80 % de las líneas de la lógica.
tasks.register<JacocoCoverageVerification>("verificarCobertura") {
    group = "verification"
    description = "Exige al menos 80 % de cobertura de líneas en la lógica de la app."
    datosDeCobertura()
    violationRules { rule { limit { counter = "LINE"; minimum = "0.80".toBigDecimal() } } }
}
