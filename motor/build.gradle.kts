// El motor de las nubes que no son MEGA ni Google Drive, ya compilado por motor/compilar.sh. Lleva rclone (licencia MIT).
plugins {
    id("com.android.library")
}

val compiladas = listOf("arm64-v8a", "x86_64").map { file("compilado/$it") }.filter { it.resolve("jni").isDirectory }
if (compiladas.isEmpty()) {
    throw GradleException("Falta el motor de las nubes. Ejecuta antes: motor/compilar.sh arm64-v8a")
}

android {
    namespace = "app.explorador.motor"
    compileSdk = 36
    defaultConfig { minSdk = 34 }

    sourceSets.getByName("main") {
        assets.directories.add("${compiladas.first()}/licencias")
        compiladas.forEach { jniLibs.directories.add("$it/jni") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
