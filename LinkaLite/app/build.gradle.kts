import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
}

fun comandoExiste(cmd: String): Boolean {
    return try {
        ProcessBuilder("which", cmd).start().waitFor() == 0
    } catch (e: Exception) {
        false
    }
}

fun getAndroidSdkDir(): File? {
    val localPropsFile = rootProject.file("local.properties")
    if (localPropsFile.exists()) {
        val props = Properties()
        localPropsFile.inputStream().use { props.load(it) }
        val sdkDirProp = props.getProperty("sdk.dir")
        if (!sdkDirProp.isNullOrBlank()) {
            val f = File(sdkDirProp)
            if (f.exists()) return f
        }
    }
    val envHome = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    if (!envHome.isNullOrBlank()) {
        val f = File(envHome)
        if (f.exists()) return f
    }
    return null
}

tasks.register("gerarResolucoesIcons") {
    doLast {
        val pastaOriginal = file("${projectDir}")
        val pastaRes = file("${projectDir}/src/main/res")
        val temConvert = comandoExiste("convert")
        val temMogrify = comandoExiste("mogrify")
        val temPngquant = comandoExiste("pngquant")
        val temAdvpng = comandoExiste("advpng")
        val temZopfli = comandoExiste("zopflipng")

        // 1. Remove densidades redundantes (Android escala mdpi automaticamente desde a API 4)
        listOf("drawable-ldpi", "drawable-hdpi", "drawable-xhdpi", "drawable-xxhdpi", "drawable-xxxhdpi")
            .map { File(pastaRes, it) }
            .filter { it.exists() }
            .forEach { it.deleteRecursively() }

        // 2. Gera apenas drawable-ldpi a partir dos PNGs soltos na raiz de app/
        val destinoMdpi = File(pastaRes, "drawable-ldpi").apply { mkdirs() }
        if (pastaOriginal.exists() && pastaOriginal.isDirectory) {
            pastaOriginal.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".png", ignoreCase = true)) {
                    val dimensao = if (file.name == "icon.png") "48x48" else "32x32"
                    val arquivoDestino = File(destinoMdpi, file.name)
                    if (temConvert) {
                        ProcessBuilder("convert", file.absolutePath, "-strip", "-resize", dimensao, arquivoDestino.absolutePath)
                            .inheritIO().start().waitFor()
                    } else {
                        file.copyTo(arquivoDestino, overwrite = true)
                    }
                }
            }
        }

        // 3. Espreme JPEGs dentro de src/main/res/
        if (temMogrify) {
            pastaRes.walkTopDown()
                .filter { it.isFile && (it.extension.equals("jpg", true) || it.extension.equals("jpeg", true)) }
                .forEach { jpg ->
                    ProcessBuilder("mogrify", "-strip", "-resize", "320x320>", "-quality", "65", jpg.absolutePath)
                        .inheritIO().start().waitFor()
                }
        }

        // 4. Quantiza paleta (32 cores) e aplica Zopfli/AdvanceCOMP em todos os PNGs de res/
        pastaRes.walkTopDown()
            .filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
            .forEach { png ->
                if (temPngquant) {
                    ProcessBuilder("pngquant", "32", "--force", "--ext", ".png", "--quality=40-65", "--skip-if-larger", png.absolutePath)
                        .inheritIO().start().waitFor()
                }
                if (temAdvpng) {
                    ProcessBuilder("advpng", "-z", "-4", png.absolutePath)
                        .inheritIO().start().waitFor()
                } else if (temZopfli) {
                    ProcessBuilder("zopflipng", "-m", "-y", png.absolutePath, png.absolutePath)
                        .inheritIO().start().waitFor()
                }
            }
    }
}

tasks.named("preBuild") {
    dependsOn("gerarResolucoesIcons")
}

android {
    namespace = "com.LinkaProject.linkaLite"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.LinkaProject.linkaLite"
        minSdk = 5
        targetSdk = 10
        versionCode = 3
        versionName = "3.0.1"
    }

    androidResources {
        localeFilters += listOf("en", "pt")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add("src/main/jniLibs")
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
        create("release") {
            storeFile = file("chave-linka.jks")
            storePassword = "Luiz08102012"
            keyAlias = "linka_key"
            keyPassword = "Luiz08102012"
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = false
            isDebuggable = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/services/**",
                "META-INF/com.android.tools/**",
                "DebugProbesKt.bin",
                "kotlin/**",
                "**/*.kotlin_builtins",
                "**/*.kotlin_metadata",
                "**/module-info.class"
            )
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {
    // 100% Android SDK nativo — zero bibliotecas externas
}

tasks.register("espremerApkFinal") {
    doLast {
        val apkDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val apkOriginal = File(apkDir, "app-release.apk")
        if (!apkOriginal.exists()) return@doLast

        val tamanhoAntes = apkOriginal.length() / 1024
        var apkAtual = apkOriginal

        // 1. ReDex (se instalado)
        if (comandoExiste("redex")) {
            val apkRedex = File(apkDir, "app-release-redex.apk")
            val status = ProcessBuilder("redex", apkAtual.absolutePath, "-o", apkRedex.absolutePath)
                .inheritIO().start().waitFor()
            if (status == 0 && apkRedex.exists()) apkAtual = apkRedex
        }

        // 2. Zopfli no ZIP inteiro + mantém resources.arsc sem compressão (Stored) para mmap no Android 2.x
        if (comandoExiste("advzip")) {
            ProcessBuilder("advzip", "-z", "-4", apkAtual.absolutePath)
                .inheritIO().start().waitFor()
            if (comandoExiste("zip")) {
                ProcessBuilder("zip", "-0", "-q", apkAtual.absolutePath, "resources.arsc")
                    .inheritIO().start().waitFor()
            }
        }

        // 3. zipalign + assinatura V1/V2
        val sdkDir = getAndroidSdkDir()
        val latestBuildTools = sdkDir?.let { File(it, "build-tools") }
            ?.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }

        if (latestBuildTools != null) {
            val zipalign = File(latestBuildTools, "zipalign")
            val apksigner = File(latestBuildTools, "apksigner")
            val apkAligned = File(apkDir, "app-release-aligned.apk")
            val verName = android.defaultConfig.versionName ?: "release"
            val apkFinal = File(apkDir, "LinkaLite-${verName}-ultra.apk")

            if (zipalign.exists()) {
                ProcessBuilder(zipalign.absolutePath, "-f", "-p", "4", apkAtual.absolutePath, apkAligned.absolutePath)
                    .inheritIO().start().waitFor()
                if (apkAligned.exists()) apkAtual = apkAligned
            }

            if (apksigner.exists()) {
                ProcessBuilder(
                    apksigner.absolutePath, "sign",
                    "--ks", file("chave-linka.jks").absolutePath,
                    "--ks-key-alias", "linka_key",
                    "--ks-pass", "pass:Luiz08102012",
                    "--key-pass", "pass:Luiz08102012",
                    "--v1-signing-enabled", "true",
                    "--v2-signing-enabled", "true",
                    "--out", apkFinal.absolutePath,
                    apkAtual.absolutePath
                ).inheritIO().start().waitFor()

                if (apkFinal.exists()) {
                    val tamanhoDepois = apkFinal.length() / 1024
                    println("🔥 APK Final: ${apkFinal.name} | Antes: ${tamanhoAntes} KB -> Depois: ${tamanhoDepois} KB")
                }
            }
        }
    }
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy("espremerApkFinal")
}