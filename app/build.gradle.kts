plugins {
    alias(libs.plugins.android.application)
}

val abis = listOf("arm64-v8a", "x86_64")
val gdxVersion = libs.versions.gdx.get()
val nativeLibs = layout.buildDirectory.dir("generated/gdxJni")
val unpackGdx = tasks.register<Sync>("unpackGdx") {
    into(nativeLibs)
}
for (abi in abis) {
    val natives = configurations.create("gdxNative_${abi.replace('-', '_')}") {
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(natives.name, "com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-$abi")
    val archives = zipTree(natives.elements.map { it.single() })
    unpackGdx.configure {
        from(archives) {
            include("libgdx.so")
            into(abi)
        }
    }
}

android {
    namespace = "com.genius.drivers"
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    sourceSets["main"].jniLibs.srcDir(nativeLibs.get().asFile)
    sourceSets["main"].assets.srcDir("src/main/cpp/notices")
    androidResources { noCompress += listOf("bin", "ogg", "drz") }
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        externalNativeBuild.cmake.targets += "drivephysics"
        ndk { abiFilters += abis }
        applicationId = "com.genius.drivers"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

tasks.named("preBuild") { dependsOn(unpackGdx) }

dependencies {
    implementation(libs.gdx.core)
    implementation(libs.gdx.android)
    implementation(libs.appcompat)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}
