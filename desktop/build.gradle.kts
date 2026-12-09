import java.util.Properties

import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// Misma versión que la app de Android (version.properties).
val appVersion = System.getenv("VERSION") ?: Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }.getProperty("version").trim()
val updateRepo = System.getenv("UPDATE_REPO") ?: ""
// ID del repositorio en GitHub (no cambia aunque se renombre la organización). Ver app/build.gradle.kts.
val updateRepoId = (System.getenv("UPDATE_REPO_ID") ?: (if (updateRepo.isNotBlank()) "1457567773" else "0")).filter(Char::isDigit).ifEmpty { "0" }

kotlin { jvmToolchain(21) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("uk.co.caprica:vlcj:4.8.3")
    implementation("org.json:json:20240303")
    // Código QR del Jam (2.26)
    implementation("com.google.zxing:core:3.5.3")
    // Efecto cristal ("Liquid Glass")
    implementation("dev.chrisbanes.haze:haze:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    // Selector de archivos nativo de Windows (el mismo que el Explorador), con nativefiledialog-extended.
    implementation("org.lwjgl:lwjgl:3.3.4")
    implementation("org.lwjgl:lwjgl-nfd:3.3.4")
    runtimeOnly("org.lwjgl:lwjgl:3.3.4:natives-windows")
    runtimeOnly("org.lwjgl:lwjgl-nfd:3.3.4:natives-windows")
}

// Versión y repositorio de actualizaciones, para el actualizador automático.
val genRes = layout.buildDirectory.dir("generated/res")
val writeInfo by tasks.registering {
    val out = genRes
    inputs.property("v", appVersion); inputs.property("r", updateRepo); inputs.property("id", updateRepoId)
    outputs.dir(out)
    doLast { out.get().file("zeroplayer.properties").asFile.apply { parentFile.mkdirs() }.writeText("version=$appVersion\nrepo=$updateRepo\nrepoId=$updateRepoId\n") }
}
sourceSets.main { resources.srcDir(writeInfo) }

compose.desktop {
    application {
        mainClass = "dev.xito.player.desktop.MainKt"
        // CDS: la primera vez Java guarda un archivo con las clases ya preparadas y las siguientes veces arranca mucho antes.
        jvmArgs += listOf("-Xmx1200m", "-Dsun.java2d.d3d=true", "-Dfile.encoding=UTF-8", "-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=\$APPDIR/zeroplayer.jsa")
        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            packageName = "ZeroPlayer"
            packageVersion = appVersion
            description = "ZeroPlayer"
            vendor = "Xito Development"
            copyright = "Xito Development"
            // VLC y yt-dlp se copian aquí (resources/windows) en GitHub Actions antes de empaquetar.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            modules("java.desktop", "java.prefs", "java.net.http", "java.logging", "java.management", "java.naming", "jdk.unsupported", "jdk.crypto.ec", "jdk.accessibility")
            windows {
                iconFile.set(project.file("installer/icon.ico"))
                menuGroup = "ZeroPlayer"
                upgradeUuid = "6f1c2b9e-6c0a-4f63-9f4e-2d6f2f0a7c11"
            }
        }
    }
}
