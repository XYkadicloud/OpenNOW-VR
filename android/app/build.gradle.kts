import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.opencloudgaming.buildlogic.WebRtcAudioGuardFactory
import com.opencloudgaming.buildlogic.WebRtcTextureDeliveryFactory

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

androidComponents.onVariants { variant ->
    variant.instrumentation.transformClassesWith(
        WebRtcAudioGuardFactory::class.java,
        InstrumentationScope.ALL,
    ) {}
    variant.instrumentation.transformClassesWith(
        WebRtcTextureDeliveryFactory::class.java,
        InstrumentationScope.ALL,
    ) {}
    variant.instrumentation.setAsmFramesComputationMode(
        FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS,
    )
}

val bundleRequest = Regex(
    "bundle(?:Debug|Release)?|(?:package|sign)(?:Debug|Release)Bundle",
    RegexOption.IGNORE_CASE,
)
val buildingPlayReleaseBundle =
    providers.gradleProperty("distribution").orNull.equals("play-store", ignoreCase = true) ||
        gradle.startParameter.taskNames.any { taskName ->
            bundleRequest.matches(taskName.substringAfterLast(":"))
        }

android {
    namespace = "com.opencloudgaming.opennow"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.opencloudgaming.opennow"
        minSdk = 24
        // Android 17
        // target changes are audited; LAN access is permission-gated at its feature boundary.
        //noinspection EditedTargetSdkVersion
        targetSdk = 37
        versionCode = 222
        versionName = "2.6.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The upstream APK feed ships a different signer and does not contain Cardboard.
        buildConfigField("boolean", "APK_UPDATES_SUPPORTED", "false")
        buildConfigField("boolean", "PLAY_STORE_RELEASE", buildingPlayReleaseBundle.toString())
        buildConfigField("boolean", "LOCAL_APP_LAUNCHER_SUPPORTED", (!buildingPlayReleaseBundle).toString())

        ndk {
            // Keep legacy Intel TV devices eligible; App Bundles deliver only the matching ABI.
            // -Popennow.abis=armeabi-v7a narrows the APK for sideloading onto 32-bit TVs with
            // almost no free /data: the three unused ABI trees are ~66 MB of the ~113 MB APK.
            val requestedAbis = (findProperty("opennow.abis") as String?)
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?.takeIf { it.isNotEmpty() }
            abiFilters += requestedAbis ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }

    }

    // A checked-in debug key. Gradle otherwise generates ~/.android/debug.keystore on demand, which
    // on a fresh CI runner is a brand-new key every run — so every CI APK had a different signature
    // and `adb install -r` failed with INSTALL_FAILED_UPDATE_INCOMPATIBLE, forcing an uninstall that
    // wipes the saved login. One shared debug key makes sideloaded updates replace in place.
    //
    // assembleRelease produces an UNSIGNED APK unless a signingConfig is attached. release.keystore
    // is a byte-for-byte copy of debug.keystore, i.e. the SAME signing identity: users who sideloaded
    // an earlier debug build can install the official release straight over it without uninstalling
    // and losing their saved login. The separate filename only makes the release config explicit —
    // "release" vs "debug" is the BUILD TYPE (non-debuggable, R8 minify + resource shrink, release
    // BuildConfig flags), not a different key. See docs/HANDOFF.md section 26.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            storeFile = rootProject.file("keystore/release.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    sourceSets {
        // Both the activity and provider implementation are APK-only.
        val distributionSource = if (buildingPlayReleaseBundle) "playBundle" else "sideload"
        listOf("debug", "release").forEach { buildType ->
            getByName(buildType).apply {
                manifest.srcFile("src/$distributionSource/AndroidManifest.xml")
                kotlin.directories.add("src/$distributionSource/java")
                assets.directories.add("src/$distributionSource/assets")
            }
        }
        if (!buildingPlayReleaseBundle) {
            getByName("test").kotlin.directories.add("src/testSideload/java")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }

    lint {
        checkReleaseBuilds = false
    }
}

// Guard the packaging task too, so abbreviated or custom Gradle tasks cannot emit a sideload AAB.
if (!buildingPlayReleaseBundle) {
    tasks.configureEach {
        if (name.matches(Regex("package(?:Debug|Release)Bundle"))) {
            doFirst { throw GradleException("Build app bundles with -Pdistribution=play-store.") }
        }
    }
}

