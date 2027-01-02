package dev.sharptalons.obsdirector.core

/**
 * The captions page's copy and the store's, both changed since they last agreed (`base`), made one: the translator and the
 * writer store while the person types. What the page changed wins; what only the store changed is taken.
 */
object CaptionSync {
    /** [adopt]: the page had changed nothing and the captions themselves are new, so its steps back go */
    data class Step(val captions: Captions, val adopt: Boolean)

    /** The store now has [theirs] while the page has [mine]. */
    fun step(base: Captions?, mine: Captions, theirs: Captions): Step {
        val from = base ?: nothing(mine)
        val adopt = mine == from && theirs.lines != from.lines
        return Step(merge(base, mine, theirs), adopt)
    }

    /** [mine] saved onto what is stored now, in one step. */
    fun save(base: Captions?, mine: Captions) {
        CaptionStore.change(mine.clip) { theirs ->
            merge(base, mine, theirs).takeIf { it != theirs && (theirs != null || it.lines.isNotEmpty()) }
        }
    }

    private fun nothing(like: Captions) = like.copy(lines = emptyList(), tracks = emptyList(), byHand = false)

    fun merge(base: Captions?, mine: Captions, theirs: Captions?): Captions {
        if (theirs == null) return mine
        val from = base ?: nothing(mine)
        if (mine == from) return theirs
        if (theirs == from) return mine
        fun <T> pick(of: (Captions) -> T): T = if (of(mine) != of(from)) of(mine) else of(theirs)
        val lines = when {
            mine.lines == from.lines -> theirs.lines
            theirs.lines == from.lines -> mine.lines
            else -> {
                val before = from.lines.associateBy { it.id }
                val changed = mine.lines.filter { before[it.id] != it }
                val mineIds = mine.lines.mapTo(HashSet()) { it.id }
                // those I changed or took away aren't taken from the store
                val touched = changed.mapTo(HashSet()) { it.id } + before.keys.filter { it !in mineIds }
                CaptionLines.join(changed, theirs.lines.filter { it.id !in touched })
            }
        }
        val at = lines.withIndex().associate { it.value.id to it.index }
        val tracks = (theirs.tracks + mine.tracks).map { it.lang }.distinct().mapNotNull { lang ->
            val b = CaptionTracks.track(from, lang)
            val m = CaptionTracks.track(mine, lang)
            val t = CaptionTracks.track(theirs, lang)
            when {
                m == b -> t
                t == b || t == null || m == null -> m
                else -> track(b, m, t, at)
            }
        }
        return CaptionTracks.follow(mine.copy(language = pick { it.language }, fromMs = pick { it.fromMs }, toMs = pick { it.toMs },
            lines = lines, madeAt = pick { it.madeAt }, byHand = pick { it.byHand }, letGo = pick { it.letGo },
            letGoAt = pick { it.letGoAt }, letGoByHand = pick { it.letGoByHand }, tracks = tracks))
    }

    /** A language both changed, line by line. */
    private fun track(base: CaptionTrack?, mine: CaptionTrack, theirs: CaptionTrack, at: Map<String, Int>): CaptionTrack {
        val before = base?.lines.orEmpty().associateBy { it.id }
        val changed = mine.lines.filter { before[it.id] != it }
        val mineIds = mine.lines.mapTo(HashSet()) { it.id }
        val touched = changed.mapTo(HashSet()) { it.id } + before.keys.filter { it !in mineIds }
        val covered = changed.flatMapTo(HashSet()) { it.of }
        val rest = theirs.lines.filter { l -> l.id !in touched && l.of.none { it in covered } }
        return mine.copy(lines = (changed + rest).sortedBy { l -> l.of.firstNotNullOfOrNull { at[it] } ?: Int.MAX_VALUE })
    }
}
