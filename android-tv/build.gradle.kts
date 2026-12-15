plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.kotlinAndroid) apply false
    alias(libs.plugins.kotlinCompose) apply false
}

tasks.register<Delete>("clean") {
    delete(rootProject.buildDir)
}
