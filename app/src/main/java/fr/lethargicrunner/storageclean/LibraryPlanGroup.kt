package fr.lethargicrunner.storageclean

import fr.lethargicrunner.storageclean.core.LibraryFile
import fr.lethargicrunner.storageclean.music.MusicAlbumStatus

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
