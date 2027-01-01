package dev.kiborde.feature.net

import android.content.Context
import dev.kiborde.feature.browser.BrowserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the features that use the Internet leave on the phone. */
object OnlineData {

    /** Erases cookies, site data and downloaded images; favorites and own images are kept. */
    suspend fun clear(context: Context) {
        runCatching { BrowserSession.get(context).clearData() }
        Images.loader(context).memoryCache?.clear()
        withContext(Dispatchers.IO) {
            runCatching { Images.loader(context).diskCache?.clear() }
            runCatching { Http.client(context).cache?.evictAll() }
            SharedMedia.dir(context).deleteRecursively()
        }
    }
}
