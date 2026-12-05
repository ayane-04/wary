plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

fun config(property: String, env: String): String? =
    providers.gradleProperty(property).orNull?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable(env).orNull?.takeIf { it.isNotBlank() }

val proxyBaseDebug = config("waryProxyBaseDebug", "WARY_PROXY_BASE_DEBUG") ?: "http://10.0.2.2:8787"
val proxyBaseRelease = config("waryProxyBaseRelease", "WARY_PROXY_BASE_RELEASE") ?: ""

// Sent as X-Longtail-App. Not a secret (it ships in the APK); it only stops casual reuse of the proxy.
val proxyAppId = config("waryProxyAppId", "WARY_PROXY_APP_ID") ?: ""

// Wallets verify this origin's /.well-known/assetlinks.json (MWA spec, "Dapp identity verification").
val identityUri = config("waryIdentityUri", "WARY_IDENTITY_URI")
    ?: proxyBaseRelease.takeIf { it.startsWith("https://") }?.trimEnd('/')
    ?: "https://wary.invalid"

val releaseStoreFile = config("WARY_STORE_FILE", "WARY_STORE_FILE")
val releaseStorePassword = config("WARY_STORE_PASSWORD", "WARY_STORE_PASSWORD")
val releaseKeyAlias = config("WARY_KEY_ALIAS", "WARY_KEY_ALIAS") ?: "wary"
val releaseKeyPassword = config("WARY_KEY_PASSWORD", "WARY_KEY_PASSWORD")

android {
    namespace = "app.wary"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.wary"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }

        buildConfigField("String", "IDENTITY_URI", "\"$identityUri\"")
        buildConfigField("String", "IDENTITY_NAME", "\"Wary\"")
        buildConfigField("String", "PROXY_APP_ID", "\"$proxyAppId\"")
    }

    signingConfigs {
        create("release") {
            if (releaseStoreFile != null) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "PROXY_BASE", "\"$proxyBaseDebug\"")
        }
        release {
            buildConfigField("String", "PROXY_BASE", "\"$proxyBaseRelease\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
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
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }
}

val buildingRelease = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (buildingRelease) {
    require(proxyBaseRelease.startsWith("https://")) {
        "Set waryProxyBaseRelease (https URL of the deployed proxy) in ~/.gradle/gradle.properties or WARY_PROXY_BASE_RELEASE."
    }
    require(proxyAppId.isNotBlank()) {
        "Set waryProxyAppId (the proxy's APP_CLIENT_IDS value) in ~/.gradle/gradle.properties or WARY_PROXY_APP_ID."
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.multimult)
    implementation(libs.seeker.connect)
    implementation(libs.seeker.connect.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
