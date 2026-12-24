plugins {
    id("com.android.application")
}

android {
    namespace = "app.explorador"
    compileSdk = 36

    defaultConfig {
        // Identificador propio del prototipo: convive con la app definitiva y no la sustituye.
        applicationId = "app.explorador.prototipo"
        minSdk = 34
        targetSdk = 36
        versionCode = 5
        versionName = "0.4.0-operaciones"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Clave de depuración compartida: permite actualizar el prototipo sin desinstalarlo.
        // NO sirve para publicar; la app definitiva usará una clave privada fuera del repositorio.
        getByName("debug") {
            storeFile = file("prototipo-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":mega"))

    // Solo para pruebas: nada de esto se incluye en el APK.
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
