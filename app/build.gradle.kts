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
        versionCode = 37
        versionName = "0.29.0-previa"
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

    buildTypes {
        // La que se entrega: Android ejecuta mucho más despacio las compilaciones de depuración. Lleva la misma
        // clave, así que se instala encima. Sin reducir el código: el SDK de MEGA lo llama por su nombre.
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }

    // Lo traen repetido Bouncy Castle y otras, y en Android no sirve.
    packaging.resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":mega"))

    // OneDrive, Dropbox y otras nubes: rclone.
    implementation(project(":motor"))

    // Los vídeos del visor.
    implementation("androidx.media3:media3-exoplayer:1.11.2")

    // Elegir la cuenta de Google y pedirle permiso. Es de Google: gratuita, pero no de código abierto.
    implementation("com.google.android.gms:play-services-auth:22.0.0")

    // Los servidores de la red local, y preguntarles qué carpetas comparten.
    implementation("com.hierynomus:smbj:0.15.0")
    implementation("com.rapid7.client:dcerpc:0.12.13")

    // Solo para pruebas: nada de esto se incluye en el APK.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260522")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
