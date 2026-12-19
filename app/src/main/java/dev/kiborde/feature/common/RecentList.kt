package dev.kiborde.feature.common

/** Most-recent-first list with de-duplication and a maximum size. */
object RecentList {
    fun push(list: List<String>, item: String, max: Int): List<String> =
        (listOf(item) + list.filter { it != item }).take(max)
}
