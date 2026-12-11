// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

plugins {
    alias(libs.plugins.boomlistener.android.feature)
}

android {
    namespace = "com.boomlistener.feature.discover"
}

dependencies {
    implementation(project(":data:deezer"))
    implementation(project(":data:library"))
    implementation(project(":data:listenbrainz"))
    implementation(project(":data:musicbrainz"))
    implementation(project(":data:releases"))
    implementation(project(":data:wellbeing"))

    testImplementation(libs.kotlinx.coroutines.test)
}
