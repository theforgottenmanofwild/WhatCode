package com.whatcode.apk

import java.util.Locale

/** What the explorer can pack files into. The order is the order of the Archive format list. No Android here (unit tested). */
enum class ArchiveFormat(
    val label: String,
    val extension: String,
    /** True when the format takes a password (zip and 7z; tar has no encryption). */
    val canEncrypt: Boolean,
    /** True when the compression level means something (plain tar does not compress). */
    val hasLevels: Boolean,
) {
    SEVEN_Z("7z", "7z", canEncrypt = true, hasLevels = true),
    ZIP("zip", "zip", canEncrypt = true, hasLevels = true),
    TAR("tar", "tar", canEncrypt = false, hasLevels = false),
    TAR_BZ2("tar.bz2", "tar.bz2", canEncrypt = false, hasLevels = true),
    TAR_GZ("tar.gz", "tar.gz", canEncrypt = false, hasLevels = true),
    TAR_XZ("tar.xz", "tar.xz", canEncrypt = false, hasLevels = true),
    TAR_LZ4("tar.lz4", "tar.lz4", canEncrypt = false, hasLevels = true),
    TAR_ZSTD("tar.zstd", "tar.zst", canEncrypt = false, hasLevels = true),
    ;

    /** True when there is a choice of how to encrypt (zip: ZipCrypto or AES). A 7z is always AES-256. */
    val choosesEncryption: Boolean get() = this == ZIP

    /** True for the formats made of a tar stream that is squeezed as a whole. */
    val isTar: Boolean get() = this != SEVEN_Z && this != ZIP
}

/** How hard to squeeze, as ZArchiver names the steps. Each format turns these into its own scale. */
enum class ArchiveLevel(val label: String) {
    STORE("No compression"),
    FASTEST("Fastest"),
    FAST("Fast"),
    NORMAL("Normal"),
    MAXIMUM("Maximum"),
    ULTRA("Ultra"),
}

/**
 * The kinds of zip encryption that can be written. Used only when a password is typed. AES-192 is not here: the zip
 * library reads it but cannot write it.
 */
enum class ZipEncryption(val label: String) {
    ZIP_CRYPTO("Data (ZipCrypto)"),
    AES_128("Data (AES-128)"),
    AES_256("Data (AES-256)"),
}

/** How big each piece of a split archive is. [bytes] 0 means one file. */
enum class ArchiveVolume(val label: String, val bytes: Long) {
    NONE("No", 0L),
    MB_10("10 MB", 10L * 1024 * 1024),
    MB_100("100 MB", 100L * 1024 * 1024),
    CD_650("650 MB (CD)", 650L * 1024 * 1024),
    CD_700("700 MB (CD)", 700L * 1024 * 1024),
    GB_1("1 GB", 1024L * 1024 * 1024),
    FAT32("4 GB (FAT32)", 4L * 1024 * 1024 * 1024 - 1),

    /** A size typed by hand; see [ArchiveOptions.customBytes]. */
    CUSTOM("Custom\u2026", 0L),
}

/** Everything the Create archive dialog decides. */
data class ArchiveOptions(
    val format: ArchiveFormat = ArchiveFormat.ZIP,
    val level: ArchiveLevel = ArchiveLevel.NORMAL,
    val encryption: ZipEncryption = ZipEncryption.AES_256,
    val password: String = "",
    val volume: ArchiveVolume = ArchiveVolume.NONE,
    val deleteSources: Boolean = false,
    /** One archive for each thing picked, instead of one archive holding all of them. */
    val separate: Boolean = false,
    /** The size of each piece when [volume] is [ArchiveVolume.CUSTOM]. */
    val customBytes: Long = 0L,
) {
    /** The size of each piece, or 0 for one file. */
    val pieceBytes: Long get() = if (volume == ArchiveVolume.CUSTOM) customBytes else volume.bytes

    /** True when the archive is written with a password: only zip and 7z have one, and only when one is typed. */
    val encrypts: Boolean get() = format.canEncrypt && password.isNotEmpty()
}

/** What an archive is made of, found from its name. */
enum class ArchiveKind { ZIP, SEVEN_Z, TAR, CPIO, AR, ARJ, RAR, SINGLE }

/** The squeezing around a tar stream or a single file. */
enum class Packing { NONE, GZIP, BZIP2, XZ, LZMA, ZSTD, LZ4 }

