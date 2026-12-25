package fr.lethargicrunner.storageclean.music

enum class MusicAlbumStatus(val label: String) {
    IDENTIFIED("Album identifié"),
    COMPLETE("Album complet"),
    INCOMPLETE("Album incomplet"),
    UNCERTAIN("Album incertain"),
    ISOLATED("Morceau isolé"),
}
