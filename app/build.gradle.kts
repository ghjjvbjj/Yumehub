import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("github.android.packed-apk")
    alias(libs.plugins.kotlin.compose)
}

val keystoreProperties =
    Properties().apply {
        val file = rootProject.file("signing.properties")
        if (file.isFile) file.inputStream().use { load(it) }
    }

val keystorePath =
    providers.environmentVariable("KEYSTORE_PATH")
        .orElse(providers.gradleProperty("keystore.path"))
        .orElse(providers.provider { keystoreProperties.getProperty("keystore.path") })
        .orElse("release.keystore")
        .get()
val releaseKeystore =
    rootProject.file(keystorePath)

val hasReleaseSigning =
    listOf("keystore.password", "key.alias", "key.password").all {
        val envName =
            when (it) {
                "keystore.password" -> "KEYSTORE_PASSWORD"
                "key.alias" -> "KEY_ALIAS"
                "key.password" -> "KEY_PASSWORD"
                else -> error("Unknown signing property: $it")
            }
        !providers.environmentVariable(envName).orNull.isNullOrBlank() ||
            !keystoreProperties.getProperty(it).isNullOrBlank()
    } && releaseKeystore.isFile

val signingValue: (String, String) -> String? = { propertyName, envName ->
    providers.environmentVariable(envName).orNull
        ?.takeIf(String::isNotBlank)
        ?: keystoreProperties.getProperty(propertyName)
}

android {
    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseKeystore
                storePassword = signingValue("keystore.password", "KEYSTORE_PASSWORD")
                keyAlias = signingValue("key.alias", "KEY_ALIAS")
                keyPassword = signingValue("key.password", "KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    namespace = "moe.yumeyuka.yumehub"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()
    compileSdkMinor = libs.versions.androidCompileSdkMinor.get().toInt()

    defaultConfig {
        applicationId = "moe.yumeyuka.yumehub"
        // Glasmio requires API 33.
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.1"

        // Release package is arm64-v8a only: no 32-bit ABIs, no emulator ABIs.
        ndk {
            ndkVersion = libs.versions.androidNdk.get()
            abiFilters.clear()
            abiFilters += "arm64-v8a"
        }

        // AppAuth redirect scheme (GitHub Mobile callback: github://com.github.android/oauth).
        manifestPlaceholders["appAuthRedirectScheme"] = "github"
    }

    buildTypes {
        debug {
            // Keep the signing identity when switching build variants on a development device.
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            // R8: shrink/obfuscate code and drop unused resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    if (providers.gradleProperty("performanceTests").isPresent) {
        buildTypes.create("benchmark") {
            initWith(buildTypes.getByName("release"))
            matchingFallbacks += "release"
            signingConfig = buildTypes.getByName("debug").signingConfig
            isDebuggable = false
            isProfileable = true
            // Profile collection needs original method names, not obfuscated ones.
            if (providers.gradleProperty("collectProfile").isPresent) {
                isShrinkResources = false
                isMinifyEnabled = false
            }
        }
        sourceSets.getByName("benchmark") {
            manifest.srcFile("benchmark/AndroidManifest.xml")
            kotlin.directories += "benchmark/kotlin"
        }
    }

    androidResources { localeFilters += listOf("en", "zh") }

    packaging {
        jniLibs { useLegacyPackaging = true }

        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Glasmio 各模块打包的是同一组文件；只保留 core 的副本及独立的 Capture 声明。
            val duplicateModules =
                listOf("glasmio-glass", "glasmio-icons", "glasmio-scaffold", "glasmio-ui")
            for (module in duplicateModules) {
                excludes += "/META-INF/glasmio/$module/LICENSE"
                excludes += "/META-INF/glasmio/$module/THIRD_PARTY_NOTICES.md"
                excludes += "/META-INF/glasmio/$module/licenses/Apache-2.0.txt"
            }

            // 这些 AndroidX Apache 2.0 文本与 annotation/annotation/LICENSE.txt 逐字节相同。
            excludes +=
                setOf(
                    "/META-INF/androidx/collection/{collection,collection-ktx}/LICENSE.txt",
                    "/META-INF/androidx/lifecycle/lifecycle-common/LICENSE.txt",
                    "/META-INF/androidx/lifecycle/lifecycle-common-java8/LICENSE.txt",
                    "/META-INF/androidx/paging/paging-common-ktx/LICENSE.txt",
                    "/META-INF/org/jetbrains/androidx/lifecycle/lifecycle-common/LICENSE.txt",
                )

            // JDT 注解 JAR 附带的源码不参与运行；保留含版权声明的 bundle.properties。
            excludes += "/src/org/eclipse/jdt/annotation/*.java"

            // language-textmate 的 Joni 回退引擎依赖 jcodings，其 jar 自带 42 个
            // Transcoder_*.bin 编码转换表（解压 2.68 MB，压缩后仍占 1.14 MB）。
            // 正则只处理 UTF-8 的 TextMate 语法文本，不涉及 Big5/GBK/SJIS 等旧编码，
            // 这些表不会被读取；保留 CR_*/Case* 等 Unicode 属性表以备 Joni 回退。
            excludes += "/tables/Transcoder_*.bin"
        }
    }

    dependenciesInfo {
        // Play Store dependency metadata is not needed inside the APK/AAB.
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Sources live under app/src and resources under app/res (YumeBox layout).
    sourceSets {
        getByName("main") {
            manifest.srcFile("src/AndroidManifest.xml")
            java.directories += "src"
            kotlin.directories += "src"
            res.directories += "res"
        }
    }

    buildFeatures { compose = true }
}

// Register the formatter after configuring the custom app/src roots.
apply(plugin = "github.android.ktfmt")

dependencies {
    implementation(libs.androidx.core.splashscreen)
    coreLibraryDesugaring(libs.android.desugar.jdk.nio)

    // 模块化拆分后的共享层；feature 模块在拆分过程中逐个接入。
    implementation(project(":core:model"))
    implementation(project(":data"))
    implementation(project(":locale"))
    implementation(project(":ui"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:home"))
    implementation(project(":feature:markdown"))
    implementation(project(":feature:notifications"))
    implementation(project(":feature:explore"))
    implementation(project(":feature:discovery"))
    implementation(project(":feature:search"))
    implementation(project(":feature:profile"))
    implementation(project(":feature:profilecollections"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:repositories"))
    implementation(project(":feature:repository"))
    implementation(project(":feature:releases"))
    implementation(project(":feature:workspaces"))
    implementation(project(":feature:starred"))
    implementation(project(":feature:issuesearch"))
    implementation(project(":feature:worklist"))
    implementation(project(":feature:workdetail"))
    implementation(project(":feature:pullrequestdiff"))
    implementation(project(":feature:pullrequestcommits"))
    implementation(project(":feature:discussiondetail"))
    implementation(project(":feature:commitdetail"))
    implementation(project(":feature:repositoryactivity"))
    implementation(project(":feature:actions"))
    implementation(project(":feature:editor"))

    // AndroidX core and lifecycle.
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.activity.compose)

    // Compose UI.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)

    // Local storage.
    implementation(libs.mmkv)

    // Coroutines and dependency injection.
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Glasmio UI.
    implementation(libs.glasmio.core)
    implementation(libs.glasmio.glass)
    implementation(libs.glasmio.ui)
    implementation(libs.glasmio.icons)
    implementation(libs.lucide.compose)

    // OAuth and networking.
    implementation(libs.appauth)
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)

    debugImplementation(libs.androidx.compose.ui.tooling)
}
