import org.jetbrains.compose.desktop.application.dsl.AotMode
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.compose.desktop.application.tasks.AbstractProguardTask
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":plugin-api"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.jna)
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.transport.native.unixsocket)
    implementation(libs.jaudiotagger)
    implementation(libs.graal.polyglot)
    runtimeOnly(libs.graal.js.community)
    runtimeOnly(libs.graal.wasm.community)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    dependsOn(":plugin-sample:packagePlugin")
    systemProperty("melodia.samplePlugin", rootProject.file("plugin-sample/build/plugin/sample-native.melodiaplugin").absolutePath)
}

// 听歌识曲的 afp 指纹库与 Android assets 共用一份
tasks.processResources {
    from(rootProject.file("app/src/main/assets")) {
        include("afp/afp.js", "afp/afp.wasm.js")
    }
}

// 与 Android 端共用发版参数，保证两端版本号一致
val desktopVersion = (findProperty("releaseVersionName") as String?) ?: "1.0.0"

// jpackage 只接受纯数字版本：预发布版 1.2.3-beta.1 取 1.2.3
val desktopPackageVersion = desktopVersion.substringBefore('-').also {
    require(Regex("""\d+\.\d+\.\d+""").matches(it)) { "版本号需形如 1.2.3：$desktopVersion" }
}

val currentOsName = System.getProperty("os.name").orEmpty().lowercase()
val currentOsArch = System.getProperty("os.arch").orEmpty().lowercase()
val isWindows = currentOsName.startsWith("windows")
val isLinux = currentOsName.startsWith("linux")
val isMacOs = currentOsName.startsWith("mac")
val isMacArm64 = currentOsArch == "aarch64" || currentOsArch == "arm64"
val isMacAmd64 = currentOsArch == "amd64" || currentOsArch == "x86_64"

// 调用本机 cmake 编译原生桥接 DLL；缺少 cmake 或 MSVC 时默认只告警跳过（运行时由代码回退），
// required 为真（CI 发版）时直接失败，避免打出缺少系统媒体控制的安装包
abstract class CmakeBinaryTask @Inject constructor(private val execOps: ExecOperations) : DefaultTask() {
    @get:InputDirectory
    abstract val sourceDir: DirectoryProperty

    @get:Internal
    abstract val cmakeBuildDir: DirectoryProperty

    @get:Input
    abstract val binaryName: Property<String>

    @get:Input
    abstract val required: Property<Boolean>

    @get:Input
    @get:Optional
    abstract val buildTarget: Property<String>

    @get:Input
    abstract val cmakeArgs: ListProperty<String>

    @get:InputFiles
    abstract val extraInputs: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputBinary: RegularFileProperty

    init {
        cmakeArgs.convention(emptyList())
    }

    private fun skip(reason: String) {
        if (required.get()) throw GradleException(reason)
        logger.warn("$reason，已跳过")
    }

    @TaskAction
    fun build() {
        val cmake = System.getenv("PATH").orEmpty().split(File.pathSeparator)
            .map { File(it, "cmake.exe") }
            .firstOrNull { it.isFile }
        if (cmake == null) {
            skip("未找到 cmake，无法编译 ${binaryName.get()}")
            return
        }
        val buildDir = cmakeBuildDir.get().asFile
        val target = buildTarget.orNull?.let { listOf("--target", it) }.orEmpty()
        val steps = listOf(
            listOf(cmake.absolutePath, "-S", sourceDir.get().asFile.absolutePath, "-B", buildDir.absolutePath) + cmakeArgs.get(),
            listOf(cmake.absolutePath, "--build", buildDir.absolutePath, "--config", "Release") + target
        )
        for (command in steps) {
            val log = ByteArrayOutputStream()
            val result = execOps.exec {
                commandLine(command)
                standardOutput = log
                errorOutput = log
                isIgnoreExitValue = true
            }
            if (result.exitValue != 0) {
                skip("${binaryName.get()} 编译失败：\n$log")
                return
            }
        }
        val output = outputBinary.get().asFile
        output.parentFile.mkdirs()
        File(buildDir, "Release/${binaryName.get()}").copyTo(output, overwrite = true)
    }
}

val buildSmtc by tasks.registering(CmakeBinaryTask::class) {
    onlyIf { isWindows }
    sourceDir.set(layout.projectDirectory.dir("native-src/smtc"))
    cmakeBuildDir.set(layout.buildDirectory.dir("smtc"))
    binaryName.set("melodia_smtc.dll")
    required.set(providers.gradleProperty("requireSmtc").map { it.toBoolean() }.orElse(false))
    outputBinary.set(layout.projectDirectory.file("native/melodia_smtc.dll"))
}

val installerSourceDir = layout.projectDirectory.dir("native-src/installer")

val buildUninstaller by tasks.registering(CmakeBinaryTask::class) {
    onlyIf { isWindows }
    sourceDir.set(installerSourceDir)
    cmakeBuildDir.set(layout.buildDirectory.dir("installer"))
    buildTarget.set("uninstall")
    binaryName.set("uninstall.exe")
    required.set(providers.gradleProperty("requireUninstaller").map { it.toBoolean() }.orElse(false))
    outputBinary.set(layout.projectDirectory.file("native/uninstall.exe"))
}

