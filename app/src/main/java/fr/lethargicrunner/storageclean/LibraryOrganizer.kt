package fr.lethargicrunner.storageclean

import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Informations nécessaires pour préparer le classement d'un fichier.
 * Les métadonnées sont facultatives et ne sont jamais inventées.
 */
data class LibraryFile(
    val path: String,
    val modifiedAtMillis: Long? = null,
    val capturedAtMillis: Long? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val albumId: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val trackTotal: Int? = null,
    val discNumber: Int? = null,
    val discTotal: Int? = null,
)

enum class MusicAlbumStatus(val label: String) {
    IDENTIFIED("Album identifié"),
    COMPLETE("Album complet"),
    INCOMPLETE("Album incomplet"),
    UNCERTAIN("Album incertain"),
    ISOLATED("Morceau isolé"),
}

/**
 * Groupe de classement prévisionnel.
 * La destination est relative au futur dossier Bibliothèque.
 */
data class LibraryPlanGroup(
    val destinationRelativePath: String,
    val files: List<LibraryFile>,
    val reason: String,
    val musicStatus: MusicAlbumStatus? = null,
)

/**
 * Organisateur en lecture seule.
 * Ne copie, ne déplace et ne supprime aucun fichier.
 */
object LibraryOrganizer {

    private data class Target(
        val destination: String,
        val reason: String,
        val groupingKey: String,
    )

    fun plan(files: List<LibraryFile>): List<LibraryPlanGroup> {
        val members = LinkedHashMap<String, MutableList<LibraryFile>>()
        val targets = LinkedHashMap<String, Target>()

        files.forEach { file ->
            val target = classify(file)
            val key = target.groupingKey

            if (key !in members) {
                members[key] = mutableListOf()
                targets[key] = target
            }

            members.getValue(key).add(file)
        }

        return members.map { (key, groupFiles) ->
            val target = targets.getValue(key)

            if (key.startsWith("music-album:")) {
                val status = assessAlbum(groupFiles)

                val albumName = groupFiles
                    .mapNotNull { cleanMetadata(it.album) }
                    .distinctBy { normalizeKey(it) }
                    .sortedBy { normalizeKey(it) }
                    .firstOrNull()

                val albumArtists = groupFiles
                    .mapNotNull { cleanMetadata(it.albumArtist) }
                    .distinctBy { normalizeKey(it) }

                val trackArtists = groupFiles
                    .mapNotNull { cleanMetadata(it.artist) }
                    .distinctBy { normalizeKey(it) }

                val destinationArtist = when {
                    albumArtists.size == 1 -> albumArtists.single()
                    albumArtists.size > 1 -> null
                    trackArtists.size == 1 -> trackArtists.single()
                    else -> null
                }

                val albumId = groupFiles
                    .mapNotNull { cleanMetadata(it.albumId) }
                    .distinct()
                    .singleOrNull()

                val destination = if (
                    status == MusicAlbumStatus.UNCERTAIN ||
                    albumName == null ||
                    destinationArtist == null
                ) {
                    val neutralName = albumId?.let { safeSegment(it) }
                        ?: "Groupe-${sourcePathHash(groupFiles.map { it.path }.sorted().joinToString("|"))}"

                    "Musique/Albums à identifier/$neutralName"
                } else {
                    "Musique/Artistes/${safeSegment(destinationArtist)}/${safeSegment(albumName)}"
                }

                LibraryPlanGroup(
                    destinationRelativePath = destination,
                    files = groupFiles.toList(),
                    reason = albumReason(status),
                    musicStatus = status,
                )
            } else if (key.startsWith("music-source:")) {
                LibraryPlanGroup(
                    destinationRelativePath = target.destination,
                    files = groupFiles.toList(),
                    reason = "Métadonnées insuffisantes : contexte du dossier source préservé.",
                    musicStatus = MusicAlbumStatus.ISOLATED,
                )
            } else {
                LibraryPlanGroup(
                    destinationRelativePath = target.destination,
                    files = groupFiles.toList(),
                    reason = target.reason,
                )
            }
        }
    }

    private fun classify(file: LibraryFile): Target {
        val extension = File(file.path).extension.lowercase(Locale.ROOT)
        val category = categoryOf(extension)
        val segments = normalizedSegments(file.path)

        return when (category) {
            "Images" -> datedTarget(file, segments, "Images")
            "Videos" -> datedTarget(file, segments, "Vidéos")
            "Audio" -> musicTarget(file)
            "Documents" -> destinationTarget(
                "Documents",
                "Document classé par type général.",
            )
            "PDF" -> destinationTarget(
                "Documents/PDF",
                "Document PDF.",
            )
            "Archives" -> destinationTarget(
                "Archives",
                "Archive conservée comme fichier autonome.",
            )
            else -> destinationTarget(
                "À classer",
                "Type inconnu ou extension non reconnue.",
            )
        }
    }

