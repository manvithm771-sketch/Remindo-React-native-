plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pixel.callreminderprototype"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pixel.callreminderprototype"
        minSdk = 26
        targetSdk = 35
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        versionCode = 1
        versionName = "0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}


// Bundle the React/Vite frontend inside the APK. GitHub Actions builds dist/
// before Gradle runs; the APK then loads it from app/src/main/assets/www.
val copyReactWebApp by tasks.registering(Copy::class) {
    from(rootProject.layout.projectDirectory.dir("dist"))
    into(layout.projectDirectory.dir("src/main/assets/www"))
}

tasks.named("preBuild").configure {
    dependsOn(copyReactWebApp)
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
}
