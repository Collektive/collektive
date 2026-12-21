/*
 * Copyright (c) 2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

package it.unibo.collektive.stdlib.test

import it.unibo.collektive.aggregate.FieldEntry
import it.unibo.collektive.stdlib.fieldvmc.fieldVMC
import it.unibo.collektive.stdlib.fieldvmc.spawnAndDestroy
import it.unibo.collektive.stdlib.fieldvmc.spawnAngle
import it.unibo.collektive.stdlib.util.Point2D
import it.unibo.collektive.testing.Environment
import it.unibo.collektive.testing.Position
import it.unibo.collektive.testing.forEachPerformanceProfile
import it.unibo.collektive.testing.vonNeumannGrid
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
class FieldVMCTest {
    @Test
    fun `a chain forwards all the root resource to every node`() = forEachPerformanceProfile { profile ->
        vonNeumannGrid(5, 1, 0.0, profile) { fieldVMC(localId == 0, 1.0, 100.0) }.apply {
            repeat(10) { cycleInOrder() }
            assertTrue(nodes.all { it.value == 100.0 }, status().toString())
        }
    }

    @Test
    fun `resource is split among children proportionally to their success`() = forEachPerformanceProfile { profile ->
        vonNeumannGrid(3, 1, 0.0, profile) { fieldVMC(localId == 1, if (localId == 0) 1.0 else 3.0, 100.0) }.apply {
            repeat(10) { cycleInOrder() }
            assertEquals(mapOf(0 to 25.0, 1 to 100.0, 2 to 75.0), status())
        }
    }

    @Test
    fun `a custom parent selector changes the tree`() = forEachPerformanceProfile { profile ->
        // On a 2x2 grid rooted in 0, device 3 can pick either 1 or 2 as parent: whoever it picks gets more resource
        val preferHigherIds = compareBy<FieldEntry<Int, Double>>({ it.value }, { -it.id })
        vonNeumannGrid(2, 2, 0.0, profile) {
            fieldVMC(localId == 0, 1.0, 100.0, selectParent = preferHigherIds)
        }.apply {
            repeat(10) { cycleInOrder() }
            assertTrue(get(2).value > get(1).value, status().toString())
            assertEquals(get(2).value, get(3).value)
        }
    }

    @Test
    fun `the device with the most resource gets elected as root`() = forEachPerformanceProfile { profile ->
        vonNeumannGrid(5, 1, 0.0, profile) { fieldVMC(10.0, 1.0, localId.toDouble()) }.apply {
            repeat(20) { cycleInOrder() }
            assertTrue(nodes.all { it.value == 4.0 }, status().toString())
        }
    }

    @Test
    fun `an isolated device spawns at cloning range`() = forEachPerformanceProfile { profile ->
        val spawned = mutableListOf<Point2D>()
        Environment<Double>(profile).apply {
            addNode(Position(0.0, 0.0, 0.0), 0.0) {
                fieldVMC(true, 1.0, 100.0) { potential, localSuccess, success, resource ->
                    spawnAndDestroy(
                        potential = potential,
                        localSuccess = localSuccess,
                        success = success,
                        resource = resource,
                        position = Point2D(0.0 to 0.0),
                        now = Instant.fromEpochSeconds(0),
                        random = Random(0),
                        cloningRange = 5.0,
                        resourceLowerBound = 1000.0,
                        minSpawnWait = 10.seconds,
                        spawn = { spawned += it },
                        destroy = { error("a root must never be destroyed") },
                    )
                }
            }
            cycleInOrder()
        }
        assertEquals(1, spawned.size)
        assertTrue(abs(hypot(spawned.single().x, spawned.single().y) - 5.0) < 1e-9)
    }

    @Test
    fun `spawn angle avoids sectors narrower than the minimum arc`() {
        val random = Random(1)
        repeat(100) {
            // neighbors at 0 and π/2: with 3 max children, only the sector from π/2 to 2π is wide enough
            val angle = spawnAngle(listOf(0.0, PI / 2), 3, random)
            assertTrue(angle != null && angle in PI / 2..2 * PI, "$angle")
        }
        assertNull(spawnAngle(listOf(0.0, PI / 2, PI, 3 * PI / 2), 3, random))
    }
}
