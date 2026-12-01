package app.melobox

import app.melobox.data.StoragePaths
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Music must never go to Google backup, and Keystore-encrypted credentials cannot be restored
 * on another device. Both backup rule files must exclude them in every section.
 */
class BackupRulesTest {

    private val required = listOf(
        "file" to StoragePaths.MUSIC_DIR,
        "external" to StoragePaths.MUSIC_DIR,
        "file" to StoragePaths.CREDENTIALS_DATASTORE_PATH,
    )

    @Test
    fun legacyRulesExcludeMusicAndCredentials() {
        assertExcludes(parse("backup_rules.xml"), "full-backup-content")
    }

    @Test
    fun dataExtractionRulesExcludeMusicAndCredentials() {
        val root = parse("data_extraction_rules.xml")
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val node = root.getElementsByTagName(section).item(0) as Element?
            assertTrue("Missing <$section>", node != null)
            assertExcludes(node!!, section)
        }
    }

    private fun assertExcludes(section: Element, sectionName: String) {
        val excludes = section.getElementsByTagName("exclude")
        val actual = (0 until excludes.length)
            .map { excludes.item(it) as Element }
            .map { it.getAttribute("domain") to it.getAttribute("path") }
            .toSet()
        required.forEach { rule ->
            assertTrue("<$sectionName> must exclude $rule, has $actual", rule in actual)
        }
    }

    // Unit tests run with the module directory as the working directory.
    private fun parse(name: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/xml/$name"))
            .documentElement
}
