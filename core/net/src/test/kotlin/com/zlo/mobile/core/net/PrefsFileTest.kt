package com.zlo.mobile.core.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** An update from 0.8 must find its computers, and 0.8 must find them again if someone goes back. */
class PrefsFileTest {
    @get:Rule val dir = TemporaryFolder()
    private val file by lazy { File(dir.root, "t.preferences_pb") }
    private val words = "Zürich “quoted” 日本 " + "x".repeat(300)

    private fun withDataStore(block: suspend (androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>) -> Unit) = runBlocking {
        val job = Job()
        block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        job.cancelAndJoin()
    }

    @Test fun readsWhatDataStoreWroteAndDataStoreReadsItBack() {
        withDataStore { s ->
            s.edit {
                it[stringPreferencesKey("words")] = words
                it[stringPreferencesKey("gone")] = "x"
                it[booleanPreferencesKey("on")] = true
                it[booleanPreferencesKey("off")] = false
                it[longPreferencesKey("other")] = 1L shl 40
            }
        }
        val prefs = PrefsFile(file)
        assertEquals(words, prefs.string("words"))
        assertEquals(true, prefs.boolean("on"))
        assertEquals(false, prefs.boolean("off"))
        runBlocking { prefs.edit { it["gone"] = null; it["new"] = ""; it["on"] = false } }
        withDataStore { s ->
            val p = s.data.first()
            assertEquals(words, p[stringPreferencesKey("words")])
            assertNull(p[stringPreferencesKey("gone")])
            assertEquals("", p[stringPreferencesKey("new")])
            assertEquals(false, p[booleanPreferencesKey("on")])
            assertEquals("what it doesn't know is carried along", 1L shl 40, p[longPreferencesKey("other")])
        }
    }

    @Test fun aBrokenFileReadsAsNothing() {
        file.writeBytes(byteArrayOf(9, 9, 9))
        assertNull(PrefsFile(file).string("words"))
    }
}
