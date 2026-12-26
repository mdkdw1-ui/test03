plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 고정 서명 키: GitHub Secrets(KEYSTORE_BASE64 등)가 있으면 그 키로 서명해
// 덮어쓰기 업데이트가 가능하게 하고, 없으면 디버그 키로 폴백합니다.
// 버전은 0.01씩 올립니다 (1.00 -> 1.01 ...), versionCode도 함께 1씩 올립니다.
val ksFile = file(System.getenv("KEYSTORE_PATH") ?: "release.keystore")
val ksPassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
val ksAlias = System.getenv("KEY_ALIAS") ?: ""
val ksKeyPassword = System.getenv("KEY_PASSWORD") ?: ""
val hasKeystore = ksFile.exists()

android {
    namespace = "com.dsa.test03"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dsa.test03"
        minSdk = 26
        targetSdk = 35
        versionCode = 117
        versionName = "1.17"
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = ksFile
                storePassword = ksPassword
                storeType = "PKCS12"
                keyAlias = ksAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = false
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // 단위 테스트에서도 android.jar 스텁 대신 값 객체를 만들 수 있게 합니다.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// 단위 테스트를 APK 빌드에 묶어 CI(gradle assembleDebug)에서도 항상 함께 돌게 합니다.
tasks.withType(org.gradle.api.tasks.testing.Test::class.java).configureEach {
    maxParallelForks = 1
    maxHeapSize = "512m"
    jvmArgs("-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC")
    testLogging {
        events("passed", "failed", "skipped")
    }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    dependsOn(tasks.matching { it.name == "testDebugUnitTest" })
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
