// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

/** Sorts "Episode 2" before "Episode 10", case-insensitively. */
object NaturalOrder : Comparator<String> {
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
        val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) {
                val pn = p.trimStart('0')
                val qn = q.trimStart('0')
                if (pn.length != qn.length) pn.length - qn.length else pn.compareTo(qn)
            } else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size - y.size
    }
}

/** A subfolder as seen from its parent, with totals for everything inside it. */
data class FolderEntry(val name: String, val path: String, val videoCount: Int, val totalDurationMs: Long)

/** Folder browsing over a flat list of videos that each carry a folder path like "Movies/Pixar". */
object Folders {
    /**
     * Videos whose title or folder contains every word of [query] (any case, accents ignored),
     * sorted by title. Words can be partial and in any order: "season 2 blu" finds "Bluey/Season 2".
     */
    fun search(items: List<MediaInfo>, query: String): List<MediaInfo> {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return items.filter { m -> val hay = fold(m.title + " " + m.folder); words.all { it in hay } }
            .sortedWith(compareBy(NaturalOrder) { it.title })
    }

    /** Lowercase, accents off, punctuation to spaces: "Pokémon: Season 1" → "pokemon  season 1". */
    fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), " ")

    fun isInside(folder: String, path: String): Boolean =
        path.isEmpty() || folder == path || folder.startsWith("$path/")

    /** Immediate subfolders of [path], and the videos directly in it, both naturally sorted. */
    fun list(items: List<MediaInfo>, path: String): Pair<List<FolderEntry>, List<MediaInfo>> {
        val prefix = if (path.isEmpty()) "" else "$path/"
        val sub = items.filter { it.folder.startsWith(prefix) && it.folder.length > prefix.length }
            .groupBy { it.folder.removePrefix(prefix).substringBefore('/') }
            .map { (name, vids) -> FolderEntry(name, prefix + name, vids.size, vids.sumOf { it.durationMs }) }
            .sortedWith(compareBy(NaturalOrder) { it.name })
        val here = items.filter { it.folder == path }.sortedWith(compareBy(NaturalOrder) { it.title })
        return sub to here
    }

    /** Every video in [path] and its subfolders, in browsing order. */
    fun allIn(items: List<MediaInfo>, path: String): List<MediaInfo> =
        sorted(items.filter { isInside(it.folder, path) })

    /** Library order: by folder path, then title, both natural. Top-level videos first. */
    fun sorted(items: List<MediaInfo>): List<MediaInfo> =
        items.sortedWith(compareBy<MediaInfo, String>(NaturalOrder) { it.folder }.thenBy(NaturalOrder) { it.title })

    fun parent(path: String): String = path.substringBeforeLast('/', "")
    fun name(path: String): String = path.substringAfterLast('/')
}
