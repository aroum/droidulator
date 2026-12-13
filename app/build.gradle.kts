plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val testAbi = providers.gradleProperty("testAbi").orNull
val benchmarkR8 = providers.gradleProperty("benchmarkR8").map(String::toBooleanStrict).getOrElse(false)

android {
    namespace = "com.cardputer.cardulator"
    compileSdk = 36
    ndkVersion = "30.0.16248370"
    testBuildType = when {
        providers.gradleProperty("performanceBenchmarks").orNull == "true" -> "benchmark"
        testAbi != null -> "ci"
        else -> "debug"
    }

    defaultConfig {
        ndk {
            abiFilters += testAbi ?: "arm64-v8a"
        }
        applicationId = "com.cardputer.cardulator"
        minSdk = 24
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (System.getenv("VERSION_CODE") ?: project.findProperty("versionCode")?.toString() ?: "1").toInt()
        val appVersionName = System.getenv("VERSION_NAME") ?: (project.findProperty("versionName") as? String ?: "26.10.25")
        versionName = appVersionName

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++20"
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("RELEASE_KEYSTORE_PATH") ?: "release.jks"
            val keystorePasswordEnv = System.getenv("RELEASE_KEYSTORE_PASSWORD") ?: ""
            val keyAliasEnv = System.getenv("RELEASE_KEY_ALIAS") ?: ""
            val keyPasswordEnv = System.getenv("RELEASE_KEY_PASSWORD") ?: ""

            if (file(keystorePath).exists() && listOf(keystorePasswordEnv, keyAliasEnv, keyPasswordEnv).all { it.isNotBlank() }) {
                storeFile = file(keystorePath)
                storePassword = keystorePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        if (providers.gradleProperty("performanceBenchmarks").orNull == "true") {
            create("benchmark") {
                initWith(getByName("release"))
                isMinifyEnabled = benchmarkR8
                isDebuggable = false
                signingConfig = signingConfigs.getByName("debug")
                applicationIdSuffix = ".benchmark"
                matchingFallbacks += listOf("release")
            }
        }
        create("ci") {
            isDebuggable = true
            val relStore = signingConfigs.getByName("release").storeFile
            if (relStore != null && relStore.exists()) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":android-common"))
    if (providers.gradleProperty("performanceBenchmarks").orNull == "true") {
        add("benchmarkImplementation", "androidx.profileinstaller:profileinstaller:1.4.1")
    }
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}

// Validate only release artifacts; debug and CI builds do not need release secrets.
val validateRelease by tasks.registering {
    doLast {
        require(android.defaultConfig.versionCode!! > 1) { "Set VERSION_CODE or -PversionCode to a unique, increasing release version code" }
        require(android.signingConfigs.getByName("release").isSigningReady) { "Release signing requires a keystore and all RELEASE_KEYSTORE_* / RELEASE_KEY_* credentials" }
    }
}
tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(validateRelease)
}
