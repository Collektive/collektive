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
 * What a device knows when deciding whether to spawn a new device or to be destroyed (see [spawnAndDestroy]).
 *
 * @property potential the distance from the root of the device tree.
 * @property localSuccess the success perceived by the device.
 * @property success the success collected from the device subtree.
 * @property resource the resource received by the device.
 * @property children how many neighbors picked the device as parent.
 * @property neighbors how many neighbors the device has.
 * @property unchangedFor for how long [potential], [localSuccess], [success], and [resource] stayed the same.
 * @property unchangedForLastRound [unchangedFor] as of the previous round ([Duration.ZERO] in the first one).
 * @property spawnedLastRound whether the device spawned a new one in the previous round.
 */
data class LifecycleState(
    val potential: Double,
    val localSuccess: Double,
    val success: Double,
    val resource: Double,
    val children: Int,
    val neighbors: Int,
    val unchangedFor: Duration,
    val unchangedForLastRound: Duration,
    val spawnedLastRound: Boolean,
)

/**
 * Decides, given its [LifecycleState], whether a device should spawn a new one or be destroyed.
 * `{ false }` disables the corresponding action.
 */
typealias LifecycleRule = (LifecycleState) -> Boolean

/**
 * Chooses where a device at `position` spawns a new one, given the `neighborPositions` around it.
 * Returns null if there is no room for a new device.
 */
typealias SpawnStrategy = (position: Point2D, neighborPositions: List<Point2D>) -> Point2D?

/**
 * The default spawning rule of FieldVMC: a device spawns if it has fewer than [maxChildren] children,
 * its resource split among itself, its children, and a new child would stay above [resourceLowerBound],
 * and nothing changed for at least [minSpawnWait], already as of the previous round, in which it did not spawn.
 * An isolated device always spawns, to allow germination from a single seed.
 */
fun spawnWhenStableWithEnoughResource(
    resourceLowerBound: Double,
    minSpawnWait: Duration,
    maxChildren: Int = 3,
): LifecycleRule = { state ->
    state.neighbors == 0 ||
        state.resource / (2 + state.children) > resourceLowerBound &&
        state.children < maxChildren &&
        state.unchangedFor > minSpawnWait &&
        state.unchangedForLastRound > minSpawnWait &&
        !state.spawnedLastRound
}

/**
 * The default destruction rule of FieldVMC: a non-root leaf is destroyed if it receives less than
 * [resourceLowerBound] resource, and nothing changed since its previous round.
 */
fun destroyStarvedLeaves(resourceLowerBound: Double): LifecycleRule = { state ->
    state.potential > 0.0 &&
        state.children == 0 &&
        state.resource < resourceLowerBound &&
        state.unchangedFor > Duration.ZERO
}

/**
 * The default [SpawnStrategy] of FieldVMC: spawns at [cloningRange] from the device,
 * at an angle chosen by [spawnAngle] with [maxChildren] and [random].
 */
fun angularSpawning(cloningRange: Double, maxChildren: Int, random: Random): SpawnStrategy = { position, neighbors ->
    val neighborAngles = neighbors.map { it - position }.map { [dx, dy] -> atan2(dy, dx) }
    spawnAngle(neighborAngles, maxChildren, random)?.let { angle ->
        position + Point2D(cos(angle) to sin(angle)) * cloningRange
    }
}

/**
 * The spawn and destroy policy of FieldVMC, meant to be used as the `lifecycle` of [fieldVMC]
 * (pass it the `potential`, `localSuccess`, `success`, and `resource` received there).
 *
 * By default, devices spawn according to [spawnWhenStableWithEnoughResource],
 * where [angularSpawning] says (at [cloningRange], using [random]),
 * and are destroyed according to [destroyStarvedLeaves], all configured with
 * [resourceLowerBound], [minSpawnWait], and [maxChildren].
 * Any of [shouldSpawn], [shouldDestroy], and [spawnStrategy] can be replaced, e.g., `shouldDestroy = { false }`
 * keeps spawning but disables destruction.
 * See the other [spawnAndDestroy] overload for the meaning of the remaining parameters.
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
    noinline shouldSpawn: LifecycleRule =
        spawnWhenStableWithEnoughResource(resourceLowerBound, minSpawnWait, maxChildren),
    noinline shouldDestroy: LifecycleRule = destroyStarvedLeaves(resourceLowerBound),
    noinline spawnStrategy: SpawnStrategy = angularSpawning(cloningRange, maxChildren, random),
    crossinline spawn: (Point2D) -> Unit,
    crossinline destroy: () -> Unit,
): Unit = spawnAndDestroy(
    potential = potential,
    localSuccess = localSuccess,
    success = success,
    resource = resource,
    position = position,
    now = now,
    selectParent = selectParent,
    shouldSpawn = shouldSpawn,
    shouldDestroy = shouldDestroy,
    spawnStrategy = spawnStrategy,
    spawn = spawn,
    destroy = destroy,
)

/**
 * Spawns and destroys devices according to fully custom rules, meant to be used as the `lifecycle` of [fieldVMC]
 * (pass it the `potential`, `localSuccess`, `success`, and `resource` received there).
 *
 * Each round, the device builds its [LifecycleState], counting children along the tree built with
 * [selectParent] (pass the same one given to [fieldVMC]) and timing changes with [now].
 * If [shouldDestroy] holds, it calls [destroy]; otherwise, if [shouldSpawn] holds,
 * it calls [spawn] with the position chosen by [spawnStrategy] from its [position] and its neighbors' ones.
 */
