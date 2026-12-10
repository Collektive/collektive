/*
 * Copyright (c) 2023-2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent

plugins {
    java
    alias(libs.plugins.multiJvmTesting)
}

apply(plugin = libs.plugins.kotlin.jvm.id)

multiJvm {
    // Kotlin 2.5.0+ requires Java 17+.
    jvmVersionForCompilation = 17
    testByDefaultWith(provider { allLtsVersions })
}

kotlinJvm {
    sourceSets {
        main {
            dependencies {
                implementation("it.unibo.collektive:collektive-compiler-plugin:${project.version}")
                implementation(libs.bundles.kotlin.compiler)
                implementation(libs.slf4j)
            }
        }
        test {
            dependencies {
                implementation(collektive("dsl"))
                implementation(rootProject.libs.kotest.runner.junit5)
            }
        }
    }
    tasks.withType<Test> {
        useJUnitPlatform()
        testLogging {
            showExceptions = true
            events = setOf(TestLogEvent.FAILED, TestLogEvent.PASSED)
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
}
