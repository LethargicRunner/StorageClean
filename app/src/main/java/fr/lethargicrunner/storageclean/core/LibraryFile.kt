package fr.lethargicrunner.storageclean.core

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
