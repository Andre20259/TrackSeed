// Top-level build file where you can add configuration options common to all sub-projects/modules.
// AGP brings its own Kotlin version; SceneView needs a newer compiler, so this raises it.
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
