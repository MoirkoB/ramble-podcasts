package app.ramblepodcast.ui.settings

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LicenseCatalogTest {
    private val module = File("src/main/assets/licenses").let {
        if (it.isDirectory) File(".") else File("app")
    }
    private val assets = module.resolve("src/main/assets/licenses")
    private val root = module.canonicalFile.parentFile

    @Test fun everyDisplayedLicenseHasBundledText() {
        assertEquals(licenseEntries.size, licenseEntries.map { it.title }.distinct().size)
        for (entry in licenseEntries) {
            assertTrue(entry.assets.isNotEmpty())
            for (file in entry.assets) {
                val asset = assets.resolve(file)
                assertTrue("Missing license asset: $file", asset.isFile)
                assertTrue("Empty notice: $file", asset.readText().isNotBlank())
            }
        }
    }

    @Test fun rambleLicenseAndExceptionMatchRepository() {
        val gpl = assets.resolve("gpl-3.0.txt").readBytes()
        assertArrayEquals(root.resolve("LICENSE").readBytes(), gpl)
        assertTrue(gpl.toString(Charsets.UTF_8).contains("END OF TERMS AND CONDITIONS"))
        val exception = root.resolve("LICENSE-EXCEPTION").readText().trim()
        assertTrue(assets.resolve("ramble.txt").readText().endsWith(exception + "\n"))
    }

    @Test fun googleClientLibrariesKeepTheirOwnTerms() {
        val google = licenseEntries.single { it.title == "Google Play services" }
        assertEquals("Android SDK License", google.license)
        assertEquals("https://developer.android.com/studio/terms", google.termsUrl)
        assertTrue(assets.resolve("google-play-services.txt").readText().contains("play-services-auth:21.4.0"))
        assertFalse(assets.resolve("apache-notices.txt").readText().contains("com.google.android.gms:"))
    }
}