// New Android copy stays in the shared English source; Android XML is generated.
val touchButtonResources = layout.buildDirectory.dir("generated/touchButtonResources")
val touchButtonEnglishSource = rootProject.file("../locales/en.json")
val generateTouchButtonResources = tasks.register("generateTouchButtonResources") {
    inputs.file(touchButtonEnglishSource)
    outputs.dir(touchButtonResources)
    doLast {
        val source = groovy.json.JsonSlurper().parse(inputs.files.singleFile) as Map<*, *>
        val strings = (source["androidTouchButtons"] as Map<*, *>) +
            (source["androidStreamInput"] as Map<*, *>) +
            (source["androidStreamVideo"] as Map<*, *>) +
            (source["androidQueueSelector"] as Map<*, *>) +
            (source["androidSetup"] as Map<*, *>) +
            (source["androidGameShortcuts"] as Map<*, *>) +
            (source["androidBoosteroid"] as Map<*, *>)
        fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "\\\"").replace("'", "\\'")
            .replace("\n", "\\n")
        val output = outputs.files.singleFile.resolve("values/touch_buttons.xml")
        output.parentFile.mkdirs()
        output.writeText("<resources>\n" + strings.entries.joinToString("\n") { (key, value) ->
            "    <string name=\"$key\">${xml(value as String)}</string>"
        } + "\n</resources>\n")
    }
}
android.sourceSets.getByName("main").res.directories.add(touchButtonResources.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(generateTouchButtonResources) }

// Keep the editable changelog at the Android project root while packaging it as an app asset.
val changelogAssets = layout.buildDirectory.dir("generated/changelogAssets")
val packageChangelog = tasks.register<Copy>("packageChangelog") {
    from(rootProject.file("changelogs.json"))
    into(changelogAssets)
}
android.sourceSets.getByName("main").assets.directories.add(changelogAssets.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(packageChangelog) }

val nvstJniOutput = layout.buildDirectory.dir("generated/nvstJniLibs")
val buildNvst = tasks.register<Exec>("buildNvst") {
    inputs.files(fileTree(rootProject.file("nvst")) { exclude("target/**") })
    inputs.file(rootProject.file("scripts/build_nvst.py"))
    outputs.dir(nvstJniOutput)
    val ndkDirectory = androidComponents.sdkComponents.ndkDirectory
    commandLine(
        if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
        rootProject.file("scripts/build_nvst.py").absolutePath,
        ndkDirectory.get().asFile.absolutePath,
        nvstJniOutput.get().asFile.absolutePath,
    )
}
android.sourceSets.getByName("main").jniLibs.directories.add(nvstJniOutput.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(buildNvst) }

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // K2's FIR data-flow analysis is pathological on the streaming state machine. Kotlin's
        // supported 1.9 language mode keeps the stable frontend until that class is fully decomposed.
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
        // This app is one large Kotlin module. Parallelize JVM code generation so cold builds
        // do not leave the machine idling on a single backend thread.
        freeCompilerArgs.add("-Xbackend-threads=0")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.browser:browser:1.10.0")
    // Play App Update still requests Fragment 1.0.0 transitively through Play Services.
    implementation("androidx.fragment:fragment:1.9.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.media3:media3-common:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.work:work-runtime:2.12.0")

    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")

    implementation("com.squareup.okhttp3:logging-interceptor:5.5.1")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:5.5.1")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.mlkit:language-id:17.0.6")
    // Verify the buildSrc audio and texture transforms when updating WebRTC.
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.snakeyaml:snakeyaml-engine:3.2")

    // Google Cardboard SDK v1.36.0 has NO Maven artifact. The AAR is built by CI from
    // third_party/cardboard and downloaded into app/libs before compilation. An AAR consumed
    // via files() carries no POM, so its runtime dependencies must be declared here explicitly.
    // See docs/VR_IMPLEMENTATION_PLAN.md sections 1.2 / 1.4.
    implementation(files("libs/cardboard-sdk.aar"))
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.gms:play-services-vision:20.1.3")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.protobuf:protobuf-javalite:3.19.4")
    implementation("org.jspecify:jspecify:1.0.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
