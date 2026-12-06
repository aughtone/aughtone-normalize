import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig
import org.jetbrains.kotlin.gradle.tasks.KotlinCompileCommon

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.multiplatformLibrary)
    alias(libs.plugins.vanniktech.mavenPublish)
}

group = libs.versions.group.get()
version = libs.versions.versionName.get()

//noinspection WrongGradleMethod
kotlin {
    jvmToolchain(17)

    jvm()

    android {
        namespace = "io.github.aughtone.normalize.quodlibet"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }

        // Runs commonTest on Android as host tests. Without this AGP compiles the Android target and runs
        // none of its tests, so the frozen byte-stability corpora - the suite's record of what every
        // published policy produces - never ran on a published target at all.
        withHostTest {}
    }

    // See: https://kotlinlang.org/docs/js-project-setup.html
    //
    // Deliberately no `generateTypeScriptDefinitions()`. Only `@JsExport`ed declarations reach a `.d.ts`, and
    // nothing in this suite is exported, so the flag produced definitions for an empty surface - a published
    // artifact advertising a TypeScript API that was never built. The target stays published for Kotlin/JS
    // callers, who call the Kotlin API directly and need no export. Offering a TypeScript surface means
    // choosing and exporting one, which is permanent public API rather than a build flag.
    js {
        browser {
            webpackTask {
                output.libraryTarget = "commonjs2"
            }
        }
        useEsModules() // Enables ES2015 modules
    }
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            val rootDirPath = project.rootDir.path
            val projectDirPath = project.projectDir.path
            commonWebpackConfig {
                devServer = (devServer ?: KotlinWebpackConfig.DevServer()).apply {
                    static = (static ?: mutableListOf()).apply {
                        // Serve sources to debug inside browser
                        add(rootDirPath)
                        add(projectDirPath)
                    }
                }
            }
        }
    }
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "AONormalizeQuodlibet"
            isStatic = true
            binaryOption(
                "bundleId",
                "io.github.aughtone.normalize.quodlibet"
            )
            binaryOption(
                "bundleShortVersionString",
                libs.versions.versionName.get()
            )
        }
    }

    linuxX64()
    linuxArm64()

    // Native Windows. Nothing here touches a process, a path, a pipe or a terminal - the suite is
    // frozen tables and pure stdlib over them, with no `expect`/`actual` and no source set but
    // `commonMain` - so none of what usually fails to port from POSIX to Windows applies. Tests
    // compile and link here but can only be executed on Windows itself.
    mingwX64()

    // Native macOS, for command-line tools and native desktop apps. The code is all common, so the
    // target needs nothing of its own.
    macosArm64()

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":common"))
                // The email reader returns a domain as a real domain token, which needs the IDNA tables.
                // A caller using nothing from here that touches a domain does not ship them: unused code
                // is eliminated. Correctness is the default; weight is handled by the toolchain. See
                // ADR-0003, amended.
                api(project(":ubilibet"))
                api(libs.aughtone.types)
            }
        }
        val commonTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }

    // XXX Remove when this is resolved. This is a workaround.
    //  https://youtrack.jetbrains.com/issue/KT-66568/w-KLIB-resolver-The-same-uniquename...-found-in-more-than-one-library
    metadata {
        compilations.all {
            val compilationName = rootProject.name
            compileTaskProvider.configure {
                if (this is KotlinCompileCommon) {
                    moduleName = "${project.group}:${project.name}_$compilationName"
                }
            }
        }
    }
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)

    val hasInMemoryKey = project.hasProperty("signingInMemoryKey") ||
            project.hasProperty("signingInMemoryKeyId") ||
            project.hasProperty("signing.gnupg.keyName")

    if (hasInMemoryKey && !project.hasProperty("skip-signing")) {
        signAllPublications()
    }

    coordinates("io.github.aughtone.normalize", "quodlibet", version.toString())

    pom {
        name = "Aught One Normalize Quodlibet"
        description = "Deterministic, byte-stable normalizers that need no lookup table and no external dependency - email today, more to come - for the Aught One Normalize suite."
        inceptionYear = "2026"
        url = "https://github.com/aughtone/aughtone-normalize"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0"
                distribution = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }
        developers {
            developer {
                id = "bpappin"
                name = "bpappin"
                url = "https://github.com/bpappin"
            }
        }
        scm {
            url = "https://github.com/aughtone/aughtone-normalize"
            connection = "https://github.com/aughtone/aughtone-normalize.git"
            developerConnection = "git@github.com:aughtone/aughtone-normalize.git"
        }
    }
}
