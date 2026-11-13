import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk = 35

  defaultConfig {
    applicationId = "com.aistudio.ouchlive.gpkjqy"
    minSdk = 24
    targetSdk = 35
    versionCode = 1
    versionName = "1.0"
    // Set here rather than by the secrets plugin, which writes an empty value as invalid Java.
    buildConfigField("String", "LIVE_SERVER_URL", javaString(envValue("LIVE_SERVER_URL")))
    buildConfigField("String", "PRIVACY_POLICY_URL", javaString(envValue("PRIVACY_POLICY_URL")))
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
  testOptions { unitTests { isReturnDefaultValues = true } }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("LIVE_SERVER_URL")
  ignoreList.add("PRIVACY_POLICY_URL")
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
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation("org.json:json:20240303")
}
