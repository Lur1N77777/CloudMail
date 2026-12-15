package io.github.cloudmail.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.cloudmail.data.ParsedMail
import io.github.cloudmail.mail.MailParser
import java.io.File

object PlatformActions {
    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    fun exportAndShareMail(context: Context, mail: ParsedMail): Result<String> {
        return runCatching {
            val dir = File(context.cacheDir, "mail_exports").apply { mkdirs() }
            val safeSubject = mail.subject
                .replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "_")
                .trim()
                .take(40)
                .ifBlank { "mail_${mail.id}" }
            val hasHtml = mail.html.isNotBlank()
            val filename = "${safeSubject}_${mail.id}.${if (hasHtml) "html" else "txt"}"
            val file = File(dir, filename)
            val content = if (hasHtml) mail.html else MailParser.getMailBodyText(mail)
            file.writeText(content, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = if (hasHtml) "text/html" else "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, mail.subject)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "分享邮件"))
            filename
        }
    }
}
