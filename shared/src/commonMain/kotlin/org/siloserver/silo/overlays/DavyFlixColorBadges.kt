package org.siloserver.silo.overlays

/** The icon and gradient of one genre. */
data class GenreStyle(val icon: OverlayIconId, val from: String, val to: String)

/** DavyFlix's own styles paint each badge by what it shows. */
val PresetId.isDavyflixStyle: Boolean
    get() = this == PresetId.Color || this == PresetId.Glass || this == PresetId.Clean

/**
 * DavyFlix: the "Color" badge style ([PresetId.Color]). Every badge is a
 * gradient that says what it stands for, with a colour and icon per genre.
 * "Glass" ([PresetId.Glass]) draws dark badges with that colour behind the
 * icon, "Clean white" ([PresetId.Clean]) outlined ones of one width.
 * The same tables as `web/src/davyflix/overlays/colorBadges.ts` and
 * `genreStyle.ts` in the server fork; change them together.
 */
object DavyFlixColorBadges {

    /** On a poster a corner holds one badge more than in the other styles. */
    const val BADGES_PER_CORNER = 4

    /** The least width of a Clean white badge, in its own font size. */
    const val ONE_WIDTH_EM = 4.8f

    /**
     * The least contrast at which the text colour a viewer chose for all badges
     * stays. Yellow reads on black but not on gold, so there the badge keeps its own.
     */
    private const val TEXT_CONTRAST = 3.0

    // Titles carry their genre in the metadata language, so each row matches the
    // English and Dutch names. First match wins: "Sci-Fi & Fantasy" is science fiction.
    private val genreStyles = listOf(
        GenreStyle(OverlayIconId.Orbit, "#35c8ff", "#2d5bff") to Regex("""sci-?fi|science.?fiction"""),
        GenreStyle(OverlayIconId.Ghost, "#ff4d5e", "#8d0f2c") to Regex("""horror|griezel"""),
        GenreStyle(OverlayIconId.Zap, "#ff6a3d", "#c81e1e") to Regex("""action|actie"""),
        GenreStyle(OverlayIconId.Compass, "#ff9a3d", "#d8501b") to Regex("""adventure|avontuur"""),
        GenreStyle(OverlayIconId.Sparkles, "#ff7ad1", "#a23bff") to Regex("""anima"""),
        GenreStyle(OverlayIconId.Laugh, "#ffd54a", "#ff9f1a") to Regex("""comedy|komedie"""),
        GenreStyle(OverlayIconId.Search, "#7c8aa5", "#323c52") to Regex("""crime|misdaad"""),
        GenreStyle(OverlayIconId.BookOpen, "#3ecf8e", "#0f7a5a") to Regex("""documenta"""),
        GenreStyle(OverlayIconId.Users, "#5fdc7a", "#16964a") to Regex("""kids|kinder|family|familie"""),
        GenreStyle(OverlayIconId.Wand, "#b06cff", "#5a2bd6") to Regex("""fantas"""),
        GenreStyle(OverlayIconId.Landmark, "#d1a673", "#7a5230") to Regex("""histor|geschiedenis"""),
        GenreStyle(OverlayIconId.Music, "#ff5fa2", "#c2185b") to Regex("""music|muziek"""),
        GenreStyle(OverlayIconId.Puzzle, "#6d7bff", "#2f2a8f") to Regex("""myster"""),
        GenreStyle(OverlayIconId.Heart, "#ff7a93", "#d81e5b") to Regex("""roman"""),
        GenreStyle(OverlayIconId.Flame, "#ff5a36", "#6e1423") to Regex("""thriller"""),
        GenreStyle(OverlayIconId.Swords, "#9aa36a", "#4d5630") to Regex("""\bwar\b|oorlog"""),
        GenreStyle(OverlayIconId.Star, "#e0a04a", "#8f4f1c") to Regex("""western"""),
        GenreStyle(OverlayIconId.Drama, "#4f8cff", "#5b2bb8") to Regex("""drama|soap"""),
        GenreStyle(OverlayIconId.Tv, "#2fd3d8", "#0a7ca4") to Regex("""talk|reality|news|nieuws"""),
    )

    private val otherGenre = GenreStyle(OverlayIconId.Film, "#64748b", "#334155")

