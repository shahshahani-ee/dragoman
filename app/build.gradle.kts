import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val oldestAndroid = 26

/** Phones (arm64) and the emulator (x86_64), and what Rust calls them. */
val nativeTargets = mapOf("arm64-v8a" to "aarch64-linux-android", "x86_64" to "x86_64-linux-android")

android {
    namespace = "com.virgobit.mytranslator"
    compileSdk = 37
    ndkVersion = "25.2.9519653"

    defaultConfig {
        applicationId = "io.github.shahshahani_ee.dragoman"
        minSdk = oldestAndroid
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // Libraries bring code for 32-bit phones too, which would let the app be installed where it can't run.
        ndk { abiFilters += nativeTargets.keys }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release key from keystore.properties (not in git): storeFile, storePassword, keyAlias, keyPassword.
    val releaseKey =
        rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
            val props = Properties().apply { file.inputStream().use { load(it) } }
            signingConfigs.create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }

    buildTypes {
        release {
            // Without a release key: the debug key, which is fine for trying it but not for giving it to others.
            signingConfig = releaseKey ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { compose = true }

    // the log of Android does nothing in tests
    testOptions { unitTests.isReturnDefaultValues = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/** Builds the Rust library for one kind of processor. */
abstract class CargoBuild @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal abstract val crate: DirectoryProperty

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input abstract val abi: Property<String>

    @get:Input abstract val target: Property<String>

    @get:Input abstract val profile: Property<String>

    @get:Input abstract val api: Property<Int>

    @get:Internal abstract val ndk: DirectoryProperty

    @get:Internal abstract val cargoTarget: DirectoryProperty

    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val host = ndk.dir("toolchains/llvm/prebuilt").get().asFile.listFiles().orEmpty().single { it.isDirectory }
        val windows = System.getProperty("os.name").startsWith("Windows")
        val clang = File(host, if (windows) "bin/clang.exe" else "bin/clang")
        val installed = File(System.getProperty("user.home"), if (windows) ".cargo/bin/cargo.exe" else ".cargo/bin/cargo")
        val cargo = if (installed.exists()) installed.path else "cargo"
        val name = target.get().uppercase().replace('-', '_')
        // 16 KB pages: Android 15 and later may use them
        val flags = "-Clink-arg=--target=${target.get()}${api.get()} -Clink-arg=-Wl,-z,max-page-size=16384"
        // a folder of its own for each target, so that they can be built at the same time
        val folder = cargoTarget.dir(target).get().asFile
        exec.exec {
            workingDir = crate.get().asFile
            environment("CARGO_TARGET_${name}_LINKER", clang.path)
            environment("CARGO_TARGET_${name}_RUSTFLAGS", flags)
            commandLine(cargo, "build", "--quiet", "--locked", "--lib", "--profile", profile.get(), "--target", target.get(), "--target-dir", folder.path)
        }
        File(folder, "${target.get()}/${profile.get()}/libmytranslator.so").copyTo(output.file("${abi.get()}/libmytranslator.so").get().asFile, overwrite = true)
    }
}

val nativeDir = rootProject.layout.projectDirectory.dir("native")
val vendorDir = rootProject.layout.projectDirectory.dir("vendor")

androidComponents.onVariants { variant ->
    // "quick" is built in a fraction of the time, and nearly as fast on the phone (native/Cargo.toml)
    val cargoProfile = if (variant.buildType == "release") "release" else "quick"
    for ((abi, target) in nativeTargets) {
        val task =
            tasks.register<CargoBuild>("cargo${variant.name.replaceFirstChar(Char::uppercase)}${abi.filter(Char::isLetterOrDigit)}") {
                crate = nativeDir
                sources.from(
                    nativeDir.dir("src"),
                    nativeDir.dir("assets"),
                    nativeDir.file("Cargo.toml"),
                    nativeDir.file("Cargo.lock"),
                    vendorDir.dir("tinyasr/src"),
                    vendorDir.dir("tinytranslate/src"),
                )
                this.abi = abi
                this.target = target
                profile = cargoProfile
                api = oldestAndroid
                ndk = androidComponents.sdkComponents.ndkDirectory
                cargoTarget = nativeDir.dir("target")
            }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(task, CargoBuild::output)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.ext)
    debugImplementation(libs.compose.ui.test.manifest)
}
