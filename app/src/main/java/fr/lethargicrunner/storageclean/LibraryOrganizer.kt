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
)

/**
 * Groupe de classement prévisionnel.
 * La destination est relative au futur dossier Bibliothèque.
 */
data class LibraryPlanGroup(
    val destinationRelativePath: String,
    val files: List<LibraryFile>,
    val reason: String,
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
            LibraryPlanGroup(
                destinationRelativePath = target.destination,
                files = groupFiles.toList(),
                reason = target.reason,
            )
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
        val artist = file.artist?.trim()?.takeIf { it.isNotEmpty() }
        val album = file.album?.trim()?.takeIf { it.isNotEmpty() }

        if (artist != null && album != null) {
            val destination =
                "Musique/Artistes/${safeSegment(artist)}/${safeSegment(album)}"

            return Target(
                destination = destination,
                reason = "Piste regroupée avec son album grâce aux métadonnées.",
                groupingKey = "destination:${normalizeKey(destination)}",
            )
        }

        // Métadonnées incomplètes : on préserve le contexte du dossier source.
        val parent = File(file.path).parentFile
        if (parent == null) {
            return destinationTarget(
                "Musique/Morceaux isolés",
                "Métadonnées incomplètes : aucun dossier source identifiable.",
            )
        }

        // Plusieurs niveaux sont conservés pour limiter les collisions
        // entre dossiers homonymes provenant de chemins différents.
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

        return destinationTarget(
            destination,
            "Métadonnées incomplètes : contexte du dossier source préservé.",
        )
    }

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

    private fun originalSegments(path: String): List<String> {
        return path.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() }
    }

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
