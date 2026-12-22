plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.docufusion"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.docufusion"
        minSdk = 24   // Android 7.0 o superior
        targetSdk = 35
        // Cada compilación en GitHub sube el número de versión, como piden los instaladores al actualizar
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = 100 + build
        versionName = "1.0.$build"
    }

    // Llave de depuración fija: así cada APK nuevo se instala encima del anterior sin desinstalar.
    signingConfigs {
        getByName("debug") {
            storeFile = file("docufusion-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            // Todas las firmas (v1, v2 y v3): algunos instaladores de fabricantes rechazan APK sin la v1
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        // El APK que se publica: versión final (no de depuración), firmada con la misma llave
        // para que se instale encima de las anteriores. Sin reducir código: POI y PdfBox usan reflexión.
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        // java.time y otras APIs modernas también en Android 7
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Cada clase en su propio proceso: las pruebas de pantalla no comparten bien el hilo principal
        unitTests.all { it.setForkEvery(1); it.maxHeapSize = "2g" }
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/module-info.class", "module-info.class")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // PDF: unir, organizar, marcas de agua, contraseñas… (Apache 2.0)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Escáner de documentos de Google (recorte y mejora automáticos) y lectura de texto sin conexión
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Formatos antiguos .doc, .xls y .ppt: se convierten al abrirlos (Apache 2.0).
    // 3.17 es la última versión que funciona desde Android 7 (las nuevas usan MethodHandle, de Android 8).
    implementation("org.apache.poi:poi:3.17")
    implementation("org.apache.poi:poi-scratchpad:3.17")

    debugImplementation("androidx.compose.ui:ui-tooling")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")
    testImplementation("junit:junit:4.13.2")
    // Para probar el motor PDF (PdfBox-Android necesita el AssetManager de Android)
    testImplementation("org.robolectric:robolectric:4.14.1")
}

// Mensajes completos de las pruebas en el registro de CI
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
