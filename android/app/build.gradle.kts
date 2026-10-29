import java.net.URI
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The emulator reaches this computer through 10.0.2.2. Override with
// -Pbookkeeper.apiBaseUrl=https://your-server.example when deploying.
val configuredApiUrl = providers.gradleProperty("bookkeeper.apiBaseUrl").orNull?.trim()?.trimEnd('/')
if (configuredApiUrl != null) {
    val uri = URI(configuredApiUrl)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null &&
        uri.query == null && uri.fragment == null && uri.path.isNullOrEmpty()) {
        "bookkeeper.apiBaseUrl must be an HTTPS origin, such as https://bookkeeper.example"
    }
}

android {
    namespace = "com.bookkeeper.android"
    compileSdk = 36

    defaultConfig {
        // Development identifier; confirm ownership before publishing to Google Play.
        applicationId = "com.bookkeeper.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"${configuredApiUrl.orEmpty()}\"")
    }
    buildTypes {
        getByName("debug") {
            buildConfigField("String", "API_BASE_URL", "\"${configuredApiUrl ?: "http://10.0.2.2:4000"}\"")
        }
        getByName("release") {
            // A release must never accidentally target the developer's computer.
            if (configuredApiUrl == null) {
                tasks.matching { it.name == "preReleaseBuild" }.configureEach {
                    doFirst { error("Set -Pbookkeeper.apiBaseUrl to your production HTTPS origin before building a release") }
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // Compose can transitively select an older Espresso that cannot inject input on API 37.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
