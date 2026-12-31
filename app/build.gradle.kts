import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

// 签名材料一律来自仓库外：本地读 local.properties，CI 读同名环境变量。
// 四项缺任意一项即视为未配置，release 退回调试签名，便于本地随时打包验证。
val keystoreProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(key: String, env: String): String? =
    (keystoreProps.getProperty(key) ?: System.getenv(env))?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("RELEASE_STORE_FILE", "RELEASE_STORE_FILE")
val releaseStorePassword = signingValue("RELEASE_STORE_PASSWORD", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingValue("RELEASE_KEY_ALIAS", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("RELEASE_KEY_PASSWORD", "RELEASE_KEY_PASSWORD")

val hasReleaseSigning = releaseStoreFile != null &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null &&
        rootProject.file(releaseStoreFile).exists()

// release 包每次只含单一架构，默认 arm64，32 位设备用 -PreleaseAbi=armeabi-v7a；debug 不受影响
val defaultReleaseAbi = "arm64-v8a"
val releaseAbi = (project.findProperty("releaseAbi") as String?) ?: defaultReleaseAbi
require(releaseAbi in setOf(defaultReleaseAbi, "armeabi-v7a")) { "不支持的 releaseAbi：$releaseAbi" }

android {
    namespace = "com.lin0721.linmusic"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // 本地 fork 独立包名：与官方版并存安装、互不覆盖，也不再顶着原作者 ID
        // 刻意只改 applicationId 而不动 namespace：源码包名保持 com.lin0721.linmusic，
        // 这样每次同步主线只需 cherry-pick 定制提交，不会因目录整体迁移产生全量冲突
        applicationId = "com.choksta.melodia"
        minSdk = 26
        targetSdk = 36
        // CI 打 tag 发布时通过 -PreleaseVersionCode/-PreleaseVersionName 覆盖，本地构建保持默认值
        versionCode = (project.findProperty("releaseVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("releaseVersionName") as String?) ?: "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 架构过滤统一放在 release buildType（见下方），debug 保留全架构以便跑模拟器
    }

    // 仅打包中英文资源
    androidResources {
        localeFilters += listOf("zh", "zh-rCN", "zh-rTW", "zh-rHK", "en")
    }

    // USB 独占输出的原生层：libusb 与等时输出流
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // R8 只处理代码，未引用的资源仍需 shrinker 清理（依赖库自带大量用不到的 drawable/布局）
            isShrinkResources = true
            // 仅 release 过滤架构：64 位设备已占绝对多数，debug 保留全架构以便跑模拟器
            ndk {
                abiFilters += listOf(releaseAbi)
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                // 未配置签名时沿用调试签名，保证 assembleRelease 始终可产出可安装包
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }
    packaging {
        // 开启 DEX 与原生库压缩存储以减小安装包体积
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "META-INF/versions/9/previous-compilation-data.bin"
            )
        }
        resources {
            // BouncyCastle 的 jar 里塞了后量子密码（picnic/lowmc）的测试向量，
            // 共 1.16MB 的 .bin.properties，本项目只用 X25519，这些表永远读不到。
            // 注意 R8 的 shrinker 不认 .bin.properties 后缀，必须在这里显式排除
            excludes += listOf("org/bouncycastle/pqc/**")
        }
    }
    testOptions {
        unitTests {
            // AppLogger 内部调用 android.util.Log，纯 JVM 单测下未做该 mock 会直接抛异常
            isReturnDefaultValues = true
        }
    }
}

// 自定义输出 APK 文件名：Melodia-v{versionName}[-{abi}]-{buildType}.apk，默认架构不带后缀
base {
    val abiSuffix = if (releaseAbi == defaultReleaseAbi) "" else "-$releaseAbi"
    archivesName.set("Melodia-v${android.defaultConfig.versionName}$abiSuffix")
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    // @Preview 注解只在 IDE 预览期需要，跟着 debug 变体走即可，release 不该背它的代码
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.glance.appwidget)

    // Network
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)

    // DI - Koin
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    // Image loading - Coil
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Media3 & Media
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.taglib)
    implementation(libs.haze)
    implementation(libs.android.image.cropper)
    implementation(libs.zxing.core)
    implementation(libs.lyricon.provider)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}