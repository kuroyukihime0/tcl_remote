plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
    !releaseKeystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseKeystorePath).exists()

val defaultAppVersion = (findProperty("app.version") as String?) ?: "1.8.5"
val appVersionName = (findProperty("appVersion") as String?)?.removePrefix("v")?.ifBlank { null } ?: defaultAppVersion
val derivedVersionCode = run {
    val parts = appVersionName.substringBefore('-').split('.')
    val maj = parts.getOrNull(0)?.toIntOrNull() ?: 1
    val min = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val pat = parts.getOrNull(2)?.toIntOrNull() ?: 0
    maj * 10000 + min * 100 + pat
}
val appVersionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: derivedVersionCode
val requireReleaseSigning = (findProperty("requireReleaseSigning") as String?)?.equals("true", ignoreCase = true) == true

if (requireReleaseSigning && !hasReleaseSigning) {
    throw GradleException(
        "Release signing is required (-PrequireReleaseSigning=true) but ANDROID_KEYSTORE_PATH/PASSWORD/ALIAS/KEY_PASSWORD are incomplete or keystore file is missing."
    )
}

android {
    namespace = "com.tcast.cmp"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.tcast.cmp"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.composeApp)
    implementation(libs.androidx.activity.compose)
    implementation(libs.yidun.captcha) {
        exclude(group = "com.android.support")
    }
    implementation(libs.glide)
}
