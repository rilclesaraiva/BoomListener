// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

plugins {
    alias(libs.plugins.boomlistener.android.library)
}

android {
    namespace = "com.boomlistener.data.party"
}

dependencies {
    implementation(project(":core:common"))
    // AudioVisualizer: a sala toca fora do ExoPlayer e alimenta o visualizador da capa.
    implementation(project(":core:player"))
    implementation(libs.okhttp)
    implementation(libs.webrtc)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
