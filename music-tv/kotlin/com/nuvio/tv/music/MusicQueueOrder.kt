/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.music

import kotlin.random.Random

internal fun <T> shuffleKeepingEntry(items: List<T>, index: Int, random: Random = Random.Default): List<T> {
    if (index !in items.indices) return items
    return listOf(items[index]) + items.filterIndexed { i, _ -> i != index }.shuffled(random)
}

internal fun <T, K> upcomingIndex(items: List<T>, current: Int, key: K, keyOf: (T) -> K): Int =
    items.indices.firstOrNull { it > current && keyOf(items[it]) == key } ?: -1

/** Track occurrences by their original position, even for identical songs. */
internal fun shuffleEntryOrder(size: Int, index: Int, random: Random = Random.Default): List<Int> =
    shuffleKeepingEntry((0 until size).toList(), index, random)


/** Recover older snapshots by matching each occurrence once. */
internal fun <T> recoverShuffleOrder(shuffled: List<T>, original: List<T>): List<Int> {
    val positions = mutableMapOf<T, ArrayDeque<Int>>()
    original.forEachIndexed { index, item -> positions.getOrPut(item) { ArrayDeque() }.addLast(index) }
    val order = shuffled.map { positions[it]?.removeFirstOrNull() ?: -1 }
    return if (order.size == original.size && order.all { it >= 0 }) order else shuffled.indices.toList()
}
