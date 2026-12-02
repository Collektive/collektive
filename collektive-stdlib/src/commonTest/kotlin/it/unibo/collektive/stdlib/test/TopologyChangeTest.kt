/*
 * Copyright (c) 2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

package it.unibo.collektive.stdlib.test

import it.unibo.collektive.stdlib.spreading.gossipMax
import it.unibo.collektive.stdlib.spreading.hopGradientCast
import it.unibo.collektive.testing.forEachPerformanceProfile
import it.unibo.collektive.testing.mooreGrid
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Regression: in a fully connected 2x2 Moore grid, node 3 holds the max (or is the source),
 * so nodes 0, 1 and 2 all store the same path through 3. When node 3 leaves,
 * node 0's remaining neighbors (1 and 2) send exactly node 0's own state.
 *
 * Cause: when every neighbor value equals the local value, `Field.invoke` returned a `ConstantField`,
 * whose `default` was always the local value. The `null` default passed by `share(null, …)` /
 * `exchange(null, …)` was lost, and the check in `sortedNonLoopingPaths` failed with
 * "Invalid neighbor data in nonLoopingPaths, the field default must be null".
 */
class TopologyChangeTest {

    @Test
    fun `gossipMax survives the max holder leaving`() = forEachPerformanceProfile { profile ->
        val env = mooreGrid(2, 2, 0, profile) { gossipMax(localId) }
        repeat(3) { env.cycleInOrder() }
        assertEquals(setOf(3), env.status().values.toSet())
        env.removeNode(3)
        // before the fix, node 0 crashes in the second round, once node 3's last message expires
        repeat(ROUNDS_AFTER_REMOVAL) { env.cycleInOrder() }
        assertEquals(setOf(2), env.status().values.toSet())
    }

    @Test
    fun `hopGradientCast survives the source leaving`() = forEachPerformanceProfile { profile ->
        val env = mooreGrid(2, 2, 0, profile) { hopGradientCast(source = localId == 3, local = localId) }
        repeat(3) { env.cycleInOrder() }
        assertEquals(setOf(3), env.status().values.toSet())
        env.removeNode(3)
        repeat(ROUNDS_AFTER_REMOVAL) { env.cycleInOrder() }
        // with no source left, every node falls back to its local value
        assertEquals(mapOf(0 to 0, 1 to 1, 2 to 2), env.status())
    }

    private companion object {
        // stale paths through node 3 grow by one hop per round and are dropped once they would loop
        const val ROUNDS_AFTER_REMOVAL = 10
    }
}
