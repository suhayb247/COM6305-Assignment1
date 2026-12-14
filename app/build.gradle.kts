import java.security.KeyStore
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // KSP runs Room's annotation processor at compile time (see room-compiler below).
    alias(libs.plugins.ksp)
}

// SR-15: release signing comes ONLY from environment variables. In CI they are filled
// from GitHub Secrets (see .github/workflows/android-ci.yml and
// docs/R4-deployment/signing.md). Nothing about the key is written in this file or
// anywhere in git. If any of the four is missing, the release build is left unsigned
// (app-release-unsigned.apk), which Android refuses to install.
val signingEnv = listOf(
    "HOSPICECARE_KEYSTORE_PATH",
    "HOSPICECARE_KEYSTORE_PASSWORD",
    "HOSPICECARE_KEY_ALIAS",
    "HOSPICECARE_KEY_PASSWORD",
).map { providers.environmentVariable(it).orNull }
val (keystorePath, keystorePassword, releaseKeyAlias, releaseKeyPassword) = signingEnv
val hasReleaseSigning = signingEnv.all { !it.isNullOrBlank() }

// SR-16: the SHA-256 digest of the release certificate, read from the same keystore.
// IntegrityChecker compares the installed APK's certificate with it, to spot a
// repackaged (re-signed) app. A certificate digest is public information (anyone can
// read it from the APK), so it is safe in BuildConfig. Empty when unsigned: the check
// is then skipped, because there is nothing to compare with.
val releaseCertSha256: String = if (hasReleaseSigning) {
    val keyStore = KeyStore.getInstance(file(keystorePath!!), keystorePassword!!.toCharArray())
    val cert = keyStore.getCertificate(releaseKeyAlias)
        ?: throw GradleException("HOSPICECARE_KEY_ALIAS was not found in the release keystore")
    MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        .joinToString("") { "%02x".format(it) }
} else {
    ""
}

android {
    namespace = "com.eastwest.hospicecare"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.eastwest.hospicecare"
        // Android 10. Raised from 26 in R4 after the MobSF scan ("App can be installed on
        // a vulnerable Android version"): Android 8/9 no longer get security patches.
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        // SR-12 evidence override. FLAG_SECURE blocks screenshots, so to capture evidence
        // screenshots of a debug build, build it with
        //   ./gradlew :app:installDebug -Phospicecare.allowScreenCapture=true
        // Without that flag, debug builds block capture too (the default is OFF).
        debug {
            val allowCapture = providers.gradleProperty("hospicecare.allowScreenCapture").orNull == "true"
            buildConfigField("boolean", "ALLOW_SCREEN_CAPTURE", allowCapture.toString())
            // Debug builds use the Android Studio debug key: no signature check.
            buildConfigField("String", "EXPECTED_CERT_SHA256", "\"\"")
        }
        release {
            // Hard-wired: no property can switch FLAG_SECURE off in a release build.
            buildConfigField("boolean", "ALLOW_SCREEN_CAPTURE", "false")
            buildConfigField("String", "EXPECTED_CERT_SHA256", "\"$releaseCertSha256\"")
            // Signed only when all four HOSPICECARE_* variables are set (see top of file).
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            // SR-15 / T05: a release APK must not be debuggable (no jdwp attach, no run-as).
            isDebuggable = false
            // R8 (AGP 9 DSL): shrinks, optimises and obfuscates (renames) classes.
            // No packageScope: R8 must cover the WHOLE app, including our own
            // com.eastwest.hospicecare code. The R3 setting limited it to androidx/kotlin,
            // which left every app class name readable in the APK.
            // Room and SQLCipher ship their own keep rules inside their AARs, and Compose
            // needs none; our own rules are in src/main/keepRules/rules.keep.
            optimization {
                enable = true
            }
        }
        // Local check that the R8-processed release code actually starts, without
        // touching the installed debug app and its demo data:
        //   ./gradlew :app:installReleaseSmoke
        // Same code, R8 settings and BuildConfig as release, but a different
        // application ID (".smoke", so it installs alongside as a separate app) and the
        // debug key, so no release keystore is needed. Never distributed; CI ignores it.
        // If the HOSPICECARE_* variables are set when you build it, it also inherits the
        // release certificate digest, so the login screen shows the "signature does not
        // match" warning: a safe way to demonstrate the repackaging check (SR-16).
        create("releaseSmoke") {
            initWith(getByName("release"))
            applicationIdSuffix = ".smoke"
            signingConfig = signingConfigs.getByName("debug")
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
    // Android Lint (run in CI on every push). abortOnError: any lint ERROR fails the build.
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // Security checks promoted from warning to error, so CI fails if one appears:
        // debuggable hard-coded in the manifest, trust-all TLS, WebView JavaScript,
        // exported components without a permission, insecure network config.
        error += setOf(
            "HardcodedDebugMode",
            "TrustAllX509TrustManager",
            "BadHostnameVerifier",
            "SetJavaScriptEnabled",
            "ExportedService",
            "ExportedContentProvider",
            "ExportedReceiver",
            "InsecureBaseConfiguration",
            "UnsafeProtectedBroadcastReceiver",
        )
        // "A newer version is available": Dependabot already raises a PR for each one,
        // so lint repeating it only hides the findings that matter.
        disable += setOf("GradleDependency", "NewerVersionAvailable")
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

// SR-10: no logging in app code. Fails the build if a source file in src/main calls
// android.util.Log, println/print, System.out/err or printStackTrace, because any of
// them can put patient data, passwords or keys into Logcat. It runs before every
// build (preBuild), so it fails locally, in lint and in CI alike. Comment lines are
// skipped so the rule itself can be documented. Plain Gradle, no extra plugin:
// Android Lint has no built-in "no Log calls" check, and a custom lint rule or
// detekt would each add a dependency for one regular expression.
val checkNoLogging = tasks.register("checkNoLogging") {
    description = "Fails if app code writes to Logcat or stdout (SR-10)."
    group = "verification"
    val sources = fileTree("src/main/java") { include("**/*.kt", "**/*.java") }
    val marker = layout.buildDirectory.file("checkNoLogging/passed")
    inputs.files(sources)
    outputs.file(marker) // lets Gradle skip the scan when no source changed
    doLast {
        val forbidden = Regex(
            """\bLog\.(v|d|i|w|e|wtf|println)\s*\(|\bprintln\s*\(|\bprint\s*\(|System\.(out|err)\b|\.printStackTrace\s*\(""",
        )
        val hits = sources.files.sorted().flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                val code = line.trim()
                val isComment = code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")
                if (!isComment && forbidden.containsMatchIn(line)) "${file.name}:${i + 1}: $code" else null
            }
        }
        if (hits.isNotEmpty()) {
            throw GradleException("Logging is not allowed in app code (SR-10):\n" + hits.joinToString("\n"))
        }
        marker.get().asFile.apply { parentFile.mkdirs(); writeText("ok") }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkNoLogging) }

