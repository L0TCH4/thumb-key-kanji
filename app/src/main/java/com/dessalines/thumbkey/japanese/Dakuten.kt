package com.dessalines.thumbkey.japanese

private const val VOICEABLE =
    "かきくけこさしすせそたちつてとはひふへほ" +
        "カキクケコサシスセソタチツテトハヒフヘホ"

/** The voiced form of a single kana (か to が), or null when it has none. */
fun dakuten(kana: String): String? {
    val c = kana.singleOrNull() ?: return null
    return when (c) {
        // In Unicode the voiced kana directly follows the plain one
        in VOICEABLE, 'ゝ', 'ヽ' -> (c + 1).toString()
        else -> null
    }
}

private fun table(
    from: String,
    to: String,
): Map<Char, Char> = from.indices.associate { from[it] to to[it] }

private val SMALL_Y = table("やゆよヤユヨ", "ゃゅょャュョ")

// あ行 gives the small vowels, ら行 gives the handakuten of は行
private val HELD =
    SMALL_Y +
        table("あいうえおアイウエオ", "ぁぃぅぇぉァィゥェォ") +
        table("らりるれろラリルレロ", "ぱぴぷぺぽパピプペポ")

// い段 kana that form a 拗音 with a following や, ゆ or よ
private const val I_ROW = "きぎしじちぢにひびぴみり"

/** What a long press on [kana] types when it isn't affected by the text before it. */
fun heldKana(kana: String): String? = kana.singleOrNull()?.let { HELD[it]?.toString() } ?: dakuten(kana)

/** The small form of や, ゆ or よ when typed after [before], or null to leave it as is. */
fun youon(
    before: String?,
    kana: String,
): String? {
    val last = before?.lastOrNull() ?: return null
    return if (last in I_ROW) kana.singleOrNull()?.let { SMALL_Y[it]?.toString() } else null
}

/** The reading after typing [kana], where three or more わ in a row turn into w. */
fun withLaughs(
    reading: String,
    kana: String,
): String =
    when {
        kana != "わ" -> reading + kana
        reading.endsWith("w") -> reading + "w"
        reading.endsWith("わわ") -> reading.dropLast(2) + "www"
        else -> reading + kana
    }

/** [reading] with the longest rule that matches its end applied. */
fun replaceEnd(
    reading: String,
    rules: Map<String, String>,
): String {
    val match = rules.keys.filter { it.isNotEmpty() && reading.endsWith(it) }.maxByOrNull { it.length } ?: return reading
    return reading.dropLast(match.length) + rules.getValue(match)
}
