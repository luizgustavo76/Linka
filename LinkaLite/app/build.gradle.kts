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
        val temPngquant = comandoExiste("pngquant")
        val temAdvpng = comandoExiste("advpng")
        val temZopfli = comandoExiste("zopflipng")

        // 1. Redimensiona PNGs soltos na raiz do módulo app/
        if (pastaOriginal.exists() && pastaOriginal.isDirectory) {
            pastaOriginal.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".png")) {
                    val tamanhos = mapOf(
                        "drawable-ldpi" to "24x24",
                        "drawable-mdpi" to "32x32",
                        "drawable-hdpi" to "48x48",
                        "drawable-xhdpi" to "64x64"
                    )
                    tamanhos.forEach { (pasta, dimensao) ->
                        val destinoPasta = File(pastaRes, pasta)
                        if (!destinoPasta.exists()) destinoPasta.mkdirs()
                        val arquivoDestino = File(destinoPasta, file.name)
                        if (temConvert) {
                            ProcessBuilder("convert", file.absolutePath, "-strip", "-resize", dimensao, arquivoDestino.absolutePath)
                                .inheritIO().start().waitFor()
                        } else {
                            file.copyTo(arquivoDestino, overwrite = true)
                        }
                    }
                }
            }
        }

        // 2. Comprime TODOS os PNGs dentro de src/main/res/
        pastaRes.walkTopDown().filter { it.isFile && it.extension.equals("png", ignoreCase = true) }.forEach { png ->
            if (temPngquant) {
                ProcessBuilder("pngquant", "--force", "--ext", ".png", "--quality=55-80", "--skip-if-larger", png.absolutePath)
                    .inheritIO().start().waitFor()
            }
            if (temAdvpng) {
                ProcessBuilder("advpng", "-z", "-4", png.absolutePath)
                    .inheritIO().start().waitFor()
            } else if (temZopfli) {
                ProcessBuilder("zopflipng", "-y", png.absolutePath, png.absolutePath)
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
                "DebugProbesKt.bin",
                "kotlin/**"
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

// Pós-processamento: ReDex (opcional) + zipalign + assinatura V1/V2
tasks.register("espremerApkFinal") {
    doLast {
        val apkDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val apkOriginal = File(apkDir, "app-release.apk")
        if (!apkOriginal.exists()) return@doLast

        val tamanhoAntes = apkOriginal.length() / 1024
        var apkAtual = apkOriginal

        // 1. ReDex (se instalado no sistema)
        if (comandoExiste("redex")) {
            val apkRedex = File(apkDir, "app-release-redex.apk")
            val status = ProcessBuilder("redex", apkAtual.absolutePath, "-o", apkRedex.absolutePath)
                .inheritIO().start().waitFor()
            if (status == 0 && apkRedex.exists()) {
                apkAtual = apkRedex
            }
        }

        // Localiza build-tools mais recente do Android SDK
        val sdkDir = getAndroidSdkDir()
        val buildToolsDir = if (sdkDir != null) File(sdkDir, "build-tools") else null
        val latestBuildTools = buildToolsDir?.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }

        if (latestBuildTools != null) {
            val zipalign = File(latestBuildTools, "zipalign")
            val apksigner = File(latestBuildTools, "apksigner")
            val apkAligned = File(apkDir, "app-release-aligned.apk")
            val apkFinal = File(apkDir, "LinkaLite-3.0.1-ultra.apk")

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