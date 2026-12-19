package com.haebi.focuslock

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.haebi.focuslock.data.FocusClock
import com.haebi.focuslock.data.FocusDatabase
import com.haebi.focuslock.data.FocusSessionStatus
import com.haebi.focuslock.data.FocusSessionStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusPersistenceQaTest {
    private class FixedClock : FocusClock {
        var monotonic = 10_000L
        var wall = 1_800_000_000_000L
        var boot = 5
        override fun monotonicMillis(): Long = monotonic
        override fun wallMillis(): Long = wall
        override fun bootCount(): Int = boot
    }

    @Test fun storedRewardSurvivesDatabaseReopenAndIsNotDuplicated() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "focuslock_003_qa.db"
        context.deleteDatabase(name)
        val clock = FixedClock()
        val original = Room.databaseBuilder(context, FocusDatabase::class.java, name).build()
        try {
            val store = FocusSessionStore(original, clock)
            val session = store.start(10)
            // Non-integral checkpoints used to discard fractional elapsed time at every save.
            repeat(59) {
                clock.monotonic += 10_007L
                clock.wall += 10_007L
                store.checkpoint(session.id)
            }
            val recovered = store.restore().session
            assertEquals(session.id, recovered?.id)
            assertEquals(590, recovered?.elapsedSeconds)
            clock.monotonic += 9_586L
            clock.wall += 9_586L
            assertEquals(null, store.finish(session.id, onlyIfDue = true))
            assertEquals(FocusSessionStatus.RUNNING, store.restore().session?.status)
            clock.monotonic += 1L
            clock.wall += 1L
            val first = store.finish(session.id, onlyIfDue = true)
            val second = store.finish(session.id)
            assertEquals(600, first?.session?.elapsedSeconds)
            assertNotNull(first?.reward)
            assertEquals(first?.reward, second?.reward)
            assertEquals(true, first?.newlyFinished)
            assertEquals(false, second?.newlyFinished)
            assertEquals(false, store.finish(session.id, onlyIfDue = true)?.newlyFinished)
            assertEquals(30, store.totalExperience())
            assertEquals(20, store.totalPoints())
            assertEquals(1, store.report().last7.completedCount)
        } finally { original.close() }

        val reopened = Room.databaseBuilder(context, FocusDatabase::class.java, name).build()
        try {
            val store = FocusSessionStore(reopened, clock)
            assertEquals(30, store.totalExperience())
            assertEquals(20, store.totalPoints())
            assertEquals(1, store.report().last7.completedCount)
            assertEquals(null, store.restore().session)
        } finally {
            reopened.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun todayExperienceIsLimitedToEarnedRewardsFromLocalDay() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val clock = FixedClock()
            val store = FocusSessionStore(db, clock)
            val session = store.start(10)
            clock.monotonic += 600_000L
            clock.wall += 600_000L
            store.finish(session.id)
            assertEquals(30, store.todayExperience())
            assertEquals(30, store.totalExperience())

            clock.wall += 86_400_000L
            assertEquals(0, store.todayExperience())
            assertEquals(30, store.totalExperience())
        } finally { db.close() }
    }

    @Test fun rebootPausesSessionAndNeverInventsCompletion() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val clock = FixedClock()
            val store = FocusSessionStore(db, clock)
            val original = store.start(25)
            clock.monotonic += 20_000L
            val checkpoint = store.checkpoint(original.id)
            assertEquals(20, checkpoint?.elapsedSeconds)
            clock.boot++
            clock.monotonic = 5_000L
            assertEquals(null, store.finish(original.id, onlyIfDue = true))
            val recovery = store.restore()
            assertTrue(recovery.pausedByRestart)
            assertEquals(FocusSessionStatus.PAUSED, recovery.session?.status)
            assertEquals(20, recovery.session?.elapsedSeconds)
            assertEquals(null, store.finish(original.id)?.reward)
            assertEquals(0, store.totalExperience())
        } finally { db.close() }
    }
    @Test fun repeatedStartKeepsActiveSessionAndEarlyStopNeverEarnsRewards() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FocusDatabase::class.java).build()
        try {
            val clock = FixedClock()
            val store = FocusSessionStore(db, clock)
            val first = store.start(25)
            val repeated = store.start(10)
            assertEquals(first.id, repeated.id)
            assertEquals(FocusSessionStatus.RUNNING, repeated.status)

            clock.monotonic += 12_000L
            clock.wall += 12_000L
            assertEquals(FocusSessionStatus.PAUSED, store.togglePause(first.id)?.status)
            clock.monotonic += 25 * 60_000L
            clock.wall += 25 * 60_000L
            assertEquals(null, store.finish(first.id, onlyIfDue = true))
            assertEquals(FocusSessionStatus.RUNNING, store.togglePause(first.id)?.status)
            assertEquals(null, store.finish(first.id, onlyIfDue = true))
            val stopped = store.finish(first.id)
            assertEquals(FocusSessionStatus.STOPPED, stopped?.session?.status)
            assertEquals(12, stopped?.session?.elapsedSeconds)
            assertEquals(null, stopped?.reward)
            assertEquals(0, store.totalExperience())
            assertEquals(0, store.totalPoints())
            assertEquals(null, store.restore().session)
        } finally { db.close() }
    }
}
