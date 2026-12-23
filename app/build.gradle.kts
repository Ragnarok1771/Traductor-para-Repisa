import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) localPropsFile.inputStream().use { localProps.load(it) }

android {
    namespace = "com.yumikata.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yumikata.app"
        minSdk = 29
        targetSdk = 36
        // Se incrementa en cada compilación entregada: Android rechaza actualizar a un número menor.
        versionCode = 103
        versionName = "0.4.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // El objetivo es ARM64 (AYN Thor). x86_64 solo sirve para el emulador.
            abiFilters += listOf("arm64-v8a")
            if (project.hasProperty("emulador")) abiFilters += "x86_64"
        }

        buildConfigField("String", "DEEPL_API_KEY",
            "\"${localProps.getProperty("deepl.api.key", "")}\"")

    }

    signingConfigs {
        getByName("debug") {
            // Uses default debug keystore at ~/.android/debug.keystore
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        jvmToolchain(17)
        compilerOptions {
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    androidResources {
        // Generate res/xml/localeConfig from the values-* folders and wire
        // android:localeConfig into the merged manifest, so the app appears
        // under Settings -> System -> Languages -> App Languages on Android 13+.
        // The unqualified values/ resources are English; declared in
        // res/resources.properties (unqualifiedResLocale).
        generateLocaleConfig = true
    }

    packaging {
        // MNN ships standard .so libs that work fine with modern (mmap-loaded)
        // packaging. The legacy-packaging flag that lived here for `:llama`'s
        // GGML_BACKEND_DL=ON dlopen pattern is no longer needed after the
        // :llama strip.
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/NOTICE.md"
            excludes += "/META-INF/CONTRIBUTORS.md"
            excludes += "/META-INF/LICENSE"
            excludes += "/META-INF/NOTICE"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
    }
}

// Provisions the JDK via Gradle's toolchain API so the build doesn't depend on
// whichever JDK the user has on PATH. Combined with the foojay-resolver plugin
// in settings.gradle.kts and `auto-download=true` in gradle.properties, Gradle
// fetches and caches a JDK 17 under ~/.gradle/jdks if one is not installed.
kotlin {
    jvmToolchain(17)
}

// Every APK this module builds is checked for ARM libraries that define ELF
// thread-locals (see VerifyNoArmElfTlsTask) before assemble or install
// completes, whether the library is ours or came in with an AAR.
androidComponents {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val verify = tasks.register<VerifyNoArmElfTlsTask>("verify${variantName}NoArmElfTls") {
            apkFolder.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            report.set(layout.buildDirectory.file("intermediates/no_arm_elf_tls/${variant.name}/checked.txt"))
        }
        tasks.matching { it.name == "assemble$variantName" || it.name == "install$variantName" }
            .configureEach { dependsOn(verify) }

        // Every release build leaves its R8 mapping under releases/ (see
        // ArchiveMappingTask), so a crash log from the field can be retraced.
        // The archive finalizes the R8 task itself, so each path that makes
        // the obfuscated build, assemble, install, bundle or the bare minify
        // task, leaves the mapping behind, up to date or not.
        if (variant.buildType == "release") {
            val output = variant.outputs.first()
            val archive = tasks.register<ArchiveMappingTask>("archive${variantName}Mapping") {
                mappingFile.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
                versionName.set(output.versionName.map { it ?: "unversioned" })
                versionCode.set(output.versionCode.map { it ?: 0 })
                releasesDir.set(rootProject.layout.projectDirectory.dir("releases"))
            }
            tasks.matching { it.name == "minify${variantName}WithR8" }
                .configureEach { finalizedBy(archive) }
        }
    }
}

dependencies {
    implementation(project(":mnn"))
    implementation(project(":bergamot"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // ML Kit
    implementation(libs.mlkit.text.recognition.japanese)
    implementation(libs.mlkit.text.recognition)          // Latin base SDK (Phase 3)
    implementation(libs.mlkit.text.recognition.chinese)   // Chinese OCR (Phase 4)
    implementation(libs.mlkit.text.recognition.korean)    // Korean OCR
    implementation(libs.mlkit.text.recognition.devanagari) // Devanagari/Hindi OCR
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json) // reflective DTO (de)serialization

    // OpenCC (opencc4j): render-time Simplified->Traditional Chinese conversion
    // for Traditional target output (s2t / s2tw phrase-level / s2hk glyph-level).
    // Pure-JVM, Apache-2.0; no NDK, so it runs on every ABI.
    implementation(libs.opencc4j)

    // Unit tests
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)

    // On-device instrumented tests (OCR golden-set evaluation)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.kotlinx.coroutines.test)

    // OpenCV: posprocesado DBNet y rectificación de recortes para PaddleOCR y Meiki.
    implementation(libs.opencv)

}

/**
 * Fails the build if a native library packaged for an ARM ABI defines ELF
 * thread-locals, i.e. carries a PT_TLS segment.
 *
 * x86 hosts (BlueStacks, MuMu, Chromebooks, Play Games on PC) run our ARM
 * libraries through a binary translator, and translators resolve the TLS
 * descriptors of a dlopen'ed library to a null address: the process SIGSEGVs
 * on the library's first thread_local access, past every try/catch. It took
 * down MNN_Express and Bergamot on BlueStacks, and Bergamot on MuMu's
 * Android 12 image.
 * `:mnn` and `:bergamot` build with -femulated-tls, which leaves no PT_TLS
 * segment; this keeps that true for them after an upgrade and for every
 * prebuilt library an AAR brings in, by reading the APK that actually ships.
 * x86 slices are exempt: they run natively, never under a translator.
 */
abstract class VerifyNoArmElfTlsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkFolder: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    /** The libraries checked, one per line; also what makes the task incremental. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val apks = builtArtifactsLoader.get().load(apkFolder.get())?.elements?.map { File(it.outputFile) }
            ?: throw GradleException("No APK metadata in ${apkFolder.get().asFile}")
        val checked = mutableListOf<String>()
        val offenders = mutableListOf<String>()
        for (apk in apks) {
            ZipFile(apk).use { zip ->
                for (entry in zip.entries()) {
                    val abi = entry.name.removePrefix("lib/").substringBefore('/', missingDelimiterValue = "")
                    if (!entry.name.startsWith("lib/") || !entry.name.endsWith(".so") || !abi.startsWith("arm")) continue
                    val path = "${apk.name}!/${entry.name}"
                    checked += path
                    if (zip.getInputStream(entry).use(::definesElfTls)) offenders += path
                }
            }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "ARM native libraries define ELF thread-locals (PT_TLS), which x86 hosts' ARM " +
                    "translators resolve to a null address:\n" +
                    offenders.joinToString("\n") { "  $it" } +
                    "\nBuild the library with -femulated-tls (see mnn/src/main/cpp/CMakeLists.txt)."
            )
        }
        report.get().asFile.writeText(checked.sorted().joinToString("\n", postfix = "\n"))
    }

    /** True iff the ELF file read from [elf] has a PT_TLS program header. Reads
     *  only the ELF header and the program header table that follows it. */
    private fun definesElfTls(elf: InputStream): Boolean {
        val ident = elf.readNBytes(16)
        if (ident.size < 16 || ident[0] != 0x7F.toByte() || ident[1] != 'E'.code.toByte() ||
            ident[2] != 'L'.code.toByte() || ident[3] != 'F'.code.toByte()
        ) throw GradleException("Not an ELF file")
        val is64 = ident[4] == 2.toByte()
        val order = if (ident[5] == 1.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val headerSize = if (is64) 64 else 52
        val header = ByteBuffer.wrap(ident + elf.readNBytes(headerSize - 16)).order(order)
        val tableOffset = if (is64) header.getLong(0x20) else header.getInt(0x1C).toLong() and 0xFFFFFFFFL
        val entrySize = header.getShort(if (is64) 0x36 else 0x2A).toInt() and 0xFFFF
        val entryCount = header.getShort(if (is64) 0x38 else 0x2C).toInt() and 0xFFFF
        if (tableOffset < headerSize) throw GradleException("Malformed ELF program header offset")
        elf.skipNBytes(tableOffset - headerSize)
        val table = ByteBuffer.wrap(elf.readNBytes(entrySize * entryCount)).order(order)
        // p_type is the first word of a program header in both ELF32 and ELF64.
        return (0 until entryCount).any { table.getInt(it * entrySize) == PT_TLS }
    }

    private companion object {
        const val PT_TLS = 7
    }
}

/**
 * Copies a release build's R8 mapping to releases/ as
 * mapping-<versionName>-<versionCode>-<first 8 of the map id>.txt.
 *
 * R8 renames every class and method it ships, so a crash log from a release
 * build says `i92.onTouchEvent`, and the mapping file is the only way back to
 * `RegionDragView.onTouchEvent`. Each obfuscated frame carries the build's
 * map id ("r8-map-id-<hex>"), which is what scripts/retrace.sh matches a log
 * to its mapping by, and what keeps two release builds of one version from
 * overwriting each other. The build directory's copy is gone with the next
 * build, and the 3.3.0 region-editor crash (2026-10-07) had to be retraced
 * from a rebuild of the tag. The archive is not a task output: it keeps every
 * build's file and is never cleaned.
 */
abstract class ArchiveMappingTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingFile: RegularFileProperty

    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val versionCode: Property<Int>

    @get:Internal
    abstract val releasesDir: DirectoryProperty

    @TaskAction
    fun archive() {
        val mapping = mappingFile.get().asFile
        val id = mapping.useLines { lines ->
            lines.take(64).map { it.trim() }.firstOrNull { it.startsWith("# pg_map_id:") }
        }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw GradleException("No pg_map_id header in $mapping")
        val dir = releasesDir.get().asFile
        dir.mkdirs()
        val target = File(dir, "mapping-${versionName.get()}-${versionCode.get()}-${id.take(8)}.txt")
        mapping.copyTo(target, overwrite = true)
        logger.lifecycle("R8 mapping archived: $target")
    }
}
