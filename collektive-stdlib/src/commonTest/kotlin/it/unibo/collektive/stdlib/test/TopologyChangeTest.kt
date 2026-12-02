/*
 * Copyright (c) 2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

package it.unibo.collektive.stdlib.test

import it.unibo.collektive.aggregate.alignment.PerformanceProfile
import it.unibo.collektive.aggregate.api.Aggregate
import it.unibo.collektive.stdlib.spreading.gossipMax
import it.unibo.collektive.stdlib.spreading.hopGradientCast
import it.unibo.collektive.testing.Environment
import it.unibo.collektive.testing.Position
import it.unibo.collektive.testing.forEachPerformanceProfile
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Regression: nodes 0, 1 and 2 are fully connected, then the 0-1 link is cut.
 * Node 0's only neighbor (2) then holds exactly node 0's own path through 1.
 *
 * Cause: when every neighbor value equals the local value, `Field.invoke` returned a `ConstantField`,
 * whose `default` was always the local value. The `null` default passed by `share(null, …)` /
 * `exchange(null, …)` was lost, and the check in `sortedNonLoopingPaths` failed with
 * "Invalid neighbor data in nonLoopingPaths, the field default must be null".
 */
class TopologyChangeTest {

    private fun triangleThenCut(profile: PerformanceProfile, expected: Int, program: Aggregate<Int>.() -> Int) {
        var cut = false
        val env = Environment<Int>(profile) { _, a, b -> !(cut && setOf(a.id, b.id) == setOf(0, 1)) }
        repeat(3) { id -> env.addNode(Position(id.toDouble(), 0.0, 0.0), 0) { program() } }
        repeat(3) { env.cycleInOrder() }
        assertEquals(setOf(expected), env.status().values.toSet(), "not converged before the cut")
        cut = true
        // with retainTime = 1, node 0 drops node 1's last message at the second round after the cut
        repeat(3) { env.cycleInOrder() }
        assertEquals(setOf(expected), env.status().values.toSet())
    }

    @Test
    fun `gossipMax survives cutting a link between two converged nodes`() = forEachPerformanceProfile { profile ->
        val values = mapOf(0 to 0, 1 to 10, 2 to 0)
        triangleThenCut(profile, expected = 10) { gossipMax(values.getValue(localId)) }
    }

    @Test
    fun `hopGradientCast survives cutting the link to the source`() = forEachPerformanceProfile { profile ->
        triangleThenCut(profile, expected = 1) { hopGradientCast(source = localId == 1, local = localId) }
    }
}
