import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// release 包用 keystore.properties 里的签名配置；文件不存在时（例如换机没拷回来）退�?debug 签名�?
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseSigning = keystorePropsFile.exists()

// GitHub API token（可选）：优�?local.properties，其次环境变量�?
// 只在构建期注�?BuildConfig，源码里不出现明文；local.properties 已在 .gitignore 中排除，
// 因此推送公开仓库不会带走 token。留空则运行时降级为未认证请求（限额 60 �?小时）�?
val localPropsFile = rootProject.file("local.properties")
val localProps = Properties().apply {
    if (localPropsFile.exists()) {
        localPropsFile.inputStream().use { load(it) }
    }
}
val githubToken: String = (
    localProps.getProperty("GITHUB_TOKEN")
        ?: System.getenv("GITHUB_TOKEN")
        ?: ""
    ).trim()

// 注入的不是明文，而是 Base64 编码后的 token�?
// Kotlin 会把 Java 常量（BuildConfig �?static final String）内联到 dex 的字符串常量池，
// 直接注入明文等于�?token 原样写进 APK，用 strings/dexdump 就能抠出来�?
// Base64 �?APK 里不再出�?ghp_xxx 这种可读串，运行时由 GithubAuth 解码还原�?
val githubTokenEncoded: String = if (githubToken.isEmpty()) {
    ""
} else {
    Base64.getEncoder().encodeToString(githubToken.toByteArray(Charsets.UTF_8))
}

// BuildConfig 字段�?Java 字符串字面量，反斜杠与引号必须转义，否则值里出现这些字符会编译失�?
fun javaStringLiteral(raw: String): String =
    "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""


android {
    namespace = "com.gcomic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gcomic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 159
        versionName = "2.5.25"

        // 更新模块读取 GitHub API 用。值是 Base64 编码�?token（构建期�?local.properties 读取），
        // 不是明文，避�?token 以可读字符串落在 APK 里；空字符串表示未配置，运行时降级为未认证请求�?
        buildConfigField("String", "GITHUB_TOKEN", javaStringLiteral(githubTokenEncoded))
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        // 更新模块要用 BuildConfig.GITHUB_TOKEN（构建期�?local.properties 注入�?
        buildConfig = true
    }
    // 单元测试跑在普�?JVM 上，没有 Android 运行时（不能用真实实�?/ 资源 / 原生方法），
    // isReturnDefaultValues = true �?android.jar 里的方法返回默认值，而不是抛 "not mocked"�?
    // 依赖真实 Android 行为的逻辑请在真机 / 模拟器上验证�?
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Venera 脚本图源�?HTML 解析桥（HtmlDocument / HtmlElement �?querySelector 语义�?
    implementation("org.jsoup:jsoup:1.17.2")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // 单元测试跑在 JVM 上，需要用�?JUnit / 协程测试�?
    testImplementation("junit:junit:4.13.2")
    // JVM 单测里没�?org.json（Android 的实现在 android.jar 里、且只是空壳），这里补真实实现�?
    // 版本�?Android 侧行为保持一致，用常用稳定版�?
    testImplementation("org.json:json:20240303")
}



