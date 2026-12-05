package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.FX_FETCHED
import io.github.buildinprogresstech.expenses.core.FX_MANUAL
import io.github.buildinprogresstech.expenses.core.FX_MANUAL_RATE
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** Filling exchange rates on a real (in-memory) database with a fake service. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class FxRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo
    private var today = LocalDate.of(2026, 12, 3)
    private val day = LocalDate.of(2026, 11, 20)
    private val calls = mutableListOf<Triple<LocalDate?, String, String>>()
    private var answer: (LocalDate?, String, String) -> FxAnswer = { _, _, _ -> FxAnswer.Rate(0.0092) }
    private val fetch: (LocalDate?, String, String) -> FxAnswer = { d, b, q -> calls += Triple(d, b, q); answer(d, b, q) }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { today }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun put(vararg rows: CoreExpense) = db.dao().upsert(rows.map(ExpenseRow::of))
    private suspend fun row(id: String) = db.dao().expense(id)!!.toCore()
    private fun jpy(id: String, amount: Double, date: LocalDate = day) = CoreExpense(id, date, "Ramen Bar", "Dining", amount, "JPY")

    @Test
    fun fillsForeignRowsAndUsesTheCacheTheSecondTime() = runTest {
        put(CoreExpense("c1", day, "Cafe", "Dining", 5.0), jpy("j1", 1500.0), jpy("j2", 500.0))
        assertEquals(2, repo.waitingForRate.first())
        val report = repo.fillRates(fetch)
        assertEquals(FxReport(2, 0, false), report)
        assertEquals(13.8, row("j1").homeAmount)
        assertEquals("CAD", row("j1").homeCurrency)
        assertEquals(FX_FETCHED, row("j1").fxSource)
        assertNull(row("c1").homeAmount)
        assertEquals(1, calls.size) // one day, one currency, one call
        assertEquals(0, repo.waitingForRate.first())

        put(jpy("j3", 100.0))
        assertEquals(1, repo.fillRates(fetch).filled)
        assertEquals(1, calls.size) // from the cache
    }

    @Test
    fun aSplitReceiptAddsUp() = runTest {
        put(jpy("j1", 1000.0), jpy("j1~shopping", 333.0), jpy("j1~health", 167.0))
        repo.fillRates(fetch)
        val total = listOf("j1", "j1~shopping", "j1~health").sumOf { row(it).homeAmount!! }
        assertEquals(13.8, total, 0.0001)
    }

    @Test
    fun noConnectionKeepsRowsWaitingAndAsksForARetry() = runTest {
        put(jpy("j1", 1500.0))
        answer = { _, _, _ -> throw IOException("offline") }
        assertEquals(FxReport(0, 1, true), repo.fillRates(fetch))
        assertNull(row("j1").homeAmount)
        assertEquals(1, repo.waitingForRate.first())
    }

    @Test
    fun goingOnlineIsOptional() = runTest {
        put(jpy("j1", 1500.0))
        assertEquals(FxReport(0, 1, false), repo.fillRates(null))
        repo.saveSettings(AppSettings(fxAuto = false))
        assertEquals(FxReport(0, 1, false), repo.fillRates(fetch))
        assertEquals(emptyList<Any>(), calls)
    }

    @Test
    fun aTypedRateComesFirstAndNeedsNoNetwork() = runTest {
        put(CoreExpense("v1", day, "Pho", "Dining", 2_500_000.0, "VND"))
        repo.saveSettings(AppSettings(fxManual = mapOf("VND" to 0.000054)))
        assertEquals(1, repo.fillRates(null).filled)
        assertEquals(135.0, row("v1").homeAmount)
        assertEquals(FX_MANUAL_RATE, row("v1").fxSource)
        put(jpy("j1", 1500.0))
        repo.saveSettings(AppSettings(fxManual = mapOf("VND" to 0.000054, "JPY" to 0.01)))
        repo.fillRates(fetch)
        assertEquals(15.0, row("j1").homeAmount)
        assertEquals(emptyList<Any>(), calls)
    }

    @Test
    fun removingATypedRateRemovesItFromTheDatabase() = runTest {
        repo.saveSettings(AppSettings(fxManual = mapOf("VND" to 0.000054, "TWD" to 0.043)))
        repo.saveSettings(repo.settings().copy(fxManual = mapOf("TWD" to 0.043)))
        assertEquals(mapOf("TWD" to 0.043), repo.settings().fxManual)
        assertNull(db.dao().meta("setting.fx.manual.VND"))
    }

    @Test
    fun aTypedStatementAmountIsLeftAlone() = runTest {
        put(jpy("j1", 1500.0).copy(homeAmount = 14.5, homeCurrency = "CAD", fxRate = 14.5 / 1500, fxSource = FX_MANUAL))
        assertEquals(0, repo.waitingForRate.first())
        assertEquals(FxReport(0, 0, false), repo.fillRates(fetch))
        assertEquals(14.5, row("j1").homeAmount)
    }

    @Test
    fun aCurrencyTheServiceLacksIsNotAskedAgainForAWeek() = runTest {
        put(CoreExpense("x1", day, "Shop", "Shopping", 10.0, "XYZ"))
        answer = { _, _, _ -> FxAnswer.Unsupported }
        assertEquals(FxReport(0, 1, false), repo.fillRates(fetch))
        repo.fillRates(fetch)
        assertEquals(1, calls.size)
        assertNull(row("x1").homeAmount) // never a zero amount from the "unsupported" marker
        today = today.plusDays(8)
        repo.fillRates(fetch)
        assertEquals(2, calls.size)
    }

    @Test
    fun aVeryRecentDayFallsBackToTheLatestRate() = runTest {
        put(jpy("j1", 1500.0, date = today.minusDays(1)), jpy("j2", 1500.0, date = day))
        answer = { d, _, _ -> if (d == null) FxAnswer.Rate(0.01) else FxAnswer.NoRate }
        repo.fillRates(fetch)
        assertEquals(15.0, row("j1").homeAmount)
        assertNull(row("j2").homeAmount) // an old day with no rate isn't guessed
    }

    @Test
    fun changingTheHomeCurrencyRefillsRows() = runTest {
        put(jpy("j1", 1500.0))
        repo.fillRates(fetch)
        repo.saveSettings(AppSettings(currency = "USD"))
        assertEquals(1, repo.waitingForRate.first())
        answer = { _, _, q -> FxAnswer.Rate(if (q == "USD") 0.0067 else 0.0092) }
        repo.fillRates(fetch)
        assertEquals("USD", row("j1").homeCurrency)
        assertEquals(10.05, row("j1").homeAmount)
    }

    @Test
    fun correctingATypedRateRedoesTheRowsItConverted() = runTest {
        put(CoreExpense("v1", day, "Pho", "Dining", 2_500_000.0, "VND"))
        repo.saveSettings(AppSettings(fxManual = mapOf("VND" to 0.54)))
        repo.fillRates(null)
        assertEquals(1_350_000.0, row("v1").homeAmount)
        repo.saveSettings(repo.settings().copy(fxManual = mapOf("VND" to 0.000054)))
        assertNull(row("v1").homeAmount) // waits again
        repo.fillRates(null)
        assertEquals(135.0, row("v1").homeAmount)
        repo.saveSettings(repo.settings().copy(fxManual = emptyMap()))
        assertNull(row("v1").homeAmount)
        assertEquals(1, repo.waitingForRate.first())
    }

    @Test
    fun aTypedRateIsForTheHomeCurrencyItWasTypedIn() = runTest {
        repo.saveSettings(AppSettings(fxManual = mapOf("VND" to 0.000054, "USD" to 1.37)))
        repo.saveSettings(repo.settings().copy(currency = "USD"))
        assertEquals(emptyMap<String, Double>(), repo.settings().fxManual)
        assertNull(db.dao().meta("setting.fx.manual.VND"))
        assertNull(db.dao().meta("setting.fx.manual.USD"))
    }

    @Test
    fun aTypedStatementAmountIsSavedAndNotReplacedByAFetchedRate() = runTest {
        put(jpy("j1", 1500.0))
        repo.save(SaveRequest(fileId = "j1", date = day.toString(), merchant = "Shop", category = "Dining", amount = 1500.0, homeAmount = 14.57))
        assertEquals(14.57, row("j1").homeAmount)
        assertEquals("manual", row("j1").fxSource)
        repo.fillRates(fetch)
        assertEquals(14.57, row("j1").homeAmount)
        assertEquals(emptyList<Any>(), calls)
        assertEquals(0, repo.waitingForRate.first())
    }
}
