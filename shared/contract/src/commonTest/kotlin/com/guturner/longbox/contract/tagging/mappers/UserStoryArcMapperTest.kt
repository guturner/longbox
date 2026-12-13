package com.guturner.longbox.contract.tagging.mappers

import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcListResponse
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcRefDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserStoryArcMapperTest {

    private val knightfall =
        UserStoryArc(UserStoryArcId("a1"), "Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", UserStoryArcColor.RED, StoryArcId(42))

    @Test
    fun testArcRoundTrip() {
        // When
        val dto = UserStoryArcMapper.asUserStoryArcDto(knightfall)

        // Then
        assertEquals(UserStoryArcDto("a1", "Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", "RED", 42), dto)
        assertEquals(knightfall, UserStoryArcMapper.asUserStoryArc(dto))
    }

    @Test
    fun testAnAliasTravelsBothWays() {
        // Given
        val aliased = knightfall.copy(alias = "Bane Saga")

        // When
        val dto = UserStoryArcMapper.asUserStoryArcDto(aliased)
        val request = UserStoryArcMapper.asSaveUserStoryArcRequest(aliased.draft)

        // Then
        assertEquals("Bane Saga", dto.alias)
        assertEquals(aliased, UserStoryArcMapper.asUserStoryArc(dto))
        assertEquals("Bane Saga", request.alias)
        assertEquals(aliased.draft, UserStoryArcMapper.asUserStoryArcDraft(request))
        assertNull(UserStoryArcMapper.asUserStoryArcDraft(SaveUserStoryArcRequest("Knightfall"))?.alias)
    }

    @Test
    fun testAnArcOfYourOwnHasNoCatalogIdOrColour() {
        // Given
        val mine = UserStoryArc(UserStoryArcId("a2"), "Reading order")

        // Then
        assertEquals(mine, UserStoryArcMapper.asUserStoryArc(UserStoryArcMapper.asUserStoryArcDto(mine)))
    }

    @Test
    fun testAnUnknownColourShowsAsNone() {
        // Then: a colour a newer app version added
        assertNull(UserStoryArcMapper.asUserStoryArc(UserStoryArcDto("a1", "Knightfall", color = "TEAL")).color)
        assertNull(UserStoryArcMapper.asUserStoryArcRef(UserStoryArcRefDto("a1", "Knightfall", color = "TEAL")).color)
    }

    @Test
    fun testRefRoundTrip() {
        // Given
        val ref = knightfall.ref

        // When
        val dto = UserStoryArcMapper.asUserStoryArcRefDto(ref)

        // Then
        assertEquals(UserStoryArcRefDto("a1", "Knightfall", "RED", 42), dto)
        assertEquals(ref, UserStoryArcMapper.asUserStoryArcRef(dto))
        assertEquals(UserStoryArcRef(UserStoryArcId("a2"), "Mine"), UserStoryArcMapper.asUserStoryArcRef(UserStoryArcRefDto("a2", "Mine")))
    }

    @Test
    fun testSaveRequestRoundTrip() {
        // When
        val request = UserStoryArcMapper.asSaveUserStoryArcRequest(knightfall.draft)

        // Then
        assertEquals(SaveUserStoryArcRequest("Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", "RED", 42), request)
        assertEquals(knightfall.draft, UserStoryArcMapper.asUserStoryArcDraft(request))
        assertEquals(UserStoryArcDraft("Mine"), UserStoryArcMapper.asUserStoryArcDraft(SaveUserStoryArcRequest("Mine")))
    }

    @Test
    fun testASaveRequestWithAnUnknownColourIsRefused() {
        // Then
        assertNull(UserStoryArcMapper.asUserStoryArcDraft(SaveUserStoryArcRequest("Mine", color = "TEAL")))
    }

    @Test
    fun testAComicVineArcSaysSoAndMetronsSayNothing() {
        // Given (FEAT-45)
        val dcKo = knightfall.copy(catalogId = StoryArcId(61292, IntegrationId.COMICVINE))

        // When
        val dto = UserStoryArcMapper.asUserStoryArcDto(dcKo)
        val refDto = UserStoryArcMapper.asUserStoryArcRefDto(dcKo.ref)
        val request = UserStoryArcMapper.asSaveUserStoryArcRequest(dcKo.draft)

        // Then: and Metron's are written as they were before FEAT-45
        assertEquals("comicvine", dto.catalogSource)
        assertEquals(dcKo, UserStoryArcMapper.asUserStoryArc(dto))
        assertEquals(dcKo.ref, UserStoryArcMapper.asUserStoryArcRef(refDto))
        assertEquals(dcKo.draft, UserStoryArcMapper.asUserStoryArcDraft(request))
        assertNull(UserStoryArcMapper.asUserStoryArcDto(knightfall).catalogSource)
    }

    @Test
    fun testAnUnreadableSourceIsMetron() {
        assertEquals(StoryArcId(42), UserStoryArcMapper.asUserStoryArc(UserStoryArcDto("a1", "Knightfall", catalogId = 42, catalogSource = "??")).catalogId)
    }

    @Test
    fun testASortRoundTrip() {
        // Given
        val sort = UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false)

        // When
        val dto = UserStoryArcMapper.asUserStoryArcSortDto(sort)

        // Then
        assertEquals(UserStoryArcSortDto("NAME", ascending = false), dto)
        assertEquals(sort, UserStoryArcMapper.asUserStoryArcSort(dto))
    }

    @Test
    fun testASortFieldThisVersionDoesntKnowIsNull() {
        // Then
        assertNull(UserStoryArcMapper.asUserStoryArcSort(UserStoryArcSortDto("PUBLISHER")))
    }

    @Test
    fun testAListFromAServerWithoutSortsHasNone() {
        // When: FIX-98's servers add the sort; older ones and older caches don't have it
        val list = Json.decodeFromString(UserStoryArcListResponse.serializer(), """{"arcs":[]}""")

        // Then
        assertNull(list.sort)
    }
}
