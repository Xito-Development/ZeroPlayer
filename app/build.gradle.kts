import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Versión: está en version.properties (raíz del proyecto), p. ej. 1.2.0.
// versionCode = 1.2.0 → 10200 (siempre mayor que la numeración antigua, que era 100 + compilación).
val appVersion: String = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }.getProperty("version").trim()
val appVersionCode: Int = appVersion.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }.let { (it.getOrElse(0) { 0 } * 10000) + (it.getOrElse(1) { 0 } * 100) + it.getOrElse(2) { 0 } }
// Repositorio público (usuario/nombre) del que la app descarga las actualizaciones.
val updateRepo: String = System.getenv("UPDATE_REPO") ?: (project.findProperty("zero.updateRepo") as String? ?: "")
// Número (ID) de ese repositorio en GitHub. No cambia nunca, aunque se renombre la organización o el repositorio:
// la app lo usa primero para buscar actualizaciones. Por defecto, el de ZeroPlayer oficial (solo si hay UPDATE_REPO).
// Si compilas tu propia copia con tu repositorio, pon UPDATE_REPO_ID con el tuyo (o 0 para no usarlo).
val updateRepoId: String = (System.getenv("UPDATE_REPO_ID") ?: (project.findProperty("zero.updateRepoId") as String?)
    ?: (if (updateRepo.isNotBlank()) "1457567773" else "0")).filter(Char::isDigit).ifEmpty { "0" }

android {
    namespace = "dev.xito.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.xito.player"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        buildConfigField("long", "UPDATE_REPO_ID", "${updateRepoId}L")

    }

    // Firma de las versiones publicadas: la clave NO está en el código. En GitHub Actions llega por los secretos
    // KEYSTORE_B64 (el archivo en base64) y KEYSTORE_PASSWORD; en local, con las variables KEYSTORE_FILE y KEYSTORE_PASSWORD.
    val ksFile = System.getenv("KEYSTORE_FILE")?.let { file(it) }
    val ksPass = System.getenv("KEYSTORE_PASSWORD")
    if (ksFile != null && ksFile.exists() && !ksPass.isNullOrEmpty()) {
        signingConfigs {
            create("xito") {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = "xito"
                keyPassword = ksPass
            }
        }
    }

    // Dos apps con el mismo código: la del móvil (phone) y ZeroPlayer TV para Android TV, Google TV y Fire TV (tv),
    // que se instala aparte (otro identificador) y tiene su propia interfaz para el mando a distancia.
    flavorDimensions += "device"
    productFlavors {
        create("phone") {
            dimension = "device"
            buildConfigField("boolean", "IS_TV", "false")
        }
        create("tv") {
            dimension = "device"
            applicationIdSuffix = ".tv"
            buildConfigField("boolean", "IS_TV", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("xito")
        }
    }

    // Una APK por tipo de procesador: así cada una pesa la mitad. -Pemu añade la del emulador de PC.
    splits {
        abi {
            isEnable = true
            reset()
            include(*(if (project.hasProperty("emu")) arrayOf("x86_64") else arrayOf("arm64-v8a", "armeabi-v7a")))
            isUniversalApk = false
        }
    }

    // La revisión "lint" de las versiones finales tarda más de un minuto y ya se revisa al programar.
    lint { checkReleaseBuilds = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs.useLegacyPackaging = true // comprime el motor de VLC: APK mucho más pequeña
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.graphics:graphics-shapes:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    // Efecto cristal (desenfoque de lo que hay detrás) para el estilo "Liquid Glass"
    implementation("dev.chrisbanes.haze:haze:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("androidx.media:media:1.7.1")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-video:3.3.0")
    // Imágenes de internet (logos de canales, miniaturas de YouTube, carátulas de webs).
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.materialkolor:material-kolor:3.0.1")
    implementation("org.videolan.android:libvlc-all:3.7.7")
    // Enlaces de YouTube y otras webs (yt-dlp, como YTDLnis) y unión de vídeo y audio al descargar
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    // Asistente de voz sin conexión
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    // Traducción de letras en el teléfono
    // Código QR del control remoto web
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    // ZeroPlayer TV: componentes pensados para el mando (tarjetas que crecen al enfocarlas, menú lateral…)
    "tvImplementation"("androidx.tv:tv-material:1.0.0")
}
