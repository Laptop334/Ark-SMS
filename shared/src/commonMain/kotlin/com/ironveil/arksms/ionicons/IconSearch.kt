package com.ironveil.arksms.ionicons

// Hand-written (not generated), so make_icons.sh leaves this file alone.

/**
 * Finds icons of one [style] for a picker's search box.
 *
 * The query is lowercased, trimmed and split on spaces. An icon matches when every query word is
 * the start of one of its words (its name's words plus Ionicons' keywords), so "cal" finds
 * calendar and calculator, and "food" finds restaurant. Order: icons whose name has a word equal
 * to each query word first, then other name matches, then keyword-only matches; A–Z within each.
 * An empty query gives every icon of that style, A–Z.
 */
fun Ionicons.search(query: String, style: IonStyle): List<IonIconInfo> {
    val ofStyle = all.filter { it.style == style }
    val q = query.lowercase().trim().split(" ").filter { it.isNotEmpty() }
    if (q.isEmpty()) return ofStyle.sortedBy { it.name }
    return ofStyle.mapNotNull { info ->
        val nameWords = info.name.split("-")
        val allWords = nameWords + info.words
        if (!q.all { w -> allWords.any { it.startsWith(w) } }) return@mapNotNull null
        val rank = when {
            q.all { w -> nameWords.any { it == w } } -> 0
            q.all { w -> nameWords.any { it.startsWith(w) } } -> 1
            else -> 2
        }
        rank to info
    }.sortedWith(compareBy({ it.first }, { it.second.name })).map { it.second }
}
