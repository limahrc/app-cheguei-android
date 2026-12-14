package br.com.bfproducoes.cheguei

import br.com.bfproducoes.cheguei.data.repository.SavedDestinationsCodec
import br.com.bfproducoes.cheguei.domain.model.ArrivalTrip
import br.com.bfproducoes.cheguei.domain.model.Contact
import br.com.bfproducoes.cheguei.domain.model.SavedDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SavedDestinationsCodecTest {

    @Test
    fun `encode and decode preserves names coordinates radius and recipients`() {
        val original = listOf(
            SavedDestination(
                id = "dest-1",
                name = "Casa da Mamãe 🏠",
                latitude = -20.31550,
                longitude = -40.31280,
                radiusMeters = 140f,
                defaultRecipientUids = listOf("uid-a", "uid-b"),
                updatedAtMillis = 1_000L
            ),
            SavedDestination(
                id = "dest-2",
                name = "Trabalho - Centro",
                latitude = -23.55052,
                longitude = -46.63331,
                radiusMeters = 100f,
                defaultRecipientUids = emptyList(),
                updatedAtMillis = 2_000L
            )
        )

        val encoded = SavedDestinationsCodec.encodeList(original)
        val decoded = SavedDestinationsCodec.decodeList(encoded)

        assertEquals(2, decoded.size)
        // Sorted by updatedAtMillis descending
        assertEquals("dest-2", decoded[0].id)
        assertEquals("Trabalho - Centro", decoded[0].name)
        assertEquals("dest-1", decoded[1].id)
        assertEquals("Casa da Mamãe 🏠", decoded[1].name)
        assertEquals(-20.31550, decoded[1].latitude, 1e-6)
        assertEquals(-40.31280, decoded[1].longitude, 1e-6)
        assertEquals(140f, decoded[1].radiusMeters, 0.01f)
        assertEquals(listOf("uid-a", "uid-b"), decoded[1].defaultRecipientUids)
    }

    @Test
    fun `upsert updates existing destination by case-insensitive name without duplicating`() {
        val initial = listOf(
            SavedDestination(
                id = "dest-home",
                name = "Casa",
                latitude = -20.31550,
                longitude = -40.31280,
                radiusMeters = 120f,
                defaultRecipientUids = listOf("contact-1"),
                updatedAtMillis = 1_000L
            )
        )

        val (updatedList, saved) = SavedDestinationsCodec.validateAndPrepareUpsert(
            existing = initial,
            candidate = SavedDestination(
                name = "  casa ",
                latitude = -20.32000,
                longitude = -40.32000,
                radiusMeters = 180f,
                defaultRecipientUids = emptyList()
            ),
            nowMillis = 5_000L
        )

        assertEquals(1, updatedList.size)
        assertEquals("dest-home", saved.id)
        assertEquals(180f, saved.radiusMeters, 0.01f)
        // Preserves existing recipients when candidate passes empty list
        assertEquals(listOf("contact-1"), saved.defaultRecipientUids)
        assertEquals(5_000L, saved.updatedAtMillis)
    }

    @Test
    fun `isSamePlaceSaved matches nearby coordinates and ignores distant locations`() {
        val list = listOf(
            SavedDestination(
                id = "dest-1",
                name = "Academia",
                latitude = -20.31550,
                longitude = -40.31280,
                radiusMeters = 100f
            )
        )

        val nearbyMatch = SavedDestinationsCodec.isSamePlaceSaved(
            existing = list,
            name = "academia",
            lat = -20.31555,
            lng = -40.31282
        )
        assertNotNull(nearbyMatch)

        val farAway = SavedDestinationsCodec.isSamePlaceSaved(
            existing = list,
            name = "academia",
            lat = -20.33000,
            lng = -40.31280
        )
        assertNull(farAway)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `upsert rejects blank destination name`() {
        SavedDestinationsCodec.validateAndPrepareUpsert(
            existing = emptyList(),
            candidate = SavedDestination(name = "   ", latitude = -20.0, longitude = -40.0)
        )
    }

    @Test
    fun `mergeLocalAndRemote preserves local destinations when remote is empty and respects deletedIds`() {
        val local = listOf(
            SavedDestination(
                id = "dest-1",
                name = "Casa",
                latitude = -20.315,
                longitude = -40.312,
                updatedAtMillis = 2_000L
            ),
            SavedDestination(
                id = "dest-deleted",
                name = "Antigo",
                latitude = -20.0,
                longitude = -40.0,
                updatedAtMillis = 1_500L
            )
        )

        val mergedWithEmptyRemote = SavedDestinationsCodec.mergeLocalAndRemote(
            local = local,
            remote = emptyList(),
            deletedIds = setOf("dest-deleted")
        )
        assertEquals(1, mergedWithEmptyRemote.size)
        assertEquals("Casa", mergedWithEmptyRemote.first().name)

        val remoteNewer = listOf(
            SavedDestination(
                id = "dest-1",
                name = "Casa",
                latitude = -20.315,
                longitude = -40.312,
                radiusMeters = 200f,
                updatedAtMillis = 5_000L
            ),
            SavedDestination(
                id = "dest-deleted",
                name = "Antigo",
                latitude = -20.0,
                longitude = -40.0,
                updatedAtMillis = 9_000L
            )
        )
        val mergedWithRemote = SavedDestinationsCodec.mergeLocalAndRemote(
            local = local,
            remote = remoteNewer,
            deletedIds = setOf("dest-deleted")
        )
        assertEquals(1, mergedWithRemote.size)
        assertEquals(200f, mergedWithRemote.first().radiusMeters, 0.01f)
    }

    @Test
    fun `buildHomeQuickShortcuts returns at most last two saved trips with resolved contacts`() {
        val contacts = listOf(
            Contact(uid = "c1", displayName = "Mariana"),
            Contact(uid = "c2", displayName = "João")
        )
        val saved = listOf(
            SavedDestination(
                id = "d1",
                name = "Academia",
                latitude = -20.30,
                longitude = -40.30,
                defaultRecipientUids = listOf("c1"),
                updatedAtMillis = 1_000L
            ),
            SavedDestination(
                id = "d2",
                name = "Casa",
                latitude = -20.31,
                longitude = -40.31,
                defaultRecipientUids = listOf("c1", "c2"),
                updatedAtMillis = 3_000L
            ),
            SavedDestination(
                id = "d3",
                name = "Trabalho",
                latitude = -20.32,
                longitude = -40.32,
                defaultRecipientUids = emptyList(),
                updatedAtMillis = 2_000L
            )
        )
        val history = listOf(
            ArrivalTrip(
                id = "t1",
                destinationName = "Trabalho",
                destinationLat = -20.32,
                destinationLng = -40.32,
                recipientUids = listOf("c2")
            )
        )

        val shortcuts = SavedDestinationsCodec.buildHomeQuickShortcuts(
            savedDestinations = saved,
            contacts = contacts,
            recentOutgoingTrips = history,
            maxShortcuts = 2
        )

        assertEquals(2, shortcuts.size)
        assertEquals("Casa", shortcuts[0].destination.name)
        assertEquals(listOf("c1", "c2"), shortcuts[0].recipientUids)
        assertEquals("Mariana, João", shortcuts[0].recipientSummary)

        assertEquals("Trabalho", shortcuts[1].destination.name)
        assertEquals(listOf("c2"), shortcuts[1].recipientUids)
        assertEquals("João", shortcuts[1].recipientSummary)
    }
}
