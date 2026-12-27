package ma.laplateforme.benditv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import ma.laplateforme.benditv.data.transfer.Transfer
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Variante privée installée à côté de la version Google Play (même clé) : reprise des données.
 * Lancé dans l'APK de test de la variante privée ; [UpgradeTest.verify] contrôle ensuite, après redémarrage,
 * que playlist, favori, reprise et identifiants chiffrés sont bien là.
 */
@RunWith(AndroidJUnit4::class)
class TransferTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ZapApp

    @Test
    fun stage() = runBlocking {
        assertTrue("variante privée", BuildConfig.DIRECT)
        assertTrue("aucune playlist avant la reprise", app.catalog.allSources().isEmpty())
        assertTrue("version Google Play trouvée, même signature", Transfer.canOffer(app))
        val r = Transfer.stage(app)
        assertTrue("reprise préparée : ${r.exceptionOrNull()}", r.isSuccess && r.getOrThrow() >= 2)
        println("TVP1 transfert prepare: ${r.getOrThrow()} fichiers")
    }
}
