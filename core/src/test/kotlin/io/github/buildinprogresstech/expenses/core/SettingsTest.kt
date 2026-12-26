package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsTest {
    private fun region(id: String) = TaxRegions.byId(id)!!

    @Test
    fun `every province and territory is there once, with its rates`() {
        assertEquals(13, TaxRegions.all.size)
        assertEquals(TaxRegions.all.size, TaxRegions.all.map { it.id }.toSet().size)
        val full = TaxRegions.all.associate { it.id to it.fullRate }
        assertEquals(
            mapOf("AB" to 0.05, "BC" to 0.12, "MB" to 0.12, "NB" to 0.15, "NL" to 0.15, "NT" to 0.05, "NS" to 0.14,
                "NU" to 0.05, "ON" to 0.13, "PE" to 0.15, "QC" to 0.14975, "SK" to 0.11, "YT" to 0.05),
            full,
        )
        assertTrue(TaxRegions.all.all { it.reducedRate == 0.05 })
    }

    @Test
    fun `labels and choices follow the region`() {
        val on = TaxRegions.ONTARIO
        assertEquals(listOf("HST 13%", "GST 5%", "No tax"), on.choices.map(on::label))
        assertEquals("HST, GST or no tax", on.choiceList())
        val qc = region("QC")
        assertEquals("GST+QST 14.975%", qc.label(Tax.HST))
        val ab = region("AB")
        assertEquals(listOf(Tax.HST, Tax.NONE), ab.choices)
        assertEquals("GST 5%", ab.label(Tax.HST))
        assertEquals("GST or no tax", ab.choiceList())
        assertEquals(0.05, ab.rate(Tax.GST))
        val custom = TaxRegions.custom(0.2, 0.0)
        assertFalse(custom.hasReduced)
        assertEquals("Tax 20%", custom.label(Tax.HST))
    }

    @Test
    fun `settings survive the meta table`() {
        val s = AppSettings(TaxRegions.CUSTOM, 0.2, 0.07, "EUR", photoDays = 0, autoPhotoCleanup = true)
        assertEquals(s, settingsFromMeta(s.toMeta()))
        assertEquals(AppSettings(photoDays = 90), settingsFromMeta(AppSettings(photoDays = 90).toMeta()))
        assertEquals(TaxRegions.custom(0.2, 0.07), s.region)
    }

    @Test
    fun `the other region's name survives the meta table`() {
        val s = AppSettings(TaxRegions.CUSTOM, 0.1025, 0.0, "USD", customRegionName = "Washington, USA")
        assertEquals(s, settingsFromMeta(s.toMeta()))
        assertEquals("Washington, USA", s.region.name)
        assertEquals("Washington, USA", s.region.place)
        assertFalse(s.region.canadian)
        // an old install has no such key
        assertEquals("", settingsFromMeta(AppSettings(TaxRegions.CUSTOM).toMeta() - AppSettings.KEY_CUSTOM_NAME).customRegionName)
    }

    @Test
    fun `an unnamed other region is called Other region and has no place`() {
        val r = AppSettings(TaxRegions.CUSTOM).region
        assertEquals("Other region", r.name)
        assertNull(r.place)
        assertFalse(r.canadian)
        assertTrue(TaxRegions.all.all { it.canadian })
    }

    @Test
    fun `the other region's name is trimmed and at most 60 characters`() {
        assertEquals("Washington, USA", AppSettings(customRegionName = "  Washington,   USA ").normalized().customRegionName)
        val long = "x".repeat(61)
        assertEquals(
            listOf("The region name can be at most 60 characters"),
            validateSettings(AppSettings(TaxRegions.CUSTOM, customRegionName = long)),
        )
        assertEquals(emptyList(), validateSettings(AppSettings(TaxRegions.CUSTOM, customRegionName = "x".repeat(60))))
        // a listed region ignores the name
        assertEquals(emptyList(), validateSettings(AppSettings(regionId = "ON", customRegionName = long)))
        // a too-long saved name is cut, not lost
        val loaded = settingsFromMeta(mapOf(AppSettings.KEY_CUSTOM_NAME to long))
        assertEquals(60, loaded.customRegionName.length)
    }

    @Test
    fun `missing or broken settings fall back to the defaults`() {
        assertEquals(AppSettings(), settingsFromMeta(emptyMap()))
        val broken = mapOf(
            AppSettings.KEY_REGION to "XX", AppSettings.KEY_CURRENCY to "dollars", AppSettings.KEY_FULL to "NaN",
            AppSettings.KEY_PHOTO_DAYS to "-3", AppSettings.KEY_AUTO_CLEANUP to "yes",
        )
        assertEquals(AppSettings(), settingsFromMeta(broken))
        assertEquals(TaxRegions.ONTARIO, AppSettings(regionId = "XX").region)
    }

    @Test
    fun `the Gemini model is a setting, checked and defaulted`() {
        assertEquals(GeminiModels.DEFAULT, AppSettings().geminiModel)
        val s = AppSettings(geminiModel = "gemini-3.1-flash-lite")
        assertEquals(s, settingsFromMeta(s.toMeta()))
        // an old install has no such key; a stored bad name is ignored
        assertEquals(GeminiModels.DEFAULT, settingsFromMeta(s.toMeta() - AppSettings.KEY_GEMINI_MODEL).geminiModel)
        assertEquals(GeminiModels.DEFAULT, settingsFromMeta(mapOf(AppSettings.KEY_GEMINI_MODEL to "../x")).geminiModel)
        assertEquals(listOf("That isn't a Gemini model name"), validateSettings(AppSettings(geminiModel = "gpt-4")))
    }

    @Test
    fun `a retired Gemini model becomes the default when settings are read`() {
        val saved = AppSettings(geminiModel = "gemini-3.5-flash").toMeta()
        assertEquals("gemini-3.5-flash-lite", settingsFromMeta(saved).geminiModel)
        assertEquals("gemini-3.6-flash", settingsFromMeta(mapOf(AppSettings.KEY_GEMINI_MODEL to "gemini-3.6-flash")).geminiModel)
    }

    @Test
    fun `settings are checked before saving`() {
        assertEquals(emptyList(), validateSettings(AppSettings(regionId = "BC", currency = "usd").normalized()))
        assertEquals(listOf("Currency must be a 3-letter code, like CAD or USD"), validateSettings(AppSettings(currency = "C$")))
        assertEquals(listOf("Unknown tax region"), validateSettings(AppSettings(regionId = "XX")))
        assertEquals(listOf("The reduced rate can't be more than the full rate"), validateSettings(AppSettings(TaxRegions.CUSTOM, 0.05, 0.1)))
        assertEquals(listOf("The tax rate must be between 0 and 50 %"), validateSettings(AppSettings(TaxRegions.CUSTOM, 0.7, 0.0)))
        assertEquals(listOf("Photos can be kept for at most 3650 days"), validateSettings(AppSettings(photoDays = 5000)))
        assertEquals(emptyList(), validateSettings(AppSettings(photoDays = 0)))
    }

    // --- categories ---

    private val cats = listOf("Groceries", "Dining", "Other")

    @Test
    fun `a new category goes above Other`() {
        assertEquals(listOf("Groceries", "Dining", "Pets", "Other"), editCategories(cats, CategoryEdit.Add("  Pets ")).getOrThrow())
        // When Other isn't last (the user moved it), a new one simply goes at the end.
        assertEquals(listOf("Other", "Pets", "Food"), editCategories(listOf("Other", "Pets"), CategoryEdit.Add("Food")).getOrThrow())
    }

    @Test
    fun `bad or repeated names are refused`() {
        fun err(name: String) = editCategories(cats, CategoryEdit.Add(name)).exceptionOrNull()?.message
        assertEquals("dining is already a category", err("dining"))
        assertEquals("Type a name for the category", err("   "))
        assertEquals("Category names can't contain ~", err("Food~Drink"))
        assertEquals("Category names can be at most 40 characters", err("x".repeat(41)))
        assertEquals("Category names need at least one letter or digit", err("!!!"))
        val full = (1..MAX_CATEGORIES).map { "C$it" }
        assertEquals("At most 30 categories", editCategories(full, CategoryEdit.Add("More")).exceptionOrNull()?.message)
    }

    @Test
    fun `categories are removed and moved, but Other stays`() {
        assertEquals(listOf("Groceries", "Other"), editCategories(cats, CategoryEdit.Remove("dining")).getOrThrow())
        assertTrue(editCategories(cats, CategoryEdit.Remove("Other")).exceptionOrNull()!!.message!!.startsWith("Other can't be removed"))
        assertEquals(listOf("Dining", "Groceries", "Other"), editCategories(cats, CategoryEdit.Move("Dining", -1)).getOrThrow())
        assertEquals(cats, editCategories(cats, CategoryEdit.Move("Groceries", -1)).getOrThrow())
        assertEquals("Pets isn't a category", editCategories(cats, CategoryEdit.Remove("Pets")).exceptionOrNull()?.message)
    }
}

