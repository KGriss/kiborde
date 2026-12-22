package dev.kiborde.engine.shortcuts

import dev.kiborde.engine.text.CharFolding

/**
 * French as it is written in messages: slang, chat abbreviations and contractions that the
 * dictionary, built from edited text and subtitles, does not know. They are left as typed; the
 * [WORDS] are also completed ("ghos" -> "ghosté"), the [ABBREVIATIONS] never offered.
 *
 * What the dictionary already has needs no entry. A word that is also a frequent slip of the
 * finger ("pls" for "plus") goes in [IN_CONTEXT] instead, with the words it follows.
 */
internal object SpokenFrench {

    val WORDS: Set<String> = words(
        """
        askip seum tema téma bails feur quoicoubeh apagnan rizz banger bangers chokbar brainrot skibidi cringe
        ghoster ghosté ghostée ghostés ghoste ghostes ghostent ghosting gênance goumin despi igo gow bolide
        crush crushs crusher spoil spoils spoiler spoilers spoilé spoilée spoile noob noobs tryhard tryharder
        ragequit rager nerf nerfé nerfer cheaté cheatée cheatés cheat cheater cheaters skin skins lag lags laguer lague lagué
        bugué buguée bugués buguer bugue stuff stuffé drip swag flex flexer flexe flexé
        charo charos charbonner charbonne moula tise tiser
        starfoullah hamdoullah hamdoulilah inchallah inshallah machallah mashallah cheh miskina hchouma zarma bsahtek
        chill chiller chille chillé bestie besties boomer boomers scroller scrolle scrollé scroll
        troller trollé trolle trolls hater haters stalk stalker stalke stalké matcher matché unmatch situationship
        tiktok tiktoks tiktokeur tiktokeuse insta snap snaps snapper twitch discord viewer viewers collab collabs
        punchline punchlines freestyle beatmaker featuring playlist playlists
        keum keums reum reup remps pécho chépa chépas guedin guedine
        narvalo narvalos gadjo gadjos gadji gadjis marave maraver racli raclo
        tranquillou tranquilou déter dispo dispos aprèm aprem exam exams vacs annif déj
        fail fails hype hypé hypée random randoms mood moods vibe vibes feeling feelings lowkey highkey bruh
        thx bff yolo fomo pov irl drama dramas queen slay goat glow outfit outfits lifestyle
        y'a y'aura y'avait y'aurait y'en p'tit p'tite p'tits p'tites m'sieur
        jsuis jveux jpeux jsais jfais jcrois jtrouve jdois jcomprends jviens jvoulais jvoudrais jpars jregarde jmange
        jdis jconnais jdors jbosse jrentre jsors jcapte jprends jreste jpouvais jsavais jfaisais jserai jserais jferai
        jpourrai jpourrais jdevrais jtadore jtaime tsais tvois tveux tpeux
        """,
    )

    /** Known as typed, never offered. */
    val ABBREVIATIONS: Set<String> = words(
        """
        ptdrr xptdr pldr mdrrr jdr tg ftg ntm fdp nrv osef balec blc tmtc cmb dtc mskn srx srm srmt tkl ptn ptin
        mnt mntn ajrd cmt cmnt jtdr jtlm jtkiff jtkiffe jme jte jle jla jles jmen jtdis mwa twa wé oué
        idk imo tbh ngl nvm omfg lmao lmfao rofl stfu brb smh ikr ily aka tldr grwm ootd
        mme mmes mlle
        golmon golri golris schlag schlags teubé teubée cheum cheums oinj beuh bicrave bicraver poucave poucaver
        chourave dawa hess hass zbeul zbeule khapta tarpin biff
        """,
    )

    /** Word -> the words right before it that make it one: "en pls", "trop mid". */
    private val IN_CONTEXT: Map<String, Set<String>> = mapOf(
        "pls" to setOf("en"),
        "mid" to setOf("trop", "est", "très", "vraiment", "grave", "assez", "super", "était", "si", "hyper", "archi"),
        "too" to setOf("way"),
    )

    /** True if [word] (any case), written after [previous], is meant as typed. */
    fun isMeant(word: String, previous: String?): Boolean {
        val w = CharFolding.lower(word)
        return w in ABBREVIATIONS || previous != null && IN_CONTEXT[w]?.contains(CharFolding.lower(previous)) == true
    }

    private fun words(list: String): Set<String> = list.split(Regex("\\s+")).filterTo(LinkedHashSet()) { it.isNotEmpty() }
}
