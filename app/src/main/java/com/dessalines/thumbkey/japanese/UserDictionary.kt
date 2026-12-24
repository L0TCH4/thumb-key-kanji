package com.dessalines.thumbkey.japanese

/**
 * One word per line: the reading, a space, then the word. Blank lines and lines starting with #
 * are skipped, as are lines without a word.
 */
fun parseUserDictionary(text: String): Map<String, List<String>> =
    text
        .lines()
        .map { it.trim() }
        .filterNot { it.startsWith("#") }
        .map { it.split(Regex("[ \t　]+"), limit = 2) }
        .filter { it.size == 2 }
        .groupBy({ it[0] }, { it[1] })
