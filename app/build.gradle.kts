plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.desktop.embed"
    compileSdk {
        version = release(37)
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "com.desktop.embed"
        minSdk = 23
        // API 37 ignores fixed orientation on large touch displays even with the opt-out.
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                // Keep all packages in scope together. Optimizing only the libraries
                // emitted a public class extending a package-private Kotlin class in
                // another package, which crashed at launch with IllegalAccessError.
                packageScope = setOf("**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
