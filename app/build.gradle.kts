import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// release ���� keystore.properties ���ǩ�����ã��ļ�������ʱ�����绻��û����������??debug ǩ��??
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseSigning = keystorePropsFile.exists()

// GitHub API token����ѡ������??local.properties����λ�������??
// ֻ�ڹ�����ע??BuildConfig��Դ���ﲻ�������ģ�local.properties ���� .gitignore ���ų���
// ������͹����ֿⲻ����� token�����������ʱ����Ϊδ��֤�����޶� 60 ??Сʱ��??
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

// ע��Ĳ������ģ����� Base64 ������ token??
// Kotlin ��� Java ������BuildConfig ??static final String�������� dex ���ַ��������أ�
// ֱ��ע�����ĵ���??token ԭ��д�� APK���� strings/dexdump ���ܿٳ���??
// Base64 ??APK �ﲻ�ٳ�??ghp_xxx ���ֿɶ���������ʱ�� GithubAuth ���뻹ԭ??
val githubTokenEncoded: String = if (githubToken.isEmpty()) {
    ""
} else {
    Base64.getEncoder().encodeToString(githubToken.toByteArray(Charsets.UTF_8))
}

// BuildConfig �ֶ�??Java �ַ�������������б�������ű���ת�壬����ֵ�������Щ�ַ������ʧ??
fun javaStringLiteral(raw: String): String =
    "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""


android {
    namespace = "com.gcomic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gcomic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 167
        versionName = "2.5.32"

        // ����ģ���ȡ GitHub API �á�ֵ�� Base64 ����??token��������??local.properties ��ȡ����
        // �������ģ���??token �Կɶ��ַ������� APK ����ַ�����ʾδ���ã�����ʱ����Ϊδ��֤����??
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
        // ����ģ��Ҫ�� BuildConfig.GITHUB_TOKEN��������??local.properties ע��??
        buildConfig = true
    }
    // ��Ԫ����������??JVM �ϣ�û�� Android ����ʱ����������ʵʵ??/ ��Դ / ԭ����������
    // isReturnDefaultValues = true ??android.jar ��ķ�������Ĭ��ֵ���������� "not mocked"??
    // ������ʵ Android ��Ϊ���߼�������� / ģ��������֤??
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
    // Venera �ű�ͼԴ??HTML �����ţ�HtmlDocument / HtmlElement ??querySelector ����??
    implementation("org.jsoup:jsoup:1.17.2")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // ��Ԫ�������� JVM �ϣ���Ҫ��??JUnit / Э�̲���??
    testImplementation("junit:junit:4.13.2")
    // JVM ������û??org.json��Android ��ʵ���� android.jar ���ֻ�ǿտǣ������ﲹ��ʵʵ��??
    // �汾??Android ����Ϊ����һ�£��ó����ȶ���??
    testImplementation("org.json:json:20240303")
}



