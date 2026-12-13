package eu.dragowing.davyflix.streams

import org.siloserver.silo.model.catalog.FileVersion
import java.util.Locale

/**
 * DavyFlix: what the stream picker shows for one version, like a clean AIOStreams formatter.
 *
 * Built from the structured fields of the version (resolution, codecs, HDR, size, audio tracks,
 * release name) and, for AIOStreams rows (`virtual://`), from the addon's own label that the
 * server keeps verbatim in `edition_raw` (stream name + description). Display only: the order
 * of the versions is never touched ("Trust server order" in AIOStreams).
 */
data class StreamCardInfo(
    /** Clean release name, or null when nothing better than the badges is known. */
    val title: String?,
    /** The scraper that found the stream (Torrentio, Comet, StremThru Torz, ...). */
    val addon: String?,
    /** Debrid service code (RD, AD, TB, ...) when the label names one. */
    val service: String?,
    val badges: List<StreamBadge>,
    val languages: List<StreamLanguage>,
) {
    /** One line for places that cannot show the card (trigger value, accessibility). */
    val summary: String
        get() = badges.filter { it.kind != StreamBadgeKind.Size && it.kind != StreamBadgeKind.Uncached }
            .take(4).joinToString(" · ") { it.text }
}

enum class StreamBadgeKind { Resolution, Source, Hdr, VideoCodec, Audio, Size, Cached, Uncached }

data class StreamBadge(val text: String, val kind: StreamBadgeKind)

/** An audio language: flag, Dutch name and whether it is a dub (or the multi-audio marker). */
data class StreamLanguage(val code: String, val flag: String?, val name: String, val dub: Boolean = false) {
    val label: String
        get() = listOfNotNull(flag, if (dub) "$name Dub" else name).joinToString(" ")

    companion object {
        const val MULTI = "multi"
    }
}

object StreamCardFormatter {

    fun format(version: FileVersion, originalLanguage: String? = null): StreamCardInfo {
        val providerText = providerText(version)
        val lines = providerText?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val nameLine = lines.firstOrNull().orEmpty()
        val releaseName = cleanReleaseSource(version, lines)
        // Everything we may parse for quality facts. The release name goes first so that a
        // structured value is confirmed by the name rather than by a stray word in the label.
        val text = listOfNotNull(releaseName, providerText, version.fileName).joinToString("\n")

        val badges = buildList {
            resolution(version, text)?.let { add(StreamBadge(it, StreamBadgeKind.Resolution)) }
            source(text)?.let { add(StreamBadge(it, StreamBadgeKind.Source)) }
            hdr(version, text).forEach { add(StreamBadge(it, StreamBadgeKind.Hdr)) }
            videoCodec(version, text)?.let { add(StreamBadge(it, StreamBadgeKind.VideoCodec)) }
            audio(version, text).forEach { add(StreamBadge(it, StreamBadgeKind.Audio)) }
            size(version, text)?.let { add(StreamBadge(it, StreamBadgeKind.Size)) }
        }.toMutableList()

        val service = if (providerText != null) debridService(nameLine, providerText) else null
        when (cacheState(nameLine, providerText)) {
            true -> badges.add(
                StreamBadge(if (service != null) "⚡ $service Instant" else "⚡ Cached", StreamBadgeKind.Cached),
            )
            false -> badges.add(
                StreamBadge(if (service != null) "⏳ $service download" else "⏳ Niet gecachet", StreamBadgeKind.Uncached),
            )
            null -> Unit
        }

        return StreamCardInfo(
            // No release name: the addon's first description line, else its name line.
            title = (listOfNotNull(releaseName) + lines.drop(1).take(1) + lines.take(1))
                .map(::cleanTitle).firstOrNull { it.length >= 3 },
            addon = providerText?.let { addon(lines, it) },
            service = service,
            badges = badges,
            languages = languages(version, providerText, releaseName, originalLanguage),
        )
    }

    // --- Sources -------------------------------------------------------------

    private fun isVirtual(version: FileVersion): Boolean =
        version.container.equals("virtual", ignoreCase = true) ||
            version.filePath?.startsWith("virtual:", ignoreCase = true) == true

