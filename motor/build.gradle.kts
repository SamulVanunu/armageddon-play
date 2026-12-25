/*
 * CloudStream eklentilerinin beklediği sınıflar. Hepsi açık kaynak projelerden alınmıştır, liste BENIOKU.md dosyasındadır.
 * CloudStream ve NiceHttp GPL-3.0 lisanslıdır.
 */
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.lagradost.motor"
    compileSdk = 36
    defaultConfig { minSdk = 24; consumerProguardFiles("consumer-rules.pro") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_11; targetCompatibility = JavaVersion.VERSION_11; isCoreLibraryDesugaringEnabled = true }
    kotlin { compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        freeCompilerArgs.addAll("-Xannotation-default-target=param-property", "-opt-in=com.lagradost.cloudstream3.InternalAPI", "-opt-in=com.lagradost.cloudstream3.Prerelease")
        suppressWarnings.set(true)
    } }
    lint { checkReleaseBuilds = false; abortOnError = false }
}
configurations.configureEach { exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk7"); exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk8"); exclude("com.google.guava", "listenablefuture") }
dependencies {
    api(fileTree("libs") { include("*.jar") })
    api("org.jetbrains.kotlin:kotlin-reflect:2.2.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("com.google.code.gson:gson:2.11.0") { isTransitive = false }
    api("com.squareup.okio:okio-jvm:3.15.0")
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.collection:collection:1.5.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.10.0")
    compileOnly("com.google.code.findbugs:jsr305:3.0.2")
    compileOnly("org.codehaus.mojo:animal-sniffer-annotations:1.24")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
