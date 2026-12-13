package fr.mycopilot.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SeedTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    /** Démarrage et réinitialisation simultanés : le contenu de départ n'est créé qu'une fois. */
    @Test
    fun concurrentSeedingCreatesTheStartingContentOnce() = runBlocking {
        (1..4).map { async(Dispatchers.IO) { Seed.ensure(db) } }.awaitAll()
        assertEquals(Seed.activities.size, db.activation().activityCount())
        assertEquals(Seed.habits.size, db.habits().count())
        Seed.ensure(db)
        assertEquals(Seed.activities.size, db.activation().activityCount())
    }
}
