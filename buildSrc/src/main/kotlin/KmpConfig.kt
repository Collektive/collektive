/*
 * Copyright (c) 2025, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.api.tasks.util.PatternFilterable
import org.gradle.kotlin.dsl.assign
import org.gradle.kotlin.dsl.getByType
import org.gradle.plugin.use.PluginDependency
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinDependencyHandler
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import kotlin.time.Duration.Companion.minutes
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.dsl.KotlinJsSubTargetDsl

val Provider<PluginDependency>.id: String get() = get().pluginId

inline fun <reified ProjectType : KotlinProjectExtension> Project.kotlin(configuration: ProjectType.() -> Unit) =
    extensions.getByType<ProjectType>().configuration()

fun PatternFilterable.excludeGenerated() {
    exclude { it.file.absolutePath.contains("generated", ignoreCase = true) }
}

fun Project.kotlinJvm(configuration: KotlinJvmProjectExtension.() -> Unit) = kotlin(configuration)

fun Project.kotlinMultiplatform(configuration: KotlinMultiplatformExtension.() -> Unit) = kotlin(configuration)

fun KotlinDependencyHandler.collektive(project: String): ProjectDependency = project(":collektive-$project")

fun DependencyHandler.collektive(project: String) = project(":collektive-$project")

@OptIn(ExperimentalKotlinGradlePluginApi::class)
fun Project.configureKotlinMultiplatform() {
    with(extensions.getByType<KotlinMultiplatformExtension>()) {
        compilerOptions {
            allWarningsAsErrors = true
        }
        jvm {
            compilerOptions {
                jvmTarget = JvmTarget.JVM_1_8
            }
            testRuns.getByName("test").executionTask.configure {
                useJUnitPlatform()
                filter {
                    isFailOnNoMatchingTests = false
                }
                testLogging {
                    showExceptions = true
                    events = setOf(
                        TestLogEvent.FAILED,
                        TestLogEvent.PASSED,
                    )
                    exceptionFormat = TestExceptionFormat.FULL
                }
            }
        }
        val testTimeout = 60.minutes.inWholeMilliseconds
        fun KotlinJsSubTargetDsl.withMocha() = testTask {
            useMocha {
                timeout = testTimeout.toString()
            }
        }
        // Wasm browser tests ignore useMocha and run in Karma, whose timeouts can only be set via JS
        fun KotlinJsSubTargetDsl.withKarma() = testTask {
            useKarma {
                useChromeHeadless()
                useConfigDirectory(temporaryDir)
            }
            doFirst {
                temporaryDir.resolve("timeouts.js").writeText(
                    "config.set({ client: { mocha: { timeout: $testTimeout } }, " +
                        "browserNoActivityTimeout: $testTimeout, pingTimeout: $testTimeout });",
                )
            }
        }
        js {
            browser { withMocha() }
            nodejs { withMocha() }
            binaries.library()
        }
        wasmJs {
            browser { withKarma() }
            nodejs()
            d8()
            binaries.library()
        }
        @OptIn(ExperimentalWasmDsl::class)
        wasmWasi {
            wasmtime()
            binaries.library()
        }
        val nativeSetup: KotlinNativeTarget.() -> Unit = {
            binaries {
//                sharedLib()
//                staticLib()
            }
        }

        applyDefaultHierarchyTemplate()

        linuxX64(nativeSetup)
        linuxArm64(nativeSetup)

        mingwX64(nativeSetup)

        macosArm64(nativeSetup)
        iosArm64(nativeSetup)
        iosSimulatorArm64(nativeSetup)
        iosX64(nativeSetup)
        tvosArm64(nativeSetup)
        tvosSimulatorArm64(nativeSetup)
        watchosArm64(nativeSetup)
        watchosDeviceArm64(nativeSetup)
        watchosSimulatorArm64(nativeSetup)
    }
}
