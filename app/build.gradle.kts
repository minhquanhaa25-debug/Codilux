import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.example.bookreader"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.bookreader"
        minSdk = 24
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GOOGLE_BOOKS_API_KEY", "\"\"")
    }

    // Hai ấn bản từ cùng mã nguồn:
    // - full: bản chính, Liquid Glass thật trên máy hỗ trợ (AGSL), đánh số 1.x.
    // - lite: dành cho thiết bị yếu (như J7 Prime), đánh số riêng 1.3, luôn bật
    //   chế độ hiệu ứng nhẹ và đóng gói thêm ABI 32-bit.
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            versionCode = 191
            versionName = "1.9.0"
            ndk { abiFilters += "arm64-v8a" }
            buildConfigField("boolean", "LITE_EDITION", "false")
        }
        create("lite") {
            dimension = "edition"
            versionCode = 1030
            versionName = "1.3"
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            buildConfigField("boolean", "LITE_EDITION", "true")
        }
    }

    signingConfigs {
        // Ký bằng đúng debug keystore để bản release cài đè lên bản debug,
        // giữ nguyên sách/tiến độ; đổi lại app chạy non-debuggable nên mượt
        // hơn hẳn bản debug (ART không còn chạy chế độ verify/JIT).
        create("dev") {
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("dev")
            // Bật R8 + shrink tài nguyên: bản trước để false nên toàn bộ
            // material-icons-extended (~35 MB) và code không dùng bị nhét vào dex.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "META-INF/DEPENDENCIES"
        jniLibs {
            pickFirsts += "lib/arm64-v8a/libonnxruntime.so"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    coreLibraryDesugaring(libs.androidx.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.fragment.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.17.1")
    implementation("org.apache.commons:commons-compress:1.27.1")

    implementation(libs.litertlm.android)
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    implementation(libs.jsoup)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.backdrop)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.glass)

    // MCP server nhúng (JSON-RPC 2.0 qua HTTP nội bộ) cho trợ lý Mèo Mực.
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