    private fun datedTarget(
        file: LibraryFile,
        segments: List<String>,
        kind: String,
    ): Target {
        // La date de capture/enregistrement est prioritaire.
        // La date de modification n'est qu'un recours secondaire.
        val captured = file.capturedAtMillis?.takeIf { it > 0 }
        val timestamp = captured
            ?: file.modifiedAtMillis?.takeIf { it > 0 }

        if (timestamp == null) {
            return destinationTarget(
                "À classer",
                "$kind : aucune date fiable disponible.",
            )
        }

        val date = Instant.ofEpochMilli(timestamp)
            .atZone(ZoneId.systemDefault())

        val year = date.year.toString()
        val month = "%02d".format(Locale.ROOT, date.monthValue)

        val origin = if (kind == "Images") {
            when {
                segments.any { it in SCREENSHOT_DIRS } -> "Captures d'écran"
                segments.any { it in DOWNLOAD_DIRS } -> "Téléchargements"
                segments.any { it in CAMERA_DIRS } -> "Appareil photo"
                else -> "Autres"
            }
        } else {
            when {
                segments.any { it in DOWNLOAD_DIRS } -> "Téléchargements"
                segments.any { it in CAMERA_DIRS || it in VIDEO_DIRS } ->
                    "Personnelles"
                else -> "Autres"
            }
        }

        val destination = "$kind/$origin/$year/$month"
        val dateReason = if (captured != null) {
            "date de capture/enregistrement"
        } else {
            "date de modification utilisée en repli"
        }

        return destinationTarget(
            destination,
            "$kind classées par origine et date ($dateReason).",
        )
    }

    private fun musicTarget(file: LibraryFile): Target {
        val artist = cleanMetadata(file.albumArtist)
            ?: cleanMetadata(file.artist)
        val album = cleanMetadata(file.album)
        val albumId = cleanMetadata(file.albumId)

        if (albumId != null || (artist != null && album != null)) {
            val destination = if (artist != null && album != null) {
                "Musique/Artistes/${safeSegment(artist)}/${safeSegment(album)}"
            } else {
                "Musique/Albums à identifier/${safeSegment(albumId ?: "Sans identifiant")}"
            }

            val identity = if (albumId != null) {
                "id:${normalizeKey(albumId)}"
            } else {
                "${normalizeKey(artist!!)}|${normalizeKey(album!!)}"
            }

            return Target(
                destination = destination,
                reason = "Album regroupé grâce aux métadonnées disponibles.",
                groupingKey = "music-album:$identity",
            )
        }

        return sourceMusicTarget(file)
    }

    private fun sourceMusicTarget(file: LibraryFile): Target {
        val parent = File(file.path).parentFile
            ?: return Target(
                destination = "Musique/Morceaux isolés",
                reason = "Aucun dossier source identifiable.",
                groupingKey = "music-source:isolated:${file.path}",
            )

        val sourceSegments = originalSegments(parent.path).takeLast(3)
        val safeSourcePath = sourceSegments
            .map { safeSegment(it) }
            .joinToString("/")

        val sourceHash = sourcePathHash(parent.path)

        val destination = if (safeSourcePath.isBlank()) {
            "Musique/Morceaux isolés"
        } else {
            "Musique/Autres/$safeSourcePath-$sourceHash"
        }

        return Target(
            destination = destination,
            reason = "Métadonnées insuffisantes : contexte du dossier source préservé.",
            groupingKey = "music-source:${normalizeKey(parent.path)}",
        )
    }

