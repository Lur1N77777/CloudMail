package io.github.cloudmail

import io.github.cloudmail.data.CloudMailApi
import io.github.cloudmail.data.MailboxKind
import io.github.cloudmail.data.OutgoingAttachment
import io.github.cloudmail.data.RawMail
import io.github.cloudmail.data.SendMailRequest
import io.github.cloudmail.data.WorkerProfile
import io.github.cloudmail.mail.HtmlMailDocumentBuilder
import io.github.cloudmail.mail.MailParser
import io.github.cloudmail.mail.MimeMailBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.util.Base64

class CloudMailVerificationTest {

    @Test
    fun testChineseGbkEncodingAndVerificationCode() {
        val gbkBody = "您好，您的登录验证码是：654321，请勿泄露。"
        val gbkBase64 = Base64.getEncoder().encodeToString(gbkBody.toByteArray(Charset.forName("GBK")))
        val gbkSubject = Base64.getEncoder().encodeToString("中文测试主题".toByteArray(Charset.forName("GBK")))
        val raw = """
            From: =?GBK?B?${Base64.getEncoder().encodeToString("测试系统".toByteArray(Charset.forName("GBK")))}?= <noreply@example.com>
            To: alice@taowi.com
            Subject: =?GBK?B?$gbkSubject?=
            Content-Type: text/plain; charset=gb2312
            Content-Transfer-Encoding: base64

            $gbkBase64
        """.trimIndent()

        val parsed = MailParser.parseMail(
            RawMail(id = 1L, raw = raw, createdAt = "2026-12-12 03:25:00", address = "alice@taowi.com")
        )
        assertEquals("中文测试主题", parsed.subject)
        assertEquals("测试系统", parsed.from?.name)
        assertTrue(parsed.text.contains("您的登录验证码是：654321"))
        assertEquals("654321", MailParser.getVerificationCode(parsed))
    }

    @Test
    fun testLiveBackendAndTargetAliyunDdosEmail() = runBlocking {
        val url = System.getenv("CLOUDMAIL_TEST_URL") ?: "https://mail.taowi.com"
        val pwd = System.getenv("CLOUDMAIL_TEST_ADMIN_PWD") ?: "43318b065423"

        val profile = WorkerProfile(
            id = "test_taowi",
            name = "Taowi Test",
            workerUrl = url,
            adminPassword = pwd,
        )

        // 1. Settings & domains
        val settings = CloudMailApi.fetchSettings(profile)
        assertTrue("Expected domains from $url", settings.domains.isNotEmpty())
        assertTrue(settings.domains.contains("taowi.com"))

        // 2. Admin login & statistics
        val stats = CloudMailApi.verifyAdminLogin(profile)
        assertTrue("Expected addressCount > 0", stats.addressCount > 0)
        assertTrue("Expected mailCount > 0", stats.mailCount > 0)

        // 3. Addresses & Users & Sendbox & Multi-page pagination (offset=0, 10, 20)
        val addresses = CloudMailApi.fetchAdminAddresses(profile, limit = 10, offset = 0)
        assertTrue(addresses.results.isNotEmpty())
        val addressesPage2 = CloudMailApi.fetchAdminAddresses(profile, limit = 10, offset = 10)
        assertTrue("Second page of addresses should keep hasMore=true when full", addressesPage2.results.size == 10 && addressesPage2.hasMore)

        val mailsP1 = CloudMailApi.fetchAdminMails(profile, limit = 10, offset = 0)
        val mailsP2 = CloudMailApi.fetchAdminMails(profile, limit = 10, offset = 10)
        val mailsP3 = CloudMailApi.fetchAdminMails(profile, limit = 10, offset = 20)
        assertEquals(10, mailsP1.results.size)
        assertEquals(10, mailsP2.results.size)
        assertEquals(10, mailsP3.results.size)
        val uniqueIds = (mailsP1.results + mailsP2.results + mailsP3.results).map { it.id }.toSet()
        assertEquals("3 pages of 10 mails should yield 30 distinct mails", 30, uniqueIds.size)

        val users = CloudMailApi.fetchAdminUsers(profile, limit = 10, offset = 0)
        assertTrue(users.results.isNotEmpty())
        val sendbox = CloudMailApi.fetchAdminSendbox(profile, limit = 5, offset = 0)
        assertTrue(sendbox.results.isNotEmpty())
        val firstSentParsed = MailParser.parseMail(sendbox.results.first(), MailboxKind.Sendbox)
        assertTrue(firstSentParsed.subject.isNotBlank())

        // 4. Target email: outlook@taowi.com -> "阿里云DDoS清洗事件结束通知"
        val outlookPage = CloudMailApi.fetchAdminMails(profile, limit = 20, offset = 0, address = "outlook@taowi.com")
        assertTrue("Expected emails for outlook@taowi.com", outlookPage.results.isNotEmpty())
        val parsedMails = outlookPage.results.map { MailParser.parseMail(it, MailboxKind.Inbox) }
        val target = parsedMails.firstOrNull { it.subject.contains("清洗事件结") || it.subject.contains("DDoS清洗事件结束") }
        assertNotNull("Target Aliyun DDoS email should be found", target)

        val mail = target!!
        assertTrue("HTML body should be parsed", mail.html.isNotBlank())
        assertTrue("Should contain attack IP detail", mail.html.contains("47.242.116.245"))
        assertTrue("Plain text fallback should work", MailParser.getMailBodyText(mail).contains("Volumetric Attack"))

        // 5. Verify HtmlMailDocumentBuilder fixes both fixed table height and hanging tracking pixels
        val doc = HtmlMailDocumentBuilder.buildDocument(
            rawHtml = mail.html,
            darkReaderMode = false,
            textColorHex = "#181818",
            mutedColorHex = "#666666",
            linkColorHex = "#0D84FF",
            borderColorHex = "#E5E7EB",
            backgroundColorHex = "#FFFFFF",
            zoomPercent = 100,
        )
        assertTrue("Reset CSS must override table height: 48px", doc.contains("height: auto !important;"))
        assertTrue("Must wrap body inside #cloudmail-content-root", doc.contains("<div id=\"cloudmail-content-root\">"))
        assertTrue("Must not read html.scrollHeight in height bridge (prevents infinite resize loop)", !doc.contains("html.scrollHeight"))
        assertTrue("Must not observe documentElement in ResizeObserver", !doc.contains("observe(document.documentElement)"))
        assertTrue("Must not force min-height: 100vh loop", !doc.contains("min-height: 100vh"))
        assertTrue("Inline height bridge must be embedded in document", doc.contains("CloudMailBridge.onContentHeight"))
        assertTrue("Tracking pixel neutralizing logic must be present", doc.contains("mmstat"))
        assertFalse("Scripts from untrusted email must be stripped except our bridge", doc.contains("javascript:"))
    }

