// BoomListener — Copyright (C) 2026 rilclesaraiva — licenciado sob GNU GPLv3.
// Texto completo: https://github.com/rilclesaraiva/BoomListener/blob/main/LICENSE

plugins {
    alias(libs.plugins.boomlistener.android.feature)
}

android {
    namespace = "com.boomlistener.feature.party"
}

dependencies {
    implementation(project(":data:party"))
    implementation(project(":data:library"))
    implementation(project(":data:profile"))

    testImplementation(libs.kotlinx.coroutines.test)
    // As mensagens da sala usam org.json: nos testes de JVM o do Android é só um esqueleto.
    testImplementation(libs.org.json)
}
