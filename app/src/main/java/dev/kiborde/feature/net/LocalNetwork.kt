package dev.kiborde.feature.net

/** Tells the addresses of the user's own network from those of the Internet. */
object LocalNetwork {
    private val IPV4 = Regex("(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}")
    private val LOCAL_NAMES = listOf(".local", ".lan", ".home", ".home.arpa", ".internal")

    /** [host] as OkHttp gives it: lower case, IPv6 without brackets. */
    fun contains(host: String): Boolean {
        IPV4.matchEntire(host)?.let { m ->
            val (a, b) = m.destructured.toList().map(String::toInt)
            return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)
        }
        if (':' in host) return host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")
        return '.' !in host || LOCAL_NAMES.any(host::endsWith)
    }
}
