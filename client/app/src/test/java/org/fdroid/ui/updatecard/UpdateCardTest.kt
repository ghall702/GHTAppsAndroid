package org.fdroid.ui.updatecard

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.fdroid.ui.updatecard.UpdateCardState.Status
import org.junit.Test

class UpdateCardTest {
  private fun state(
    updates: List<String> = emptyList(),
    installing: List<String> = emptyList(),
    isChecking: Boolean = false,
    hasFailed: Boolean = false,
    lastCheck: Long = 42,
  ) = getUpdateCardState("store", updates, installing, isChecking, hasFailed, lastCheck)

  @Test
  fun testStoreUpdateIsSeparateFromApps() {
    assertEquals(
      UpdateCardState(Status.Ready, storeUpdate = true, appUpdates = 2, lastCheck = 42),
      state(updates = listOf("a", "store", "b")),
    )
    assertEquals(UpdateCardState(Status.Ready, lastCheck = 42), state())
  }

  @Test
  fun testDoesNotOfferWhatIsInstalling() {
    val apps = state(updates = listOf("a", "store"), installing = listOf("a"))
    assertEquals(Status.UpdatingApps, apps.status)
    assertEquals(0, apps.appUpdates)
    val store = state(updates = listOf("store"), installing = listOf("store", "a"))
    assertEquals(Status.UpdatingStore, store.status)
    assertEquals(false, store.storeUpdate)
  }

  @Test
  fun testCheckingAndFailed() {
    assertEquals(Status.Checking, state(isChecking = true, hasFailed = true).status)
    // updates we already know about can still be installed
    val failed = state(updates = listOf("store"), hasFailed = true)
    assertEquals(Status.Failed, failed.status)
    assertEquals(true, failed.storeUpdate)
    assertNull(state(lastCheck = -1).lastCheck)
  }
}
