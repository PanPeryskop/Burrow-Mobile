import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

val appVersion = "0.1.0"
val minAndroid = 29
val rustDir = rootProject.layout.projectDirectory.dir("rust")

fun code(version: String): Int {
    val (major, minor, patch) = version.split(".").map(String::toInt)
    return major * 10_000 + minor * 100 + patch
}

android {
    namespace = "io.github.panperyskop.burrow"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.github.panperyskop.burrow"
        minSdk = minAndroid
        targetSdk = 37
        versionName = appVersion
        versionCode = code(appVersion)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        create("release") {
            val store = System.getenv("BURROW_KEYSTORE")
            if (!store.isNullOrBlank()) {
                storeFile = file(store)
                storePassword = System.getenv("BURROW_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("BURROW_KEY_ALIAS")
                keyPassword = System.getenv("BURROW_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs.useLegacyPackaging = false
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    androidResources {
        generateLocaleConfig = false
        localeFilters += "en"
    }

    lint {
        warningsAsErrors = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

abstract class CargoLibraries @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val crate: DirectoryProperty

    @get:Input
    abstract val targets: ListProperty<String>

    @get:Input
    abstract val profile: Property<String>

    @get:Input
    abstract val platform: Property<Int>

    @get:Input
    abstract val ndk: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val into = output.get().asFile
        into.deleteRecursively()
        exec.exec {
            workingDir = crate.get().asFile
            environment("ANDROID_NDK_HOME", ndk.get())
            commandLine(buildList {
                addAll(listOf("cargo", "ndk"))
                targets.get().forEach { addAll(listOf("-t", it)) }
                addAll(listOf("-P", platform.get().toString(), "-o", into.path, "build", "--profile", profile.get(), "--lib"))
                if (System.getenv("CI") != null) add("--locked")
            })
        }
    }
}

abstract class KotlinBindings @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: DirectoryProperty

    @get:Internal
    abstract val crate: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val into = output.get().asFile
        into.deleteRecursively()
        val library = libraries.get().asFile.walk().first { it.extension == "so" }
        exec.exec {
            workingDir = crate.get().asFile
            commandLine(
                "cargo", "run", "--quiet", "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
                "generate", "--library", library.path, "--language", "kotlin", "--no-format", "--out-dir", into.path,
            )
        }
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val fast = variant.buildType == "debug"
    val libraries = tasks.register<CargoLibraries>("cargoLibraries$name") {
        crate = rustDir
        sources.from(rustDir.dir("src"), rustDir.file("Cargo.toml"), rustDir.file("Cargo.lock"), rustDir.dir(".cargo"))
        if (rustDir.file(".cargo/config.toml").asFile.exists()) sources.from(rootDir.resolve("../burrow/core/src"), rootDir.resolve("../burrow/core/Cargo.toml"))
        targets = listOf("arm64-v8a", "x86_64")
        profile = if (fast) "quick" else "release"
        platform = minAndroid
        ndk = androidComponents.sdkComponents.ndkDirectory.map { it.asFile.path }
        output = layout.buildDirectory.dir("rust/${variant.name}")
    }
    val bindings = tasks.register<KotlinBindings>("kotlinBindings$name") {
        crate = rustDir
        this.libraries = libraries.flatMap { it.output }
        output = layout.buildDirectory.dir("generated/uniffi/${variant.name}")
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(libraries, CargoLibraries::output)
    variant.sources.kotlin?.addGeneratedSourceDirectory(bindings, KotlinBindings::output)
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.tooling.preview)
    implementation(libs.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.process)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.work)
    implementation(libs.glance)
    implementation(libs.glance.material3)
    implementation(libs.graphics.shapes)
    implementation(libs.documentfile)
    implementation(libs.serialization.core)
    implementation(libs.coroutines)
    implementation(libs.jna) { artifact { type = "aar" } }
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.compose.test)
}
