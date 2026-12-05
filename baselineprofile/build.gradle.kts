plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

java { toolchain { languageVersion = Versions.JAVA } }

android {
    namespace = "dev.jdtech.jellyfin.baselineprofile"
    compileSdk = Versions.COMPILE_SDK
    compileSdkMinor = Versions.COMPILE_SDK_MINOR
    buildToolsVersion = Versions.BUILD_TOOLS

    // The app under test. This wires the `generate<Variant>BaselineProfile`
    // tasks on `:app:phone` to the Macrobenchmark test below.
    targetProjectPath = ":app:phone"

    defaultConfig { minSdk = Versions.MIN_SDK }

    // Mirror the target app's flavor dimension so AGP can match the tested
    // variant (`libreRelease`). If variant matching fails, fall back to
    // `missingDimensionStrategy` or drop this block and re-check.
    flavorDimensions += "variant"
    productFlavors { register("libre") }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.test.uiautomator)
    implementation(libs.test.espresso.core)
    implementation(libs.test.ext.junit)
}
