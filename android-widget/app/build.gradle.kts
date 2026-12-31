plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dicle.widget"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        // v1.6: 기존 DicleWidget(com.dicle.widget · v1.3/v1.4/v1.5)을 덮어쓰지 않고
        // 나란히 동시 설치되는 별도 앱 '날씨시계피클'. namespace(Kotlin 패키지)는 그대로 com.dicle.widget.
        applicationId = "com.dicle.widget.dash"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.6.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = false
    }
}

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.core:core:1.9.0") // WindowCompat / WindowInsetsControllerCompat (v1.5 전체화면 몰입)
    testImplementation("junit:junit:4.13.2")
}
