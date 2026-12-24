package com.dessalines.thumbkey.japanese

import kotlin.math.pow

private const val MAX_ENTRIES = 3000
private const val MAX_WEIGHT = 5.0 // so that a new habit can still overtake an old one
private const val HALF_LIFE = 300.0 // in choices made
private const val BONUS_PER_WEIGHT = 800
private const val MAX_BONUS = 2400

/**
 * What has been chosen before: how often, how recently, and after what. A choice counts less as
 * later ones pile up, so one slip doesn't push aside the usual word.
 */
class LearningHistory {
    private data class Key(
        val context: String,
        val reading: String,
        val surface: String,
    )

    private class Stat(
        var weight: Double,
        var tick: Long,
    )

    private val entries = HashMap<Key, Stat>()
    private val byReading = HashMap<String, MutableSet<Key>>()
    private var tick = 0L

    private fun current(stat: Stat): Double = stat.weight * 0.5.pow((tick - stat.tick) / HALF_LIFE)

    private fun put(
        key: Key,
        stat: Stat,
    ) {
        entries[key] = stat
        byReading.getOrPut(key.reading) { mutableSetOf() } += key
    }

    fun record(
        context: String,
        reading: String,
        surface: String,
        weight: Double,
    ) {
        if ((context + reading + surface).any { it == '\t' || it == '\n' || it == '\r' }) return
        tick++
        val key = Key(context, reading, surface)
        val before = entries[key]?.let { current(it) } ?: 0.0
        put(key, Stat(minOf(MAX_WEIGHT, before + weight), tick))
        if (entries.size > MAX_ENTRIES) {
            entries.entries.minByOrNull { current(it.value) }?.key?.let {
                entries.remove(it)
                byReading[it.reading]?.remove(it)
            }
        }
    }

    /** Learned words for [reading], best first. Having followed [context] before counts extra. */
    fun ranked(
        reading: String,
        context: String,
    ): List<String> {
        val scores = HashMap<String, Double>()
        byReading[reading]?.forEach {
            val score = current(entries.getValue(it))
            val times = if (context.isNotEmpty() && it.context == context) 4 else 1
            scores.merge(it.surface, score * times, Double::plus)
        }
        return scores.entries.sortedByDescending { it.value }.map { it.key }
    }

    /** How much cheaper this word should be inside a sentence. Single kana are left alone. */
    fun bonus(
        reading: String,
        surface: String,
    ): Int {
        if (reading.length < 2) return 0
        val total = byReading[reading]?.filter { it.surface == surface }?.sumOf { current(entries.getValue(it)) } ?: 0.0
        return minOf(MAX_BONUS, (total * BONUS_PER_WEIGHT).toInt())
    }

    fun serialize(): String =
        entries.entries.joinToString("\n") { (k, v) -> listOf(k.context, k.reading, k.surface, v.weight, v.tick).joinToString("\t") }

    companion object {
        fun parse(text: String): LearningHistory {
            val history = LearningHistory()
            text.lineSequence().forEach { line ->
                val parts = line.split('\t')
                val weight = parts.getOrNull(3)?.toDoubleOrNull()
                val tick = parts.getOrNull(4)?.toLongOrNull()
                if (weight != null && tick != null) {
                    history.put(Key(parts[0], parts[1], parts[2]), Stat(weight, tick))
                    history.tick = maxOf(history.tick, tick)
                }
            }
            return history
        }
    }
}
