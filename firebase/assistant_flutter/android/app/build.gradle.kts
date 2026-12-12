import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    id("com.google.gms.google-services")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

val signingPropertiesFile = rootProject.file("key.properties")
val signingProperties = Properties()
if (signingPropertiesFile.exists()) {
    signingPropertiesFile.inputStream().use { signingProperties.load(it) }
}

fun signingProperty(name: String): String? = signingProperties.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
val releaseSigningKeys = listOf("storeFile", "keyAlias", "keyPassword", "storePassword")
val releaseSigningConfigured = releaseSigningKeys.all { signingProperty(it) != null }

gradle.taskGraph.whenReady {
    if (!releaseSigningConfigured && allTasks.any { it.name.contains("Release") }) {
        throw GradleException("Production release signing is not configured. Missing: ${releaseSigningKeys.filter { signingProperty(it) == null }.joinToString()}")
    }
}

android {
    namespace = "com.saitech.credaerp.credaerp_assistant"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_17.toString()
    }

    defaultConfig {
        applicationId = "com.saitech.credaerp.credaerp_assistant"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        create("release") {
            signingProperty("storeFile")?.let { storeFile = file(it) }
            keyAlias = signingProperty("keyAlias")
            keyPassword = signingProperty("keyPassword")
            storePassword = signingProperty("storePassword")
        }
    }

    buildTypes {
        release {
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

flutter {
    source = "../.."
}
