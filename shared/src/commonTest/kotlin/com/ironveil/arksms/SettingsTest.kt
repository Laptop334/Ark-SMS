package com.ironveil.arksms

import com.ironveil.arksms.data.KeyValueStore
import com.ironveil.arksms.data.SettingsState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsTest {
    private class MemoryStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String) = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    @Test
    fun keepScreenOnIsOnByDefault() {
        assertTrue(SettingsState(MemoryStore()).settings.keepScreenOn)
    }

    @Test
    fun keepScreenOnSavesAndReloads() {
        val store = MemoryStore()
        SettingsState(store).setKeepScreenOn(false)
        assertFalse(SettingsState(store).settings.keepScreenOn)
        SettingsState(store).setKeepScreenOn(true)
        assertTrue(SettingsState(store).settings.keepScreenOn)
    }
}
