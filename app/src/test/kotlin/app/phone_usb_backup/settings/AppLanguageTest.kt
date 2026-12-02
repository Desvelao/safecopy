package app.phone_usb_backup.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class AppLanguageTest {
    @Test
    fun languagesAreShownInTheirOwnName() {
        assertEquals("English", AppLanguage.nativeName("en"))
        assertEquals("Español", AppLanguage.nativeName("es"))
        assertEquals("Deutsch", AppLanguage.nativeName("de"))
        assertEquals("Français", AppLanguage.nativeName("fr"))
        assertEquals("Italiano", AppLanguage.nativeName("it"))
    }

    @Test
    fun supportedListMatchesLocalesConfig() {
        val xml = File("src/main/res/xml/locales_config.xml").readText()
        val tags = Regex("""android:name="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(tags.sorted(), AppLanguage.supported.sorted())
    }
}