    private fun assessAlbum(files: List<LibraryFile>): MusicAlbumStatus {
        if (files.isEmpty()) return MusicAlbumStatus.UNCERTAIN

        val albumIds = files.mapNotNull { cleanMetadata(it.albumId) }
            .map { normalizeKey(it) }.distinct()
        val albumNames = files.mapNotNull { cleanMetadata(it.album) }
            .map { normalizeKey(it) }.distinct()
        val albumArtists = files.mapNotNull {
            cleanMetadata(it.albumArtist)
        }.map { normalizeKey(it) }.distinct()

        if (albumIds.size > 1 || albumNames.size > 1 || albumArtists.size > 1) {
            return MusicAlbumStatus.UNCERTAIN
        }

        val discTotals = files.mapNotNull { it.discTotal }.distinct()
        if (discTotals.size > 1) return MusicAlbumStatus.UNCERTAIN

        val declaredDiscTotal = discTotals.singleOrNull()

        if (files.any {
                (it.trackNumber != null && it.trackNumber <= 0) ||
                    (it.trackTotal != null && it.trackTotal <= 0) ||
                    (it.discNumber != null && it.discNumber <= 0) ||
                    (it.discTotal != null && it.discTotal <= 0)
            }
        ) {
            return MusicAlbumStatus.UNCERTAIN
        }

        if (declaredDiscTotal != null &&
            files.any { it.discNumber != null && it.discNumber > declaredDiscTotal }
        ) {
            return MusicAlbumStatus.UNCERTAIN
        }

        if (declaredDiscTotal != null && declaredDiscTotal > 1) {
            if (files.any { it.discNumber == null }) {
                return MusicAlbumStatus.IDENTIFIED
            }
        } else if (files.any { it.discNumber != null && it.discNumber != 1 }) {
            return MusicAlbumStatus.IDENTIFIED
        }

        if (files.any { it.trackNumber == null || it.trackTotal == null }) {
            return MusicAlbumStatus.IDENTIFIED
        }

        val discs = if (declaredDiscTotal != null) {
            (1..declaredDiscTotal).toList()
        } else {
            listOf(1)
        }

        var missingTrack = false

        for (disc in discs) {
            val discFiles = files.filter {
                (it.discNumber ?: 1) == disc
            }

            if (discFiles.isEmpty()) {
                missingTrack = true
                continue
            }

            val totals = discFiles.mapNotNull { it.trackTotal }.distinct()
            if (totals.size != 1) return MusicAlbumStatus.UNCERTAIN

            val total = totals.single()
            val numbers = discFiles.mapNotNull { it.trackNumber }

            if (numbers.any { it > total }) {
                return MusicAlbumStatus.UNCERTAIN
            }

            if (numbers.distinct().size != numbers.size) {
                return MusicAlbumStatus.UNCERTAIN
            }

            if (numbers.toSet() != (1..total).toSet()) {
                missingTrack = true
            }
        }

        return if (missingTrack) {
            MusicAlbumStatus.INCOMPLETE
        } else {
            MusicAlbumStatus.COMPLETE
        }
    }

    private fun albumReason(status: MusicAlbumStatus): String =
        when (status) {
            MusicAlbumStatus.IDENTIFIED ->
                "Album identifié ; complétude impossible à établir avec les métadonnées disponibles."
            MusicAlbumStatus.COMPLETE ->
                "Album complet : toutes les pistes attendues sont présentes."
            MusicAlbumStatus.INCOMPLETE ->
                "Album incomplet : une ou plusieurs pistes attendues sont absentes."
            MusicAlbumStatus.UNCERTAIN ->
                "Album incertain : métadonnées contradictoires ou numérotation ambiguë."
            MusicAlbumStatus.ISOLATED ->
                "Morceau isolé : aucune identité d'album exploitable."
        }

    private fun cleanMetadata(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() }

    private fun destinationTarget(
        destination: String,
        reason: String,
    ): Target {
        return Target(
            destination = destination,
            reason = reason,
            groupingKey = "destination:${normalizeKey(destination)}",
        )
    }

    private fun originalSegments(path: String): List<String> =
        path.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() }

    private fun normalizedSegments(path: String): List<String> =
        originalSegments(path).map { it.lowercase(Locale.ROOT) }

    /**
     * Empreinte du chemin source pour éviter les collisions
     * entre dossiers homonymes.
     */
    private fun sourcePathHash(path: String): String {
        val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))

        return digest.take(4).joinToString("") {
            "%02x".format(Locale.ROOT, it.toInt() and 0xff)
        }
    }

    private fun normalizeKey(value: String): String =
        value.replace('\\', '/').lowercase(Locale.ROOT)

    /**
     * Empêche les métadonnées de créer des chemins dangereux.
     */
    private fun safeSegment(value: String): String {
        val cleaned = value
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim()
            .trim('.')
            .take(80)

        return cleaned.ifBlank { "Sans nom" }
    }

    private val CAMERA_DIRS = setOf("camera")
    private val VIDEO_DIRS = setOf("video", "videos", "movies")
    private val SCREENSHOT_DIRS =
        setOf("screenshots", "screenshot", "captures d'écran")
    private val DOWNLOAD_DIRS =
        setOf("download", "downloads", "téléchargements")
}
