import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.studo.camera"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val envKeystoreFile = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
      storeFile = if (envKeystoreFile != null) {
        val moduleRelative = file(envKeystoreFile)
        val rootRelative = rootProject.file(envKeystoreFile)
        if (moduleRelative.exists() || !rootRelative.exists()) moduleRelative else rootRelative
      } else {
        val keystorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
          ?: "${rootDir}/my-upload-key.jks"
        file(keystorePath)
      }
      storePassword = System.getenv("ANDROID_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("ANDROID_KEY_ALIAS")?.takeIf { it.isNotBlank() }
        ?: "upload"
      keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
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
      isIncludeAndroidResources = true
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }

  packaging {
    jniLibs {
      // Zip-compress native libs (e.g. libopencv_java4.so) inside every APK (~12-13 MB saved per ABI)
      useLegacyPackaging = true
      // Exclude PC-emulator ABIs from the universal APK while splits.abi builds arm64-v8a, armeabi-v7a & universal
      excludes += listOf("lib/x86/**", "lib/x86_64/**")
    }
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a", "armeabi-v7a")
      isUniversalApk = true
    }
  }
}

// Unique versionCode mapping per ABI variant (universal keeps lowest base versionCode as fallback;
// arm64-v8a > armeabi-v7a > universal for Play Store & upgrade compatibility).
val abiCodes = mapOf(
  "armeabi-v7a" to 1,
  "arm64-v8a" to 2
)

androidComponents {
  onVariants { variant ->
    variant.outputs.forEach { output ->
      val abiName = output.filters.find { it.filterType == ABI }?.identifier
      val baseAbiCode = abiCodes[abiName]
      if (baseAbiCode != null) {
        val baseVersionCode = output.versionCode.orNull ?: 0
        output.versionCode.set(baseAbiCode * 1000 + baseVersionCode)
      }
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.extensions)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.camera.video)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.exifinterface)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.work.runtime.ktx)
  // implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.coil.video)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.mlkit.segmentation.selfie)
  implementation(libs.mlkit.subject.segmentation)
  implementation(libs.opencv)
  implementation(libs.play.services.base)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.work.testing)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

tasks.withType<Test>().configureEach {
  maxHeapSize = "2g"
  val userHome = System.getProperty("user.home") ?: ""
  val candidateSdkDirs = listOf(
    file("$userHome/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7"),
    file("/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
  )
  val localSdkDir = candidateSdkDirs.firstOrNull { dir ->
    val jar = file("${dir.absolutePath}/android-all-instrumented-16-robolectric-13921718-i7.jar")
    jar.exists() && jar.length() > 0
  }
  if (localSdkDir != null) {
    val localRepoDir = localSdkDir.parentFile.parentFile.parentFile.parentFile
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", localSdkDir.absolutePath)
    systemProperty("robolectric.dependency.repo.id", "local")
    systemProperty("robolectric.dependency.repo.url", localRepoDir.toURI().toString())
    systemProperty("maven.repo.local", localRepoDir.absolutePath)
  } else {
    systemProperty("robolectric.dependency.repo.id", "mavenCentral")
    systemProperty("robolectric.dependency.repo.url", "https://repo1.maven.org/maven2/")
  }
}

