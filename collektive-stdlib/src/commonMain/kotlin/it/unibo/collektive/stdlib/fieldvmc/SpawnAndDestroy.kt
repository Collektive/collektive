/*
 * Copyright (c) 2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

@file:OptIn(ExperimentalTime::class)

package it.unibo.collektive.stdlib.fieldvmc

import it.unibo.collektive.aggregate.FieldEntry
import it.unibo.collektive.aggregate.api.Aggregate
import it.unibo.collektive.aggregate.api.neighboring
import it.unibo.collektive.aggregate.values
import it.unibo.collektive.stdlib.accumulation.findParent
import it.unibo.collektive.stdlib.collapse.countMatching
import it.unibo.collektive.stdlib.util.Point2D
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * The spawn and destroy policy of FieldVMC, meant to be used as the `lifecycle` of [fieldVMC]
 * (pass it the `potential`, `localSuccess`, `success`, and `resource` received there).
 *
 * Children are counted along the tree built with [selectParent]: pass the same one given to [fieldVMC].
 * The device tracks when its potential, local success, success, and resource last changed, as of [now]:
 * - a non-root leaf receiving less than [resourceLowerBound] resource, unchanged since its last round,
 *   calls [destroy];
 * - a device with fewer than [maxChildren] children, whose resource split among itself, its children,
 *   and a new child would stay above [resourceLowerBound], calls [spawn] with a position at [cloningRange]
 *   from its [position], chosen by [spawnAngle]. It does so only if it was stable in the previous round
 *   and nothing changed for at least [minSpawnWait].
 *   An isolated device always spawns, to allow germination from a single seed.
 */
inline fun <reified ID : Comparable<ID>> Aggregate<ID>.spawnAndDestroy(
    potential: Double,
    localSuccess: Double,
    success: Double,
    resource: Double,
    position: Point2D,
    now: Instant,
    random: Random,
    cloningRange: Double,
    resourceLowerBound: Double,
    minSpawnWait: Duration,
    maxChildren: Int = 3,
    selectParent: Comparator<FieldEntry<ID, Double>> = vmcParentSelector(),
    crossinline spawn: (Point2D) -> Unit,
    crossinline destroy: () -> Unit,
) {
    val parent = findParent(potential, selectParent)
    val children = neighboring(parent).neighbors.values.countMatching { it == localId }
    val neighborPositions = neighboring(position).neighbors.values.list
    val observed = listOf(potential, localSuccess, success, resource)
    val (lastChanged, _) = evolve(now to observed) { last ->
        last.takeIf { (_, lastObserved) -> lastObserved == observed } ?: (now to observed)
    }
    val enoughTime = now > lastChanged + minSpawnWait
    val unchangedSinceLastRound = now > lastChanged
    val shouldDestroy = potential > 0.0 && children == 0 && resource < resourceLowerBound && unchangedSinceLastRound
    val canSpawn = resource / (2 + children) > resourceLowerBound && children < maxChildren && enoughTime
    evolve(Stability()) { previous ->
        when {
            shouldDestroy -> Stability().also { destroy() }
            neighborPositions.isEmpty() || canSpawn && previous.isStable -> {
                val neighborAngles = neighborPositions.map { it - position }.map { (dx, dy) -> atan2(dy, dx) }
                spawnAngle(neighborAngles, maxChildren, random)
                    ?.let { angle ->
                        spawn(position + Point2D(cos(angle) to sin(angle)) * cloningRange)
                        Stability(spawnStable = false, destroyStable = previous.destroyStable)
                    }
                    ?: Stability(spawnStable = true, destroyStable = true)
            }
            else -> Stability(spawnStable = enoughTime, destroyStable = unchangedSinceLastRound)
        }
    }
}

/**
 * Whether, in the last round, the device was stable enough to spawn ([spawnStable]) and to be destroyed
 * ([destroyStable]).
 */
@PublishedApi
internal data class Stability(val spawnStable: Boolean = false, val destroyStable: Boolean = false) {
    /**
     * Whether the device is stable both for spawning and for being destroyed.
     */
    val isStable: Boolean get() = spawnStable && destroyStable
}

/**
 * Picks the angle at which to spawn a new device, given the [neighborAngles] around it:
 * the circle is split into sectors delimited by the neighbors, sectors narrower than 2π/[maxChildren] are
 * discarded, one is picked with probability proportional to its width, and the angle is drawn from a Gaussian
 * centred in it with standard deviation π/[maxChildren]. With no neighbors, the angle is uniformly random.
 *
 * Returns null if there is no room for a new device.
 */
@PublishedApi
internal fun spawnAngle(neighborAngles: List<Double>, maxChildren: Int, random: Random): Double? {
    if (neighborAngles.isEmpty()) return random.nextDouble(2 * PI)
    val sorted = neighborAngles.sorted()
    val freeSectors = (sorted + (sorted.first() + 2 * PI))
        .zipWithNext { from, to -> from to to - from }
        .filter { (_, arc) -> arc >= 2 * PI / maxChildren }
        .ifEmpty { return null }
    val cumulativeArcs = freeSectors.map { (_, arc) -> arc }.runningReduce(Double::plus)
    val target = random.nextDouble(cumulativeArcs.last())
    val (from, arc) = freeSectors[cumulativeArcs.indexOfFirst { target < it }]
    return (from + arc / 2 + random.nextGaussian() * PI / maxChildren).coerceIn(from, from + arc)
}

/**
 * A standard normal sample, via the Box-Muller transform.
 */
private fun Random.nextGaussian(): Double = sqrt(-2 * ln(1 - nextDouble())) * cos(2 * PI * nextDouble())
