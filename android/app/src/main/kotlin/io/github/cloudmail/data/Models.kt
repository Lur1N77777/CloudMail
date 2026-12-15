package io.github.cloudmail.data

enum class WorkerStatus {
    Unchecked,
    Connected,
    Error,
}

data class WorkerProfile(
    val id: String,
    val name: String,
    val workerUrl: String,
    val frontendUrl: String = "",
    val adminPassword: String = "",
    val sitePassword: String = "",
    val domains: List<String> = emptyList(),
    val domainLabels: List<String> = emptyList(),
    val defaultDomains: List<String> = emptyList(),
    val randomSubdomainDomains: List<String> = emptyList(),
    val status: WorkerStatus = WorkerStatus.Unchecked,
    val lastCheckedAt: String? = null,
    val errorMessage: String? = null,
)

data class WorkerDomainEntry(
    val domain: String,
    val label: String,
    val workerProfileId: String,
    val workerName: String,
    val supportsRandom: Boolean,
    val conflict: Boolean,
)

data class SiteSettings(
    val title: String = "",
    val prefix: String = "",
    val minAddressLen: Int = 1,
    val maxAddressLen: Int = 30,
    val needAuth: Boolean = false,
    val domains: List<String> = emptyList(),
    val domainLabels: List<String> = emptyList(),
    val defaultDomains: List<String> = emptyList(),
    val randomSubdomainDomains: List<String> = emptyList(),
    val enableSendMail: Boolean = false,
    val enableAddressPassword: Boolean = false,
    val enableCreateAddressSubdomainMatch: Boolean = false,
    val version: String = "",
    val rawJson: String = "",
)

data class RawMail(
    val id: Long,
    val messageId: String? = null,
    val source: String = "",
    val raw: String = "",
    val createdAt: String = "",
    val address: String? = null,
    val subject: String? = null,
    val metadata: String? = null,
)

data class MailPage(
    val results: List<RawMail>,
    val count: Int,
)

data class Mailbox(
    val name: String? = null,
    val address: String? = null,
)

data class ParsedAttachment(
    val filename: String,
    val mimeType: String,
    val content: ByteArray? = null,
    val contentId: String? = null,
    val size: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedAttachment) return false
        return filename == other.filename &&
            mimeType == other.mimeType &&
            contentId == other.contentId &&
            size == other.size
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + (contentId?.hashCode() ?: 0)
        result = 31 * result + size
        return result
    }
}

enum class MailboxKind {
    Inbox,
    Sendbox,
    Unknown,
}

data class ParsedMail(
    val id: Long,
    val messageId: String? = null,
    val references: String? = null,
    val from: Mailbox? = null,
    val to: List<Mailbox> = emptyList(),
    val subject: String = "(无主题)",
    val text: String = "",
    val html: String = "",
    val date: String = "",
    val attachments: List<ParsedAttachment> = emptyList(),
    val raw: String = "",
    val createdAt: String = "",
    val ownerAddress: String? = null,
    val mailboxKind: MailboxKind = MailboxKind.Inbox,
    val metadata: String? = null,
)

data class AdminAddress(
    val id: Long,
    val name: String,
    val mailCount: Int = 0,
    val sendCount: Int = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val userId: String? = null,
    val userName: String? = null,
    val userEmail: String? = null,
)

data class AdminAddressPage(
    val results: List<AdminAddress>,
    val count: Int,
    val hasMore: Boolean = false,
)

data class AdminUser(
    val id: String,
    val name: String? = null,
    val username: String? = null,
    val email: String? = null,
    val userEmail: String? = null,
    val roleText: String? = null,
    val addressCount: Int = 0,
    val mailCount: Int = 0,
    val sendCount: Int = 0,
) {
    val displayName: String
        get() = listOfNotNull(name, username, userEmail, email)
            .firstOrNull { it.isNotBlank() }
            ?: "用户 #$id"
}

data class AdminUserPage(
    val results: List<AdminUser>,
    val count: Int,
)

data class AdminStatistics(
    val addressCount: Int = 0,
    val mailCount: Int = 0,
    val sendCount: Int = 0,
    val unknownMailCount: Int = 0,
    val activeAddressCount7Days: Int = 0,
    val activeAddressCount30Days: Int = 0,
    val userCount: Int = 0,
)

data class CreatedAddress(
    val jwt: String,
    val address: String,
    val addressId: Long? = null,
    val password: String? = null,
)

data class AddressCredential(
    val jwt: String? = null,
    val password: String? = null,
    val address: String? = null,
)

data class OutgoingAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
    val isInline: Boolean = false,
    val contentId: String? = null,
) {
    val size: Int get() = bytes.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutgoingAttachment) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}

data class SendMailRequest(
    val fromMail: String,
    val fromName: String,
    val toMail: String,
    val toName: String,
    val subject: String,
    val isHtml: Boolean = true,
    val content: String,
    val attachments: List<OutgoingAttachment> = emptyList(),
    val inReplyTo: String? = null,
    val references: String? = null,
)

data class ComposeDraft(
    val fromMail: String = "",
    val fromName: String = "",
    val toMail: String = "",
    val toName: String = "",
    val subject: String = "",
    val content: String = "",
    val inReplyTo: String? = null,
    val references: String? = null,
    val requestKey: Int = 0,
)

enum class AddressGroupColor(val key: String, val label: String, val argb: Long) {
    Blue("blue", "蓝色", 0xFF2563EB),
    Teal("teal", "青色", 0xFF0D9488),
    Violet("violet", "紫色", 0xFF7C3AED),
    Orange("orange", "橙色", 0xFFEA580C),
    Green("green", "绿色", 0xFF16A34A),
    Gray("gray", "灰色", 0xFF64748B),
    ;

    companion object {
        fun fromKey(key: String?): AddressGroupColor =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: Blue
    }
}

data class AddressGroup(
    val id: String,
    val name: String,
    val color: AddressGroupColor = AddressGroupColor.Blue,
    val createdAt: String = "",
    val updatedAt: String = "",
)

enum class ThemeMode(val key: String, val label: String) {
    System("system", "跟随系统"),
    Light("light", "浅色"),
    Dark("dark", "深色"),
    Oled("oled", "OLED 黑"),
    ;

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: System
    }
}

enum class NavBarStyle(val key: String, val label: String) {
    Glass("glass", "HyperOS 液态玻璃"),
    Floating("floating", "悬浮底栏"),
    Default("default", "经典底栏"),
    ;

    companion object {
        fun fromKey(key: String?): NavBarStyle =
            entries.firstOrNull { it.key == key } ?: Glass
    }
}
