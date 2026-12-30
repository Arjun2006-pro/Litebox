plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val arch = providers.gradleProperty("liteboxAbi").orElse("arm64").get()
val abi = mapOf("arm64" to "arm64-v8a", "armv7" to "armeabi-v7a", "emulator" to "x86_64").getValue(arch)
android {
    namespace = "dev.litebox"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.litebox"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += abi }
        buildConfigField("String", "ABI", "\"$abi\"")
    }
    sourceSets["main"].apply {
        assets.srcDir("src/$arch/assets")
        jniLibs.srcDir("src/$arch/jniLibs")
    }
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
    androidResources { noCompress += "zip" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
val checkRuntime by tasks.registering {
    doLast {
        check(file("src/$arch/assets/rootfs.zip").isFile &&
            file("src/$arch/jniLibs/$abi/libproot.so").isFile) {
            "Build the Linux runtime with bash tools/runtime.sh $arch first"
        }
    }
}
tasks.named("preBuild").configure { dependsOn(checkRuntime) }
