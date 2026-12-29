plugins {
    id("com.android.application")
}

android {
    namespace = "dev.phonemirror"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.phonemirror"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    // lets people pick the app language in the Android settings (values = English, values-de = German)
    androidResources { generateLocaleConfig = true }
    // Play Protect blocks apps with an accessibility service when they are installed on the phone
    // itself, so private apps come as a separate build.
    flavorDimensions += "edition"
    productFlavors {
        create("standard") { dimension = "edition"; isDefault = true }
        create("privacy") { dimension = "edition"; versionNameSuffix = "-private-apps" }
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }
    sourceSets["test"].resources.srcDir("../../protocol/golden")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
