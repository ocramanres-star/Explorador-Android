// SDK oficial de MEGA (licencia BSD de 2 cláusulas), ya compilado por mega/compilar-sdk.sh.
plugins {
    id("com.android.library")
}

// Una carpeta por arquitectura. El código Java es el mismo en todas.
val compiladas = file("sdk").listFiles { carpeta -> carpeta.resolve("jni").isDirectory }.orEmpty().sorted()
if (compiladas.isEmpty()) {
    throw GradleException("Falta el SDK de MEGA. Ejecuta antes: mega/compilar-sdk.sh arm64-v8a")
}

android {
    namespace = "nz.mega.sdk"
    compileSdk = 36
    defaultConfig { minSdk = 34 }

    sourceSets.getByName("main") {
        java.directories.add("${compiladas.first()}/java")
        kotlin.directories.add("${compiladas.first()}/java")
        assets.directories.add("${compiladas.first()}/licencias")
        assets.directories.add("licencias")
        compiladas.forEach { jniLibs.directories.add("$it/jni") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Orientación de las fotos al crear sus miniaturas (Apache 2.0).
    implementation("androidx.exifinterface:exifinterface:1.4.1")
}
