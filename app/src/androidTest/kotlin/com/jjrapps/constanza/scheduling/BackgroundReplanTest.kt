package com.jjrapps.constanza.scheduling

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.jjrapps.constanza.core.data.AppDatabase
import com.jjrapps.constanza.core.data.entity.ReminderSlotEntity
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

private const val RECONCILE_PERIOD_HOURS = 1L
private const val RESOLVE_DEADLINE_HOURS = 24L
private const val DAYS_WITHOUT_OPENING_THE_APP = 10L
private const val EIGHT_AM_MINUTES = 480
private val APP_LAST_OPENED: Instant = Instant.parse("2026-09-01T07:00:00Z")
private val FIRST_MIDNIGHT: Instant = Instant.parse("2026-09-02T00:00:00Z")

/**
 * Reminders used to stop a few days after the app was last opened: the background workers only
 * maintained occurrences that already existed, and none of them planned new ones. Each worker is
 * driven on its own here, because either one must be enough to keep a daily reminder coming.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundReplanTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val timeProvider = FakeTimeProvider(APP_LAST_OPENED)
    private val alarmScheduler = mockk<AlarmScheduler>(relaxed = true)
    private lateinit var database: AppDatabase
    private lateinit var planner: OccurrencePlanner
    private lateinit var resolver: OccurrenceResolver

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val daos = SchedulingDaos(
            database.habitDao(), database.scheduleDao(), database.reminderSlotDao(), database.reminderOccurrenceDao(),
        )
        planner = OccurrencePlanner(daos, database.entryDao(), alarmScheduler, timeProvider, RESOLVE_DEADLINE_HOURS)
        resolver = OccurrenceResolver(
            daos, database.entryDao(), alarmScheduler, RECONCILE_PERIOD_HOURS, RESOLVE_DEADLINE_HOURS,
        )
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun theMidnightSweepKeepsADailyReminderArmedWithoutOpeningTheApp(): Unit = runBlocking {
        val workScheduler = WorkScheduler(context, timeProvider, RECONCILE_PERIOD_HOURS)
        assertReminderSurvives { params ->
            MidnightSweepWorker(context, params, resolver, planner, timeProvider, workScheduler)
        }
    }

    @Test
    fun theReconcilePassKeepsADailyReminderArmedWithoutOpeningTheApp(): Unit = runBlocking {
        assertReminderSurvives { params ->
            ReconcileWorker(context, params, resolver, planner, timeProvider)
        }
    }

    private suspend fun assertReminderSurvives(createWorker: (WorkerParameters) -> CoroutineWorker) {
        val habitId = database.insertHabitWithSchedule()
        val slotId = database.reminderSlotDao().insert(
            ReminderSlotEntity(habitId = habitId, minuteOfDay = EIGHT_AM_MINUTES),
        )
        planner.replanAll()

        for (day in 0 until DAYS_WITHOUT_OPENING_THE_APP) {
            timeProvider.instant = FIRST_MIDNIGHT.plus(Duration.ofDays(day))
            assertEquals(ListenableWorker.Result.success(), runWorker(createWorker))

            val today = timeProvider.today().toString()
            val occurrence = database.reminderOccurrenceDao().findByHabitSlotDate(habitId, slotId, today)
            assertEquals("no armed reminder left for $today", "ARMED", occurrence?.state)
            val dueAt = timeProvider.instant.plus(Duration.ofMinutes(EIGHT_AM_MINUTES.toLong())).toEpochMilli()
            verify { alarmScheduler.schedule(occurrence!!.id, dueAt) }
        }
    }

    private suspend fun runWorker(createWorker: (WorkerParameters) -> CoroutineWorker): ListenableWorker.Result {
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                createWorker(workerParameters)
        }
        val worker = TestListenableWorkerBuilder.from(context, CoroutineWorker::class.java)
            .setWorkerFactory(factory)
            .build()
        return worker.doWork()
    }
}
