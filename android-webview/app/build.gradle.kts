import java.util.Properties

// Kontrak versi dari GitHub Actions (docs/RANCANGAN.md §9.1):
// workflow push tag meneruskan -PAPP_VERSION_NAME / -PAPP_VERSION_CODE dari tag
// git (v1.2.3 -> "1.2.3" / 1020399). Tanpa property itu (compile CI biasa),
// dipakai nilai aman di bawah.
val appVersionName: String =
    (project.findProperty("APP_VERSION_NAME") as String?) ?: "0.0.0-dev"
val appVersionCode: Int =
    ((project.findProperty("APP_VERSION_CODE") as String?) ?: "1").toInt()

// Signing rilis dibaca dari environment yang diisi GitHub Actions dari secrets.
// Tanpa env tersebut signingConfig dibiarkan null (build debug tetap jalan;
// build release di CI selalu punya env ini — workflow gagal lebih awal bila kosong).
// Nama variabel lokal sengaja berbeda dari properti SigningConfig
// (keyAlias/keyPassword): di dalam blok signingConfigs, nama properti
// receiver akan menimpa variabel luar dengan nama yang sama (self-assignment).
val envKeystoreFile = System.getenv("ANDROID_KEYSTORE_FILE")
val envKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val envKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val envKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val releaseSigningAvailable =
    !envKeystoreFile.isNullOrBlank() && !envKeystorePassword.isNullOrBlank() &&
        !envKeyAlias.isNullOrBlank() && !envKeyPassword.isNullOrBlank()

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "my.id.gbuilder.outline"
    compileSdk = 35

    defaultConfig {
        // TODO(rilis pertama): applicationId bersifat PERMANEN di Play Store.
        // Nilai ini mengikuti domain pengembang (gbuilder.my.id); pastikan
        // disetujui sebelum tag rilis v1.0.0 pertama.
        applicationId = "my.id.gbuilder.outline"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigningAvailable) {
            create("release") {
                storeFile = file(envKeystoreFile!!)
                storePassword = envKeystorePassword
                keyAlias = envKeyAlias
                keyPassword = envKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningAvailable) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8/minify sengaja belum diaktifkan: WebView wrapper tipis,
            // aktifkan setelah lolos uji perangkat (mapping tidak terpakai
            // bila shrinkResources memotong resource dinamis).
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // Passkey/WebAuthn di dalam WebView (docs/RANCANGAN.md §6.2.3):
    // - webkit 1.14.0: WebSettingsCompat.setWebAuthenticationSupport +
    //   WebViewFeature.WEB_AUTHENTICATION pada isFeatureSupported.
    //   (Di 1.12.1 konstanta itu tidak masuk IntDef kedua metode pengecek —
    //   lint WrongConstant — sehingga pasangan versi ini yang dipakai,
    //   sama seperti contoh resmi "Integrate Credential Manager with WebView".)
    // - credentials(-play-services-auth) menjembatani ke Credential Manager,
    //   sehingga di Android 14+ provider passkey pilihan user (termasuk
    //   Bitwarden) dapat menjawab seremoni WebAuthn dari halaman Outline.
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")

    testImplementation("junit:junit:4.13.2")
}
