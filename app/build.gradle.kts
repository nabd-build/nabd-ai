plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.nabd.ai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.nabd.ai"
        minSdk = 24
        targetSdk = 34
        versionCode = 15
        versionName = "1.7.1"
    }

    signingConfigs {
        // One pinned key for every build, committed on purpose. Its password is public and it is
        // not a secret: it only has to stay the same so each APK installs over the previous one.
        create("nabd") {
            storeFile = file("../keystore/nabd.jks")
            storePassword = "nabdai123456"
            keyAlias = "nabd"
            keyPassword = "nabdai123456"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nabd")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("nabd")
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

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation(platform("androidx.compose:compose-bom:2024.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    testImplementation("junit:junit:4.13.2")
}
