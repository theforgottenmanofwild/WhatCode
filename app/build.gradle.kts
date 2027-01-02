plugins {
    id("com.android.application")
}

// CI passes the release key through environment variables; nothing secret is stored in the repo.
val releaseKeystore: String? = providers.environmentVariable("KEYSTORE").orNull?.takeIf { it.isNotBlank() }

android {
    namespace = "com.whatcode"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whatcode"
        minSdk = 26
        targetSdk = 35
        // Override with -PversionName=1.2.3 -PversionCode=42. VERSION_CODE is what a build from the source alone gets.
        versionCode = (findProperty("versionCode") as String?)?.toInt()
            ?: rootProject.file("VERSION_CODE").readText().trim().toInt()
        versionName = (findProperty("versionName") as String?)
            ?: rootProject.file("VERSION").readText().trim()
        // The repository the in-app updater reads releases from. CI passes -PgithubRepo=owner/name.
        manifestPlaceholders["githubRepo"] =
            (findProperty("githubRepo") as String?) ?: "WhatCode-Foundation/WhatCode"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    // For the interface of the service that runs inside Shizuku.
    buildFeatures {
        aidl = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Without a release key, sign with the debug key so the APK is still installable.
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }

    // CI passes -PabiSplits: one APK for each processor type, and the universal one with all of them.
    splits {
        abi {
            isEnable = hasProperty("abiSplits")
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    val wctermJniDir = layout.buildDirectory.dir("generated/wctermJniLibs").get().asFile
    sourceSets.getByName("main").jniLibs.directories.add(wctermJniDir.absolutePath)
    // The plugin SDK (plugin-sdk/ at the top of the repository) ships in the assets: see preparePluginSdk below.
    val pluginSdkDir = layout.buildDirectory.dir("generated/pluginSdkAssets").get().asFile
    sourceSets.getByName("main").assets.directories.add(pluginSdkDir.absolutePath)

    // The documentation (docs/) ships in the assets for the assistant to read: see prepareHelp below.
    val helpDir = layout.buildDirectory.dir("generated/helpAssets").get().asFile
    sourceSets.getByName("main").assets.directories.add(helpDir.absolutePath)

    packaging {
        // Each Bouncy Castle jar has its own copy.
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        jniLibs {
            useLegacyPackaging = true
        }
    }

    testOptions {
        // The large-file measurements (see BenchTest) read files of up to 100 MB into memory.
        unitTests.all {
            it.maxHeapSize = "1536m"
            // -Dbench=1 turns the measurements on (see BenchTest); being an input, it also makes the test run again.
            val bench = System.getProperty("bench").orEmpty()
            it.inputs.property("bench", bench)
            it.systemProperty("bench", bench)
            // On a 64-bit ARM Android system (Termux) the tests of the plugin runtime use the real script engine.
            val engine = rootProject.file("js-engine/prebuilt/aarch64/libwcjs.so")
            if (System.getProperty("os.arch") == "aarch64" && file("/system/bin/linker64").exists()) {
                it.inputs.file(engine)
                it.systemProperty("wcjs.path", engine.absolutePath)
            }
        }
    }
}

dependencies {
    implementation("org.eclipse.jgit:org.eclipse.jgit:6.10.0.202406032230-r")
    // Archives in the file explorer: 7z, tar, bzip2, LZ4, ar/cpio/arj (Commons Compress), LZMA/LZMA2 and xz (XZ for
    // Java), zip with ZipCrypto/AES and split volumes (zip4j) and Zstandard (zstd-jni).
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    implementation("com.github.luben:zstd-jni:1.5.6-9@aar")
    // Remote files: SSH and SFTP (the maintained JSch fork, which also makes Ed25519 and RSA keys) and FTP and FTPS
    // (Apache Commons Net).
    implementation("com.github.mwiede:jsch:2.28.8")
    implementation("commons-net:commons-net:3.13.0")
    // Ed25519 keys and signatures on phones whose own security provider does not have them.
    implementation("org.bouncycastle:bcprov-jdk18on:1.80.2")
    // The schema editor's connections to PostgreSQL, and to MySQL and MariaDB.
    implementation("org.postgresql:postgresql:42.7.7")
    implementation("org.mariadb.jdbc:mariadb-java-client:3.5.3")
    // The wake phrase, heard on the phone itself (Vosk, which calls its native library through JNA).
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    // Actions pair with the phone's Wireless debugging: TLS with exported keying material, and a certificate.
    implementation("org.bouncycastle:bctls-jdk18on:1.80.2")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.80.2")
    // The optional Shizuku app is the other way.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Unit tests in app/src/test (./gradlew test).
    testImplementation("junit:junit:4.13.2")
}

// The RAR tests read through the native reader when one built for this computer is named.
tasks.withType<Test>().configureEach {
    System.getenv("RAR_PATH")?.let { systemProperty("rar.path", it) }
    // A failure in CI is printed with its message and causes, not only where it was thrown.
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// The terminal server, the script engine, the RAR reader and proot are built from source; only what is missing is built.
val buildNative = tasks.register<Exec>("buildNative") {
    workingDir = rootProject.projectDir
    commandLine("bash", "scripts/build-native.sh", "--missing")
}

val prepareWctermJniLibs = tasks.register("prepareWctermJniLibs") {
    dependsOn(buildNative)
    val assetsDir = layout.projectDirectory.dir("src/main/assets/terminal-server")
    val prootDir = layout.projectDirectory.dir("src/main/assets/proot")
    // The script engine for plugins, built from js-engine/ by scripts/build-js-engine.sh.
    val engineDir = rootProject.layout.projectDirectory.dir("js-engine/prebuilt")
    // The RAR reader, built from rar/ and third_party/libarchive by scripts/build-rar.sh.
    val rarDir = rootProject.layout.projectDirectory.dir("rar/prebuilt")
    val outDir = layout.buildDirectory.dir("generated/wctermJniLibs")
    inputs.dir(assetsDir)
    inputs.dir(prootDir)
    inputs.dir(engineDir)
    inputs.dir(rarDir)
    outputs.dir(outDir)
    doLast {
        val abiMap = mapOf(
            "aarch64" to "arm64-v8a",
            "arm" to "armeabi-v7a",
            "x86_64" to "x86_64",
            "i686" to "x86",
        )
        abiMap.forEach { (srcArch, abi) ->
            val src = assetsDir.file("$srcArch/wcterm").asFile
            val dst = outDir.get().file("$abi/libwcterm.so").asFile
            dst.parentFile.mkdirs()
            src.copyTo(dst, overwrite = true)
            engineDir.file("$srcArch/libwcjs.so").asFile.copyTo(outDir.get().file("$abi/libwcjs.so").asFile, overwrite = true)
            rarDir.file("$srcArch/libwcrar.so").asFile.copyTo(outDir.get().file("$abi/libwcrar.so").asFile, overwrite = true)
            // proot and its libraries: programs and libraries the app starts, so they ship as native libraries.
            mapOf(
                "proot" to "libproot.so",
                "loader" to "libproot-loader.so",
                "libtalloc.so" to "libtalloc.so",
                "libandroid-shmem.so" to "libandroid-shmem.so",
            ).forEach { (from, to) ->
                prootDir.file("$srcArch/$from").asFile.copyTo(outDir.get().file("$abi/$to").asFile, overwrite = true)
            }
        }
    }
}

// The TypeScript definitions and the template that the file explorer starts a plugin from. They live in plugin-sdk/ only;
// this puts a copy in the assets (assets/plugin-sdk/), so that nothing is kept twice by hand.
val preparePluginSdk = tasks.register<Sync>("preparePluginSdk") {
    from(rootProject.layout.projectDirectory.dir("plugin-sdk")) {
        into("plugin-sdk")
        // The files of the npm package are not for the app.
        exclude("package.json", "README.md", "LICENSE")
    }
    into(layout.buildDirectory.dir("generated/pluginSdkAssets"))
}

// The pages of docs/, as assets/help/<section>/<page>.md.
val prepareHelp = tasks.register<Sync>("prepareHelp") {
    from(rootProject.layout.projectDirectory.dir("docs")) {
        into("help")
        include("*/*.md")
    }
    into(layout.buildDirectory.dir("generated/helpAssets"))
}

tasks.named("preBuild") {
    dependsOn(prepareHelp)
    dependsOn(prepareWctermJniLibs)
    dependsOn(preparePluginSdk)
}
