package com.accounthub.app.domain.mail

import com.accounthub.app.ui.screens.readMailboxFile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportFormatsTest {
    private fun parse(text: String, options: ImportOptions = ImportOptions()) =
        previewImport(text, emptySet(), options)

    @Test
    fun mixedFormatsAndAmbiguity() {
        val rows = parse("x@gmail.com----ignored----secret\nA|b@qq.com|team\nc@163.com;d@126.com\nabc@custom.test")
        assertEquals(listOf("gmail", "qq", null, null), rows.map { it.presetId })
        assertEquals(listOf(1), rows[1].shape?.emails)
        assertTrue(rows[0].note.isEmpty())
        assertNotNull(rows[2].issue)
        assertNotNull(rows[3].issue)
        val key = requireNotNull(rows[2].shape)
        val rule = ColumnRule(key, email = 1)
        assertEquals("d@126.com", parse("c@163.com;d@126.com", ImportOptions(overrides = mapOf(key to rule))).single().address)
    }

    @Test
    fun csvHeadersMultilineAndEscapedQuotes() {
        val input = "\uFEFFname,email,note\r\n\"Lee, \"\"J\"\"\",a@gmail.com,\"first\nsecond\"\nb,b@qq.com,end"
        val opts = ImportOptions(header = true)
        val rows = parse(input, opts)
        assertEquals(listOf(2, 4), rows.map { it.line })
        assertEquals(3, rows.first().end)
        val rule = ColumnRule(requireNotNull(rows.first().shape), "Contacts", title = 0)
        assertEquals("Lee, \"J\"", parse(input, opts.copy(selected = rule)).first().displayName)
        assertNotNull(parse("user@gmail.com,\"broken").single().issue)
        assertNotNull(parse("continuation").single().issue)
    }

    @Test
    fun reusableTemplatesDoNotSerializeSamples() {
        val input = "team::me@example.test::ignored"
        val opts = ImportOptions(separator = "::")
        val key = requireNotNull(parse(input, opts).single().shape)
        assertEquals("m***@example.test", parse(input, opts).single().candidates[1])
        val rule = ColumnRule(key, "Office", provider = "google_workspace", group = 0)
        assertEquals("Office", parse(input, ImportOptions(templates = listOf(rule))).single().template)
        val encoded = Json.encodeToString(rule)
        assertFalse(encoded.contains("example.test"))
        assertFalse(encoded.contains("ignored"))
        val row = parse(input, opts.copy(selected = Json.decodeFromString(encoded))).single()
        assertNull(row.issue)
        assertEquals("google_workspace", row.presetId)
        assertEquals("team", row.group)
        assertNotNull(parse(input, opts.copy(templates = listOf(rule, rule.copy(name = "Other")))).single().issue)
        assertNotNull(parse("me@example.test::team::ignored", opts.copy(selected = rule)).single().issue)
    }

    @Test
    fun protectedHeadersAndDuplicates() {
        val text = "email\tpassword\na@gmail.com\tignored"
        val opts = ImportOptions(header = true)
        val key = requireNotNull(parse(text, opts).single().shape)
        assertNotNull(parse(text, opts.copy(selected = ColumnRule(key, note = 1))).single().issue)
        val ambiguous = "name--A@gmail.com"
        assertNotNull(parse(ambiguous).single().issue)
        assertEquals(ambiguous, parse(ambiguous, ImportOptions(single = true)).single().address)
        val rows = parse("a@gmail.com\nname--A@gmail.com--group")
        assertTrue(rows.last().duplicate)
    }

    @Test
    fun opaqueOutlookFieldAndInvalidRows() {
        val row = parse("a@outlook.com----ignored----11111111-2222-4333-8444-555555555555----fake----opaque").single()
        assertEquals("fake----opaque", row.refreshToken)
        assertFalse(row.toString().contains("opaque"))
        assertNotNull(parse("a@outlook.com----ignored----invalid----fake").single().issue)
    }

    @Test
    fun providerColumnAndManualRepair() {
        val input = "alice@company.test|Google Workspace|sales\nbroken"
        val key = requireNotNull(parse(input).first().shape)
        val options = ImportOptions(
            providers = mapOf("google_workspace" to "Google Workspace", "gmail" to "Gmail"),
            individual = mapOf(1 to ColumnRule(key, service = 1, group = 2)),
            repairs = mapOf(2 to ("bob@gmail.com" to "")),
        )
        val rows = parse(input, options)
        assertTrue(rows.all { it.issue == null })
        assertEquals(listOf("google_workspace", "gmail"), rows.map { it.presetId })
        assertEquals("sales", rows.first().group)
    }

    @Test
    fun savedMetadataNeedsConfirmation() {
        val text = "a@gmail.com|sales"
        val key = requireNotNull(parse(text).single().shape)
        val saved = ColumnRule(key, name = "Work", group = 1)
        val suggestion = parse(text, ImportOptions(templates = listOf(saved))).single()
        assertNotNull(suggestion.issue)
        assertTrue(suggestion.group.isEmpty())
        assertEquals("sales", parse(text, ImportOptions(selected = saved)).single().group)
        assertNotNull(parse("a@gmail.com|ABCDEFGHIJKLMNOPQRST", ImportOptions(selected = saved)).single().issue)
    }

    @Test
    fun inputLimits() {
        val text = (1..10000).joinToString("\n") { "user$it@gmail.com" }
        assertEquals(10000, parse(text).size)
        assertTrue(runCatching { parse(text + "\nextra@gmail.com") }.isFailure)
        assertTrue(runCatching { readMailboxFile(ByteArray(MAX_IMPORT_BYTES + 1).inputStream()) }.isFailure)
        assertTrue(runCatching { readMailboxFile(byteArrayOf(-1).inputStream()) }.isFailure)
    }
}
