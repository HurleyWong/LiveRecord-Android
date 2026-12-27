plugins {
    id("com.android.application") version "9.1.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}
android {
    namespace = "com.hurleywong.liverecord"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.hurleywong.liverecord"
        minSdk = 26
        targetSdk = 37
        versionCode = 19
        testInstrumentationRunner = "com.hurleywong.liverecord.LibraryChecks"
        versionName = "0.0.19"
    }
    androidResources {
        localeFilters += listOf("zh", "zh-rCN", "en")
    }
    packaging {
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.version",
                "META-INF/androidx.*",
                "META-INF/*.kotlin_module",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                abiFilters += "arm64-v8a"
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    constraints {
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.9.0")
    }
}
