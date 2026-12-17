package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.CryptoManager
import com.example.data.local.LrDatabase
import com.example.data.local.TrustedContactEntity
import com.example.data.repository.ContactSaveOutcome
import com.example.data.repository.LrRepository
import com.example.domain.analysis.MessageAnalyzer
import com.example.domain.model.TrustedContact
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    private lateinit var cryptoEngine: TestCryptoEngine
    private lateinit var repository: LrRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LrDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cryptoEngine = TestCryptoEngine()
        repository = LrRepository(db, cryptoEngine)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `saves retrieves and deletes sanitized analysis records`() = runTest {
        val result = MessageAnalyzer.analyze(
            "Share OTP 123456 immediately or bank account 998877665544 blocked",
            isOffline = true
        )
        repository.saveAnalysisResult(result)
        val loaded = repository.getAnalysisById(result.analysisId)
        assertNotNull(loaded)
        assertEquals(result.analysisId, loaded?.analysisId)
        assertFalse(loaded!!.sanitizedTitle.contains("123456"))

        val list = repository.allAnalysisRecords.first()
        assertEquals(1, list.size)

        repository.deleteAnalysisById(result.analysisId)
        assertNull(repository.getAnalysisById(result.analysisId))
    }

    @Test
    fun `stores and decrypts trusted contacts using AES GCM and wipes all data cleanly`() = runTest {
        val outcome = repository.saveTrustedContact(
            TrustedContact(
                name = "Asha",
                phoneOrHandle = "+91 9000000001",
                relationship = "Sister",
                addedAt = 1000L
            )
        )
        assertTrue(outcome is ContactSaveOutcome.Saved)

        val contacts = repository.trustedContacts.first()
        assertEquals(1, contacts.size)
        assertEquals("Asha", contacts.first().name)
        assertEquals("+91 9000000001", contacts.first().phoneOrHandle)
        assertFalse(contacts.first().isLegacyUnencrypted)

        repository.setChecklistItem("whatsapp_safety", "wa_2fa", true)
        val checks = repository.checklistStates.first()
        assertTrue(checks["whatsapp_safety:wa_2fa"] == true)

        val context = ApplicationProvider.getApplicationContext<Context>()
        repository.deleteAllLocalData(context)
        assertTrue(repository.trustedContacts.first().isEmpty())
        assertTrue(repository.checklistStates.first().isEmpty())
    }

    @Test
    fun `refuses to store unencrypted trusted contact when encryption fails`() = runTest {
        val prodRepoWithUnavailableKeystore = LrRepository(db, CryptoManager())
        val outcome = prodRepoWithUnavailableKeystore.saveTrustedContact(
            TrustedContact(
                name = "Ravi",
                phoneOrHandle = "+91 9888877777",
                relationship = "Brother",
                addedAt = 2000L
            )
        )
        assertTrue(outcome is ContactSaveOutcome.Failed)
        assertTrue(db.trustedContactDao().observeAll().first().isEmpty())
    }

    @Test
    fun `never stores plaintext artifacts or technical details when keystore encryption fails`() = runTest {
        val failingRepo = LrRepository(db, CryptoManager())
        val resultWithArtifacts = MessageAnalyzer.analyze(
            "Urgent verify KYC at https://fake-bank.example/login?user=alice",
            isOffline = true
        ).copy(
            extractedArtifacts = listOf("https://fake-bank.example/login"),
            technicalDetails = "Parsed host fake-bank.example"
        )
        val saveOutcome = failingRepo.saveAnalysisResult(resultWithArtifacts)
        assertTrue(saveOutcome is com.example.data.repository.AnalysisSaveOutcome.SavedWithArtifactsOmitted)

        val storedEntity = db.analysisRecordDao().getById(resultWithArtifacts.analysisId)!!
        assertEquals("", storedEntity.extractedArtifactsJson)
        assertEquals("", storedEntity.technicalDetails)
        assertFalse(storedEntity.extractedArtifactsJson.contains("fake-bank.example"))
        assertFalse(storedEntity.technicalDetails.contains("Parsed host"))
    }

    @Test
    fun `migrates legacy jvm v1 trusted contacts cleanly to AES GCM`() = runTest {
        val legacyName = "jvm:v1:" + Base64.encodeToString("Meera".toByteArray(), Base64.NO_WRAP)
        val legacyPhone = "jvm:v1:" + Base64.encodeToString("+91 9123456789".toByteArray(), Base64.NO_WRAP)
        db.trustedContactDao().upsert(
            TrustedContactEntity(
                encryptedName = legacyName,
                encryptedPhoneOrHandle = legacyPhone,
                relationship = "Mother",
                addedAt = 100L
            )
        )

        val beforeMigration = repository.trustedContacts.first().single()
        assertTrue(beforeMigration.isLegacyUnencrypted)
        assertEquals("Meera", beforeMigration.name)

        val migrationOutcome = repository.migrateLegacyTrustedContacts()
        assertEquals(1, migrationOutcome.migratedCount)
        assertEquals(0, migrationOutcome.failedCount)

        val rawAfter = db.trustedContactDao().observeAll().first().single()
        assertTrue(rawAfter.encryptedName.startsWith(CryptoManager.ENCRYPTED_PREFIX))
        assertTrue(rawAfter.encryptedPhoneOrHandle.startsWith(CryptoManager.ENCRYPTED_PREFIX))

        val afterDomain = repository.trustedContacts.first().single()
        assertFalse(afterDomain.isLegacyUnencrypted)
        assertEquals("Meera", afterDomain.name)
        assertEquals("+91 9123456789", afterDomain.phoneOrHandle)
    }

    @Test
    fun `room migration 1 to 2 preserves existing analysis records`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test.db"
        context.deleteDatabase(dbName)

        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `analysis_records` (
                            `analysisId` TEXT NOT NULL PRIMARY KEY,
                            `contentType` TEXT NOT NULL,
                            `sanitizedTitle` TEXT NOT NULL,
                            `assessment` TEXT NOT NULL,
                            `threatCategoriesJson` TEXT NOT NULL,
                            `summary` TEXT NOT NULL,
                            `whyItMatters` TEXT NOT NULL,
                            `observedIndicatorsJson` TEXT NOT NULL,
                            `inferredIndicatorsJson` TEXT NOT NULL,
                            `recommendedActionsJson` TEXT NOT NULL,
                            `verificationStepsJson` TEXT NOT NULL,
                            `limitationsJson` TEXT NOT NULL,
                            `evidenceSourcesJson` TEXT NOT NULL,
                            `extractedArtifactsJson` TEXT NOT NULL,
                            `technicalDetails` TEXT NOT NULL,
                            `processingMode` TEXT NOT NULL,
                            `analysisTimestamp` INTEGER NOT NULL,
                            `isSaved` INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO analysis_records VALUES (
                            'id-1', 'URL', 'evil.example', 'HIGH_RISK', '[]', 'Summary', 'Why',
                            '[]', '[]', '[]', '[]', '[]', '[]', '[]', 'details', 'LOCAL_ONLY', 5000, 1
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()

        val v1Db = helperFactory.create(config).writableDatabase
        LrDatabase.MIGRATION_1_2.migrate(v1Db)
        val cursor = v1Db.query("SELECT syncStatus, updatedAt FROM analysis_records WHERE analysisId = 'id-1'")
        assertTrue(cursor.moveToFirst())
        assertEquals("LOCAL_ONLY", cursor.getString(0))
        assertEquals(0L, cursor.getLong(1))
        cursor.close()
        v1Db.close()
        context.deleteDatabase(dbName)
    }
}
