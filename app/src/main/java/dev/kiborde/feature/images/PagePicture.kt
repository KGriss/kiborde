package dev.kiborde.feature.images

import org.json.JSONObject

/**
 * The image a page shows in large, once the user opened one of the results.
 *
 * @property urls where to get it, best first: the original, then the engine's reduced copy, which
 *   serves when the site of the original refuses to give it.
 */
data class PagePicture(val urls: List<String>, val title: String = "") {
    /** Address worth inserting as text, if it is not an image written in the page itself. */
    val link: String? get() = urls.firstOrNull { it.startsWith("http") }

    /** Identifies the image among the favorites. */
    val id: String get() = link ?: "data:${urls.first().hashCode()}"

    companion object {
        /**
         * Looks for that image: in the middle of the page and wide (the tiles of the results are
         * narrower, in columns). Engines put the original over its reduced copy, hence several ones.
         * Value: `{"urls": [...], "title": "..."}` as a string, or null.
         */
        const val SCRIPT = """(function(){
            var W = innerWidth, H = innerHeight, found = [];
            Array.prototype.forEach.call(document.images, function(img){
                var r = img.getBoundingClientRect(), src = img.currentSrc || img.src;
                if (!/^(https?:|data:image)/.test(src) || !img.complete || img.naturalWidth < 100) return;
                if (Math.abs(r.left + r.width / 2 - W / 2) > W * 0.08) return;
                if (r.width < W * 0.55 && r.height < H * 0.7 || r.height < 60) return;
                var seen = Math.min(r.bottom, H) - Math.max(r.top, 0);
                if (seen < Math.min(r.height, H) * 0.4) return;
                if (img.checkVisibility && !img.checkVisibility({visibilityProperty: true, opacityProperty: true})) return;
                found.push({src: src, title: img.alt || '', top: r.top, size: img.naturalWidth * img.naturalHeight});
            });
            if (!found.length) return null;
            found.sort(function(a, b){ return b.size - a.size; });
            var first = found[0];
            var same = found.filter(function(f){ return Math.abs(f.top - first.top) < 40; });
            return JSON.stringify({urls: same.map(function(f){ return f.src; }), title: first.title});
        })()"""

        fun parse(json: String?): PagePicture? {
            val o = runCatching { JSONObject(json ?: return null) }.getOrNull() ?: return null
            val array = o.optJSONArray("urls") ?: return null
            val urls = (0 until array.length()).map(array::optString).filter { it.isNotEmpty() }.distinct()
            return if (urls.isEmpty()) null else PagePicture(urls, o.optString("title"))
        }
    }
}
