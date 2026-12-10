/*
 * Copyright (c) 2023-2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

@file:OptIn(ExperimentalKotlinGradlePluginApi::class)

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.plugin.DetektPlugin
import dev.detekt.gradle.report.ReportMergeTask
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask
import org.jlleitschuh.gradle.ktlint.tasks.GenerateReportsTask
import org.jlleitschuh.gradle.ktlint.tasks.KtLintCheckTask
import org.jlleitschuh.gradle.ktlint.tasks.KtLintFormatTask

plugins {
    alias(libs.plugins.dokka)
    alias(libs.plugins.gitSemVer)
    alias(libs.plugins.kover)
    alias(libs.plugins.kotest)
    alias(libs.plugins.kotlin.qa)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.power.assert)
    alias(libs.plugins.publishOnCentral)
    alias(libs.plugins.taskTree)
    id("it.unibo.collektive.collektive-plugin")
}

val reportMerge = tasks.register<ReportMergeTask>("reportMerge") {
    group = "verification"
    description = "Merges the SARIF reports of all static analysis tools into a single file."
    output = project.layout.buildDirectory.file("reports/merge.sarif")
}

subprojects {
    project.version = rootProject.version
}

allprojects {
    group = "it.unibo.${rootProject.name}"

    repositories {
        mavenCentral()
    }

    with(rootProject.libs.plugins) {
        apply(plugin = dokka.id)
        apply(plugin = gitSemVer.id)
        apply(plugin = kotlin.qa.id)
        apply(plugin = kotlinx.serialization.id)
        apply(plugin = kover.id)
        apply(plugin = power.assert.id)
        apply(plugin = publishOnCentral.id)
        apply(plugin = taskTree.id)
    }
    apply(plugin = "it.unibo.collektive.collektive-plugin")

    /*
     * The Kotlin compiler (used in-process by some tests) reflectively reads every static field of some classes
     * (e.g., KtNodeTypes) expecting IElementType instances: the synthetic `$jacocoData` field added by Kover's
     * instrumentation makes it crash.
     */
    kover {
        currentProject {
            instrumentation {
                excludedClasses.add("org.jetbrains.kotlin.*")
            }
        }
    }

    powerAssert {
        val kotlinAssertions = listOf(
            "assert",
            "check",
            "checkNotNull",
            "require",
            "requireNotNull",
        )
        val testAssertions = listOf(
            "Contains",
            "ContentEquals",
            "Equals",
            "False",
            "Is",
            "IsNot",
            "NotEquals",
            "NotNull",
            "NotSame",
            "Null",
            "Same",
            "True",
        ).map { "test.assert$it" }
        functions = (kotlinAssertions + testAssertions).map { "kotlin.$it" }
    }

    signing {
        if (System.getenv("CI") == "true") {
            val signingKey = findProperty("signingKey")?.toString()
            val signingPassword = findProperty("signingPassword")?.toString()
            useInMemoryPgpKeys(signingKey, signingPassword)
        }
    }

    publishOnCentral {
        repoOwner = "Collektive"
        projectLongName = "collektive"
        projectDescription = "Aggregate Computing in Kotlin"
        licenseName = "Apache License 2.0"
        licenseUrl = "https://opensource.org/license/Apache-2.0/"
        publishing {
            publications {
                withType<MavenPublication>().configureEach {
                    pom {
                        developers {
                            developer {
                                name = "Elisa Tronetti"
                                email = "elisa.tronetti@studio.unibo.it"
                                url = "https://github.com/ElisaTronetti"
                            }
                            developer {
                                name = "Danilo Pianini"
                                email = "danilo.pianini@unibo.it"
                                url = "https://danilopianini.org"
                            }
                            developer {
                                name = "Nicolas Farabegoli"
                                email = "nicolas.farabegoli@unibo.it"
                                url = "https://nicolasfarabegoli.it"
                            }
                            developer {
                                name = "Angela Cortecchia"
                                email = "angela.cortecchia@studio.unibo.it"
                                url = "https://github.com/angelacorte"
                            }
                        }
                    }
                }
            }
        }
    }

    plugins.withType<DetektPlugin> {
        val detektTasks = tasks.withType<Detekt>()
            .matching { task ->
                task.name.let { it.endsWith("Main") || it.endsWith("Test") } &&
                    !task.name.contains("Baseline")
            }
        val detektAll = tasks.register("detektAll") {
            group = "verification"
            description = "Runs detekt on all the main and test source sets of this project."
            dependsOn(detektTasks)
        }
        tasks.check.configure {
            dependsOn(detektAll)
        }
    }

    tasks.withType<SourceTask>().matching { it is VerificationTask }.configureEach {
        finalizedBy(reportMerge)
        excludeGenerated()
    }
    // KtLint tasks are not SourceTasks nor VerificationTasks
    tasks.withType<BaseKtLintCheckTask>().configureEach { excludeGenerated() }

    tasks.withType<GenerateReportsTask>().configureEach { finalizedBy(reportMerge) }
    reportMerge {
        input.from(tasks.withType<Detekt>().map { it.reports.checkstyle.outputLocation })
        input.from(tasks.withType<GenerateReportsTask>().flatMap { it.reportsOutputDirectory.asFileTree.files })
    }
}

dependencies {
    listOf(
        "collektive-dsl",
        "collektive-stdlib",
        "alchemist-incarnation-collektive",
    ).forEach {
        kover(project(":$it"))
    }
}

kover {
    reports {
        filters {
            excludes {
                packages("it.unibo.collektive.stdlib.*")
            }
        }
    }
}

tasks {
    // Prevent publishing the root project (since is empty)
    withType<AbstractPublishToMaven>().configureEach { enabled = false }
    withType<GenerateModuleMetadata>().configureEach { enabled = false }

    fun <T : Task> T.dependsOnIncludedBuilds() = dependsOn(gradle.includedBuilds.map { it.task(":$name") })
    fun <T : Task> TaskProvider<T>.dependsOnIncludedBuilds() = configure { dependsOnIncludedBuilds() }
    fun <T : Task> TaskCollection<T>.dependsOnIncludedBuilds() = configureEach { dependsOnIncludedBuilds() }
    withType<KtLintFormatTask>().dependsOnIncludedBuilds()
    withType<KtLintCheckTask>().dependsOnIncludedBuilds()
    withType<Detekt>().dependsOnIncludedBuilds()
    build.dependsOnIncludedBuilds()
    check.dependsOnIncludedBuilds()
}
