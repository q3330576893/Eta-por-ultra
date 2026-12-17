plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val releaseStoreFile = System.getenv("ETA_RELEASE_STORE_FILE")
val releaseStorePassword = System.getenv("ETA_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("ETA_RELEASE_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ETA_RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// CI 对非发版构建传入提交号，按 SemVer 构建元数据追加为 +<sha>，不影响版本先后；本地与发版构建不传
val buildMetadata = providers.gradleProperty("eta.buildMetadata").orNull?.takeIf { it.isNotBlank() }
require(buildMetadata == null || buildMetadata.matches(Regex("[0-9A-Za-z.-]+"))) {
    "eta.buildMetadata 只能包含字母、数字、点和连字符"
}
val buildMetadataSuffix = buildMetadata?.let { "+$it" }.orEmpty()

// ── 测试版（可与正式版并存安装）─────────────────────────────────────────────
// 同一 applicationId 在系统里只能存在一份，共存只能换安装身份；namespace 保持不变，
// 所以源码包名、类名、Xposed 入口（META-INF/xposed/java_init.list）与 R 类都不受影响。
// 用法：./gradlew :app:assembleRelease -Peta.beta=true
// 版本号：测试线独立计号，今天首发 2026102501 / 3.4.0-beta.1。
val isBetaBuild = providers.gradleProperty("eta.beta").orNull.toBoolean()
val betaApplicationId = "io.github.mangi.eta.beta"
    val releaseBaseVersionCode = 2026123500
    val releaseBaseVersionName = "3.10.3"
val releaseRunNumber = providers.gradleProperty("eta.releaseRunNumber").orNull?.let { raw ->
    requireNotNull(raw.toIntOrNull()?.takeIf { it > 0 }) { "eta.releaseRunNumber 必须是正整数" }
}
val releaseVersionCode = releaseBaseVersionCode.toLong() + (releaseRunNumber ?: 0)
require(releaseVersionCode <= 2100000000L) { "正式版 versionCode 超过 Android 分发上限" }
val releaseVersionName = releaseRunNumber?.let { "$releaseBaseVersionName.$it" } ?: releaseBaseVersionName

// Public source identity only; no signing or credential material is inspected here.
fun deliveryGit(vararg arguments: String): String? = runCatching {
    providers.exec {
        workingDir(rootProject.projectDir)
        commandLine("git", *arguments)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrNull()
val deliverySourceCommit = deliveryGit("rev-parse", "HEAD")
    ?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: "unknown"
val deliverySourceTreeState = deliveryGit("status", "--porcelain", "--untracked-files=normal")
    ?.let { if (it.isEmpty()) "clean" else "dirty" } ?: "unknown"

android {
    namespace = "io.github.mangi.eta"
    compileSdk = 37
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = if (isBetaBuild) betaApplicationId else "io.github.mangi.eta"
        minSdk = 33
        targetSdk = 37
        // 正式版的基准号随版本更新；CI 追加单调递增的工作流序号，保证每次推送均可覆盖升级。
        versionCode = if (isBetaBuild) 2026110806 else releaseVersionCode.toInt()
        versionName = if (isBetaBuild) "3.4.0-beta.57" else releaseVersionName
        // 桌面名与包名一起区分，避免志愿者装错包；正式版继续用 @string/app_name。
        manifestPlaceholders["applicationLabel"] =
            if (isBetaBuild) "Eta Ultra β" else "@string/app_name"
        // 只对测试包生效的运行时标记：常驻测试版提示条、同意页强制展示等。
        buildConfigField("boolean", "BETA_BUILD", isBetaBuild.toString())
        buildConfigField("String", "SOURCE_COMMIT", "\"$deliverySourceCommit\"")
        buildConfigField("String", "SOURCE_TREE_STATE", "\"$deliverySourceTreeState\"")
        testInstrumentationRunner = "io.github.mangi.eta.validation.DeviceValidationRunner"

        ndk {
            // 同时过滤本地与依赖 AAR 的原生库，确保 APK 仅包含 ARM64。
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(requireNotNull(releaseStoreFile))
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // 三种方案一起签：v1 给老工具/非 Android 校验器认，v2 是 Android 7+ 的主校验，
                // v3 是 Android 9+ 的换钥与降级保护。只签 v3 时，部分 root 模块、MT 管理器、
                // 第三方安装器会报「未签名」或校验失败。
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // 版本名带构建类型标记，设置页与 APK 文件名据此区分 Debug 包
            versionNameSuffix = "-debug" + buildMetadataSuffix
            isMinifyEnabled = false
            isPseudoLocalesEnabled = true
        }
        release {
            versionNameSuffix = buildMetadataSuffix
            signingConfig = signingConfigs.findByName("release")
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-vosk.pro"
            )
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    androidResources {
        // 三种界面语言全部保留：只留 b+zh+Hans 会让英文与繁体设备回落成简体中文，
        // 与 README_EN / values-zh-rTW 的多语言承诺矛盾。
        localeFilters += listOf("b+zh+Hans", "en", "b+zh+Hant")
    }

    // DEX 与原生库压缩入包：正式包 15MB 上限要求压缩存储（AGP 9 下
    // useLegacyPackaging=true 即启用压缩条目）；原生库 16KiB 对齐由
    // scripts/verify_assistant_release.py 校验 ELF 程序头，与 zip 条目对齐无关。
    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += setOf("**/libproot_exec.so", "**/libproot_loader.so", "**/libeta_pty.so")
        }
        resources {
            // 合并 Xposed 模块声明，避免 release 裁剪后模块入口失效
            merges += "META-INF/xposed/*"
            // 仅排除会引发打包冲突的签名/版本元数据，避免误伤 Compose 资源
            excludes += "META-INF/*.kotlin_module"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
        }
    }

    lint {
        abortOnError = true
        // release 与 debug 同口径跑 lint：有 error 即失败，不再跳过 release 构建检查。
        checkReleaseBuilds = true
        baseline = file("lint-baseline.xml")
        // versionCode 采用日期编码，已发布值只能递增；上限 2100000000 足够覆盖到 2099 年。
        disable += "HighAppVersionCode"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric 在高版本 JDK 下需要访问内部 API，参数只作用于测试 JVM。
        unitTests.all {
            it.jvmArgs(
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED",
                "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED",
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        // 文件名只取 versionName：构建类型标记与 CI 构建元数据都由 versionNameSuffix 带出
        variant.outputs.forEach { output ->
            output.outputFileName.set(output.versionName.map { "Eta-v$it.apk" })
        }
    }
}

ksp {
    // Room schema 落盘：迁移漏注册、结构变更都能在 diff 与 review 里看到。
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    // 侧载安装也要让 ART 消费随包的 baseline profile：Play 之外的渠道没有云端 profile，
    // 只有 ProfileInstaller 会在首启后触发一次 speed-profile 编译。
    implementation(libs.androidx.profileinstaller)
    // 自动备份/诊断导出/语音上传重试交给 WorkManager：进程被杀或进 Doze 也能补跑。
    implementation(libs.androidx.work.runtime)
    implementation(libs.jsoup)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    // Vosk official Android AAR and JNA 5.18.1 both ship ARM64 ELF LOAD segments aligned to 16 KiB.
    implementation("com.alphacephei:vosk-android:${libs.versions.vosk.get()}@aar")
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
    compileOnly(libs.libxposed.api)
    // UI 侧 RemotePreferences 写入桥：通过 XposedService 将配置提交到 LSPosed 数据库；
    // Hook 侧用 XposedInterface.getRemotePreferences 读取当前进程持有的配置缓存。
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.icons)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.nav)
    implementation(libs.miuix.preference)
    implementation(libs.material.icons.extended)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
    // 只使用 GFM 解析器；聊天渲染层由 ui/markdown 自建，按块冻结并接入逐字显现。
    implementation(libs.intellij.markdown)
    implementation(libs.hidden.api.bypass)

    // DataStore：Provider / Model 结构化 JSON 与当前选中 ID 等键值
    implementation(libs.datastore.preferences)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // OkHttp：替代 HttpURLConnection，支持 SSE
    implementation(libs.okhttp)
    implementation(libs.nimbus.jose.jwt)
    implementation(libs.okhttp.sse)

    // Kotlinx Serialization：Provider 设置与运行时配置 JSON
    implementation(libs.kotlinx.serialization.json)

    // Coroutines：显式引入，避免依赖传递版本不确定
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
}

// Compose 编译器会额外生成「Compose 映射报告」任务：只产出报告，不影响 APK 内容，
// 但在本机 PRoot 环境里偶发静默卡死（进程无声消失、日志停在那一行）。直接关掉。
tasks.configureEach {
    if (name.endsWith("ComposeMappingErrors") || name.endsWith("ComposeMapping")) {
        enabled = false
    }
}
