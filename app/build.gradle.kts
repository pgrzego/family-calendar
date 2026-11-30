plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Type-safe navigation routes are @Serializable classes.
    alias(libs.plugins.kotlin.serialization)
}

// Release signing comes from ~/.gradle/gradle.properties, never from the repo (doc/coding-rules.md).
val releaseStoreFile: String? = providers.gradleProperty("famcal.release.storeFile").orNull

// Which build this is (doc/coding-rules.md, Build and release). Empty if git isn't available.
fun git(vararg args: String): String =
    try {
        providers.exec {
            commandLine("git", *args)
            workingDir(rootDir)
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
    } catch (e: Exception) {
        ""
    }

// The build number is the number of commits, so every commit installs as a newer build.
val buildNumber = git("rev-list", "--count", "HEAD").toIntOrNull() ?: 1
val gitCommit = git("rev-parse", "--short=7", "HEAD")
val gitChanged = git("status", "--porcelain", "--untracked-files=no").isNotEmpty()

android {
    namespace = "pl.pandadev.calendar"
    compileSdk = 37

    defaultConfig {
        applicationId = "pl.pandadev.calendar"
        minSdk = 33
        targetSdk = 37
        versionCode = buildNumber
        versionName = "0.1.0"
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        // Not a constant, like AGP's DEBUG, so code that checks it doesn't warn about dead branches.
        buildConfigField("boolean", "GIT_CHANGED", "Boolean.parseBoolean(\"$gitChanged\")")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = providers.gradleProperty("famcal.release.storePassword").get()
                keyAlias = providers.gradleProperty("famcal.release.keyAlias").get()
                keyPassword = providers.gradleProperty("famcal.release.keyPassword").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            // Separate app and data on the phone, so development never touches the family's real data.
            applicationIdSuffix = ".debug"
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

    lint {
        lintConfig = rootProject.file("config/lint.xml")
        abortOnError = true
        checkDependencies = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Duplicate metadata in the storage client's dependencies; not needed at run time.
            excludes += "/META-INF/{INDEX.LIST,DEPENDENCIES}"
        }
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(project(":data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
