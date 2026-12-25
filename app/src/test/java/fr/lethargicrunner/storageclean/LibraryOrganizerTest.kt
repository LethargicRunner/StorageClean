package fr.lethargicrunner.storageclean

import fr.lethargicrunner.storageclean.core.LibraryFile
import fr.lethargicrunner.storageclean.music.MusicAlbumStatus
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryOrganizerTest {

    private fun timestamp(value: String): Long =
        Instant.parse(value).toEpochMilli()

    @Test
    fun regroupeLesImagesAyantLaMemeDestination() {
        val date = timestamp("2024-05-10T12:00:00Z")

        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    path = "/storage/DCIM/Camera/photo1.jpg",
                    capturedAtMillis = date,
                ),
                LibraryFile(
                    path = "/storage/DCIM/Camera/photo2.jpg",
                    capturedAtMillis = date,
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(2, plan.first().files.size)
        assertTrue(
            plan.first().destinationRelativePath.startsWith(
                "Images/Appareil photo/2024/05",
            ),
        )
    }

    @Test
    fun classeLesVideosParDateEtOrigine() {
        val date = timestamp("2023-08-15T10:00:00Z")

        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    path = "/storage/Movies/video1.mp4",
                    capturedAtMillis = date,
                ),
                LibraryFile(
                    path = "/storage/Movies/video2.mp4",
                    capturedAtMillis = date,
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(2, plan.first().files.size)
        assertTrue(
            plan.first().destinationRelativePath.startsWith(
                "Vidéos/Personnelles/2023/08",
            ),
        )
    }

    @Test
    fun privilegieLaDateDeCaptureSurLaDateDeModification() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    path = "/storage/DCIM/Camera/ancienne.jpg",
                    capturedAtMillis = timestamp("2021-03-12T10:00:00Z"),
                    modifiedAtMillis = timestamp("2024-11-20T10:00:00Z"),
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertTrue(
            plan.first().destinationRelativePath.contains("/2021/03"),
        )
    }

    @Test
    fun regroupeLesPistesDuMemeAlbum() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    path = "/music/track01.mp3",
                    artist = "Artiste",
                    album = "Album",
                ),
                LibraryFile(
                    path = "/music/track02.flac",
                    artist = "Artiste",
                    album = "Album",
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(2, plan.first().files.size)
        assertEquals(
            "Musique/Artistes/Artiste/Album",
            plan.first().destinationRelativePath,
        )
    }

    @Test
    fun conserveLeContexteDuDossierPourLesPistesSansMetadonnees() {
        val dir = createTempDir(prefix = "storageclean_music_test")
        try {
            val albumDir = File(dir, "AlbumSansMetadonnees")
            albumDir.mkdirs()

            val plan = LibraryOrganizer.plan(
                listOf(
                    LibraryFile(path = File(albumDir, "track1.mp3").path),
                    LibraryFile(path = File(albumDir, "track2.mp3").path),
                ),
            )

            assertEquals(1, plan.size)
            assertEquals(2, plan.first().files.size)
            assertTrue(
                plan.first().destinationRelativePath.contains(
                    "AlbumSansMetadonnees",
                ),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun neMelangePasDeuxDossiersSourcesHomonymes() {
        val dir = createTempDir(prefix = "storageclean_music_test")
        try {
            val first = File(dir, "sourceA/backup/Albums/Collection")
            val second = File(dir, "sourceB/backup/Albums/Collection")
            first.mkdirs()
            second.mkdirs()

            val plan = LibraryOrganizer.plan(
                listOf(
                    LibraryFile(path = File(first, "track1.mp3").path),
                    LibraryFile(path = File(second, "track2.mp3").path),
                ),
            )

            assertEquals(2, plan.size)
            assertFalse(
                plan[0].destinationRelativePath ==
                    plan[1].destinationRelativePath,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun regroupeLesDocumentsParDestination() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(path = "/docs/rapport.docx"),
                LibraryFile(path = "/docs/lettre.txt"),
                LibraryFile(path = "/docs/notice.pdf"),
                LibraryFile(path = "/docs/archive.zip"),
            ),
        )

        assertEquals(3, plan.size)

        val documents = plan.first {
            it.destinationRelativePath == "Documents"
        }
        assertEquals(2, documents.files.size)

        assertTrue(plan.any {
            it.destinationRelativePath == "Documents/PDF"
        })
        assertTrue(plan.any {
            it.destinationRelativePath == "Archives"
        })
    }

    @Test
    fun classeLesFichiersSansDateDansAClasser() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(path = "/images/photo1.jpg"),
                LibraryFile(path = "/images/photo2.jpg"),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals("À classer", plan.first().destinationRelativePath)
        assertEquals(2, plan.first().files.size)
    }

    @Test
    fun neutraliseLesCaracteresDangereuxDansLesMetadonnees() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    path = "/music/track.mp3",
                    artist = "../Artiste",
                    album = "Album/Interdit",
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertFalse(
            plan.first().destinationRelativePath.contains("../"),
        )
        assertFalse(
            plan.first().destinationRelativePath.contains("Album/Interdit"),
        )
    }


    @Test
    fun identifieUnAlbumComplet() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 3),
                LibraryFile("/music/02.mp3", artist = "Artiste", album = "Album", trackNumber = 2, trackTotal = 3),
                LibraryFile("/music/03.mp3", artist = "Artiste", album = "Album", trackNumber = 3, trackTotal = 3),
            ),
        )

        assertEquals(MusicAlbumStatus.COMPLETE, plan.single().musicStatus)
    }

    @Test
    fun identifieUnAlbumIncomplet() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 3),
                LibraryFile("/music/03.mp3", artist = "Artiste", album = "Album", trackNumber = 3, trackTotal = 3),
            ),
        )

        assertEquals(MusicAlbumStatus.INCOMPLETE, plan.single().musicStatus)
    }

    @Test
    fun conserveUnAlbumIdentifieQuandLeTotalEstInconnu() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", artist = "Artiste", album = "Album", trackNumber = 1),
                LibraryFile("/music/02.mp3", artist = "Artiste", album = "Album", trackNumber = 2),
            ),
        )

        assertEquals(MusicAlbumStatus.IDENTIFIED, plan.single().musicStatus)
    }

    @Test
    fun verifieLaCompletudeDUnAlbumSurDeuxDisques() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/disc1/01.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 2, discNumber = 1, discTotal = 2),
                LibraryFile("/music/disc1/02.mp3", artist = "Artiste", album = "Album", trackNumber = 2, trackTotal = 2, discNumber = 1, discTotal = 2),
                LibraryFile("/music/disc2/01.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 2, discNumber = 2, discTotal = 2),
                LibraryFile("/music/disc2/02.mp3", artist = "Artiste", album = "Album", trackNumber = 2, trackTotal = 2, discNumber = 2, discTotal = 2),
            ),
        )

        assertEquals(MusicAlbumStatus.COMPLETE, plan.single().musicStatus)
    }

    @Test
    fun signaleUnDoublonDeNumeroDePisteCommeIncertain() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01a.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 2),
                LibraryFile("/music/01b.mp3", artist = "Artiste", album = "Album", trackNumber = 1, trackTotal = 2),
            ),
        )

        assertEquals(MusicAlbumStatus.UNCERTAIN, plan.single().musicStatus)
    }


    @Test
    fun regroupeParAlbumIdMalgreUnTitreContradictoire() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", artist = "Artiste", album = "Album A", albumId = "ID-123"),
                LibraryFile("/music/02.mp3", artist = "Artiste", album = "Album B", albumId = "ID-123"),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(MusicAlbumStatus.UNCERTAIN, plan.single().musicStatus)
        assertTrue(plan.single().destinationRelativePath.startsWith("Musique/Albums à identifier/"))
    }

    @Test
    fun unAlbumIdSuffitSansTitreNiArtiste() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", albumId = "ID-456"),
                LibraryFile("/music/02.mp3", albumId = "ID-456"),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(MusicAlbumStatus.IDENTIFIED, plan.single().musicStatus)
        assertTrue(plan.single().destinationRelativePath.startsWith("Musique/Albums à identifier/"))
    }

    @Test
    fun accepteUneCompilationAvecAlbumArtistCommun() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile("/music/01.mp3", artist = "Chanteur A", albumArtist = "Compilation", album = "Bande originale"),
                LibraryFile("/music/02.mp3", artist = "Chanteur B", albumArtist = "Compilation", album = "Bande originale"),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(MusicAlbumStatus.IDENTIFIED, plan.single().musicStatus)
        assertEquals("Musique/Artistes/Compilation/Bande originale", plan.single().destinationRelativePath)
    }

    @Test
    fun compilationSansAlbumArtistCommunUtiliseDestinationNeutre() {
        val plan = LibraryOrganizer.plan(
            listOf(
                LibraryFile(
                    "/music/01.mp3",
                    artist = "Chanteur A",
                    album = "Bande originale",
                    albumId = "ID-COMPILATION",
                ),
                LibraryFile(
                    "/music/02.mp3",
                    artist = "Chanteur B",
                    album = "Bande originale",
                    albumId = "ID-COMPILATION",
                ),
            ),
        )

        assertEquals(1, plan.size)
        assertEquals(MusicAlbumStatus.IDENTIFIED, plan.single().musicStatus)
        assertEquals(
            "Musique/Albums à identifier/ID-COMPILATION",
            plan.single().destinationRelativePath,
        )
    }

    @Test
    fun destinationCompilationSansAlbumArtistNeDependPasDeOrdreDesPistes() {
        val first = LibraryFile(
            "/music/01.mp3",
            artist = "Chanteur A",
            album = "Bande originale",
            albumId = "ID-COMPILATION",
        )
        val second = LibraryFile(
            "/music/02.mp3",
            artist = "Chanteur B",
            album = "Bande originale",
            albumId = "ID-COMPILATION",
        )

        val forward = LibraryOrganizer.plan(listOf(first, second)).single()
        val reverse = LibraryOrganizer.plan(listOf(second, first)).single()

        assertEquals(forward.destinationRelativePath, reverse.destinationRelativePath)
        assertEquals(MusicAlbumStatus.IDENTIFIED, forward.musicStatus)
        assertEquals(MusicAlbumStatus.IDENTIFIED, reverse.musicStatus)
    }

    @Test
    fun destinationNeDependPasDeOrdreDesPistesEnCasDeContradiction() {
        val first = LibraryFile("/music/01.mp3", artist = "Artiste A", album = "Album A", albumId = "ID-789")
        val second = LibraryFile("/music/02.mp3", artist = "Artiste B", album = "Album B", albumId = "ID-789")

        val forward = LibraryOrganizer.plan(listOf(first, second)).single()
        val reverse = LibraryOrganizer.plan(listOf(second, first)).single()

        assertEquals(forward.destinationRelativePath, reverse.destinationRelativePath)
        assertEquals(MusicAlbumStatus.UNCERTAIN, forward.musicStatus)
        assertEquals(MusicAlbumStatus.UNCERTAIN, reverse.musicStatus)
    }

}
