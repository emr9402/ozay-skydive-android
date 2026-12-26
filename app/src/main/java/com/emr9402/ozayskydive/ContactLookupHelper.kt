package com.emr9402.ozayskydive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

object ContactLookupHelper {

    data class PhoneContact(
        val name: String,
        val phone: String,
        val normalizedWhatsAppPhone: String = normalizePhoneForWhatsApp(phone)
    )

    const val ERROR_PERMISSION_DENIED = "permission_denied"

    private val CLEAN_PHONE_KEEP_REGEX = Regex("[^0-9+]")
    private val DIGITS_ONLY_REGEX = Regex("[^0-9]")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun hasContactsPermission(context: Context): Boolean {
        return try {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Strips spaces, parentheses, hyphens, dots, and other formatting chars,
     * preserving digits and a single leading '+' if present.
     */
    fun cleanPhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasLeadingPlus = trimmed.startsWith("+")
        val digits = trimmed.replace(DIGITS_ONLY_REGEX, "")
        if (digits.isEmpty()) return ""
        return if (hasLeadingPlus) "+$digits" else digits
    }

    /**
     * Cleans phone formatting and normalizes Turkish mobile numbers for WhatsApp:
     * - "05XX..." (11 digits)  -> "+905XX..."
     * - "5XX..."  (10 digits)  -> "+905XX..."
     * - "905XX..." (12 digits) -> "+905XX..."
     * - "0090..." (14 digits)  -> "+90..."
     */
    fun normalizePhoneForWhatsApp(raw: String): String {
        val cleaned = cleanPhoneNumber(raw)
        if (cleaned.isEmpty()) return ""
        val digits = cleaned.replace(DIGITS_ONLY_REGEX, "")
        return when {
            digits.startsWith("05") && digits.length == 11 -> "+90${digits.substring(1)}"
            digits.startsWith("5") && digits.length == 10 -> "+90$digits"
            digits.startsWith("0090") && digits.length == 14 -> "+${digits.substring(2)}"
            digits.startsWith("90") && digits.length == 12 -> "+$digits"
            cleaned.startsWith("+") -> cleaned
            else -> digits
        }
    }

    /**
     * Canonical deduplication key for phone numbers so "0532 111 22 33" and "+905321112233"
     * collapse into one entry.
     */
    fun phoneDedupKey(raw: String): String {
        val digits = raw.replace(DIGITS_ONLY_REGEX, "")
        if (digits.isEmpty()) return ""
        val normalizedDigits = normalizePhoneForWhatsApp(raw).replace(DIGITS_ONLY_REGEX, "")
        return if (normalizedDigits.length >= 10) normalizedDigits.takeLast(10) else normalizedDigits
    }

    /**
     * Reads all phone numbers from the Android device phonebook via
     * [ContactsContract.CommonDataKinds.Phone.CONTENT_URI] and removes duplicate numbers.
     */
    fun loadAllContacts(context: Context): List<PhoneContact> {
        if (!hasContactsPermission(context)) return emptyList()
        val raw = ArrayList<PhoneContact>()
        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return emptyList()
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isEmpty() || num.isEmpty()) continue
                    val cleaned = cleanPhoneNumber(num)
                    if (cleaned.replace(DIGITS_ONLY_REGEX, "").isEmpty()) continue
                    raw.add(
                        PhoneContact(
                            name = name,
                            phone = cleaned,
                            normalizedWhatsAppPhone = normalizePhoneForWhatsApp(cleaned)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return deduplicateContacts(raw)
    }

    /**
     * Removes duplicate entries that share the same normalized phone number,
     * preserving the first entry encountered.
     */
    fun deduplicateContacts(contacts: List<PhoneContact>): List<PhoneContact> {
        if (contacts.isEmpty()) return emptyList()
        val seenPhones = HashSet<String>(contacts.size)
        val result = ArrayList<PhoneContact>(contacts.size)
        for (c in contacts) {
            val name = c.name.trim()
            val cleaned = cleanPhoneNumber(c.phone)
            if (name.isEmpty() || cleaned.isEmpty()) continue
            val key = phoneDedupKey(cleaned)
            if (key.isEmpty()) continue
            if (seenPhones.add(key)) {
                result.add(
                    PhoneContact(
                        name = name,
                        phone = cleaned,
                        normalizedWhatsAppPhone = normalizePhoneForWhatsApp(cleaned)
                    )
                )
            }
        }
        return result
    }

    /**
     * Turkish-insensitive (ç->c, ğ->g, ı/İ->i, ö->o, ş->s, ü->u), case-insensitive,
     * partial-matching (`startsWith` + `contains`) search over [contacts].
     * Duplicate numbers are removed. Blank query returns all deduplicated contacts sorted by name.
     */
    fun searchContacts(query: String, contacts: List<PhoneContact>): List<PhoneContact> {
        val unique = deduplicateContacts(contacts)
        if (unique.isEmpty()) return emptyList()

        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return unique.sortedBy { TurkishText.foldTrWords(it.name) }
        }

        val queryFolded = TurkishText.foldTrWords(trimmed).replace(WHITESPACE_REGEX, " ").trim()
        val queryCompact = TurkishText.foldTrCompact(trimmed)
        val queryTokens = queryFolded.split(" ").filter { it.isNotEmpty() }
        val queryDigits = trimmed.replace(DIGITS_ONLY_REGEX, "")
        val queryDigitsCore = if (queryDigits.startsWith("05") && queryDigits.length >= 4) {
            queryDigits.substring(1)
        } else {
            queryDigits
        }
        val isDigitQuery = queryDigits.length >= 3 && trimmed.none { it.isLetter() }

        val ranked = ArrayList<Pair<Int, PhoneContact>>()
        for (c in unique) {
            val nameFolded = TurkishText.foldTrWords(c.name).replace(WHITESPACE_REGEX, " ").trim()
            val nameCompact = TurkishText.foldTrCompact(c.name)
            val nameTokens = nameFolded.split(" ").filter { it.isNotEmpty() }
            val phoneDigits = c.phone.replace(DIGITS_ONLY_REGEX, "")
            val waDigits = c.normalizedWhatsAppPhone.replace(DIGITS_ONLY_REGEX, "")
            val digitsMatch = phoneDigits.contains(queryDigits) ||
                waDigits.contains(queryDigits) ||
                (queryDigitsCore.length >= 3 && (phoneDigits.contains(queryDigitsCore) || waDigits.contains(queryDigitsCore)))

            val score = when {
                isDigitQuery && digitsMatch -> 10
                queryFolded.isNotEmpty() && (nameFolded == queryFolded || nameCompact == queryCompact) -> 100
                queryFolded.isNotEmpty() && nameFolded.startsWith(queryFolded) -> 90
                queryTokens.size > 1 && queryTokens.all { qt -> nameTokens.any { nt -> nt.startsWith(qt) } } -> 85
                queryTokens.size == 1 && nameTokens.any { it.startsWith(queryTokens[0]) } -> 80
                queryFolded.isNotEmpty() && nameFolded.contains(queryFolded) -> 70
                queryCompact.length >= 2 && nameCompact.contains(queryCompact) -> 65
                queryTokens.size > 1 && queryTokens.all { qt -> nameFolded.contains(qt) } -> 60
                queryDigits.length >= 4 && digitsMatch -> 50
                else -> 0
            }
            if (score > 0) {
                ranked.add(score to c)
            }
        }

        return ranked
            .sortedWith(
                compareByDescending<Pair<Int, PhoneContact>> { it.first }
                    .thenBy { TurkishText.foldTrWords(it.second.name) }
            )
            .map { it.second }
    }

    fun searchDeviceContacts(context: Context, query: String): List<PhoneContact> {
        val all = loadAllContacts(context)
        return searchContacts(query, all)
    }

    fun formatContactsJson(contacts: List<PhoneContact>): String {
        val arr = JSONArray()
        for (c in contacts) {
            arr.put(
                JSONObject()
                    .put("name", c.name)
                    .put("phone", c.normalizedWhatsAppPhone.ifBlank { c.phone })
            )
        }
        return arr.toString()
    }

    fun permissionDeniedJson(): String {
        return JSONObject()
            .put("error", ERROR_PERMISSION_DENIED)
            .put("message", "READ_CONTACTS izni verilmemiş")
            .put("contacts", JSONArray())
            .toString()
    }

    /**
     * Used by OzayBridge.searchContacts(query):
     * - If READ_CONTACTS is missing: returns {"error":"permission_denied","message":"...","contacts":[]}
     * - Otherwise: returns JSON array [{"name":"...","phone":"..."}]
     */
    fun searchContactsJson(context: Context, query: String): String {
        if (!hasContactsPermission(context)) {
            return permissionDeniedJson()
        }
        val matches = searchDeviceContacts(context, query)
        return formatContactsJson(matches)
    }

    fun toRawContacts(contacts: List<PhoneContact>): List<ContactMatcher.RawContact> {
        return contacts.map { ContactMatcher.RawContact(it.name, it.phone) }
    }

    fun toCandidates(contacts: List<PhoneContact>, tier: Int = 2, score: Double = 0.78): List<ContactMatcher.ContactCandidate> {
        return contacts.map {
            ContactMatcher.ContactCandidate(
                displayName = it.name,
                rawPhone = it.phone,
                normalizedPhone = ContactMatcher.normalizePhoneForWhatsApp(it.phone),
                tier = tier,
                score = score
            )
        }
    }

    /**
     * Cleans a raw phone number for direct `tel:` or `smsto:` URIs while keeping
     * leading '+' if present.
     */
    fun cleanForUri(raw: String): String {
        val trimmed = raw.trim()
        val keep = trimmed.replace(CLEAN_PHONE_KEEP_REGEX, "")
        return if (keep.isNotEmpty()) cleanPhoneNumber(keep) else ""
    }
}
