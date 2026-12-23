package com.huimao.ghosttrack.data

enum class LookupKind { IP, PHONE, USERNAME }

data class IncomingLookup(
    val kind: LookupKind,
    val query: String,
)

/**
 * 将来自系统分享（ACTION_SEND）或划词菜单（ACTION_PROCESS_TEXT）的文本
 * 自动归类到对应的 GhostTrack 查询工具。
 */
object IntentTargetParser {
    private val DOMAIN_REGEX = Regex(
        "^(?:https?://)?([A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+)(?::\\d+)?(?:/.*)?$",
    )
    private val PHONE_CANDIDATE_REGEX = Regex("^\\+?[\\d\\s().-]{7,20}$")

    fun parse(raw: String?): IncomingLookup? {
        val text = raw?.trim()?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        if (text.isEmpty()) return null

        val extractedHost = IpLookup.extractHostOrIp(text)
        if (IpLookup.isIpLiteral(extractedHost)) {
            return IncomingLookup(LookupKind.IP, extractedHost)
        }

        val digitsOnly = text.filter { it.isDigit() }
        if (PHONE_CANDIDATE_REGEX.matches(text) && digitsOnly.length in 7..15) {
            return IncomingLookup(LookupKind.PHONE, text)
        }

        if (DOMAIN_REGEX.matches(text) && !text.startsWith("@")) {
            return IncomingLookup(LookupKind.IP, extractedHost)
        }

        val normalizedUser = text.removePrefix("@").trim()
        return if (normalizedUser.isNotEmpty()) {
            IncomingLookup(LookupKind.USERNAME, normalizedUser)
        } else {
            null
        }
    }
}