    fun genreStyle(genre: String?): GenreStyle {
        val name = genre.orEmpty().lowercase()
        return genreStyles.firstOrNull { (_, pattern) -> pattern.containsMatchIn(name) }?.first ?: otherGenre
    }

    private fun colors(vararg hex: String): List<OverlayColor> = hex.mapNotNull(OverlayColor::parse)

    private val darkText = OverlayColor.rgb(36, 25, 0)
    private val gold = colors("#ffe9a3", "#d9a227")
    private val spectrum = colors("#ff4f6d", "#f08a12", "#1fa95a", "#2d8bff")
    private val violet = colors("#b06cff", "#4b2bd6")
    private val slate = colors("#4d5a70", "#1f2735")
    private val tmdb = colors("#22b8c4", "#0a78b4")
    private val critics = colors("#ff5a3c", "#c41508")
    private val audience = colors("#ff8a3c", "#cf4a00")
    private val returning = colors("#34c77b", "#0f7a4a")
    private val upcoming = colors("#4f8cff", "#2343c4")
    private val cancelled = colors("#ff5a5f", "#a11228")
    private val plain = List(2) { OverlayColor.Black.withAlpha(0.75) }
    private val plainOutline = OverlayColor.White.withAlpha(0.25)
    private val textShadow = OverlayShadow(x = 0.0, y = 1.0, blur = 2.0, color = OverlayColor.Black.withAlpha(0.45))

    private val glassFill = OverlayColor.rgb(13, 15, 20, 0.8)
    private val glassOutline = OverlayColor.White.withAlpha(0.16)
    private val glassPlain = OverlayColor.rgb(100, 116, 139)
    private val glassHdr = OverlayColor.rgb(160, 82, 245)
    private val glassAudio = OverlayColor.rgb(47, 140, 240)
    private val cleanFill = OverlayColor.Black.withAlpha(0.55)
    private val cleanOutline = OverlayColor.White.withAlpha(0.7)
    private val cleanText = OverlayColor.rgb(11, 13, 18)

    internal fun basePaint(id: PresetId): OverlayBasePaint = when (id) {
        PresetId.Glass -> OverlayBasePaint(background = glassFill, text = OverlayColor.White, border = null)
        PresetId.Clean -> OverlayBasePaint(background = OverlayColor.White, text = cleanText, border = null)
        else -> OverlayBasePaint(background = gold.last(), text = darkText, border = null)
    }

    private fun fill(def: OverlayDef, data: OverlayData): List<OverlayColor> = when (def.id) {
        OverlayId.Resolution, OverlayId.ResolutionHdr, OverlayId.ResolutionHdrAudio, OverlayId.RatingImdb -> gold
        OverlayId.Hdr -> if (data.hdr?.startsWith("DV") == true) violet else spectrum
        OverlayId.Audio, OverlayId.AudioChannels, OverlayId.MultiAudio, OverlayId.MultiSub -> slate
        OverlayId.RatingTmdb -> tmdb
        OverlayId.RatingRt, OverlayId.RtCertifiedFresh -> critics
        OverlayId.RatingRtAudience -> audience
        OverlayId.Genre -> genreStyle(data.genre).let { colors(it.from, it.to) }
        OverlayId.Unavailable -> cancelled
        OverlayId.ShowStatus -> when (def.getValueKey?.invoke(data)) {
            "Returning" -> returning
            "Upcoming" -> upcoming
            "Cancelled" -> cancelled
            else -> plain
        }
        else -> plain
    }

    /**
     * What one badge is painted with. A colour the viewer picked for the badge
     * ([accent]) fills it instead, and a style's own fill replaces both.
     */
    fun paint(def: OverlayDef, data: OverlayData, preset: OverlayPreset, accent: OverlayColor?): OverlayBadgePaint {
        val base = preset.paint(accent)
        if (preset.styleColors?.background != null) return base
        return when (preset.id) {
            PresetId.Glass -> glass(def, data, preset, accent, base)
            PresetId.Clean -> clean(def, data, preset, accent, base)
            else -> color(def, data, preset, accent, base)
        }
    }

    private fun chosenText(preset: OverlayPreset, behind: List<OverlayColor>): OverlayColor? =
        preset.styleColors?.textColor?.takeIf { text -> behind.all { text.contrast(it) >= TEXT_CONTRAST } }