val buildMsiPatch by tasks.registering(CmakeBinaryTask::class) {
    onlyIf { isWindows }
    mustRunAfter(buildUninstaller)
    sourceDir.set(installerSourceDir)
    cmakeBuildDir.set(layout.buildDirectory.dir("installer"))
    buildTarget.set("msipatch")
    binaryName.set("msipatch.exe")
    required.set(true)
    outputBinary.set(layout.buildDirectory.file("installer-tools/msipatch.exe"))
}

// 按 gradle.properties 固定的 Release 下载定制 libmpv 并校验 SHA256；本地已有且校验一致时不重复下载
abstract class DownloadVerifiedFileTask : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    private fun digestOf(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @TaskAction
    fun download() {
        val target = outputFile.get().asFile
        val expected = sha256.get().lowercase()
        if (target.isFile && digestOf(target) == expected) return
        target.parentFile.mkdirs()
        val temp = File(target.parentFile, "${target.name}.download")
        logger.lifecycle("下载 ${url.get()}")
        try {
            URI(url.get()).toURL().openStream().use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
        } catch (e: IOException) {
            temp.delete()
            throw GradleException("下载失败：${url.get()}", e)
        }
        val actual = digestOf(temp)
        if (actual != expected) {
            temp.delete()
            throw GradleException("SHA256 校验失败：期望 $expected，实际 $actual")
        }
        if (target.exists() && !target.delete()) throw GradleException("无法替换 ${target.absolutePath}，可能正被占用")
        if (!temp.renameTo(target)) throw GradleException("无法写入 ${target.absolutePath}")
    }
}

val downloadLibmpv by tasks.registering(DownloadVerifiedFileTask::class) {
    onlyIf { isWindows }
    val tag = providers.gradleProperty("libmpvReleaseTag")
    url.set(tag.map { "https://github.com/ShuiGongYU/mpv-winbuild-cmake/releases/download/$it/libmpv-2.dll" })
    sha256.set(providers.gradleProperty("libmpvSha256"))
    outputFile.set(layout.projectDirectory.file("native/libmpv-2.dll"))
}

val macLibmpvArch = when {
    isMacArm64 -> "arm64"
    isMacAmd64 -> "amd64"
    else -> null
}
// 原生桥接库与 libmpv、JDK 架构保持一致，Rosetta 下 uname -m 不可信
val macNativeArch = if (isMacArm64) "arm64" else "x86_64"
val macLibmpvShaProp = if (isMacArm64) "macLibmpvArm64Sha256" else "macLibmpvAmd64Sha256"

val downloadMacLibmpv by tasks.registering(DownloadVerifiedFileTask::class) {
    onlyIf { isMacOs }
    val tag = providers.gradleProperty("macLibmpvReleaseTag")
    val arch = macLibmpvArch ?: "unsupported"
    url.set(tag.map {
        "https://github.com/media-kit/libmpv-darwin-build/releases/download/$it/libmpv-libs_${it}_macos-$arch-video-encodersgpl.tar.gz"
    })
    sha256.set(providers.gradleProperty(macLibmpvShaProp))
    outputFile.set(layout.projectDirectory.file(tag.map { "native/libmpv-libs_${it}_macos-$arch-video-encodersgpl.tar.gz" }))
    doFirst {
        if (macLibmpvArch == null) throw GradleException("不支持的 macOS 架构：$currentOsArch")
    }
}

// macOS 的 libmpv 与 FFmpeg 放在同一目录，开发运行和 App 内共用一份资源布局
val prepareMacResources by tasks.registering(Exec::class) {
    onlyIf { isMacOs }
    dependsOn(downloadMacLibmpv)
    val script = rootProject.file("packaging/macos/prepare-resources.sh")
    val icon = layout.projectDirectory.file("icons/melodia-512.png")
    val bridgeSource = layout.projectDirectory.file("native-src/macos/MacOsBridge.m")
    val archive = downloadMacLibmpv.flatMap { it.outputFile }
    val output = layout.buildDirectory.dir("macos")
    inputs.files(script, icon, bridgeSource, archive)
    inputs.property("arch", macNativeArch)
    outputs.dir(output)
    doFirst {
        commandLine("/bin/bash", script.absolutePath, archive.get().asFile.absolutePath, icon.asFile.absolutePath, output.get().asFile.absolutePath, macNativeArch)
    }
}

// Windows 打包与运行前同步 libmpv 与 SMTC 桥接 DLL；Linux 依赖系统 libmpv，当前不内置原生库
val prepareNativeResources by tasks.registering(Sync::class) {
    if (isWindows) {
        dependsOn(buildSmtc, downloadLibmpv)
        from(layout.projectDirectory.dir("native")) {
            include("*.dll")
        }
        into(layout.buildDirectory.dir("appResources/windows"))
    } else if (isMacOs) {
        dependsOn(prepareMacResources)
        from(layout.buildDirectory.dir("macos/lib"))
        into(layout.buildDirectory.dir("appResources/macos"))
    } else if (isLinux) {
        into(layout.buildDirectory.dir("appResources/linux"))
    } else {
        into(layout.buildDirectory.dir("appResources/common"))
    }
}

