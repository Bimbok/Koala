import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
  val file = rootProject.file("local.properties")
  if (file.exists()) file.inputStream().use(::load)
}

fun releaseSigningValue(localKey: String, environmentKey: String): String? =
  providers.environmentVariable(environmentKey).orNull?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty(localKey)?.takeIf { it.isNotBlank() }

val releaseStoreFile = releaseSigningValue("koala.release.storeFile", "KOALA_RELEASE_STORE_FILE")
val releaseStorePassword = releaseSigningValue("koala.release.storePassword", "KOALA_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSigningValue("koala.release.keyAlias", "KOALA_RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSigningValue("koala.release.keyPassword", "KOALA_RELEASE_KEY_PASSWORD")
val releaseSigningValues = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val hasReleaseSigning = releaseSigningValues.all { !it.isNullOrBlank() }
val hasPartialReleaseSigning = releaseSigningValues.any { !it.isNullOrBlank() } && !hasReleaseSigning
require(!hasPartialReleaseSigning) {
  "Production signing is incomplete. Set all KOALA_RELEASE_* environment variables or all koala.release.* local properties."
}

android {
  namespace = "com.koala.pdf"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.koala.pdf"
    minSdk = 26
    targetSdk = 36
    versionCode = 5
    versionName = "1.4"
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = rootProject.file(releaseStoreFile!!)
        storePassword = releaseStorePassword!!
        keyAlias = releaseKeyAlias!!
        keyPassword = releaseKeyPassword!!
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = if (hasReleaseSigning) {
        signingConfigs.getByName("release")
      } else {
        logger.warn("No production keystore configured; using the debug key for this development release build.")
        signingConfigs.getByName("debug")
      }
    }
    debug {
      isMinifyEnabled = false
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose & Material 3
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Local tests: jUnit, coroutines
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
