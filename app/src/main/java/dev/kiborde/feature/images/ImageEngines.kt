package dev.kiborde.feature.images

/** Search engines whose results page is made of images: address (`%s` is the query) to name. */
object ImageEngines {
    const val DEFAULT = "https://www.google.com/search?udm=2&q=%s"

    val ALL = listOf(
        DEFAULT to "Google Images",
        "https://www.bing.com/images/search?q=%s" to "Bing Images",
        "https://duckduckgo.com/?q=%s&iax=images&ia=images" to "DuckDuckGo",
        "https://www.qwant.com/?q=%s&t=images" to "Qwant",
    )
}