/** An archive's kind and packing from its name, and whether the name is one piece (`.001`) of a split archive. */
class ArchiveType(val kind: ArchiveKind, val packing: Packing = Packing.NONE, val volume: Boolean = false)

/** Names of archives: which names are one, what to call a new one, and how the pieces of a split one are called. */
object ArchiveNames {

    private val TAR_ENDINGS: List<Pair<String, Packing>> = listOf(
        ".tar.gz" to Packing.GZIP, ".tgz" to Packing.GZIP,
        ".tar.bz2" to Packing.BZIP2, ".tbz2" to Packing.BZIP2, ".tbz" to Packing.BZIP2, ".tb2" to Packing.BZIP2,
        ".tar.xz" to Packing.XZ, ".txz" to Packing.XZ,
        ".tar.lzma" to Packing.LZMA, ".tlz" to Packing.LZMA,
        ".tar.zst" to Packing.ZSTD, ".tar.zstd" to Packing.ZSTD, ".tzst" to Packing.ZSTD,
        ".tar.lz4" to Packing.LZ4,
        ".tar" to Packing.NONE,
    )

    private val SINGLE_ENDINGS: List<Pair<String, Packing>> = listOf(
        ".gz" to Packing.GZIP, ".bz2" to Packing.BZIP2, ".xz" to Packing.XZ,
        ".lzma" to Packing.LZMA, ".zst" to Packing.ZSTD, ".lz4" to Packing.LZ4,
    )

    private val ZIP_ENDINGS = listOf(".zip", ".apk", ".jar", ".aar")

    private val OTHER_ENDINGS = listOf(".7z", ".cpio", ".arj", ".ar", ".rar")

    /** The numbered end of a piece of a split archive: `.001`, `.002`... */
    private val PIECE = Regex("""\.(\d{3})$""")

    /** What [name] is, or null when it does not look like an archive. */
    fun detect(name: String): ArchiveType? {
        var low = name.lowercase(Locale.ROOT)
        var volume = false
        val piece = PIECE.find(low)
        if (piece != null) {
            low = low.substring(0, piece.range.first)
            volume = true
        }
        val type: ArchiveType = when {
            ZIP_ENDINGS.any { low.endsWith(it) } -> ArchiveType(ArchiveKind.ZIP)
            low.endsWith(".7z") -> ArchiveType(ArchiveKind.SEVEN_Z)
            low.endsWith(".rar") -> ArchiveType(ArchiveKind.RAR)
            low.endsWith(".cpio") -> ArchiveType(ArchiveKind.CPIO)
            low.endsWith(".arj") -> ArchiveType(ArchiveKind.ARJ)
            low.endsWith(".ar") -> ArchiveType(ArchiveKind.AR)
            else -> {
                val tar = TAR_ENDINGS.firstOrNull { low.endsWith(it.first) }
                if (tar != null) {
                    ArchiveType(ArchiveKind.TAR, tar.second)
                } else {
                    val single = SINGLE_ENDINGS.firstOrNull { low.endsWith(it.first) } ?: return null
                    ArchiveType(ArchiveKind.SINGLE, single.second)
                }
            }
        }
        return ArchiveType(type.kind, type.packing, volume)
    }

    fun isArchive(name: String): Boolean = detect(name) != null

    /** [name] without the ending that makes it an archive (`Books.tar.gz` is `Books`); the name itself if it has none. */
    fun stem(name: String): String {
        var base = name
        val piece = PIECE.find(base)
        if (piece != null && detect(name) != null) base = base.substring(0, piece.range.first)
        val low = base.lowercase(Locale.ROOT)
        val ending = (TAR_ENDINGS.map { it.first } + SINGLE_ENDINGS.map { it.first } + ZIP_ENDINGS + OTHER_ENDINGS)
            .filter { low.endsWith(it) && base.length > it.length }
            .maxByOrNull { it.length }
        return if (ending == null) base else base.substring(0, base.length - ending.length)
    }

