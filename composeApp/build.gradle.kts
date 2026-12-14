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
    ?: "1.6.2"

val generatedMetaDir = layout.buildDirectory.dir("generated/tcastMeta/kotlin")

val generateAppBuildInfo by tasks.registering {
    val outDir = generatedMetaDir
    val versionValue = resolvedAppVersion
    val changelogFile = rootProject.file("CHANGELOG.md")
    inputs.property("appVersion", versionValue)
    if (changelogFile.exists()) {
        inputs.file(changelogFile)
    }
    outputs.dir(outDir)
    doLast {
        val recentEntries = mutableListOf<Pair<String, List<String>>>()
        if (changelogFile.exists()) {
            val lines = changelogFile.readLines(Charsets.UTF_8)
            var currentVer: String? = null
            val currentNotes = mutableListOf<String>()
            val headerRegex = Regex("""^##\s+\[(\d+\.\d+\.\d+[^\]]*)\]""")
            for (rawLine in lines) {
                val trimmed = rawLine.trim()
                val headerMatch = headerRegex.find(trimmed)
                if (headerMatch != null) {
                    if (currentVer != null && currentNotes.isNotEmpty()) {
                        recentEntries.add("v$currentVer" to currentNotes.toList())
                        if (recentEntries.size >= 4) break
                    }
                    currentVer = headerMatch.groupValues[1]
                    currentNotes.clear()
                } else if (trimmed.startsWith("## ") || Regex("""^\[[^\]]+\]:""").containsMatchIn(trimmed)) {
                    if (currentVer != null && currentNotes.isNotEmpty()) {
                        recentEntries.add("v$currentVer" to currentNotes.toList())
                        if (recentEntries.size >= 4) break
                    }
                    currentVer = null
                    currentNotes.clear()
                } else if (currentVer != null && rawLine.startsWith("- ")) {
                    val clean = rawLine.removePrefix("- ")
                        .replace("**", "")
                        .replace("`", "")
                        .trim()
                        .trimEnd('：', ':')
                    if (clean.isNotEmpty() && currentNotes.size < 4) {
                        currentNotes.add(clean)
                    }
                }
            }
            if (recentEntries.size < 4 && currentVer != null && currentNotes.isNotEmpty()) {
                recentEntries.add("v$currentVer" to currentNotes.toList())
            }
        }

        fun esc(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\$", "\\\$")

        val changelogCode = if (recentEntries.isEmpty()) {
            "emptyList()"
        } else {
            recentEntries.joinToString(
                prefix = "listOf(\n",
                separator = ",\n",
                postfix = "\n                )"
            ) { (ver, notes) ->
                val notesList = notes.joinToString(", ") { "\"${esc(it)}\"" }
                "                    \"${esc(ver)}\" to listOf($notesList)"
            }
        }

        val file = outDir.get().file("com/tcast/cmp/AppBuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.tcast.cmp

            object AppBuildInfo {
                const val VERSION_NAME: String = "${esc(versionValue)}"
                const val GITHUB_REPO: String = "kuroyukihime0/tcl_remote"
                const val GITHUB_REPO_URL: String = "https://github.com/kuroyukihime0/tcl_remote"
                const val GITHUB_RELEASES_URL: String = "https://github.com/kuroyukihime0/tcl_remote/releases"
                val RECENT_CHANGELOG: List<Pair<String, List<String>>> = $changelogCode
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
            version = release(libs.versions.android.compileSdk.get().toInt()) {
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
            // Include jdk.crypto.ec, jdk.unsupported, java.management, etc. for HTTPS & Ktor CIO
            includeAllModules = true
            val rawVer = resolvedAppVersion.substringBefore("-")
            packageVersion = rawVer.takeIf { Regex("""^\d+\.\d+\.\d+$""").matches(it) }
                ?: throw GradleException("Invalid desktop packageVersion '$resolvedAppVersion' (expected MAJOR.MINOR.PATCH)")

            macOS {
                bundleID = "com.tcast.cmp"
                iconFile.set(project.file("src/desktopMain/resources/app_icon.icns"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>TcastDeck 需要访问本地局域网以发现并控制同一网络下的 TCL 电视设备。</string>
                    """.trimIndent()
                }
            }
            windows {
                menuGroup = "TcastDeck"
                shortcut = true
                dirChooser = true
                upgradeUuid = "9a470310-4299-46fb-8e97-6faf814d94d7"
                iconFile.set(project.file("src/desktopMain/resources/app_icon.ico"))
            }
            linux {
                packageName = "tcastdeck"
                debMaintainer = "TcastDeck Maintainers <noreply@github.com>"
                appCategory = "Utility"
                iconFile.set(project.file("src/desktopMain/resources/app_icon.png"))
            }
        }
    }
}
