package com.dessalines.thumbkey.japanese

import java.nio.ByteBuffer

/** [length] is how much of the reading this candidate converts; the rest stays composing. */
data class Candidate(
    val surface: String,
    val length: Int,
)

private const val MAX_WORD = 32
private const val MAX_CANDIDATES = 100
private const val UNKNOWN_ID = 1851 // 名詞,一般
private const val UNKNOWN_COST = 20000
private const val USER_COST = 3000 // about that of a common noun

/**
 * Offline kana-kanji conversion over the Mozc OSS dictionary: the cheapest path of words through
 * the reading (Viterbi), by word costs and the cost of connecting neighbouring parts of speech.
 * The buffers are made by tools/build_ja_dict.py. No Android dependencies.
 */
class KanaKanjiConverter(
    private val dict: ByteBuffer,
    private val connection: ByteBuffer,
) {
    private class Word(
        val surface: String,
        val lid: Int,
        val rid: Int,
        val cost: Int,
    )

    private class Node(
        val word: Word,
        val start: Int,
        val end: Int,
        val total: Int,
        val prev: Node?,
    )

    private val keyCount = dict.getInt(0)
    private val idCount = connection.getShort(0).toInt()

    private fun connect(
        rid: Int,
        lid: Int,
    ): Int = connection.getShort(2 + idCount + 2 * (rid * idCount + lid)).toInt()

    private fun isFunctional(id: Int): Boolean = connection.get(2 + id).toInt() != 0

    private fun offset(index: Int): Int = dict.getInt(4 + 4 * index)

    /** Compares the key at [index] with [query]; [prefixOnly] treats longer keys as equal. */
    private fun compare(
        index: Int,
        query: String,
        prefixOnly: Boolean = false,
    ): Int {
        val at = offset(index)
        val length = dict.get(at).toInt() and 0xFF
        for (i in 0 until minOf(length, query.length)) {
            val diff = dict.getChar(at + 1 + 2 * i).code - query[i].code
            if (diff != 0) return diff
        }
        return if (prefixOnly && length >= query.length) 0 else length - query.length
    }

    private fun lowerBound(query: String): Int {
        var low = 0
        var high = keyCount
        while (low < high) {
            val mid = (low + high) ushr 1
            if (compare(mid, query) < 0) low = mid + 1 else high = mid
        }
        return low
    }

    private fun words(index: Int): List<Word> {
        var at = offset(index)
        at += 1 + 2 * (dict.get(at).toInt() and 0xFF)
        val count = dict.getShort(at).toInt()
        at += 2
        return List(count) {
            val lid = dict.getShort(at).toInt()
            val rid = dict.getShort(at + 2).toInt()
            val cost = dict.getShort(at + 4).toInt()
            val length = dict.get(at + 6).toInt() and 0xFF
            val surface = String(CharArray(length) { i -> dict.getChar(at + 7 + 2 * i) })
            at += 7 + 2 * length
            Word(surface, lid, rid, cost)
        }
    }

    /** Dictionary words for every prefix of [reading] from [start], by length. */
    private fun prefixes(
        reading: String,
        start: Int,
    ): List<Pair<Int, List<Word>>> {
        val found = mutableListOf<Pair<Int, List<Word>>>()
        for (length in 1..minOf(MAX_WORD, reading.length - start)) {
            val query = reading.substring(start, start + length)
            val index = lowerBound(query)
            if (index == keyCount || compare(index, query, prefixOnly = true) != 0) break
            if (compare(index, query) == 0) found += length to words(index)
        }
        return found
    }

    private fun bestPath(
        reading: String,
        user: Map<String, List<String>>,
        bonus: (String, String) -> Int,
    ): List<Node> {
        val endingAt = Array(reading.length + 1) { HashMap<Int, Node>() } // by right id
        val bos = Node(Word("", 0, 0, 0), 0, 0, 0, null)
        endingAt[0][0] = bos
        for (start in reading.indices) {
            val previous = endingAt[start].values
            if (previous.isEmpty()) continue
            val cheapest = HashMap<Int, Pair<Node, Int>>() // by left id

            fun add(
                word: Word,
                end: Int,
            ) {
                val (prev, cost) =
                    cheapest.getOrPut(word.lid) {
                        previous.map { it to it.total + connect(it.word.rid, word.lid) }.minBy { it.second }
                    }
                val total = cost + word.cost
                val old = endingAt[end][word.rid]
                if (old == null || total < old.total) endingAt[end][word.rid] = Node(word, start, end, total, prev)
            }
            add(Word(reading.substring(start, start + 1), UNKNOWN_ID, UNKNOWN_ID, UNKNOWN_COST), start + 1)
            user.forEach { (key, surfaces) ->
                if (reading.startsWith(key, start)) {
                    surfaces.forEach { add(Word(it, UNKNOWN_ID, UNKNOWN_ID, USER_COST), start + key.length) }
                }
            }
            prefixes(reading, start).forEach { (length, words) ->
                val key = reading.substring(start, start + length)
                words.forEach { add(Word(it.surface, it.lid, it.rid, it.cost - bonus(key, it.surface)), start + length) }
            }
        }
        var node: Node? = endingAt[reading.length].values.minByOrNull { it.total + connect(it.word.rid, 0) }
        return generateSequence(node) { it.prev }.takeWhile { it !== bos }.toList().asReversed()
    }

    fun convert(
        reading: String,
        user: Map<String, List<String>> = emptyMap(),
        bonus: (String, String) -> Int = { _, _ -> 0 },
    ): List<Candidate> {
        if (reading.isEmpty()) return emptyList()
        val result = LinkedHashSet<Candidate>()
        // The person's own words come first, longest reading first
        val own = user.filterKeys { reading.startsWith(it) }.entries.sortedByDescending { it.key.length }
        own.filter { it.key == reading }.forEach { entry -> entry.value.forEach { result += Candidate(it, reading.length) } }
        val path = bestPath(reading, user, bonus)
        result += Candidate(path.joinToString("") { it.word.surface }, reading.length)

        // The first phrase of the best path: a word with the particles and suffixes after it
        val phrase = path.take(1) + path.drop(1).takeWhile { isFunctional(it.word.lid) }
        if (phrase.isNotEmpty()) {
            result += Candidate(phrase.joinToString("") { it.word.surface }, phrase.last().end)
        }

        own.forEach { entry -> entry.value.forEach { result += Candidate(it, entry.key.length) } }

        val prefixes = prefixes(reading, 0).asReversed()
        val whole = prefixes.firstOrNull()?.takeIf { it.first == reading.length }
        whole?.second?.take(30)?.forEach { result += Candidate(it.surface, reading.length) }
        result += Candidate(reading, reading.length)
        result += Candidate(toKatakana(reading), reading.length)
        whole?.second?.drop(30)?.forEach { result += Candidate(it.surface, reading.length) }
        for ((length, words) in prefixes) {
            if (length < reading.length) words.take(30).forEach { result += Candidate(it.surface, length) }
        }
        return result.take(MAX_CANDIDATES)
    }

    private fun toKatakana(text: String): String =
        String(CharArray(text.length) { i -> text[i].let { if (it in 'ぁ'..'ゖ' || it in 'ゝ'..'ゞ') it + 0x60 else it } })
}
