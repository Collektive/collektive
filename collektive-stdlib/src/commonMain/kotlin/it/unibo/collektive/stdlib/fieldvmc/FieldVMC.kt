/*
 * Copyright (c) 2026, Danilo Pianini, Nicolas Farabegoli, Elisa Tronetti,
 * and all authors listed in the `build.gradle.kts` and the generated `pom.xml` file.
 *
 * This file is part of Collektive, and is distributed under the terms of the Apache License 2.0,
 * as described in the LICENSE file in this project's repository's top directory.
 */

package it.unibo.collektive.stdlib.fieldvmc

import it.unibo.collektive.aggregate.Field
import it.unibo.collektive.aggregate.FieldEntry
import it.unibo.collektive.aggregate.api.Aggregate
import it.unibo.collektive.aggregate.api.exchanging
import it.unibo.collektive.aggregate.api.field.mapValues
import it.unibo.collektive.aggregate.api.neighboring
import it.unibo.collektive.aggregate.values
import it.unibo.collektive.stdlib.accumulation.convergeCast
import it.unibo.collektive.stdlib.accumulation.findParent
import it.unibo.collektive.stdlib.collapse.sum
import it.unibo.collektive.stdlib.consensus.boundedElection
import it.unibo.collektive.stdlib.ints.FieldedInts.toDouble
import it.unibo.collektive.stdlib.spreading.distanceTo
import it.unibo.collektive.stdlib.util.hops

/**
 * What a device does after each FieldVMC round, e.g., spawning or destroying devices (see [spawnAndDestroy]).
 * It receives the device potential, its local success, the success collected from its subtree,
 * and the resource received.
 */
typealias Lifecycle<ID> =
    Aggregate<ID>.(potential: Double, localSuccess: Double, success: Double, resource: Double) -> Unit

/**
 * FieldVMC: the field-based Vascular Morphogenesis Controller, with statically defined roots.
 *
 * Builds a forest rooted in the devices where [isRoot] holds: the potential is the [metric] distance to the
 * closest root, and each device picks as parent the minimum according to [selectParent].
 * It then collects the [localSuccess] of every device towards its root, and splits the [localResource]
 * of each root down the tree, each child receiving a share proportional to the success it collects.
 * [lifecycle] is then invoked with the potential, the local success, the collected success, and the resource
 * received, and can be used to spawn or destroy devices (see [spawnAndDestroy]).
 *
 * Returns the resource received by this device.
 */
inline fun <reified ID : Comparable<ID>> Aggregate<ID>.fieldVMC(
    isRoot: Boolean,
    localSuccess: Double,
    localResource: Double,
    metric: Field<ID, Double> = hops().toDouble(),
    selectParent: Comparator<FieldEntry<ID, Double>> = vmcParentSelector(),
    lifecycle: Lifecycle<ID> = { _, _, _, _ -> },
): Double {
    val potential = distanceTo(isRoot, metric)
    val success = convergeCast(localSuccess, potential, selectParent, Double::plus)
    return weightedGradientCast(potential, if (isRoot) localResource else 0.0, success, selectParent)
        .also { resource -> lifecycle(potential, localSuccess, success, resource) }
}

/**
 * FieldVMC with roots elected via [boundedElection]:
 * the device perceiving the most [localResource] within [radius] (measured with [metric]) becomes a root.
 * See the other [fieldVMC] overload for the meaning of the remaining parameters.
 *
 * Returns the resource received by this device.
 */
inline fun <reified ID : Comparable<ID>> Aggregate<ID>.fieldVMC(
    radius: Double,
    localSuccess: Double,
    localResource: Double,
    metric: Field<ID, Double> = hops().toDouble(),
    selectParent: Comparator<FieldEntry<ID, Double>> = vmcParentSelector(),
    lifecycle: Lifecycle<ID> = { _, _, _, _ -> },
): Double = fieldVMC(
    isRoot = boundedElection(strength = localResource, bound = radius, metric = metric) == localId,
    localSuccess = localSuccess,
    localResource = localResource,
    metric = metric,
    selectParent = selectParent,
    lifecycle = lifecycle,
)

/**
 * Spreads [local] down the spanning tree built descending [potential]:
 * roots spread their [local] value, other devices spread what they receive from their parent.
 * Each device picks as parent the minimum according to [selectParent],
 * and splits what it spreads among its children proportionally to their [weight].
 *
 * Returns the amount spread by this device (its [local] value for roots, what its parent sent otherwise).
 */
inline fun <reified ID : Comparable<ID>> Aggregate<ID>.weightedGradientCast(
    potential: Double,
    local: Double,
    weight: Double,
    selectParent: Comparator<FieldEntry<ID, Double>> = vmcParentSelector(),
): Double = exchanging(0.0) { received: Field<ID, Double> ->
    val parent = findParent(potential, selectParent)
    val toSpread = if (parent == localId) local else received[parent]
    val childrenWeights = neighboring(parent to weight).mapValues { (itsParent, itsWeight) ->
        if (itsParent == localId) itsWeight else 0.0
    }
    val total = childrenWeights.neighbors.values.sum()
    childrenWeights.mapValues { if (total <= 0.0) 0.0 else it * toSpread / total }.yielding { toSpread }
}

/**
 * Default parent selection, shared by the upstream and downstream flows:
 * lowest potential first, ties broken by lowest id, so that the tree is deterministic.
 */
@PublishedApi
internal fun <ID : Comparable<ID>> vmcParentSelector(): Comparator<FieldEntry<ID, Double>> =
    compareBy({ it.value }, { it.id })
