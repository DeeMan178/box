import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

/** Reads a build setting from gradle properties -> local.properties -> environment. */
fun buildSetting(name: String, envName: String = name): String {
    (project.findProperty(name) as String?)?.let { if (it.isNotBlank()) return it }
    val localProps = rootProject.file("local.properties")
    if (localProps.exists()) {
        val props = Properties()
        localProps.inputStream().use { props.load(it) }
        props.getProperty(name)?.let { if (it.isNotBlank()) return it }
    }
    return System.getenv(envName) ?: ""
}

val googleWebClientId: String = buildSetting("googleWebClientId", "GOOGLE_WEB_CLIENT_ID")

val appVersionCode: Int =
    (System.getenv("BUILD_VERSION_CODE") ?: (project.findProperty("versionCode") as? String) ?: "1").trim().toInt()
val appVersionName: String =
    (System.getenv("BUILD_VERSION_NAME") ?: (project.findProperty("versionName") as? String) ?: "1.0.0").trim()

// Persistent test signing key. The keystore itself never lives in the repository:
// CI decodes it from GitHub Secrets into a temp file and passes the path via BOX_KEYSTORE_PATH.
val keystorePath: String? = System.getenv("BOX_KEYSTORE_PATH")
val keystorePassword: String? = System.getenv("BOX_KEYSTORE_PASSWORD")
// NB: names deliberately differ from the Gradle DSL property names (keyAlias/keyPassword),
// otherwise the assignment inside signingConfigs { } would resolve to itself and stay null.
val signingKeyAlias: String = System.getenv("BOX_KEY_ALIAS") ?: "boxkeeper"
val signingKeyPassword: String? = System.getenv("BOX_KEY_PASSWORD") ?: keystorePassword
val hasReleaseSigning: Boolean =
    !keystorePath.isNullOrBlank() && file(keystorePath).exists() && !keystorePassword.isNullOrBlank()

android {
    namespace = "com.deeman.boxes"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.deeman.boxes" // must stay stable, otherwise APK updates fail
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("String", "SIGNING_MODE", "\"${if (hasReleaseSigning) "release" else "none"}\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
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

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjvm-default=all")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Local persistence
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Background sync
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Networking (Google Sheets REST API)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Google Sign-In (Credential Manager) + OAuth authorization for Sheets/Drive
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Helper for CI: prints the values that end up in the APK manifest.
tasks.register("printBuildInfo") {
    doLast {
        println("versionCode=$appVersionCode")
        println("versionName=$appVersionName")
        println("signedWithPersistentKey=$hasReleaseSigning")
        println("googleWebClientIdConfigured=${googleWebClientId.isNotBlank()}")
    }
}
