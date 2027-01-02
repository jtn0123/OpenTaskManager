plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

/** The SHA-256 of the certificate that signs the releases. The updater trusts no other. */
fun releaseCertSha256(): String {
    val file = rootProject.layout.projectDirectory.file("release-cert.sha256")
    val fingerprint = providers.fileContents(file).asText.get().trim()
    if (!fingerprint.matches(Regex("[0-9a-f]{64}"))) {
        throw GradleException("android/release-cert.sha256 must hold 64 lowercase hex characters.")
    }
    return fingerprint
}

android {
    namespace = "com.jtn.opentaskmanager"
    compileSdk = 37

    // The release key, from Gradle properties or environment variables: all four values or none.
    // Without them a release build is signed with the debug key, and such a copy never updates itself.
    val releaseSigning = listOf(
        "OTM_RELEASE_KEYSTORE",
        "OTM_RELEASE_KEYSTORE_PASSWORD",
        "OTM_RELEASE_KEY_ALIAS",
        "OTM_RELEASE_KEY_PASSWORD",
    ).associateWith { name ->
        providers.gradleProperty(name).filter(String::isNotEmpty)
            .orElse(providers.environmentVariable(name).filter(String::isNotEmpty))
            .orNull
    }
    val missingReleaseSigning = releaseSigning.filterValues { it == null }.keys
    check(missingReleaseSigning.isEmpty() || missingReleaseSigning.size == releaseSigning.size) {
        "Release signing needs all four OTM_RELEASE_* values or none. Missing: ${missingReleaseSigning.joinToString()}."
    }
    if (missingReleaseSigning.isEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(releaseSigning.getValue("OTM_RELEASE_KEYSTORE")!!)
            storePassword = releaseSigning.getValue("OTM_RELEASE_KEYSTORE_PASSWORD")
            keyAlias = releaseSigning.getValue("OTM_RELEASE_KEY_ALIAS")
            keyPassword = releaseSigning.getValue("OTM_RELEASE_KEY_PASSWORD")
        }
    }

    defaultConfig {
        applicationId = "com.jtn.opentaskmanager"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "UPDATE_REPOSITORY", "\"jtn0123/OpenTaskManager\"")
        buildConfigField("String", "RELEASE_CERT_SHA256", "\"${releaseCertSha256()}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        // Dependabot reports updates; a new library release alone must not break the build.
        disable += setOf("OldTargetApi", "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        warningsAsErrors = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)

    implementation(libs.play.services.code.scanner)
    implementation(libs.wireguard.tunnel)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
