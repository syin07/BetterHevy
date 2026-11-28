package app.setlist

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks on the installed app itself, as the system sees it. */
@RunWith(AndroidJUnit4::class)
class AppInstallTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** PRD 2.2: fully offline. The merged manifest must not request INTERNET. */
    @Test
    fun theAppDoesNotRequestTheInternetPermission() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertFalse("INTERNET must never be requested: $requested", Manifest.permission.INTERNET in requested)
        assertEquals(
            PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(Manifest.permission.INTERNET),
        )
    }

    /** PRD 2.3: a commit must be on disk before it returns (see SetlistDatabase.build). */
    @Test
    fun theDatabaseSyncsEveryCommitToDisk() {
        val db = TestSupport.app.container.database.openHelper.writableDatabase
        db.query("PRAGMA journal_mode").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("truncate", cursor.getString(0).lowercase())
        }
        db.query("PRAGMA synchronous").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("synchronous should be FULL (2)", 2, cursor.getInt(0))
        }
    }
}
