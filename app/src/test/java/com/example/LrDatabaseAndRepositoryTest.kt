package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.CryptoManager
import com.example.data.local.LrDatabase
import com.example.data.repository.LrRepository
import com.example.domain.analysis.MessageAnalyzer
import com.example.domain.model.TrustedContact
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LrDatabaseAndRepositoryTest {

    private lateinit var db: LrDatabase
    private lateinit var repository: LrRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LrRepository(db, CryptoManager())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `saves retrieves and deletes analysis records`() = runTest {
        val result = MessageAnalyzer.analyze(
            "Share OTP 123456 immediately or bank account blocked",
            isOffline = true
        )
        repository.saveAnalysisResult(result)
        val loaded = repository.getAnalysisById(result.analysisId)
        assertEquals(result.analysisId, loaded?.analysisId)

        val list = repository.allAnalysisRecords.first()
        assertEquals(1, list.size)

        repository.deleteAnalysisById(result.analysisId)
        assertNull(repository.getAnalysisById(result.analysisId))
    }

    @Test
    fun `stores and decrypts trusted contacts and checklists`() = runTest {
        repository.saveTrustedContact(
            TrustedContact(
                name = "Asha",
                phoneOrHandle = "+91 9000000001",
                relationship = "Sister",
                addedAt = 1000L
            )
        )
        val contacts = repository.trustedContacts.first()
        assertEquals(1, contacts.size)
        assertEquals("Asha", contacts.first().name)
        assertEquals("+91 9000000001", contacts.first().phoneOrHandle)

        repository.setChecklistItem("whatsapp_safety", "wa_2fa", true)
        val checks = repository.checklistStates.first()
        assertTrue(checks["whatsapp_safety:wa_2fa"] == true)

        repository.deleteAllLocalData()
        assertTrue(repository.trustedContacts.first().isEmpty())
        assertTrue(repository.checklistStates.first().isEmpty())
    }
}
