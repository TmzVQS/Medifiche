package app.medifiche

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Télécharge la vraie base publique si elle manque (Internet nécessaire) : sert aux tests d'ordonnances. */
@RunWith(AndroidJUnit4::class)
class RxBaseTest {
    @Test fun download() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MedificheApp
        if (!app.bdpm.installed) assertTrue(app.bdpm.state.value.error, runBlocking { app.bdpm.download() })
        assertTrue(app.bdpm.everything().size > 10_000)
    }
}
