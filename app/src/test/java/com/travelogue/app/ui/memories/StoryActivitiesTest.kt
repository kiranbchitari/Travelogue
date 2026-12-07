package com.travelogue.app.ui.memories

import com.travelogue.app.data.db.entity.ActivityStatus
import com.travelogue.app.data.db.entity.ItineraryActivityEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only what was actually done becomes part of the trip's story. */
class StoryActivitiesTest {
    private fun activity(id: Long, status: ActivityStatus) =
        ItineraryActivityEntity(id = id, tripId = 1, dayId = 1, name = "Activity $id", status = status)

    @Test fun `only completed activities are in the story`() {
        val all = listOf(
            activity(1, ActivityStatus.PLANNED),
            activity(2, ActivityStatus.COMPLETED),
            activity(3, ActivityStatus.SKIPPED),
            activity(4, ActivityStatus.COMPLETED),
        )
        assertEquals(listOf(2L, 4L), all.happened().map { it.id })
    }

    @Test fun `a trip that is only planned has no activities in its story yet`() {
        assertTrue(listOf(activity(1, ActivityStatus.PLANNED), activity(2, ActivityStatus.PLANNED)).happened().isEmpty())
    }
}
