import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Signature release : lue depuis keystore.properties (jamais versionné).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Version : ./gradlew assembleRelease -PmedificheVersion=1.0.1 (sinon celle de gradle.properties)
val appVersion = (findProperty("medificheVersion") as String?) ?: "1.0.0"
val appVersionCode = appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }

android {
    namespace = "app.medifiche"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.medifiche"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        minSdk = 28
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        val updateRepo = (findProperty("medificheUpdateRepo") as String?).orEmpty()
        // Téléphones et tablettes ARM (tous les appareils Android vendus) : les autres variantes ne feraient qu'alourdir l'APK
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            // R8 : retire le code et les icônes inutilisés (APK bien plus léger)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // PDFBox embarque les polices chinoises, japonaises et coréennes : 6 Mo inutiles pour des comptes rendus français
        ignoreAssetsPatterns += listOf("Adobe-*", "UniCNS*", "UniGB*", "UniJIS*", "UniKS*", "GB*", "83pv*", "90*", "B5*", "ETen*", "ETHK*", "HK*", "KSC*", "CNS*", "*RKSJ*", "EUC-*", "78*", "Ext-*", "Hankaku", "Hiragana", "Katakana", "Hojo*", "Add-*", "NWP-*", "WP-Symbol", "Roman", "V", "H")
    }

    packaging {
        resources {
            excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
                // Tables de chiffrement post-quantique de BouncyCastle : PDFBox ne s'en sert pas (5 Mo)
                "org/bouncycastle/pqc/**")
        }
        // Bibliothèques natives compressées : 6 Mo de moins à télécharger à chaque mise à jour
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("junit:junit:4.13.2")
    coreLibraryDesugaring(libs.android.desugar)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.work.runtime)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.pdfbox)
    implementation(libs.tesseract)
    implementation(libs.health.connect)
}
