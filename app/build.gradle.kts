plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.tefaalexandria.qwenchat"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tefaalexandria.qwenchat2"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.3"
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

android {
    packaging {
        resources {
            excludes += listOf(
                "nonJvmMain/**",
                "commonMain/**",
                "META-INF/versions/9/OSGI-INF/**",
                "META-INF/kotlin-project-structure-metadata.json",
                "META-INF/kotlinx-serialization-core.kotlin_module"
            )
        }
    }
}

// POM-only offline resolution pulls both KMP variants; keep collection-jvm.
configurations.configureEach {
    exclude(group = "androidx.collection", module = "collection-ktx")
}
