package com.jimbozhang.folioprism.domain.model

import com.jimbozhang.folioprism.domain.GROWTH
import com.jimbozhang.folioprism.domain.INST_A
import com.jimbozhang.folioprism.domain.opening
import com.jimbozhang.folioprism.domain.ref
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventIdTest {

  private fun evt(id: String): Event = opening(ref(INST_A, GROWTH), amount = "1").copy(id = id)

  @Test
  fun idIsSevenUppercaseLetters() {
    val id = Event.newId(emptyList())
    assertTrue(Regex("^[A-Z]{7}$").matches(id))
  }

  @Test
  fun generatedIdsNeverCollide() {
    val events = mutableListOf<Event>()
    repeat(200) {
      val id = Event.newId(events)
      events += evt(id)
    }
    assertEquals(200, events.mapTo(mutableSetOf()) { it.id }.size)
  }

  @Test
  fun resamplesWhenTheDrawCollidesWithAnExistingId() {
    val seed = 20261228L
    val first = Event.newId(emptyList(), Random(seed))
    assertEquals(first, Event.newId(emptyList(), Random(seed)))

    val second = Event.newId(listOf(evt(first)), Random(seed))
    assertNotEquals(first, second)
    assertTrue(Regex("^[A-Z]{7}$").matches(second))
  }
}
