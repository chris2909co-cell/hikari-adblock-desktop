import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

group = "com.codegeasse1.hikariadblock.desktop"
version = "1.1.1"

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.ui)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

compose.desktop {
    application {
        mainClass = "com.codegeasse1.hikariadblock.desktop.MainKt"

        nativeDistributions {
            targetFormats(
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Exe,
                TargetFormat.Deb,
                TargetFormat.AppImage
            )
            packageName = "Hikari AdBlock"
            packageVersion = "1.1.1"
            description = "Free, open-source system-wide ad, tracker and malware blocker for desktop."
            vendor = "Hikari AdBlock"
            licenseFile.set(project.rootProject.file("LICENSE"))

            modules("java.instrument", "java.net.http", "java.naming", "jdk.crypto.ec")

            macOS {
                bundleID = "com.codegeasse1.hikariadblock.desktop"
                dockName = "Hikari AdBlock"
            }

            windows {
                menuGroup = "Hikari AdBlock"
                upgradeUuid = "a4b5d194-2e7f-4a4c-9f25-7a0d2f0e61c1"
                shortcut = true
                perUserInstall = false
            }

            linux {
                packageName = "hikari-adblock"
                menuGroup = "Network"
                appCategory = "Network"
                shortcut = true
            }
        }
    }
}

val universalSkiko: Configuration by configurations.creating

dependencies {
    universalSkiko(compose.desktop.windows_x64)
    universalSkiko(compose.desktop.macos_arm64)
    universalSkiko(compose.desktop.macos_x64)
    universalSkiko(compose.desktop.linux_x64)
}

val packageUniversalJar by tasks.registering(Jar::class) {
    dependsOn("packageUberJarForCurrentOS")
    archiveBaseName.set("Hikari-AdBlock-Desktop")
    archiveVersion.set(project.version.toString())
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isZip64 = true

    manifest {
        attributes["Main-Class"] = "com.codegeasse1.hikariadblock.desktop.MainKt"
    }

    val uberJarDir = layout.buildDirectory.dir("compose/jars")
    from(uberJarDir.map { dir ->
        dir.asFile.listFiles()?.filter { it.extension == "jar" }?.map { zipTree(it) } ?: emptyList()
    })

    // Add native Skiko libraries for Windows x64, macOS arm64/x64, and Linux x64
    from({
        universalSkiko.files
            .filter { it.name.contains("skiko-awt-runtime") && it.extension == "jar" }
            .map { zipTree(it) }
    }) {
        include("**/*.dll", "**/*.dylib", "**/*.so", "**/*.sha256", "**/icudtl.dat")
    }
}

val packageUniversalZip by tasks.registering(Zip::class) {
    dependsOn(packageUniversalJar)
    archiveFileName.set("Hikari-AdBlock-Desktop-${project.version}-universal.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))

    from(packageUniversalJar.flatMap { it.archiveFile })
    from(layout.projectDirectory.dir("packaging")) {
        filePermissions {
            unix("rwxr-xr-x")
        }
        include("*.sh", "*.command")
    }
    from(layout.projectDirectory.dir("packaging")) {
        include("*.bat", "*.txt")
    }
}

