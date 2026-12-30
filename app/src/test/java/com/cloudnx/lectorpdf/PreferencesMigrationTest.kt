package com.cloudnx.lectorpdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesMigrationTest {

    @Test
    fun legacySepiaMigratesToLightWithSepiaReading() {
        val migrated = migrateAppearancePrefs(
            rawAppearance = "SEPIA",
            rawAmoled = null,
            rawReading = "DAY"
        )
        assertEquals(Appearance.LIGHT, migrated.appearance)
        assertFalse(migrated.amoled)
        assertEquals(Reading.SEPIA, migrated.reading)
    }

    @Test
    fun legacyAmoledMigratesToDarkWithAmoledEnabled() {
        val migrated = migrateAppearancePrefs(
            rawAppearance = "AMOLED",
            rawAmoled = null,
            rawReading = "NIGHT"
        )
        assertEquals(Appearance.DARK, migrated.appearance)
        assertTrue(migrated.amoled)
        assertEquals(Reading.NIGHT, migrated.reading)
    }

    @Test
    fun existingDarkLightSystemPreserveAmoledAndReading() {
        val dark = migrateAppearancePrefs("DARK", rawAmoled = true, rawReading = "SEPIA")
        assertEquals(Appearance.DARK, dark.appearance)
        assertTrue(dark.amoled)
        assertEquals(Reading.SEPIA, dark.reading)

        val light = migrateAppearancePrefs("LIGHT", rawAmoled = false, rawReading = "DAY")
        assertEquals(Appearance.LIGHT, light.appearance)
        assertFalse(light.amoled)
        assertEquals(Reading.DAY, light.reading)

        val system = migrateAppearancePrefs("SYSTEM", rawAmoled = true, rawReading = "NIGHT")
        assertEquals(Appearance.SYSTEM, system.appearance)
        assertTrue(system.amoled)
        assertEquals(Reading.NIGHT, system.reading)
    }

    @Test
    fun missingOrUnknownValuesFallbackSafelyWithoutError() {
        val empty = migrateAppearancePrefs(null, null, null)
        assertEquals(Appearance.SYSTEM, empty.appearance)
        assertFalse(empty.amoled)
        assertEquals(Reading.DAY, empty.reading)

        val unknown = migrateAppearancePrefs("LEGACY_UNKNOWN", null, "INVALID")
        assertEquals(Appearance.SYSTEM, unknown.appearance)
        assertFalse(unknown.amoled)
        assertEquals(Reading.DAY, unknown.reading)
    }
}
