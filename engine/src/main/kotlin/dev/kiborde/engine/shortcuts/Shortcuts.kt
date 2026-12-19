package dev.kiborde.engine.shortcuts

import dev.kiborde.engine.text.CharFolding

/**
 * Abbreviation expansions ("stp" -> "s'il te plaît"), offered as suggestions and never
 * applied automatically. User shortcuts override the built-in ones.
 */
internal class Shortcuts(user: Map<String, String> = emptyMap(), builtIn: Map<String, String> = FRENCH) {

    private val map: Map<String, String> = HashMap<String, String>().apply {
        for ((k, v) in builtIn) put(CharFolding.lower(k), v)
        for ((k, v) in user) if (k.isNotBlank() && v.isNotBlank()) put(CharFolding.lower(k.trim()), v.trim())
    }

    /** Expansion of the typed abbreviation (any case), or null. */
    fun expansion(typed: String): String? = map[CharFolding.lower(typed)]

    fun isShortcut(typed: String): Boolean = CharFolding.lower(typed) in map

    companion object {
        /** Built-in French SMS abbreviations. Words that are also real words are left out. */
        val FRENCH: Map<String, String> = mapOf(
            "pk" to "pourquoi", "pq" to "pourquoi", "pkoi" to "pourquoi",
            "bcp" to "beaucoup", "tkt" to "t'inquiète", "tqt" to "t'inquiète",
            "jsp" to "je sais pas", "jsais" to "je sais", "jcp" to "je sais pas",
            "stp" to "s'il te plaît", "svp" to "s'il vous plaît",
            "dsl" to "désolé", "slt" to "salut", "cc" to "coucou", "bjr" to "bonjour", "bsr" to "bonsoir",
            "rdv" to "rendez-vous", "ajd" to "aujourd'hui", "auj" to "aujourd'hui", "ojd" to "aujourd'hui",
            "qd" to "quand", "kan" to "quand", "pcq" to "parce que", "pck" to "parce que", "psk" to "parce que",
            "mtn" to "maintenant", "tjrs" to "toujours", "tjr" to "toujours", "jms" to "jamais",
            "jtm" to "je t'aime", "vrm" to "vraiment", "vrmt" to "vraiment", "tlm" to "tout le monde",
            "pr" to "pour", "ds" to "dans", "ns" to "nous", "vs" to "vous", "ac" to "avec", "avc" to "avec",
            "dc" to "donc", "tt" to "tout", "tte" to "toute", "tts" to "tous", "tps" to "temps",
            "qqn" to "quelqu'un", "qqch" to "quelque chose", "qqs" to "quelques", "qlq" to "quelque",
            "jpp" to "j'en peux plus", "stv" to "si tu veux", "dac" to "d'accord", "dacc" to "d'accord",
            "pb" to "problème", "pbm" to "problème", "ptet" to "peut-être", "ptêt" to "peut-être",
            "cad" to "c'est-à-dire", "càd" to "c'est-à-dire", "mrc" to "merci", "mci" to "merci",
            "bsx" to "bisous", "biz" to "bisous", "dmn" to "demain", "apr" to "après", "msg" to "message",
            "koi" to "quoi", "ki" to "qui", "chui" to "je suis", "chuis" to "je suis", "jsuis" to "je suis",
            "cv" to "ça va", "nn" to "non", "bb" to "bébé", "anniv" to "anniversaire", "wsh" to "wesh",
            "jvais" to "je vais", "jpense" to "je pense", "vazy" to "vas-y", "rep" to "réponse",
            "mm" to "même", "bn" to "bonne nuit",
        )
    }
}
