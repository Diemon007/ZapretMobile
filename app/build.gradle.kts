import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionPropertiesFile = file("version.properties")
val versionProps = Properties()
if (versionPropertiesFile.exists()) {
    versionProps.load(FileInputStream(versionPropertiesFile))
}
var currentCode = versionProps.getProperty("versionCode", "1").toInt()

// Инкрементируем versionCode только при реальной сборке (assemble/bundle), а не при Gradle Sync
gradle.taskGraph.whenReady {
    val isBuild = allTasks.any {
        it.name.startsWith("assemble") || it.name.startsWith("bundle")
    }
    if (isBuild) {
        val nextCode = currentCode + 1
        versionProps.setProperty("versionCode", nextCode.toString())
        versionProps.store(versionPropertiesFile.outputStream(), null)
    }
}

android {
    namespace = "app.zapretmobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.zapretmobile"
        minSdk = 26
        targetSdk = 35
        versionCode = currentCode
        versionName = "1.0.$currentCode"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    packaging {
        // исполняемый файл ByeDPI должен распаковываться на диск
        jniLibs { useLegacyPackaging = true }
    }
}

base {
    archivesName.set("ZapretMobile-${android.defaultConfig.versionName}")
}

dependencies {
    implementation(project(":hev"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
