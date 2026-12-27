import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
}

// Signature permanente : lue depuis keystore.properties (non versionné) ou
// depuis des variables d'environnement (secrets GitHub Actions). Jamais en clair dans le dépôt.
val signingProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    signingProps.getProperty(key) ?: System.getenv(env)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "ZAPTV_KEYSTORE_PATH")
val hasReleaseSigning = releaseStoreFile != null && file(releaseStoreFile).exists()

android {
    namespace = "ma.laplateforme.benditv"
    compileSdk = 36

    defaultConfig {
        applicationId = "ma.laplateforme.benditv"
        // Android 6.0 : toutes les Mi Box internationales (Android TV) sont en 6.0 ou plus,
        // et Android Keystore AES/GCM (protection des identifiants) exige l'API 23.
        minSdk = 23
        // Google Play : les nouvelles applis pour téléphone doivent viser Android 16 (API 36) depuis le 31/08/2026.
        targetSdk = 36
        // Le test de mise à jour sur émulateur compile deux numéros de version successifs.
        versionCode = (project.findProperty("benditvVersionCode") as String?)?.toIntOrNull() ?: 18
        versionName = "4.0.1"
        // Lecteur VLC de secours : seules les architectures ARM des box et téléphones (APK plus léger).
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            // Captures sur émulateur Android TV (x86) uniquement ; jamais pour un APK publié.
            if (project.hasProperty("abiX86")) abiFilters += "x86"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Paquet de test distinct de l'APK de test 2.0.0 (ma.laplateforme.benditv.test).
        testApplicationId = "ma.laplateforme.benditv.upgradetest"
    }

    // Deux variantes d'un même code source (validé par Adil le 27/12/2026) :
    // - play   : version Google Play, identifiant et signature actuels (les appareils en 3.x se mettent à jour
    //            sans perte de données) ; aucune licence, aucun prix, aucune mise à jour hors Play, aucun revendeur.
    // - direct : version privée distribuée hors Play, identifiant distinct (pas de conflit de mise à jour avec Play),
    //            licences, essai, circuit revendeur et mise à jour par l'installateur Android.
    // Les trois modes d'interface sont dans les deux variantes.
    flavorDimensions += "canal"
    productFlavors {
        create("play") {
            dimension = "canal"
            applicationId = "ma.laplateforme.benditv"
            testApplicationId = "ma.laplateforme.benditv.upgradetest"
            buildConfigField("boolean", "DIRECT", "false")
            buildConfigField("String", "CANAL", "\"play\"")
        }
        create("direct") {
            dimension = "canal"
            applicationId = "ma.laplateforme.tvplayerone"
            testApplicationId = "ma.laplateforme.tvplayerone.upgradetest"
            buildConfigField("boolean", "DIRECT", "true")
            buildConfigField("String", "CANAL", "\"direct\"")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = signingValue("storePassword", "ZAPTV_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "ZAPTV_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "ZAPTV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
        }
        getByName("release") {
            isMinifyEnabled = false
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    // Test de mise à jour : les tests instrumentés visent l'APK release (identifiant définitif).
    testBuildType = if (project.hasProperty("upgradeTest")) "release" else "debug"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = false
        buildConfig = true
    }
    lint {
        // L'APK de test doit toujours sortir ; les avertissements restent consultables dans le rapport.
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        jniLibs { pickFirsts += listOf("**/libc++_shared.so") }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.recyclerview)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.extractor)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.coil)
    implementation(libs.libvlc)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
}
