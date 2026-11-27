plugins { id("cleanyourtv.jvm") }

// Bloatless 1.1.0 (phones): ADB Wireless debugging, the pairing with the 6-digit code (SPAKE2)
// and the phone-mode client certificate. JVM only; the TLS socket itself is android/platform's.
dependencies {
    api(project(":adb:wire"))
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