    /** [name] ending the way [format] does: an archive ending of another format is swapped, otherwise the ending is added. */
    fun retarget(name: String, format: ArchiveFormat): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return trimmed
        return "${stem(trimmed)}.${format.extension}"
    }

    /**
     * What the Create archive box first calls the archive: the one thing picked without its own ending (a folder keeps
     * its whole name), or the name of the folder showing when more than one thing is picked, then the ending of [format].
     * [picked] holds the name of each thing and whether it is a folder.
     */
    fun suggest(picked: List<Pair<String, Boolean>>, folderName: String, format: ArchiveFormat): String {
        val stem = if (picked.size == 1) {
            val (name, isDir) = picked[0]
            if (isDir) name else name.substringBeforeLast('.', name).ifEmpty { name }
        } else {
            folderName.ifEmpty { "archive" }
        }
        return "$stem.${format.extension}"
    }

    /** The name of the first piece of a split archive written as [name]. */
    fun firstPiece(name: String, format: ArchiveFormat): String =
        if (format == ArchiveFormat.ZIP && name.endsWith(".zip", ignoreCase = true)) name.substring(0, name.length - ".zip".length) + ".z01" else "$name.001"

    /** The name of piece [number] (from 1) of a split archive. [name] is the archive's name without the piece numbers. */
    fun piece(name: String, number: Int): String = "$name." + number.toString().padStart(3, '0')

    /**
     * A name for a new archive that nothing in the folder uses yet, counting up (`Books (2).zip`) when it must. When the
     * archive is going to be split, the name of its first piece must also be free.
     */
    fun unique(name: String, format: ArchiveFormat, split: Boolean, taken: (String) -> Boolean): String {
        fun free(candidate: String) = !taken(candidate) && (!split || !taken(firstPiece(candidate, format)))
        if (free(name)) return name
        val stem = stem(name)
        val ending = name.substring(stem.length)
        var n = 2
        while (true) {
            val candidate = "$stem ($n)$ending"
            if (free(candidate)) return candidate
            n++
        }
    }
}

/** The scales of each squeezer, worked out from an [ArchiveLevel]. No Android here (unit tested). */
object ArchiveLevels {

    /** The 0 to 9 scale of zlib and gzip. */
    fun deflate(level: ArchiveLevel): Int = when (level) {
        ArchiveLevel.STORE -> 0
        ArchiveLevel.FASTEST -> 1
        ArchiveLevel.FAST -> 3
        ArchiveLevel.NORMAL -> 6
        ArchiveLevel.MAXIMUM -> 8
        ArchiveLevel.ULTRA -> 9
    }

    /** The 1 to 9 block size of bzip2, in 100 kB. */
    fun bzip2Block(level: ArchiveLevel): Int = when (level) {
        ArchiveLevel.STORE, ArchiveLevel.FASTEST -> 1
        ArchiveLevel.FAST -> 3
        ArchiveLevel.NORMAL -> 6
        ArchiveLevel.MAXIMUM -> 8
        ArchiveLevel.ULTRA -> 9
    }

    /** The 0 to 9 presets of LZMA2 (7z and xz), before [fitLzma] holds them to the memory there is. */
    fun lzmaPreset(level: ArchiveLevel): Int = when (level) {
        ArchiveLevel.STORE -> 0
        ArchiveLevel.FASTEST -> 1
        ArchiveLevel.FAST -> 3
        ArchiveLevel.NORMAL -> 5
        ArchiveLevel.MAXIMUM -> 7
        ArchiveLevel.ULTRA -> 9
    }

    /** The levels of Zstandard. */
    fun zstd(level: ArchiveLevel): Int = when (level) {
        ArchiveLevel.STORE, ArchiveLevel.FASTEST -> 1
        ArchiveLevel.FAST -> 3
        ArchiveLevel.NORMAL -> 6
        ArchiveLevel.MAXIMUM -> 12
        ArchiveLevel.ULTRA -> 19
    }

    /**
     * The LZMA2 preset to use for [wanted]: the highest one up to it whose encoder fits in about half of [maxMemoryBytes].
     * Preset 9 alone wants over 600 MB, which no phone has to give to one app, so Ultra falls back to the best that fits.
     */
    fun fitLzma(wanted: Int, maxMemoryBytes: Long): Int {
        var preset = wanted.coerceIn(0, 9)
        while (preset > 0) {
            val needed = try {
                org.tukaani.xz.LZMA2Options(preset).encoderMemoryUsage.toLong() * 1024L
            } catch (_: Exception) {
                Long.MAX_VALUE
            }
            if (needed <= maxMemoryBytes / 2) return preset
            preset--
        }
        return 0
    }
}