class FxSettingsTest {
    @Test
    fun `fetching is on by default and manual rates round-trip through meta`() {
        assertTrue(AppSettings().fxAuto)
        val s = AppSettings(fxAuto = false, fxManual = mapOf("VND" to 0.000054, "TWD" to 0.043))
        val back = settingsFromMeta(s.toMeta())
        assertEquals(false, back.fxAuto)
        assertEquals(s.fxManual, back.fxManual)
        assertTrue(isBackedUpMeta("setting.fx.manual.VND"))
    }

    @Test
    fun `bad manual rates in the database are ignored`() {
        val meta = mapOf("setting.fx.manual.VND" to "abc", "setting.fx.manual.TWD" to "-1", "setting.fx.manual.xx" to "1", "setting.fx.manual.KHR" to "0.00031")
        assertEquals(mapOf("KHR" to 0.00031), settingsFromMeta(meta).fxManual)
    }

    @Test
    fun `manual rates are checked before saving`() {
        assertEquals(emptyList(), validateSettings(AppSettings(fxManual = mapOf("VND" to 0.000054))))
        assertTrue(validateSettings(AppSettings(fxManual = mapOf("VND" to 0.0))).isNotEmpty())
        assertTrue(validateSettings(AppSettings(fxManual = mapOf("CAD" to 1.0))).isNotEmpty())
        assertTrue(validateSettings(AppSettings(fxManual = mapOf("vn" to 1.0))).isNotEmpty())
        assertEquals(mapOf("VND" to 0.5), AppSettings(fxManual = mapOf(" vnd " to 0.5)).normalized().fxManual)
    }
}
