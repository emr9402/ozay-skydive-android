package com.emr9402.ozayskydive

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ContactLookupHelperTest {

    private fun repoRoot(): File =
        generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

    @Test
    fun cleansFormattingAndNormalizesTurkishMobileNumbersForWhatsApp() {
        assertEquals("05321112233", ContactLookupHelper.cleanPhoneNumber("0 (532) 111-22-33"))
        assertEquals("+905321112233", ContactLookupHelper.cleanPhoneNumber("+90 532 111 22 33"))
        assertEquals("+905321112233", ContactLookupHelper.cleanForUri("+90 (532) 111-22-33"))

        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("0532 111 22 33"))
        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("(0532) 111-22-33"))
        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("532 111 22 33"))
        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("+90 532 111 22 33"))
        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("0090 532 111 22 33"))
        assertEquals("+905321112233", ContactLookupHelper.normalizePhoneForWhatsApp("905321112233"))
        assertEquals("+14155550199", ContactLookupHelper.normalizePhoneForWhatsApp("+1 (415) 555-0199"))
    }

    @Test
    fun deduplicatesIdenticalPhoneNumbersAcrossFormattingVariants() {
        val list = listOf(
            ContactLookupHelper.PhoneContact("Ahmet Yılmaz", "0532 111 22 33"),
            ContactLookupHelper.PhoneContact("Ahmet Yılmaz", "+90 (532) 111-22-33"),
            ContactLookupHelper.PhoneContact("Ahmet Y.", "5321112233"),
            ContactLookupHelper.PhoneContact("Ahmet Kaya", "0533 444 55 66")
        )
        val deduped = ContactLookupHelper.deduplicateContacts(list)
        assertEquals(2, deduped.size)
        assertEquals("Ahmet Yılmaz", deduped[0].name)
        assertEquals("+905321112233", deduped[0].normalizedWhatsAppPhone)
        assertEquals("Ahmet Kaya", deduped[1].name)
    }

    @Test
    fun searchesTurkishInsensitivePartialStartsWithContainsAndRanksMultipleMatches() {
        val contacts = listOf(
            ContactLookupHelper.PhoneContact("Şükrü Çetin", "0532 100 00 01"),
            ContactLookupHelper.PhoneContact("İğdır Şube", "+90 532 100 00 02"),
            ContactLookupHelper.PhoneContact("Özgür Güneş", "0532 100 00 03"),
            ContactLookupHelper.PhoneContact("Mehmet Ahmetoğlu", "0532 100 00 04"),
            ContactLookupHelper.PhoneContact("Ahmet Kaya", "0533 200 00 05"),
            ContactLookupHelper.PhoneContact("Ahmet Yılmaz", "0534 300 00 06"),
            ContactLookupHelper.PhoneContact("Ahmet", "0535 400 00 07"),
            ContactLookupHelper.PhoneContact("Mehmet Ali", "0536 500 00 08")
        )

        // Turkish character & case insensitivity
        assertEquals(listOf("Şükrü Çetin"), ContactLookupHelper.searchContacts("sukru cetin", contacts).map { it.name })
        assertEquals(listOf("İğdır Şube"), ContactLookupHelper.searchContacts("IGDIR SUBE", contacts).map { it.name })
        assertEquals(listOf("Özgür Güneş"), ContactLookupHelper.searchContacts("ozgur gunes", contacts).map { it.name })

        // Multiple matches ranked: exact -> startsWith -> contains
        val ahmetMatches = ContactLookupHelper.searchContacts("ahmet", contacts).map { it.name }
        assertEquals(listOf("Ahmet", "Ahmet Kaya", "Ahmet Yılmaz", "Mehmet Ahmetoğlu"), ahmetMatches)

        // Mid-word contains match
        val ogluMatches = ContactLookupHelper.searchContacts("oglu", contacts).map { it.name }
        assertEquals(listOf("Mehmet Ahmetoğlu"), ogluMatches)

        // Leading-0 Turkish digit query matches +90 stored number
        val digitMatches = ContactLookupHelper.searchContacts("0532 100 00 02", contacts).map { it.name }
        assertEquals(listOf("İğdır Şube"), digitMatches)

        // Blank query returns all deduplicated contacts sorted alphabetically
        assertEquals(contacts.size, ContactLookupHelper.searchContacts("", contacts).size)
    }

    @Test
    fun formatsJsonArrayAndPermissionErrorJsonCleanly() {
        val matches = listOf(
            ContactLookupHelper.PhoneContact("Ahmet Yılmaz", "0532 111 22 33"),
            ContactLookupHelper.PhoneContact("Ayşe Demir", "+90 533 444 55 66")
        )
        val arr = JSONArray(ContactLookupHelper.formatContactsJson(matches))
        assertEquals(2, arr.length())
        assertEquals("Ahmet Yılmaz", arr.getJSONObject(0).getString("name"))
        assertEquals("+905321112233", arr.getJSONObject(0).getString("phone"))
        assertEquals("Ayşe Demir", arr.getJSONObject(1).getString("name"))
        assertEquals("+905334445566", arr.getJSONObject(1).getString("phone"))

        val err = JSONObject(ContactLookupHelper.permissionDeniedJson())
        assertEquals(ContactLookupHelper.ERROR_PERMISSION_DENIED, err.getString("error"))
        assertEquals(0, err.getJSONArray("contacts").length())
    }

    @Test
    fun manifestBridgeServiceAndActivityInvariantsAreWired() {
        val root = repoRoot()
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val main = File(root, "app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt").readText()
        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()

        assertTrue(manifest.contains("android.permission.READ_CONTACTS"))
        assertTrue(main.contains("fun searchContacts(query: String?): String"))
        assertTrue(main.contains("fun hasContactsPermission(): Boolean"))
        assertTrue(main.contains("ContactLookupHelper.searchContactsJson(this@MainActivity, query.orEmpty())"))
        assertTrue(main.contains("EXTRA_REQUEST_CONTACTS_PERMISSION"))
        assertTrue(main.contains("Manifest.permission.READ_CONTACTS"))
        val onCreateBlock = main.substring(main.indexOf("override fun onCreate("), main.indexOf("override fun onNewIntent("))
        assertTrue("MainActivity.onCreate must request READ_CONTACTS when missing", onCreateBlock.contains("Manifest.permission.READ_CONTACTS"))

        assertTrue(svc.contains("ContactLookupHelper.loadAllContacts(this)"))
        assertTrue(svc.contains("ContactLookupHelper.searchContacts("))
        assertTrue(svc.contains("ContactLookupHelper.normalizePhoneForWhatsApp("))
        assertTrue(svc.contains("ContactLookupHelper.cleanForUri("))
        assertTrue(svc.contains("promptContactsPermission()"))
        assertTrue(svc.contains("\"PERMISSION_REQUIRED\""))
    }
}
