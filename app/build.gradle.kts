import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
}

android {
  namespace = "com.example"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.ouchlive.app"
    minSdk = 24
    targetSdk = 36
    versionCode = 3
    versionName = "1.0.1"
    // Read from .env (falling back to .env.example) at build time.
    buildConfigField("String", "LIVE_SERVER_URL", javaString(envValue("LIVE_SERVER_URL")))
    buildConfigField("String", "PRIVACY_POLICY_URL", javaString(envValue("PRIVACY_POLICY_URL")))
    // Screenshot blocking (FLAG_SECURE) is switched off while UI issues are being reported with screenshots.
    // Set SCREENSHOT_BLOCKING=true in .env (or flip the default here) to turn it back on before launch.
    buildConfigField("boolean", "SCREENSHOT_BLOCKING", (envValue("SCREENSHOT_BLOCKING").ifEmpty { "false" } == "true").toString())
  }

  val keystorePath = System.getenv("KEYSTORE_PATH")
  signingConfigs {
    if (keystorePath != null) {
      create("release") {
        storeFile = file(keystorePath)
        storePassword = System.getenv("STORE_PASSWORD")
        keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
        keyPassword = System.getenv("KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isReturnDefaultValues = true
      // Robolectric layout tests (app/src/test/.../ui) measure real Compose layouts on the JVM.
      isIncludeAndroidResources = true
    }
  }
}

/** Reads a key from .env, falling back to .env.example; quotes around the value are optional. */
fun envValue(key: String): String {
  for (name in listOf(".env", ".env.example")) {
    val file = rootProject.file(name)
    if (!file.exists()) continue
    val props = Properties().apply { file.inputStream().use { load(it) } }
    props.getProperty(key)?.let { return it.trim().removeSurrounding("\"") }
  }
  return ""
}

fun javaString(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.okhttp)
  implementation(libs.stream.webrtc.android)
  implementation(libs.razorpay.checkout)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  testImplementation(libs.junit)
  testImplementation(libs.json)
  testImplementation(libs.robolectric)
  testImplementation(platform(libs.androidx.compose.bom))
  testImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
