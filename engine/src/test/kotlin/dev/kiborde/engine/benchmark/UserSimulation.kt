package dev.kiborde.engine.benchmark

import kotlin.random.Random

/**
 * A simulated user who repeats themselves, for the learning benchmark: messages drawn from a pool
 * of held-out conversational lines (`build-data/bench/fr/user_pool.txt`), where some lines are
 * the user's habits (sent again and again, sometimes after a greeting to a friend), some talk
 * about the user's friends (lines with a name, the name replaced by one of theirs) and the rest
 * are new lines, each used once.
 *
 * This is a model of repetition, not real user data: the share of repeated messages is a guess
 * (about half of the messages), so the learning gains it shows are an indication only.
 */
class UserSimulation(pool: List<String>, seed: Int = 1) {
    private val random = Random(seed)
    private val lines = pool.filter { it.isNotBlank() }.shuffled(random)

    /** The user's recurring messages: short lines. */
    val habits: List<String> = lines.filter { it.split(' ').size in 3..9 }.take(HABITS)

    /** The user's friends, some of them unknown to the dictionary. */
    val friends = listOf("Maëlys", "Kylian", "Inès", "Nolan", "Soraya")

    private val greetings = listOf("Coucou", "Salut", "Hello")

    /** Lines with a name in the middle (a capitalised word after the first), name position. */
    private val nameLines: List<Pair<List<String>, Int>> = lines.drop(HABITS).mapNotNull { l ->
        val words = l.split(' ')
        val k = (1 until words.size).firstOrNull { i ->
            val w = words[i].trimEnd(',', '.', '?', '!')
            w.length > 2 && w[0].isUpperCase() && w.drop(1).all { it.isLowerCase() } && !words[i - 1].endsWith('.')
        }
        if (k == null) null else words to k
    }.take(NAME_TEMPLATES)

    /** New lines, each used once, in order. */
    private val fresh = ArrayDeque(lines.drop(HABITS).filter { l -> nameLines.none { it.first.joinToString(" ") == l } })

    /** A message, and whether it repeats something the user writes often. */
    data class Message(val text: String, val repeated: Boolean)

    fun next(): Message {
        val r = random.nextDouble()
        return when {
            r < 0.30 -> Message(habits[skewed(habits.size)], true)
            r < 0.40 -> {
                val h = habits[skewed(habits.size)]
                Message("${greetings[random.nextInt(greetings.size)]} ${friend()}, ${h[0].lowercase()}${h.drop(1)}", true)
            }
            r < 0.55 && nameLines.isNotEmpty() -> {
                val (words, k) = nameLines[skewed(nameLines.size)]
                val w = words[k]
                val tail = w.dropWhile { it.isLetter() || it == '-' }
                Message((words.take(k) + (friend() + tail) + words.drop(k + 1)).joinToString(" "), true)
            }
            else -> Message(fresh.removeFirst(), false)
        }
    }

    fun messages(n: Int): List<Message> = List(n) { next() }

    /** Index in 0 until n, the first ones more often (a few habits dominate, as in real use). */
    private fun skewed(n: Int): Int = (n * random.nextDouble() * random.nextDouble()).toInt().coerceAtMost(n - 1)

    private fun friend() = friends[skewed(friends.size)]

    private companion object {
        const val HABITS = 40
        const val NAME_TEMPLATES = 30
    }
}