val generateAppInfo by tasks.registering {
    val outputDir = layout.buildDirectory.dir("generated/appinfo")
    val version = desktopVersion
    // 仅 CI 传入发布版本号的构建参与检查更新，本地构建的默认版本号不可信
    val release = findProperty("releaseVersionName") != null
    inputs.property("version", version)
    inputs.property("release", release)
    outputs.dir(outputDir)
    doLast {
        val dir = outputDir.get().asFile.apply { mkdirs() }
        val sep = System.lineSeparator()
        dir.resolve("app-info.properties").writeText("version=$version${sep}release=$release$sep")
    }
}

sourceSets.main {
    resources.srcDir(generateAppInfo)
}

// 打包与内置运行时所用 JDK，由工具链自动下载，不影响日常编译；AOT 缓存换安装目录后仍有效需要 25
val packagingJavaHome = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(25))
    vendor.set(JvmVendorSpec.ADOPTIUM)
}.map { it.metadata.installationPath.asFile.absolutePath }

// 新版 JDK 不再附带 jmods，ProGuard 要靠它读取 JDK 类层次，单独沿用 21
val proguardJavaHome = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
    vendor.set(JvmVendorSpec.ADOPTIUM)
}.map { it.metadata.installationPath.asFile.absolutePath }

// AOT 缓存逐个核对 jar 的修改时间，统一为 2020-01-01T00:00:00Z，安装后才能还原；取偶数秒兼容 zip 的 2 秒精度
val aotJarTime = 1_577_836_800L

