import com.android.build.api.variant.FilterConfiguration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.aboutlibraries.android)
    alias(libs.plugins.baselineprofile)
}

java { toolchain { languageVersion = Versions.JAVA } }

android {
    namespace = "dev.jdtech.jellyfin"
    compileSdk = Versions.COMPILE_SDK
    compileSdkMinor = Versions.COMPILE_SDK_MINOR
    buildToolsVersion = Versions.BUILD_TOOLS

    defaultConfig {
        applicationId = "dev.jdtech.jellyfin"
        minSdk = Versions.MIN_SDK
        targetSdk = Versions.TARGET_SDK

        versionCode = Versions.APP_CODE
        versionName = Versions.APP_NAME

        testInstrumentationRunner = "dev.jdtech.jellyfin.HiltTestRunner"
    }

    buildTypes {
        named("debug") { applicationIdSuffix = ".debug" }
        named("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Local benchmarking only: `-Pfindroid.debugSigning` signs the release
            // APK with the debug key so it can be installed on a device/emulator.
            // Production builds stay unsigned and are signed by the release pipeline.
            if (providers.gradleProperty("findroid.debugSigning").isPresent) {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
        register("staging") {
            initWith(getByName("release"))
            applicationIdSuffix = ".staging"
        }
    }

    flavorDimensions += "variant"
    productFlavors {
        register("libre") {
            dimension = "variant"
            isDefault = true
        }
    }

    splits {
        abi {
            // Detect app bundle and conditionally disable split abis
            // This is needed due to a "Multiple shrunk-resources files found in directory" error
            // present since AGP 8.9.0, for more info see:
            // https://issuetracker.google.com/issues/402800800
            val isBuildingBundle =
                gradle.startParameter.taskNames.any { it.lowercase().contains("bundle") }
            isEnable = !isBuildingBundle
            isUniversalApk = providers.gradleProperty("findroid.universalApk").orNull == "true"

            reset()
            // Overridable via `-Pfindroid.abis=arm64-v8a` (comma-separated) for
            // smaller/faster release builds; defaults to all four ABIs.
            val findroidAbis =
                providers.gradleProperty("findroid.abis").orNull
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            include(*findroidAbis.toTypedArray())
        }
    }

    androidResources {
        // Keep only the locales the app advertises in localeConfig; drops the
        // ~155 library `values-*` folders that would otherwise bloat resources.arsc.
        // Qualifiers match the `values-*` folders that exist in the library
        // modules and are advertised in core/src/main/res/xml/locales_config.xml.
        localeFilters += listOf(
            "en",
            "b+es+419",
            "bg",
            "cs-rCZ",
            "de",
            "es",
            "es-rMX",
            "fr",
            "hu",
            "it",
            "iw",
            "ko",
            "nl",
            "pl",
            "pt",
            "pt-rBR",
            "ro",
            "ru",
            "sk",
            "sl",
            "sv",
            "uk",
            "vi",
            "yue",
            "zh-rCN",
            "zh-rTW",
        )
    }

    packaging {
        resources {
            // Drop dependency metadata that is never read at runtime:
            // licence blobs, androidx `.version` markers and the coroutines
            // debug-probes descriptor.
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "META-INF/NOTICE.md", "DebugProbesKt.bin")
        }
        jniLibs {
            // The mpv/FFmpeg payload is ~27 MB per ABI. Compressing it inside the APK
            // cuts the download size by ~40%; the platform extracts it at install time.
            // Opt out with `-Pfindroid.uncompressedNativeLibs` to keep the libs mapped
            // straight out of the APK instead.
            useLegacyPackaging = !providers.gradleProperty("findroid.uncompressedNativeLibs").isPresent
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
        compose = true
    }

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            val abi =
                output.filters
                    .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                    ?.identifier
            output.outputFileName.set(
                "findroid-v${output.versionName.get()}-${variant.flavorName}-$abi.apk",
            )
        }
    }
}

dependencies {
    baselineProfile(project(":baselineprofile"))

    implementation(projects.core)
    implementation(projects.data)
    implementation(projects.player.core)
    implementation(projects.player.local)
    implementation(projects.setup)
    implementation(projects.modes.film)
    implementation(projects.settings)

    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)

    // Compose
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.androidx.core)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.paging)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.window.core)
    implementation(libs.androidx.work)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.coil.network.cache.control)
    implementation(libs.coil.svg)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.jellyfin.core)
    // PlayerActivity and PlayerGestureHelper reference MPVLib types directly.
    compileOnly(libs.libmpv)
    implementation(libs.material)
    implementation(libs.media3.ffmpeg.decoder)
    implementation(libs.timber)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.savedstate.compose)
}

aboutLibraries {
    // Skip all network checks (SPDX/remote-license fetching); the plugin
    // resolves everything from the local Gradle metadata instead.
    offlineMode.set(true)
    collect {
        // Exclude `platform`/BOM entries from the generated JSON; they are not
        // real libraries and inflate res/raw/aboutlibraries.json.
        includePlatform.set(false)
    }
}
