import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

val resolvedAppVersion = (findProperty("appVersion") as String?)
    ?.removePrefix("v")
    ?.ifBlank { null }
    ?: (findProperty("app.version") as String?)
    ?: "1.2.1"

val generatedMetaDir = layout.buildDirectory.dir("generated/tcastMeta/kotlin")

val generateAppBuildInfo by tasks.registering {
    val outDir = generatedMetaDir
    val versionValue = resolvedAppVersion
    inputs.property("appVersion", versionValue)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("com/tcast/cmp/AppBuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.tcast.cmp

            object AppBuildInfo {
                const val VERSION_NAME: String = "$versionValue"
                const val GITHUB_REPO: String = "kuroyukihime0/tcl_remote"
                const val GITHUB_REPO_URL: String = "https://github.com/kuroyukihime0/tcl_remote"
                const val GITHUB_RELEASES_URL: String = "https://github.com/kuroyukihime0/tcl_remote/releases"
            }
            """.trimIndent() + "\n"
        )
    }
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    dependsOn(generateAppBuildInfo)
}

kotlin {
    android {
        namespace = "com.tcast.cmp.shared"
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        val commonMain by getting {
            kotlin.srcDir(generatedMetaDir)
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.material3)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.ktor.server.core)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.partial.content)
                implementation(libs.ktor.server.auto.head.response)
            }
        }

        val androidMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(libs.kotlinx.coroutines.android)
            }
        }

        val desktopMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.tcast.cmp.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "TcastDeck"
            val rawVer = resolvedAppVersion.substringBefore("-")
            packageVersion = rawVer.takeIf { Regex("""^\d+\.\d+\.\d+$""").matches(it) } ?: "1.2.1"

            macOS {
                bundleID = "com.tcast.cmp"
                iconFile.set(project.file("src/desktopMain/resources/app_icon.icns"))
            }
            windows {
                menuGroup = "TcastDeck"
                upgradeUuid = "9a470310-4299-46fb-8e97-6faf814d94d7"
                iconFile.set(project.file("src/desktopMain/resources/app_icon.ico"))
            }
            linux {
                iconFile.set(project.file("src/desktopMain/resources/app_icon.png"))
            }
        }
    }
}
