import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":sharedCore"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.okhttp)
    implementation(libs.moshi.kotlin)
    implementation(libs.sqlite.jdbc)
    implementation(libs.pdfbox)
    implementation(libs.jna.platform)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
}

compose.desktop {
    application {
        mainClass = "com.mgtravels.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            packageName = "MG TRAVELS"
            packageVersion = "1.0.0"
            description = "MG TRAVELS - Car Booking Management System"
            vendor = "MG TRAVELS"
            copyright = "© MG TRAVELS"

            modules(
                "java.sql",
                "java.desktop",
                "java.naming",
                "java.management",
                "java.security.jgss",
                "jdk.crypto.ec"
            )

            windows {
                menuGroup = "MG TRAVELS"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "A4D8F3B2-6C19-4E5B-9D24-7F18B3E29C10"
                iconFile.set(project.file("src/main/resources/images/mg_travels_icon.ico"))
            }
        }
    }
}