    /** The addon's label for an AIOStreams row, like the web's `providerResultText`. */
    fun providerText(version: FileVersion): String? {
        if (!isVirtual(version)) return null
        val text = version.editionRaw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.startsWith("virtual:", ignoreCase = true)) return null
        return text
    }

    private val VIDEO_EXTENSION = Regex("(?i)\\.(mkv|mp4|avi|m2ts|ts|mov|wmv|m4v|webm)$")
    private val RELEASE_LIKE = Regex("(?i)(2160p|1080p|720p|480p|\\b4k\\b|x26[45]|h\\.?26[45]|hevc|web-?dl|bluray|remux|\\.(mkv|mp4)$)")

    /** The best raw release string: server release name, a real file name, or a line of the label. */
    private fun cleanReleaseSource(version: FileVersion, lines: List<String>): String? {
        version.releaseName?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("virtual:", true) }?.let { return it }
        if (!isVirtual(version)) {
            version.fileName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // AIOStreams formatters put the file name on its own line ("📄 Name.2023.2160p...mkv").
        val candidates = lines.drop(1).ifEmpty { lines }
        return candidates
            .map(::stripLeadingSymbols)
            .filter { RELEASE_LIKE.containsMatchIn(it) && it.count { c -> c == '.' || c == ' ' } >= 2 }
            .maxByOrNull { line -> (if (VIDEO_EXTENSION.containsMatchIn(line)) 100 else 0) + line.count { it == '.' } }
    }

    private fun stripLeadingSymbols(value: String): String =
        value.dropWhile { !it.isLetterOrDigit() && it != '[' && it != '(' }.trim()

    /** "Movie.Name.2023.2160p.WEB-DL.DV.HDR.H265-GRP.mkv" -> "Movie Name 2023 2160p WEB-DL DV HDR H265-GRP". */
    fun cleanTitle(raw: String): String {
        var text = stripLeadingSymbols(raw.trim())
        text = VIDEO_EXTENSION.replace(text, "")
        text = Regex("(?i)^(\\[\\s*)?(www\\.)?[a-z0-9-]+\\.(com|org|net|to|me|cc|io|xyz)(\\s*])?\\s*[-–]?\\s*").replace(text, "")
        // Dots and underscores between words become spaces; keep 5.1, 7.1, H.264 and the like.
        text = Regex("(?<!\\d)([1-9])\\.([0-9])(?!\\d)").replace(text, "$1\u0000$2")
        text = Regex("(?i)\\b(h)\\.(26[45])").replace(text, "$1\u0000$2")
        text = text.replace('.', ' ').replace('\u0000', '.')
        text = text.replace('_', ' ')
        text = text.filter { it.isLetterOrDigit() || it.isWhitespace() || it in ".-+()[]&',!:" }
        return text.replace(Regex("\\s+"), " ").trim(' ', '-', '.')
    }

    // --- Quality -------------------------------------------------------------

    private fun resolution(version: FileVersion, text: String): String? {
        val structured = version.resolution?.lowercase()?.trim().orEmpty() +
            " " + version.videoTracks?.firstOrNull()?.resolution?.lowercase().orEmpty()
        fun pick(value: String): String? = when {
            Regex("2160|\\b4k\\b|\\buhd\\b").containsMatchIn(value) -> "4K"
            "1440" in value -> "1440p"
            "1080" in value -> "1080p"
            "720" in value -> "720p"
            Regex("576|480|\\bsd\\b").containsMatchIn(value) -> "SD"
            else -> null
        }
        pick(structured)?.let { return it }
        version.videoTracks?.firstNotNullOfOrNull { it.height }?.let { h ->
            return when {
                h >= 1600 -> "4K"; h >= 1300 -> "1440p"; h >= 900 -> "1080p"; h >= 650 -> "720p"; h > 0 -> "SD"; else -> null
            }
        }
        return pick(text.lowercase())
    }

    private fun source(text: String): String? {
        val t = text.lowercase()
        return when {
            Regex("\\bremux\\b").containsMatchIn(t) -> "REMUX"
            Regex("blu-?ray|\\bbdrip\\b|\\bbrrip\\b|\\bbd\\b").containsMatchIn(t) -> "BluRay"
            Regex("web-?dl|\\bweb\\b(?!-?rip)").containsMatchIn(t) -> "WEB-DL"
            Regex("web-?rip").containsMatchIn(t) -> "WEBRip"
            Regex("\\bhdtv\\b").containsMatchIn(t) -> "HDTV"
            Regex("\\bdvd(rip)?\\b").containsMatchIn(t) -> "DVD"
            Regex("\\b(cam|hdcam|camrip|telesync|hdts)\\b").containsMatchIn(t) -> "CAM"
            else -> null
        }
    }

    private fun hdr(version: FileVersion, text: String): List<String> {
        val formats = version.videoTracks.orEmpty().mapNotNull { it.hdrFormat?.lowercase() }.joinToString(" ")
        val dvTrack = version.videoTracks.orEmpty().any { !it.dolbyVision.isNullOrBlank() || it.dolbyVisionProfile != null }
        val t = text.lowercase()
        val dv = dvTrack || "dolby vision" in formats || "dovi" in formats ||
            Regex("\\b(dv|dovi)\\b|dolby ?vision").containsMatchIn(t)
        val hdr10Plus = "hdr10+" in formats || "hdr10plus" in formats || Regex("hdr10(\\+|plus)").containsMatchIn(t)
        val hdr10 = "hdr10" in formats || Regex("\\bhdr10\\b(?!\\+|plus)").containsMatchIn(t)
        val hlg = "hlg" in formats || Regex("\\bhlg\\b").containsMatchIn(t)
        val hdrAny = version.hdr || formats.isNotBlank() || Regex("\\bhdr\\b").containsMatchIn(t)
        return buildList {
            if (dv) add("Dolby Vision")
            when {
                hdr10Plus -> add("HDR10+")
                hdr10 -> add("HDR10")
                hlg -> add("HLG")
                hdrAny && !dv -> add("HDR")
            }
        }
    }

    private fun videoCodec(version: FileVersion, text: String): String? {
        fun pick(value: String): String? = when {
            Regex("hevc|h\\.?265|x265").containsMatchIn(value) -> "HEVC"
            Regex("\\bav1\\b").containsMatchIn(value) -> "AV1"
            Regex("\\bavc\\b|h\\.?264|x264").containsMatchIn(value) -> "H.264"
            Regex("vp9").containsMatchIn(value) -> "VP9"
            Regex("xvid|divx").containsMatchIn(value) -> "XviD"
            else -> null
        }
        return pick((version.codecVideo ?: version.videoTracks?.firstOrNull()?.codec).orEmpty().lowercase())
            ?: pick(text.lowercase())
    }

    private fun audio(version: FileVersion, text: String): List<String> {
        val t = text.lowercase()
        val trackCodecs = (listOfNotNull(version.codecAudio) + version.audioTracks.orEmpty().mapNotNull { it.codec })
            .joinToString(" ").lowercase()
        fun pick(value: String): String? = when {
            Regex("truehd|true-hd").containsMatchIn(value) -> "TrueHD"
            Regex("dts[- ]?x\\b|dts:x").containsMatchIn(value) -> "DTS:X"
            Regex("dts[- ]?hd[- ]?ma|dts-?ma").containsMatchIn(value) -> "DTS-HD MA"
            Regex("dts[- ]?hd").containsMatchIn(value) -> "DTS-HD"
            Regex("\\bdts\\b").containsMatchIn(value) -> "DTS"
            Regex("e-?ac-?3|ddp|dd\\+|\\bec-3\\b|dolby digital plus").containsMatchIn(value) -> "EAC3"
            Regex("\\bac-?3\\b|\\bdd\\b|dd5|dolby digital").containsMatchIn(value) -> "AC3"
            Regex("\\bflac\\b").containsMatchIn(value) -> "FLAC"
            Regex("\\bopus\\b").containsMatchIn(value) -> "Opus"
            Regex("\\baac\\b").containsMatchIn(value) -> "AAC"
            Regex("\\bpcm\\b|\\blpcm\\b").containsMatchIn(value) -> "PCM"
            Regex("\\bmp3\\b").containsMatchIn(value) -> "MP3"
            else -> null
        }
        val codec = pick(t) ?: pick(trackCodecs)
        val defaultTrack = version.audioTracks?.firstOrNull { it.isDefault } ?: version.audioTracks?.firstOrNull()
        val channels = defaultTrack?.channels?.let { ch ->
            when (ch) { 8 -> "7.1"; 6 -> "5.1"; 2 -> "2.0"; 1 -> "1.0"; else -> null }
        } ?: Regex("(?<![\\d.])([1-9]\\.[01])(?!\\d)").findAll(t.replace(Regex("[hx]\\.26[45]"), ""))
            .map { it.groupValues[1] }.firstOrNull { it in setOf("7.1", "5.1", "2.0", "6.1") }
        val atmos = "atmos" in t || "atmos" in trackCodecs ||
            version.audioTracks.orEmpty().any { it.title?.contains("atmos", ignoreCase = true) == true }
        return buildList {
            if (atmos) add("Atmos")
            when {
                codec != null && channels != null -> add("$codec $channels")
                codec != null -> add(codec)
                channels != null -> add(channels)
            }
        }
    }

    private val SIZE = Regex("(?i)(\\d+(?:[.,]\\d+)?)\\s*(TB|TiB|GB|GiB|MB|MiB)\\b")

    private fun size(version: FileVersion, text: String): String? {
        if (version.fileSize > 0) return formatBytes(version.fileSize)
        val match = SIZE.find(text) ?: return null
        val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase(Locale.ROOT).replace("I", "")
        return if (unit == "MB" && number >= 1000) formatNumber(number / 1024) + " GB" else formatNumber(number) + " " + unit
    }

    fun formatBytes(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb >= 1000 -> formatNumber(gb / 1024) + " TB"
            gb >= 1 -> formatNumber(gb) + " GB"
            else -> formatNumber(bytes / (1024.0 * 1024.0)).substringBefore('.') + " MB"
        }
    }

    private fun formatNumber(value: Double): String = String.format(Locale.US, "%.1f", value).removeSuffix(".0")

    // --- Provider facts --------------------------------------------------------

    private val SERVICES = linkedMapOf(
        "real-?debrid|realdebrid|\\brd\\b" to "RD",
        "all-?debrid|alldebrid|\\bad\\b" to "AD",
        "premiumize|\\bpm\\b" to "PM",
        "torbox|\\btb\\b" to "TB",
        "debrid-?link|\\[dl[+⚡\\]]" to "DL",
        "easydebrid" to "ED",
        "offcloud" to "OC",
        "pikpak|\\bpkp\\b" to "PikPak",
    )

    private val SHORT_CODES = mapOf(
        "rd" to "RD", "ad" to "AD", "pm" to "PM", "tb" to "TB", "dl" to "DL", "ed" to "ED", "oc" to "OC", "pkp" to "PikPak",
    )

    /** Service code from the stream name line (AIOStreams puts "[RD⚡]" or "RD+" there). */
    private fun debridService(nameLine: String, text: String): String? {
        val name = nameLine.lowercase()
        SERVICES.forEach { (pattern, code) -> if (Regex(pattern).containsMatchIn(name)) return code }
        // Full service names and bracketed or "+" codes ("[RD+]", "TB⚡") anywhere in the label.
        val all = text.lowercase()
        Regex("(?:\\[|\\b)(rd|ad|pm|tb|dl|ed|oc|pkp)(?:\\+|⚡|\\s*download|])").find(all)?.let { match ->
            return SHORT_CODES[match.groupValues[1]]
        }
        listOf(
            "real-?debrid|realdebrid" to "RD", "all-?debrid|alldebrid" to "AD", "premiumize" to "PM",
            "torbox" to "TB", "debrid-?link" to "DL", "easydebrid" to "ED", "offcloud" to "OC",
        ).forEach { (pattern, code) -> if (Regex(pattern).containsMatchIn(all)) return code }
        return null
    }

    /** true = instant/cached, false = must download first, null = unknown (not a debrid row). */
    private fun cacheState(nameLine: String, text: String?): Boolean? {
        if (text == null) return null
        val name = nameLine.lowercase()
        val all = text.lowercase()
        if ("⏳" in text || Regex("uncached|not cached|niet gecachet|\\bdownload\\]|\\w+ download\\b").containsMatchIn(name) ||
            "uncached" in all
        ) return false
        if ("⚡" in text || Regex("\\b(rd|ad|pm|tb|dl|ed|oc|pkp)\\+").containsMatchIn(all) ||
            Regex("\\binstant\\b|\\bcached\\b").containsMatchIn(all)
        ) return true
        return null
    }

    private val ADDONS = listOf(
        "StremThru Torz", "StremThru Store", "StremThru", "Torrentio", "Comet", "MediaFusion", "Jackettio",
        "Knightcrawler", "Peerflix", "Orion", "Debridio", "TorBox", "Easynews+", "Easynews", "Zilean",
        "Bitmagnet", "Sootio", "Prowlarr", "Jackett", "DMM", "Torznab", "Newznab", "NZBHydra", "Usenet",
        "Torrent Galaxy", "TorrentGalaxy", "ThePirateBay", "1337x", "YTS", "EZTV", "RARBG", "Nyaa",
        "Meteor", "Cinemeta", "Webstreamr", "SeaDex", "AnimeTosho", "Torrents DB", "TorrentsDB",
    )

    /** "🔍 Torrentio" line of the AIOStreams formatter, else a known addon name in the label. */
    private fun addon(lines: List<String>, text: String): String? {
        lines.firstOrNull { it.contains("🔍") }?.let { line ->
            line.substringAfter("🔍").trim().split('|', '·', '•').firstOrNull()?.let(::stripLeadingSymbols)
                ?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 }?.let { return it }
        }
        return ADDONS.firstOrNull { name ->
            Regex("(?i)(?<![\\p{L}\\p{N}])${Regex.escape(name)}(?![\\p{L}\\p{N}])").containsMatchIn(text)
        }
    }

    // --- Languages --------------------------------------------------------------

    private data class Lang(val flag: String, val name: String)

    private val LANGUAGES = mapOf(
        "en" to Lang("🇬🇧", "Engels"), "de" to Lang("🇩🇪", "Duits"), "nl" to Lang("🇳🇱", "Nederlands"),
        "fr" to Lang("🇫🇷", "Frans"), "it" to Lang("🇮🇹", "Italiaans"), "es" to Lang("🇪🇸", "Spaans"),
        "es-419" to Lang("🇲🇽", "Spaans (Latijns-Amerika)"), "pt" to Lang("🇵🇹", "Portugees"),
        "pt-br" to Lang("🇧🇷", "Portugees (Brazilië)"), "ja" to Lang("🇯🇵", "Japans"), "ko" to Lang("🇰🇷", "Koreaans"),
        "zh" to Lang("🇨🇳", "Chinees"), "ru" to Lang("🇷🇺", "Russisch"), "uk" to Lang("🇺🇦", "Oekraïens"),
        "pl" to Lang("🇵🇱", "Pools"), "cs" to Lang("🇨🇿", "Tsjechisch"), "hu" to Lang("🇭🇺", "Hongaars"),
        "ro" to Lang("🇷🇴", "Roemeens"), "el" to Lang("🇬🇷", "Grieks"), "tr" to Lang("🇹🇷", "Turks"),
        "sv" to Lang("🇸🇪", "Zweeds"), "da" to Lang("🇩🇰", "Deens"), "no" to Lang("🇳🇴", "Noors"),
        "fi" to Lang("🇫🇮", "Fins"), "ar" to Lang("🇸🇦", "Arabisch"), "he" to Lang("🇮🇱", "Hebreeuws"),
        "hi" to Lang("🇮🇳", "Hindi"), "ta" to Lang("🇮🇳", "Tamil"), "te" to Lang("🇮🇳", "Telugu"),
        "th" to Lang("🇹🇭", "Thai"), "vi" to Lang("🇻🇳", "Vietnamees"), "id" to Lang("🇮🇩", "Indonesisch"),
        "ms" to Lang("🇲🇾", "Maleis"), "fa" to Lang("🇮🇷", "Perzisch"), "bg" to Lang("🇧🇬", "Bulgaars"),
        "hr" to Lang("🇭🇷", "Kroatisch"), "sr" to Lang("🇷🇸", "Servisch"), "sk" to Lang("🇸🇰", "Slowaaks"),
        "sl" to Lang("🇸🇮", "Sloveens"), "lt" to Lang("🇱🇹", "Litouws"), "lv" to Lang("🇱🇻", "Lets"),
        "et" to Lang("🇪🇪", "Ests"),
    )

    private val CODE_ALIASES = mapOf(
        "eng" to "en", "ger" to "de", "deu" to "de", "dut" to "nl", "nld" to "nl", "fre" to "fr", "fra" to "fr",
        "ita" to "it", "spa" to "es", "esp" to "es", "por" to "pt", "jpn" to "ja", "kor" to "ko", "chi" to "zh",
        "zho" to "zh", "rus" to "ru", "ukr" to "uk", "pol" to "pl", "cze" to "cs", "ces" to "cs", "hun" to "hu",
        "rum" to "ro", "ron" to "ro", "gre" to "el", "ell" to "el", "tur" to "tr", "swe" to "sv", "dan" to "da",
        "nor" to "no", "nob" to "no", "fin" to "fi", "ara" to "ar", "heb" to "he", "hin" to "hi", "tam" to "ta",
        "tel" to "te", "tha" to "th", "vie" to "vi", "ind" to "id", "may" to "ms", "msa" to "ms", "per" to "fa",
        "fas" to "fa", "bul" to "bg", "hrv" to "hr", "srp" to "sr", "slo" to "sk", "slk" to "sk", "slv" to "sl",
        "lit" to "lt", "lav" to "lv", "est" to "et", "pt-br" to "pt-br", "es-419" to "es-419", "es-mx" to "es-419",
        "nb" to "no", "nn" to "no", "iw" to "he", "in" to "id",
    )

    /** Words in a release or label: English and native names, plus scene codes in capitals. */
    private val LANGUAGE_WORDS = mapOf(
        "english" to "en", "german" to "de", "deutsch" to "de", "dutch" to "nl", "nederlands" to "nl",
        "flemish" to "nl", "vlaams" to "nl", "french" to "fr", "français" to "fr", "francais" to "fr",
        "truefrench" to "fr", "vff" to "fr", "vfq" to "fr", "italian" to "it", "italiano" to "it", "spanish" to "es",
        "español" to "es", "espanol" to "es", "castellano" to "es", "latino" to "es-419", "portuguese" to "pt",
        "português" to "pt", "brazilian" to "pt-br", "japanese" to "ja", "korean" to "ko", "chinese" to "zh",
        "mandarin" to "zh", "cantonese" to "zh", "russian" to "ru", "ukrainian" to "uk", "polish" to "pl",
        "czech" to "cs", "hungarian" to "hu", "romanian" to "ro", "greek" to "el", "turkish" to "tr",
        "swedish" to "sv", "danish" to "da", "norwegian" to "no", "finnish" to "fi", "arabic" to "ar",
        "hebrew" to "he", "hindi" to "hi", "tamil" to "ta", "telugu" to "te", "thai" to "th",
        "vietnamese" to "vi", "indonesian" to "id", "malay" to "ms", "persian" to "fa", "bulgarian" to "bg",
        "croatian" to "hr", "serbian" to "sr", "slovak" to "sk", "slovenian" to "sl", "lithuanian" to "lt",
        "latvian" to "lv", "estonian" to "et",
    )

    /** Upper-case scene codes only ("GER", "ITA"); lower-case "eng" in a title is too ambiguous. */
    private val SCENE_CODES = setOf(
        "ENG", "GER", "DEU", "NLD", "DUT", "FRE", "FRA", "ITA", "SPA", "ESP", "JPN", "KOR", "RUS", "POR",
        "HIN", "POL", "TUR", "SWE", "DAN", "NOR", "FIN", "CHI", "ZHO", "UKR", "CZE", "HUN", "ARA", "TAM", "TEL",
    )

    private val COUNTRY_LANGUAGE = mapOf(
        "GB" to "en", "US" to "en", "AU" to "en", "CA" to "en", "IE" to "en", "NZ" to "en", "DE" to "de", "AT" to "de",
        "CH" to "de", "NL" to "nl", "FR" to "fr", "IT" to "it", "ES" to "es", "MX" to "es-419", "AR" to "es-419",
        "PT" to "pt", "BR" to "pt-br", "JP" to "ja", "KR" to "ko", "CN" to "zh", "TW" to "zh", "HK" to "zh",
        "RU" to "ru", "UA" to "uk", "PL" to "pl", "CZ" to "cs", "HU" to "hu", "RO" to "ro", "GR" to "el",
        "TR" to "tr", "SE" to "sv", "DK" to "da", "NO" to "no", "FI" to "fi", "SA" to "ar", "AE" to "ar",
        "EG" to "ar", "IL" to "he", "IN" to "hi", "TH" to "th", "VN" to "vi", "ID" to "id", "MY" to "ms",
        "IR" to "fa", "BG" to "bg", "HR" to "hr", "RS" to "sr", "SK" to "sk", "SI" to "sl", "LT" to "lt",
        "LV" to "lv", "EE" to "et",
    )

    fun normalizeLanguage(raw: String?): String? {
        val code = raw?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-')?.takeIf { it.isNotEmpty() } ?: return null
        if (code == "und" || code == "mul" || code == "zxx" || code == "unknown") return null
        CODE_ALIASES[code]?.let { return it }
        if (code in LANGUAGES) return code
        val base = code.substringBefore('-')
        CODE_ALIASES[base]?.let { return it }
        if (base in LANGUAGES) return base
        LANGUAGE_WORDS[code]?.let { return it }
        return null
    }

    private val SUBTITLE_HINT = Regex("(?i)💬|\\bsubs?\\b|subtitle|subbed|ondertitel|\\bcc\\b")
    private val MULTI_HINT = Regex("(?i)\\bmulti(-?audio|-?lang|\\b)|\\bdual(-|\\s)?audio\\b|\\bdual\\b|\\bmulti\\b")
    private val GERMAN_DL = Regex("\\bGerman\\b.*\\bDL\\b|\\bDL\\b.*\\b(German|GER)\\b")
    private val DUB_HINT = Regex("(?i)\\bdub(bed)?\\b|\\bsynchro\\b")

    private val TITLE_END = Regex("(?i)\\b(19|20)\\d{2}\\b|\\b\\d{3,4}p\\b|\\bS\\d{1,2}E\\d{1,3}\\b|\\b4k\\b")

    /** The part after the title (year, resolution or episode), so "The Italian Job" is no language. */
    private fun afterTitle(text: String): String {
        val match = TITLE_END.find(text) ?: return text
        return text.substring(match.range.first)
    }

    private fun flagLanguages(text: String): List<String> {
        val result = mutableListOf<String>()
        val cps = text.codePoints().toArray()
        var i = 0
        while (i < cps.size - 1) {
            val a = cps[i]; val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                val country = "${'A' + (a - 0x1F1E6)}${'A' + (b - 0x1F1E6)}"
                COUNTRY_LANGUAGE[country]?.let(result::add)
                i += 2
            } else {
                i++
            }
        }
        return result
    }

    private fun wordLanguages(text: String): List<String> {
        val result = mutableListOf<String>()
        Regex("[\\p{L}][\\p{L}-]*").findAll(text).forEach { match ->
            val word = match.value
            LANGUAGE_WORDS[word.lowercase(Locale.ROOT)]?.let { result.add(it); return@forEach }
            if (word in SCENE_CODES) normalizeLanguage(word)?.let(result::add)
        }
        return result
    }

    private fun languages(
        version: FileVersion,
        providerText: String?,
        releaseName: String?,
        originalLanguage: String?,
    ): List<StreamLanguage> {
        val codes = LinkedHashSet<String>()
        version.audioTracks.orEmpty().forEach { track -> normalizeLanguage(track.language)?.let(codes::add) }
        // Audio lines of the label, never the subtitle line ("💬 Dutch", "NL subs").
        val labelLines = providerText?.lines().orEmpty().filterNot { SUBTITLE_HINT.containsMatchIn(it) }
        labelLines.forEach { line ->
            codes.addAll(flagLanguages(line))
            codes.addAll(wordLanguages(afterTitle(line)))
        }
        releaseName?.let { name ->
            codes.addAll(wordLanguages(afterTitle(name.replace('.', ' ').replace('_', ' '))))
        }
        val all = listOfNotNull(providerText, releaseName).joinToString("\n")
        if (GERMAN_DL.containsMatchIn(all.replace('.', ' '))) codes.add("de")
        val multi = MULTI_HINT.containsMatchIn(labelLines.joinToString("\n") + "\n" + releaseName.orEmpty().replace('.', ' ')) ||
            GERMAN_DL.containsMatchIn(all.replace('.', ' ')) || codes.size >= 2
        val original = normalizeLanguage(originalLanguage)
        val dubbedHint = DUB_HINT.containsMatchIn(all)
        val result = codes.mapNotNull { code ->
            val lang = LANGUAGES[code] ?: return@mapNotNull null
            val dub = when {
                original != null -> code.substringBefore('-') != original.substringBefore('-')
                else -> dubbedHint && code != "en"
            }
            StreamLanguage(code, lang.flag, lang.name, dub)
        }.toMutableList()
        if (multi) result.add(StreamLanguage(StreamLanguage.MULTI, null, "Multi / Dual Audio"))
        return result
    }
}
