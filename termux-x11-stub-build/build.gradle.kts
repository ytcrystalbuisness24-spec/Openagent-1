plugins {
    alias(libs.plugins.android.library)
}

private val stubSources = rootProject.file("termux-x11/shell-loader/stub/src/main")

android {
    namespace = "com.termux.x11.stub"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    sourceSets {
        named("main") {
            java.srcDir(stubSources.resolve("java"))
            manifest.srcFile(stubSources.resolve("AndroidManifest.xml"))
        }
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
}