    @Test
    fun testMimeMailBuilderHtmlSkeletonMultipartAlternativeRelatedAndMixed() {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02)
        val fakePdf = "PDF-TEST-CONTENT".toByteArray(Charsets.UTF_8)
        val req = SendMailRequest(
            fromMail = "outlook@taowi.com",
            fromName = "测试发件人",
            toMail = "alice@example.com",
            toName = "Alice",
            subject = "带图片和附件的测试邮件",
            isHtml = true,
            content = "你好，这是第一行\n这是第二行",
            attachments = listOf(
                OutgoingAttachment(
                    id = "img1",
                    filename = "截图.png",
                    mimeType = "image/png",
                    bytes = fakePng,
                    isInline = true,
                    contentId = "img_abc123@cloudmail",
                ),
                OutgoingAttachment(
                    id = "doc1",
                    filename = "报告.pdf",
                    mimeType = "application/pdf",
                    bytes = fakePdf,
                    isInline = false,
                    contentId = null,
                ),
            ),
        )

        val built = MimeMailBuilder.build(req)
        // Standard HTML5 skeleton with UTF-8 meta
        assertTrue(built.htmlDocument.startsWith("<!DOCTYPE html><html><head><meta charset=\"utf-8\">"))
        assertTrue(built.htmlDocument.contains("cid:img_abc123@cloudmail"))
        assertTrue(built.plainText.contains("你好，这是第一行"))

        // Standard MIME multipart hierarchy: mixed -> related -> alternative (text/plain + text/html)
        assertTrue(built.rawMime.contains("Content-Type: multipart/mixed;"))
        assertTrue(built.rawMime.contains("Content-Type: multipart/related; type=\"multipart/alternative\";"))
        assertTrue(built.rawMime.contains("Content-Type: multipart/alternative;"))
        assertTrue(built.rawMime.contains("Content-Type: text/plain; charset=\"utf-8\""))
        assertTrue(built.rawMime.contains("Content-Type: text/html; charset=\"utf-8\""))
        assertTrue(built.rawMime.contains("Content-Transfer-Encoding: quoted-printable"))
        assertTrue(built.rawMime.contains("Content-ID: <img_abc123@cloudmail>"))
        assertTrue(built.rawMime.contains("Content-Disposition: inline;"))
        assertTrue(built.rawMime.contains("Content-Disposition: attachment;"))

        // Round-trip through MailParser
        val reparsed = MailParser.parseMail(RawMail(id = 999L, raw = built.rawMime, createdAt = "2026-12-13 01:20:00"))
        assertEquals("带图片和附件的测试邮件", reparsed.subject)
        assertTrue("Parsed text should contain Chinese lines", reparsed.text.contains("你好，这是第一行"))
        assertTrue("Inline cid should be replaced with data URI on parse", reparsed.html.contains("data:image/png;base64,"))
        assertEquals(2, reparsed.attachments.size)
        val pdfAtt = reparsed.attachments.firstOrNull { it.filename == "报告.pdf" }
        assertNotNull(pdfAtt)
        assertEquals("PDF-TEST-CONTENT", String(pdfAtt!!.content!!, Charsets.UTF_8))
    }
}