compose.desktop {
    application {
        mainClass = "com.lin0721.linmusic.desktop.MainKt"
        javaHome = packagingJavaHome.get()
        // 中文系统默认 GBK，统一日志输出编码
        jvmArgs("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "--enable-native-access=ALL-UNNAMED")
        // 实测堆不足 200MB，上限只作兜底；按需分配初始堆并定期归还空闲内存，启用字符串去重与类数据共享
        jvmArgs(
            "-Xms16m",
            "-Xmx1g",
            "-XX:MinHeapFreeRatio=15",
            "-XX:MaxHeapFreeRatio=40",
            "-XX:+UseStringDeduplication",
            "-XX:G1PeriodicGCInterval=30000"
        )
        // AOT 缓存按固定地址映射，内存页按需载入且可回收；默认的重定位会把整份缓存变成私有内存
        jvmArgs("-XX:+UnlockDiagnosticVMOptions", "-XX:ArchiveRelocationMode=0", "-Dmelodia.aot.jarTime=$aotJarTime")
        buildTypes.release.aot {
            mode = AotMode.AotPrebuild
        }
        // GC 与 JIT 线程默认按核数开，多核机器上白占线程栈与编译内存
        jvmArgs("-XX:ParallelGCThreads=4", "-XX:ConcGCThreads=1", "-XX:CICompilerCount=4")
        // glibc 不主动归还已释放的原生内存，每 3 分钟归还一次
        if (isLinux) jvmArgs("-XX:TrimNativeHeapInterval=180000")
        // 主窗口销毁后需反射清理 AWT 残留的焦点窗口引用
        jvmArgs("--add-opens=java.desktop/java.awt=ALL-UNNAMED")
        // 启动时反射设置 X11 WM_CLASS；Windows 版 JDK 无此包
        if (isLinux) jvmArgs("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")
        if (isMacOs) jvmArgs("-Dapple.awt.application.appearance=system", "-Dapple.laf.useScreenMenuBar=true")
        // 发布版打包时用 ProGuard 裁掉未使用的类（图标库等体积大头）
        buildTypes.release.proguard {
            configurationFiles.from(project.file("proguard-rules.pro"))
            obfuscate.set(false)
            optimize.set(false)
        }
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "Melodia"
            packageVersion = desktopPackageVersion
            vendor = "Melodia"
            description = "Melodia 音乐播放器"
            appResourcesRootDir.set(layout.buildDirectory.dir("appResources"))
            // jdeps 建议列表 + TLS 椭圆曲线套件所需的 jdk.crypto.ec（jdeps 无法静态分析出）
            // jdk.management 用于后台运行时调整堆空闲比例
            // jdk.accessibility：用户目录 .accessibility.properties 启用 Access Bridge 时 AWT 初始化需要加载它
            modules("java.instrument", "java.naming", "java.prefs", "java.sql", "jdk.unsupported", "jdk.crypto.ec", "jdk.management", "jdk.accessibility")
            // dbus-java 的 SASL 认证取 uid 需要 com.sun.security.auth.module.UnixSystem
            if (isLinux) modules("jdk.security.auth")
            windows {
                iconFile.set(layout.projectDirectory.file("icons/melodia.ico"))
                // 固定值，覆盖安装时据此识别为同一应用并升级
                upgradeUuid = "6f0b8a52-3c1e-4d7a-9b25-8e4c2f1d7a93"
                perUserInstall = true
                menu = true
                menuGroup = "Melodia"
                shortcut = true
                // 目录与安装范围由 setup.exe 选择
                dirChooser = false
            }
            macOS {
                bundleID = "com.lin0721.linmusic.desktop"
                minimumSystemVersion = "12.0"
                iconFile.set(layout.buildDirectory.file("macos/Melodia.icns"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSMicrophoneUsageDescription</key>
                        <string>用于识别麦克风听到的音乐。</string>
                    """.trimIndent()
                }
            }
            linux {
                packageName = "melodia"
                iconFile.set(layout.projectDirectory.file("icons/melodia-256.png"))
                shortcut = true
                menuGroup = "AudioVideo;Audio;Music;Player;"
                appCategory = "sound"
                debMaintainer = "guitaoluo97@gmail.com"
            }
        }
    }
}

// Compose 1.10.3 内置的 AbstractJLinkTask 仅支持旧版 --compress 2 且属性为 internal，
// 这里直接调用打包 JDK 的 jlink，用 --compress=zip-0 消除运行时类加载解压开销，并尝试生成 CDS 归档、清理无用可执行文件与 lib/jvm.lib
abstract class CompressedRuntimeImageTask @Inject constructor(
    private val execOps: ExecOperations
) : DefaultTask() {
    @get:Input
    abstract val javaHome: Property<String>

    @get:Input
    abstract val modules: ListProperty<String>

    @get:OutputDirectory
    abstract val destinationDir: DirectoryProperty

    @TaskAction
    fun create() {
        val outDir = destinationDir.get().asFile
        outDir.deleteRecursively()
        outDir.parentFile?.mkdirs()

        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val jlinkName = if (isWindows) "jlink.exe" else "jlink"
        val jlink = File(javaHome.get(), "bin/$jlinkName")
        if (!jlink.isFile) {
            throw GradleException("未找到 jlink：${jlink.absolutePath}")
        }

        val args = mutableListOf(jlink.absolutePath)
        modules.get().forEach { module ->
            args += listOf("--add-modules", module)
        }
        args += listOf(
            "--strip-debug",
            "--no-header-files",
            "--no-man-pages",
            "--compress=zip-0",
            "--output",
            outDir.absolutePath,
        )

        val log = ByteArrayOutputStream()
        val result = execOps.exec {
            commandLine(args)
            standardOutput = log
            errorOutput = log
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) {
            throw GradleException("jlink 执行失败（退出码 ${result.exitValue}）：\n$log")
        }

        // 若运行时未自带基础 CDS 归档，尝试生成一次以加速冷启动类加载；失败仅告警不中断构建
        val hasCdsArchive = File(outDir, "lib/server/classes.jsa").isFile ||
            File(outDir, "bin/server/classes.jsa").isFile
        val javaBin = File(outDir, if (isWindows) "bin/java.exe" else "bin/java")
        if (!hasCdsArchive && javaBin.isFile) {
            val dumpLog = ByteArrayOutputStream()
            val dumpResult = execOps.exec {
                commandLine(javaBin.absolutePath, "-Xshare:dump")
                standardOutput = dumpLog
                errorOutput = dumpLog
                isIgnoreExitValue = true
            }
            if (dumpResult.exitValue != 0) {
                logger.warn("生成 CDS 归档失败（退出码 ${dumpResult.exitValue}），已跳过：\n$dumpLog")
            }
        }

        // 清理冗余的命令行可执行文件；java 留给训练运行拉起子进程生成 AOT 缓存
        val binDir = File(outDir, "bin")
        if (binDir.isDirectory) {
            binDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val isExec = if (isWindows) {
                    file.extension.equals("exe", ignoreCase = true)
                } else {
                    !file.name.contains('.')
                }
                if (isExec && file.nameWithoutExtension != "java") file.delete()
            }
        }

        // 仅 C 链接期使用，运行期无用
        File(outDir, "lib/jvm.lib").delete()
    }
}

val createCompressedRuntimeImage by tasks.registering(CompressedRuntimeImageTask::class) {
    dependsOn("checkRuntime")
    javaHome.set(packagingJavaHome)
    modules.set(provider { compose.desktop.application.nativeDistributions.modules.distinct() })
    destinationDir.set(layout.buildDirectory.dir("compose/tmp/compressed-runtime"))
}

// 在独立 JVM 中链接 ProGuard 产出的全部类，字节码校验不过时中断打包
abstract class VerifyReleaseJarsTask @Inject constructor(
    private val execOps: ExecOperations
) : DefaultTask() {
    @get:Input
    abstract val javaHome: Property<String>

    @get:InputFile
    abstract val verifierSource: RegularFileProperty

    @get:InputDirectory
    abstract val jarsDir: DirectoryProperty

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun verify() {
        val jars = jarsDir.get().asFile.listFiles { f -> f.isFile && f.extension == "jar" }.orEmpty().sortedBy { it.name }
        if (jars.isEmpty()) {
            throw GradleException("未找到待校验的发布版 JAR：${jarsDir.get().asFile.absolutePath}")
        }
        val isWindows = System.getProperty("os.name").startsWith("Windows")
        val java = File(javaHome.get(), if (isWindows) "bin/java.exe" else "bin/java")
        if (!java.isFile) {
            throw GradleException("未找到 java：${java.absolutePath}")
        }

        val log = ByteArrayOutputStream()
        val result = execOps.exec {
            commandLine(listOf(java.absolutePath, verifierSource.get().asFile.absolutePath) + jars.map { it.absolutePath })
            standardOutput = log
            errorOutput = log
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) {
            throw GradleException("发布版 JAR 字节码校验未通过（退出码 ${result.exitValue}）：\n$log")
        }
        reportFile.get().asFile.apply { parentFile?.mkdirs() }.writeText(log.toString())
        logger.lifecycle(log.toString().trim())
    }
}

val verifyReleaseJars by tasks.registering(VerifyReleaseJarsTask::class) {
    dependsOn("proguardReleaseJars")
    javaHome.set(packagingJavaHome)
    verifierSource.set(layout.projectDirectory.file("tools/ReleaseJarVerifier.java"))
    jarsDir.set(layout.buildDirectory.dir("compose/tmp/main-release/proguard"))
    reportFile.set(layout.buildDirectory.file("compose/tmp/verify-release-jars/report.txt"))
}

// 以严格模式启动一次正式启动器，AOT 缓存不可用时中断打包
val verifyReleaseAotCache by tasks.registering(Exec::class) {
    dependsOn("createReleaseAotArchive")
    val launcher = layout.buildDirectory.file(
        "compose/binaries/main-release/app/" + when {
            isMacOs -> "Melodia.app/Contents/MacOS/Melodia"
            isWindows -> "Melodia/Melodia.exe"
            else -> "Melodia/bin/Melodia"
        }
    )
    environment("JAVA_TOOL_OPTIONS", "-XX:AOTMode=on")
    commandLine(launcher.get().asFile.absolutePath, "--aot-probe")
}

// 运行与所有打包任务都先同步原生库，避免产物沿用旧版本
afterEvaluate {
    tasks.matching { it.name == "createReleaseDistributable" }.configureEach { dependsOn(verifyReleaseAotCache) }
    tasks.withType<AbstractJPackageTask>().matching { it.name == "createReleaseDistributableImpl" }.configureEach {
        doLast {
            if (isLinux) collapseLauncherClasspath(destinationDir.get().asFile.resolve("Melodia/lib/app"))
            destinationDir.get().asFile.walkTopDown().filter { it.extension == "jar" }.forEach { jar ->
                if (!jar.setLastModified(aotJarTime * 1_000)) throw GradleException("无法设置修改时间：${jar.absolutePath}")
            }
        }
    }
    // 由 createCompressedRuntimeImage 接管 jlink，避免默认任务重复生成未深度压缩的运行时
    tasks.matching { it.name == "createRuntimeImage" || it.name == "createReleaseRuntimeImage" }.configureEach { enabled = false }

    tasks.matching { task ->
        task.name == "run" || task.name == "prepareAppResources" ||
            task.name.startsWith("createDistributable") || task.name.startsWith("createReleaseDistributable") ||
            (task.name.startsWith("package") && task.name != "packageReleaseZip")
    }.configureEach { dependsOn(prepareNativeResources) }
    tasks.withType<AbstractJPackageTask>().matching { it.name.contains("Release") }.configureEach {
        dependsOn(verifyReleaseJars)
    }
    tasks.withType<AbstractJPackageTask>().configureEach {
        dependsOn(createCompressedRuntimeImage)
        runtimeImage.set(createCompressedRuntimeImage.flatMap { it.destinationDir })
        if (isWindows && targetFormat == TargetFormat.Msi) {
            dependsOn(buildUninstaller)
            val customWxs = layout.projectDirectory.file("packaging/windows/main.wxs")
            val uninstallerExe = layout.projectDirectory.file("native/uninstall.exe")
            val uninstallerIco = layout.projectDirectory.file("icons/uninstall.ico")
            // 覆盖 jpackage 同名资源，英文系统下也用 936 代码页
            val englishStrings = layout.projectDirectory.file("packaging/windows/MsiInstallerStrings_en.wxl")
            val targetDir = layout.buildDirectory.dir("compose/tmp/msi-resources").get()
            val customProvider = project.provider {
                // 缺任何一项都会打出不带卸载程序的 MSI，直接失败
                val missing = listOf(customWxs, uninstallerExe, uninstallerIco, englishStrings).map { it.asFile }.filterNot { it.isFile }
                if (missing.isNotEmpty()) {
                    throw GradleException("打包 MSI 缺少文件：${missing.joinToString { it.absolutePath }}")
                }
                val dir = targetDir.asFile
                dir.mkdirs()
                val content = customWxs.asFile.readText()
                    .replace("@MELODIA_UNINSTALL_EXE@", uninstallerExe.asFile.absolutePath)
                    .replace("@MELODIA_UNINSTALL_ICO@", uninstallerIco.asFile.absolutePath)
                    .replace("@MELODIA_DISPLAY_VERSION@", desktopVersion)
                File(dir, "main.wxs").writeText(content)
                englishStrings.asFile.copyTo(File(dir, englishStrings.asFile.name), overwrite = true)
                targetDir
            }
            // Compose 1.13 起打安装包时不再传 --resource-dir，改为显式追加
            freeArgs.addAll(customProvider.map { listOf("--resource-dir", it.asFile.absolutePath) })
        }
        if (isLinux && targetFormat == TargetFormat.Deb) {
            // jpackage 参数文件不加引号，值里不能有空格
            freeArgs.addAll(
                "--linux-package-deps",
                "libmpv2,libpulse0,libx11-6,libxext6,fonts-noto-cjk,xdg-utils"
            )
            // 覆盖 jpackage 默认桌面文件，启动时限制 glibc 内存池数量并补充 StartupWMClass
            val desktopTemplate = layout.projectDirectory.file("packaging/linux/Melodia.desktop")
            // JDK 25 的 jpackage 打 deb 时忽略 --icon，需以同名资源覆盖默认图标
            val desktopIcon = layout.projectDirectory.file("icons/melodia-256.png")
            val targetDir = layout.buildDirectory.dir("compose/tmp/deb-resources").get()
            val customProvider = project.provider {
                val missing = listOf(desktopTemplate, desktopIcon).map { it.asFile }.filterNot { it.isFile }
                if (missing.isNotEmpty()) {
                    throw GradleException("打包 deb 缺少文件：${missing.joinToString { it.absolutePath }}")
                }
                val dir = targetDir.asFile
                dir.mkdirs()
                desktopTemplate.asFile.copyTo(File(dir, "Melodia.desktop"), overwrite = true)
                desktopIcon.asFile.copyTo(File(dir, "Melodia.png"), overwrite = true)
                targetDir
            }
            // Compose 1.13 起打安装包时不再传 --resource-dir，改为显式追加
            freeArgs.addAll(customProvider.map { listOf("--resource-dir", it.asFile.absolutePath) })
        }
    }
    // ProGuard 改写类文件却保留签名清单会导致摘要校验失败，同时剔除纯元数据占位 JAR、非当前平台原生库与冷门 ICU 数据
    tasks.withType<AbstractProguardTask>().matching { it.name == "proguardReleaseJars" }.configureEach {
        javaHome.set(proguardJavaHome)
        val proguardOutDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
        val inputJars = inputFiles.plus(files(mainJar))
        val projectBuildDirs = rootProject.allprojects.map { it.layout.buildDirectory }
        doLast {
            // ProGuard 重算 Kotlin 2.4 产出的 StackMapTable 有误导致启动 VerifyError（#364）；本仓库模块的类本就全量 keep，直接换回编译产物
            val buildDirs = projectBuildDirs.map { it.get().asFile }
            val projectJars = inputJars.files.filter { jar -> buildDirs.any { jar.startsWith(it) } }
            restoreUnprocessedJars(projectJars, proguardOutDir.get().asFile)
            val target = resolveNativeTarget()
            proguardOutDir.get().asFile.listFiles { f -> f.extension == "jar" }.orEmpty().forEach { jar ->
                if (isEmptyStubJar(jar)) {
                    jar.delete()
                } else {
                    processReleaseJar(jar, target)
                }
            }
        }
    }
    // gradle run 视为调试环境
    tasks.named<JavaExec>("run") {
        jvmArgs("-Dmelodia.debug=true")
        // -PperfProbe 时由 Skiko 每 2 秒向 stdout 输出实际渲染帧率与长帧
        if (providers.gradleProperty("perfProbe").isPresent) {
            jvmArgs("-Dskiko.fps.enabled=true", "-Dskiko.fps.periodSeconds=2", "-Dskiko.fps.longFrames.show=true")
        }
    }
}

// 免安装版：把发布版程序目录打成 zip
val packageReleaseZip by tasks.registering(Zip::class) {
    onlyIf { isWindows }
    dependsOn("createReleaseDistributable", buildUninstaller)
    from(layout.buildDirectory.dir("compose/binaries/main-release/app"))
    // 卸载程序只放进免安装包；MSI 复用同一应用目录，由 main.wxs 单独安装
    from(buildUninstaller.flatMap { it.outputBinary }) {
        into("Melodia")
    }
    // 保留真实修改时间
    isPreserveFileTimestamps = true
    archiveFileName.set("Melodia-v$desktopVersion-windows-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main-release/zip"))
}

// 安装程序：jpackage 的按用户 MSI 改成双用途包后内嵌进 setup.exe，MSI 本身不单独发布
val patchedMsi = layout.buildDirectory.file("installer-setup/Melodia.msi")

val patchMsiDualScope by tasks.registering(Exec::class) {
    onlyIf { isWindows }
    dependsOn("packageReleaseMsi", buildMsiPatch)
    val sourceMsi = layout.buildDirectory.file("compose/binaries/main-release/msi/Melodia-$desktopPackageVersion.msi")
    val patcher = layout.buildDirectory.file("installer-tools/msipatch.exe")
    inputs.file(sourceMsi)
    inputs.file(patcher)
    outputs.file(patchedMsi)
    doFirst {
        patchedMsi.get().asFile.parentFile.mkdirs()
        commandLine(patcher.get().asFile.absolutePath, sourceMsi.get().asFile.absolutePath, patchedMsi.get().asFile.absolutePath)
    }
}

val packageReleaseSetup by tasks.registering(CmakeBinaryTask::class) {
    onlyIf { isWindows }
    dependsOn(patchMsiDualScope)
    sourceDir.set(installerSourceDir)
    cmakeBuildDir.set(layout.buildDirectory.dir("installer-setup/cmake"))
    buildTarget.set("setup")
    binaryName.set("setup.exe")
    required.set(true)
    cmakeArgs.set(
        listOf(
            "-DMELODIA_SETUP_MSI=${patchedMsi.get().asFile.absolutePath}",
            "-DMELODIA_VERSION=$desktopPackageVersion",
            "-DMELODIA_DISPLAY_VERSION=$desktopVersion",
        )
    )
    extraInputs.from(patchedMsi, rootProject.file("LICENSE"))
    outputBinary.set(layout.buildDirectory.file("compose/binaries/main-release/setup/Melodia-v$desktopVersion-windows-x64-setup.exe"))
}

private val jarSignatureEntry = Regex("""META-INF/[^/]+\.(SF|RSA|DSA|EC)""", RegexOption.IGNORE_CASE)
private val jarStubMetadataEntry = Regex(
    """META-INF/(MANIFEST\.MF|[^/]+\.kotlin_module|proguard/.+|(?:.+/)?LICENSE(?:\.[^/]+)?)""",
    RegexOption.IGNORE_CASE
)

// Compose Multiplatform 过渡期重定向包（如 runtime-desktop-1.10.3、lifecycle-runtime-compose-desktop-2.9.6）
// 仅含 MANIFEST 与 kotlin_module，无实际字节码；清理后可减少启动时类路径扫描与 Melodia.cfg 冗余条目
fun isEmptyStubJar(jar: File): Boolean {
    val name = jar.name
    if (name == "desktopApp.jar" ||
        name.startsWith("shared-") ||
        name.startsWith("plugin-api-") ||
        name.startsWith("skiko-awt-runtime-")
    ) {
        return false
    }
    return ZipFile(jar).use { zip ->
        zip.entries().asSequence()
            .filterNot { it.isDirectory }
            .all { entry ->
                jarStubMetadataEntry.matches(entry.name) || jarSignatureEntry.matches(entry.name)
            }
    }
}
private val jnaPlatformDirPrefixes = listOf(
    "aix-", "sunos-", "linux-", "darwin-", "freebsd-", "openbsd-", "dragonflybsd-", "netbsd-", "kfreebsd-", "win32-"
)
private val icuDataPrefix = "org/graalvm/shadowed/com/ibm/icu/impl/data/icudata/"
private val icuKeepLocaleDirs = setOf("lang", "zone", "curr", "unit", "region", "coll", "rbnf")
private val icuDroppedBrkitrDicts = setOf("khmerdict.dict", "burmesedict.dict", "laodict.dict", "thaidict.dict")
private val icuKeepCnvPrefixes = listOf(
    "utf", "gb", "big5", "euc", "iso-8859-", "windows-125", "shift_jis", "icu-internal-", "ibm-936", "ibm-1386"
)
private val icuLocaleResRegex = Regex("""^[a-z]{2,3}(?:_[A-Za-z0-9]+)*\.res$""")

fun isKeepIcuLocaleRes(fileName: String): Boolean =
    fileName == "root.res" ||
        fileName == "pool.res" ||
        fileName == "res_index.res" ||
        fileName == "en.res" ||
        fileName.startsWith("en_") ||
        fileName == "zh.res" ||
        fileName.startsWith("zh_")

data class NativeTarget(
    val jnaDir: String,
    val sqliteDir: String,
)

fun resolveNativeTarget(): NativeTarget {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val arch = System.getProperty("os.arch").orEmpty().lowercase()
    return when {
        os.startsWith("windows") && (arch == "amd64" || arch == "x86_64") ->
            NativeTarget(jnaDir = "win32-x86-64", sqliteDir = "windows_x64")
        os.startsWith("linux") && (arch == "amd64" || arch == "x86_64") ->
            NativeTarget(jnaDir = "linux-x86-64", sqliteDir = "linux_x64")
        os.startsWith("linux") && (arch == "aarch64" || arch == "arm64") ->
            NativeTarget(jnaDir = "linux-aarch64", sqliteDir = "linux_arm64")
        os.startsWith("mac") && (arch == "aarch64" || arch == "arm64") ->
            NativeTarget(jnaDir = "darwin-aarch64", sqliteDir = "osx_arm64")
        os.startsWith("mac") && (arch == "amd64" || arch == "x86_64") ->
            NativeTarget(jnaDir = "darwin-x86-64", sqliteDir = "osx_x64")
        else ->
            throw GradleException("不支持的原生库打包目标：$os / $arch")
    }
}

fun shouldDropSqliteEntry(entryName: String, sqliteDir: String): Boolean =
    entryName.startsWith("natives/") &&
        entryName != "natives/" &&
        !entryName.startsWith("natives/$sqliteDir/")

fun shouldDropJnaEntry(entryName: String, jnaDir: String): Boolean {
    if (!entryName.startsWith("com/sun/jna/")) return false
    val subPath = entryName.removePrefix("com/sun/jna/")
    val slashIndex = subPath.indexOf('/')
    if (slashIndex < 0) return false
    val dir = subPath.substring(0, slashIndex)
    return dir != jnaDir && jnaPlatformDirPrefixes.any { dir.startsWith(it) }
}

fun shouldDropIcuEntry(entryName: String): Boolean {
    if (!entryName.startsWith(icuDataPrefix)) return false
    val rel = entryName.removePrefix(icuDataPrefix)
    if (rel.isEmpty() || rel.endsWith("/")) return false

    val slashIndex = rel.indexOf('/')
    if (slashIndex < 0) {
        return when {
            rel.endsWith(".cnv") -> icuKeepCnvPrefixes.none { rel.startsWith(it) }
            rel.endsWith(".res") -> icuLocaleResRegex.matches(rel) && !isKeepIcuLocaleRes(rel)
            else -> false
        }
    }

    val subDir = rel.substring(0, slashIndex)
    val fileName = rel.substring(slashIndex + 1)
    return when {
        subDir in icuKeepLocaleDirs -> fileName.endsWith(".res") && !isKeepIcuLocaleRes(fileName)
        subDir == "brkitr" -> fileName in icuDroppedBrkitrDicts || (fileName.endsWith(".res") && !isKeepIcuLocaleRes(fileName))
        else -> false
    }
}

// ProGuard 输出名为原名或“原名-哈希”，按此找回对应文件后用编译产物覆盖
fun restoreUnprocessedJars(sourceJars: Collection<File>, proguardOutDir: File) {
    if (sourceJars.isEmpty()) {
        throw GradleException("ProGuard 输入中未找到本仓库模块的 JAR")
    }
    val outputs = proguardOutDir.listFiles { f -> f.isFile && f.extension == "jar" }.orEmpty()
    sourceJars.forEach { source ->
        val pattern = Regex("""${Regex.escape(source.nameWithoutExtension)}(-[0-9a-f]+)?\.jar""")
        val matched = outputs.filter { pattern.matches(it.name) }
        if (matched.size != 1) {
            throw GradleException("无法在 ProGuard 输出中唯一定位 ${source.name}：${matched.map { it.name }}")
        }
        source.copyTo(matched.single(), overwrite = true)
    }
}

// 剔除残留签名文件（无签名时 JarVerifier 不再校验逐条摘要），并按当前平台精简目标 JAR 数据
fun processReleaseJar(jar: File, target: NativeTarget = resolveNativeTarget()) {
    val jarName = jar.name
    val isSqlite = jarName.startsWith("sqlite-bundled-jvm-")
    val isJna = jarName.startsWith("jna-") && !jarName.startsWith("jna-platform-")
    val isIcu = jarName.startsWith("icu4j-")

    fun shouldDrop(entryName: String): Boolean =
        jarSignatureEntry.matches(entryName) ||
            (isSqlite && shouldDropSqliteEntry(entryName, target.sqliteDir)) ||
            (isJna && shouldDropJnaEntry(entryName, target.jnaDir)) ||
            (isIcu && shouldDropIcuEntry(entryName))

    val needsRewrite = ZipFile(jar).use { zip -> zip.entries().asSequence().any { shouldDrop(it.name) } }
    if (!needsRewrite) return

    val temp = File(jar.parentFile, "${jar.name}.processed")
    ZipFile(jar).use { zip ->
        ZipOutputStream(temp.outputStream().buffered()).use { out ->
            zip.entries().asSequence().filterNot { shouldDrop(it.name) }.forEach { entry ->
                out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                if (!entry.isDirectory) zip.getInputStream(entry).use { it.copyTo(out) }
                out.closeEntry()
            }
        }
    }
    if (!jar.delete() || !temp.renameTo(jar)) {
        throw GradleException("处理 release jar 失败：${jar.absolutePath}")
    }
}

// Linux 启动器经管道传递启动参数且只读一次，超过 4 KB 可能读不全而崩溃（JDK-8380085），类路径收进清单 jar 以缩短参数
fun collapseLauncherClasspath(appDir: File) {
    val cfg = File(appDir, "Melodia.cfg")
    if (!cfg.isFile) throw GradleException("未找到启动配置：${cfg.absolutePath}")
    val key = "app.classpath="
    val (classpath, others) = cfg.readLines().partition { it.startsWith(key) }
    val jars = classpath.map { it.removePrefix("$key\$APPDIR/") }
    val missing = jars.filterNot { File(appDir, it).isFile }
    if (jars.isEmpty() || missing.isNotEmpty()) {
        throw GradleException("启动配置的类路径无法识别：${missing.ifEmpty { listOf(cfg.absolutePath) }}")
    }

    val manifest = Manifest().apply {
        mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
        mainAttributes[Attributes.Name.CLASS_PATH] = jars.joinToString(" ")
    }
    JarOutputStream(File(appDir, "classpath.jar").outputStream(), manifest).close()
    cfg.writeText(
        others.joinToString("\n", postfix = "\n") {
            if (it == "[Application]") "$it\n$key\$APPDIR/classpath.jar" else it
        }
    )

    // 展开安装路径与指针开销后约翻倍，留足余量
    if (cfg.length() > 2048) throw GradleException("Linux 启动参数过长（${cfg.length()} 字节），启动时可能崩溃")
}
