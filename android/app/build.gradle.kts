plugins { id("com.android.application") }

android {
    testBuildType = "release"
    namespace = "dev.beterer.nuvio"
    compileSdk = 36
    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "dev.beterer.nuvio"
        minSdk = 35
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    if (System.getenv("NUVIO_SIGNING_STORE") != null) {
        signingConfigs.create("localRelease") {
            storeFile = file(System.getenv("NUVIO_SIGNING_STORE"))
            storePassword = System.getenv("NUVIO_SIGNING_PASSWORD")
            keyAlias = "updater"
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("localRelease")
    }
    packaging.resources.excludes += setOf("META-INF/versions/**", "META-INF/LICENSE*", "META-INF/NOTICE*")
}
dependencies {
    implementation("com.github.mwiede:jsch:2.28.8")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
}