inline fun <reified ID : Comparable<ID>> Aggregate<ID>.spawnAndDestroy(
    potential: Double,
    localSuccess: Double,
    success: Double,
    resource: Double,
    position: Point2D,
    now: Instant,
    selectParent: Comparator<FieldEntry<ID, Double>> = vmcParentSelector(),
    noinline shouldSpawn: LifecycleRule,
    noinline shouldDestroy: LifecycleRule,
    noinline spawnStrategy: SpawnStrategy,
    crossinline spawn: (Point2D) -> Unit,
    crossinline destroy: () -> Unit,
) {
    val parent = findParent(potential, selectParent)
    val children = neighboring(parent).neighbors.values.countMatching { it == localId }
    val neighborPositions = neighboring(position).neighbors.values.list
    val observed = listOf(potential, localSuccess, success, resource)
    val [lastChanged, _] = evolve(now to observed) { last ->
        last.takeIf { [_, lastObserved] -> lastObserved == observed } ?: (now to observed)
    }
    val unchangedFor = now - lastChanged
    evolve(LastRound()) { (val unchangedFor1 = unchangedFor, val spawned1 = spawned) ->
        val state = LifecycleState(
            potential = potential,
            localSuccess = localSuccess,
            success = success,
            resource = resource,
            children = children,
            neighbors = neighborPositions.size,
            unchangedFor = unchangedFor,
            unchangedForLastRound = unchangedFor1,
            spawnedLastRound = spawned1,
        )
        val spawned = when {
            shouldDestroy(state) -> false.also { destroy() }
            shouldSpawn(state) -> spawnStrategy(position, neighborPositions)?.also { spawn(it) } != null
            else -> false
        }
        LastRound(unchangedFor, spawned)
    }
}

/**
 * What a device remembers of its previous round: for how long nothing had changed, and whether it [spawned].
 */
@PublishedApi
internal data class LastRound(val unchangedFor: Duration = Duration.ZERO, val spawned: Boolean = false)

/**
 * Picks the angle at which to spawn a new device, given the [neighborAngles] around it:
 * the circle is split into sectors delimited by the neighbors, sectors narrower than 2π/[maxChildren] are
 * discarded, one is picked with probability proportional to its width, and the angle is drawn from a Gaussian
 * centred in it with standard deviation π/[maxChildren]. With no neighbors, the angle is uniformly random.
 *
 * Returns null if there is no room for a new device.
 */
internal fun spawnAngle(neighborAngles: List<Double>, maxChildren: Int, random: Random): Double? {
    if (neighborAngles.isEmpty()) return random.nextDouble(2 * PI)
    val sorted = neighborAngles.sorted()
    val freeSectors = (sorted + (sorted.first() + 2 * PI))
        .zipWithNext { from, to -> from to to - from }
        .filter { [_, arc] -> arc >= 2 * PI / maxChildren }
        .ifEmpty { return null }
    val cumulativeArcs = freeSectors.map { [_, arc] -> arc }.runningReduce(Double::plus)
    val target = random.nextDouble(cumulativeArcs.last())
    val [from, arc] = freeSectors[cumulativeArcs.indexOfFirst { target < it }]
    return (from + arc / 2 + random.nextGaussian() * PI / maxChildren).coerceIn(from, from + arc)
}

/**
 * A standard normal sample, via the Box-Muller transform.
 */
private fun Random.nextGaussian(): Double = sqrt(-2 * ln(1 - nextDouble())) * cos(2 * PI * nextDouble())