    private fun glass(
        def: OverlayDef, data: OverlayData, preset: OverlayPreset, accent: OverlayColor?, base: OverlayBadgePaint,
    ): OverlayBadgePaint = base.copy(
        background = glassFill,
        outline = glassOutline,
        text = chosenText(preset, listOf(glassFill)) ?: OverlayColor.White,
        chip = accent ?: when (def.id) {
            OverlayId.Hdr -> glassHdr
            OverlayId.Audio, OverlayId.AudioChannels, OverlayId.MultiAudio, OverlayId.MultiSub -> glassAudio
            else -> fill(def, data).let { if (it === plain) glassPlain else it[1] }
        },
    )

    private fun clean(
        def: OverlayDef, data: OverlayData, preset: OverlayPreset, accent: OverlayColor?, base: OverlayBadgePaint,
    ): OverlayBadgePaint {
        if (def.id == OverlayId.Resolution || def.id == OverlayId.ResolutionHdr || def.id == OverlayId.ResolutionHdrAudio) {
            val fill = accent ?: OverlayColor.White
            val text = chosenText(preset, listOf(fill))
                ?: if (fill.readableText == OverlayColor.Black) cleanText else OverlayColor.White
            return base.copy(background = fill, text = text, oneWidth = true)
        }
        val genre = def.id == OverlayId.Genre
        val text = accent
            ?: (if (genre) OverlayColor.parse(genreStyle(data.genre).from) else chosenText(preset, listOf(OverlayColor.Black)))
            ?: OverlayColor.White
        return base.copy(
            background = cleanFill,
            text = text,
            outline = if (genre) text else cleanOutline,
            oneWidth = true,
        )
    }

    private fun color(
        def: OverlayDef, data: OverlayData, preset: OverlayPreset, accent: OverlayColor?, base: OverlayBadgePaint,
    ): OverlayBadgePaint {
        val fill = accent?.let { listOf(it, it) } ?: fill(def, data)
        val dark = fill !== spectrum && fill !== plain && fill.first().isBright
        return base.copy(
            gradient = fill,
            outline = plainOutline.takeIf { fill === plain },
            text = chosenText(preset, if (fill === plain) listOf(OverlayColor.Black) else fill) ?: if (dark) darkText else OverlayColor.White,
            textShadow = textShadow.takeUnless { dark },
        )
    }

    // White text reads better than black on these saturated fills until they
    // get as light as the gold and the comedy yellow.
    private val OverlayColor.isBright: Boolean
        get() = 0.299 * red + 0.587 * green + 0.114 * blue > 190.0 / 255.0

    /** The icon a badge leads with: sound, ratings, runtime and genre have one, format marks are text. */
    fun icon(preset: PresetId, def: OverlayDef, icon: OverlayIconId?): OverlayIconId? = when (preset) {
        PresetId.Glass -> glassIcon(def, icon)
        PresetId.Clean -> colorIcon(def, icon).takeIf { def.id == OverlayId.Genre || it == OverlayIconId.Star }
        else -> colorIcon(def, icon)
    }

    // A Glass badge always has a square, so format marks get an icon too.
    private fun glassIcon(def: OverlayDef, icon: OverlayIconId?): OverlayIconId = when (def.id) {
        OverlayId.Resolution, OverlayId.ResolutionHdr, OverlayId.ResolutionHdrAudio -> OverlayIconId.Monitor
        OverlayId.Hdr -> OverlayIconId.Sparkles
        OverlayId.VideoCodec, OverlayId.Container, OverlayId.ReleaseType, OverlayId.Edition -> OverlayIconId.Film
        OverlayId.Year -> OverlayIconId.Calendar
        else -> colorIcon(def, icon) ?: icon ?: OverlayIconId.Tv
    }

    private fun colorIcon(def: OverlayDef, icon: OverlayIconId?): OverlayIconId? = when (def.id) {
        OverlayId.Audio, OverlayId.AudioChannels -> OverlayIconId.Volume
        OverlayId.RatingImdb, OverlayId.RatingTmdb, OverlayId.RatingRt, OverlayId.RatingRtAudience -> OverlayIconId.Star
        OverlayId.Genre, OverlayId.Runtime, OverlayId.MultiAudio, OverlayId.MultiSub,
        OverlayId.ImdbTop250, OverlayId.RtCertifiedFresh -> icon
        else -> null
    }
}
