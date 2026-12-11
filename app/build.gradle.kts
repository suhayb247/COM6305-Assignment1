plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // KSP runs Room's annotation processor at compile time (see room-compiler below).
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.eastwest.hospicecare"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.eastwest.hospicecare"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // SR-12 evidence override. FLAG_SECURE blocks screenshots, so to capture evidence
        // screenshots of a debug build, build it with
        //   ./gradlew :app:installDebug -Phospicecare.allowScreenCapture=true
        // Without that flag, debug builds block capture too (the default is OFF).
        debug {
            val allowCapture = providers.gradleProperty("hospicecare.allowScreenCapture").orNull == "true"
            buildConfigField("boolean", "ALLOW_SCREEN_CAPTURE", allowCapture.toString())
        }
        release {
            // Hard-wired: no property can switch FLAG_SECURE off in a release build.
            buildConfigField("boolean", "ALLOW_SCREEN_CAPTURE", "false")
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
    buildFeatures {
        compose = true
        buildConfig = true // BuildConfig.ALLOW_SCREEN_CAPTURE (SR-12, debug evidence only)
    }
    // MigrationTestHelper reads the exported schema JSON files from the test APK's assets.
    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// Room writes a JSON copy of each schema version to app/schemas/. It is committed to git
// so schema changes are visible in code review and future migrations can be tested.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Room: typed, parameterised access to SQLite (SR-08). room-runtime is the library
    // the app ships; it includes coroutine (suspend) and Flow support.
    implementation(libs.androidx.room.runtime)
    // room-compiler runs only at build time (via KSP). It checks every @Query against
    // the schema and generates the DAO code, so a typo in SQL fails the build instead
    // of crashing at runtime. It is not packaged into the APK.
    ksp(libs.androidx.room.compiler)

    // SQLCipher for Android (Zetetic, Community Edition, BSD-style licence): a build of
    // SQLite that encrypts every page of the database file with AES-256 (US-17, SR-06).
    // Its SupportOpenHelperFactory plugs into Room, so entities and DAOs do not change.
    // This is the maintained artifact; the older net.zetetic:android-database-sqlcipher
    // is end-of-life. Ships its own R8 keep rules (proguard.txt in the AAR).
    implementation(libs.sqlcipher.android)
    // The SupportSQLite interfaces SQLCipher implements. Room already brings 2.6.2;
    // SQLCipher 4.21.0 is built against 2.7.0, so we state that version openly rather
    // than let Gradle upgrade it silently. androidx keeps binary compatibility within
    // a major version, so Room 2.8.5 works with it.
    implementation(libs.androidx.sqlite)

    // Navigation between screens, including clearing the back stack on logout.
    implementation(libs.androidx.navigation.compose)
    // viewModel() and viewModelFactory { } for Compose: ViewModels survive rotation
    // and get their dependencies from AppContainer (manual DI, no Hilt).
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    testImplementation(libs.junit)
    // Test-only: replaces Android's main thread so ViewModels can run in JVM unit tests.
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    // Test-only (not in the APK): MigrationTestHelper builds a real v1 database on a
    // device, runs MIGRATION_1_2 and checks the result matches schemas/2.json.
    androidTestImplementation(libs.androidx.room.testing)
    // Debug-only, for the migration test: room-testing reads schemas/2.json with
    // kotlinx-serialization-json 1.8.1, but androidx.savedstate brings core 1.7.3.
    // Instrumented tests run inside the debug app, and AGP pins the androidTest
    // classpath to the app's versions, so the alignment must be on the debug app.
    // The BOM only sets versions; release still resolves 1.7.3.
    debugImplementation(platform(libs.kotlinx.serialization.bom))
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}