// Make a crashed instrumented run fail the build.
// If the app process dies before any test starts (e.g. a crash in Application.onCreate),
// AGP writes a single "testRunFailed" entry to the JUnit XML but still treats the task
// as passed, so Gradle printed BUILD SUCCESSFUL although no test ran. This task reads
// the XML after every connectedDebugAndroidTest run and fails if the run crashed, any
// test failed, or no tests ran at all. It reads files only (no adb), so it costs nothing.
val connectedResultsDir = layout.buildDirectory.dir("outputs/androidTest-results/connected/debug")
val verifyConnectedDebugAndroidTest = tasks.register("verifyConnectedDebugAndroidTest") {
    description = "Fails the build if the connected debug test run crashed or ran no tests."
    group = "verification"
    val dir = connectedResultsDir // a Provider, so the configuration cache can store it
    doLast {
        val reports = dir.get().asFile.listFiles { f -> f.name.startsWith("TEST-") && f.name.endsWith(".xml") }
            .orEmpty()
        if (reports.isEmpty()) throw GradleException("No instrumented test report in ${dir.get().asFile}")
        for (report in reports) {
            val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report)
            val root = doc.documentElement // <testsuites tests=".." failures=".." errors="..">
            val tests = root.getAttribute("tests").toIntOrNull() ?: 0
            val failures = root.getAttribute("failures").toIntOrNull() ?: 0
            val errors = root.getAttribute("errors").toIntOrNull() ?: 0
            val cases = doc.getElementsByTagName("testcase")
            val runFailed = (0 until cases.length).any {
                (cases.item(it) as org.w3c.dom.Element).getAttribute("name") == "testRunFailed"
            }
            when {
                runFailed -> throw GradleException("Instrumented test run crashed (testRunFailed) in ${report.name}; see adb logcat -b crash")
                tests == 0 -> throw GradleException("No instrumented tests ran (${report.name})")
                failures + errors > 0 -> throw GradleException("$failures failed, $errors errors of $tests instrumented tests (${report.name})")
                else -> logger.lifecycle("Instrumented tests: $tests run, 0 failed (${report.name})")
            }
        }
    }
}
// finalizedBy: runs right after the test task, even when that task itself fails.
tasks.matching { it.name == "connectedDebugAndroidTest" }.configureEach {
    finalizedBy(verifyConnectedDebugAndroidTest)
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