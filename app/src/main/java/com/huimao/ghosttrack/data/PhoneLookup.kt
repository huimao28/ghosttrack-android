package com.huimao.ghosttrack.data

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper
import com.google.i18n.phonenumbers.PhoneNumberToTimeZonesMapper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import java.util.Locale

/**
 * 号码解析：基于 Google libphonenumber，纯离线解析，无需网络。
 * 对应原版 GhostTrack 的 Phone Number Tracker 菜单。
 */
data class PhoneInfo(
    val input: String,
    val valid: Boolean,
    val possible: Boolean,
    /** 号码类型 key：mobile / fixed_line / …，UI 层映射到多语言文案 */
    val typeKey: String,
    val carrier: String,
    val regionCode: String,
    val location: String,
    val timezones: List<String>,
    val e164: String,
    val international: String,
    val national: String,
    val countryCode: Int,
    val nationalNumber: Long,
)

object PhoneLookup {

    private val util: PhoneNumberUtil = PhoneNumberUtil.getInstance()

    /**
     * 解析号码。[defaultRegion] 为无国家码时的默认归属地（如 "CN"），
     * [locale] 决定运营商与归属地的展示语言，缺失时回退英文。
     * 解析失败时 Result 携带异常。
     */
    fun analyze(
        raw: String,
        defaultRegion: String,
        locale: Locale = Locale.getDefault(),
    ): Result<PhoneInfo> = runCatching {
        val number: Phonenumber.PhoneNumber = try {
            util.parse(raw.trim(), defaultRegion.uppercase(Locale.ROOT))
        } catch (e: NumberParseException) {
            throw IllegalArgumentException("unparsable:${e.errorType}")
        }

        val carrierMapper = PhoneNumberToCarrierMapper.getInstance()
        val geocoder = PhoneNumberOfflineGeocoder.getInstance()
        val tzMapper = PhoneNumberToTimeZonesMapper.getInstance()

        val carrier = carrierMapper.getNameForNumber(number, locale).orEmpty()
            .ifBlank { carrierMapper.getNameForNumber(number, Locale.ENGLISH).orEmpty() }
        val location = geocoder.getDescriptionForNumber(number, locale).orEmpty()
            .ifBlank { geocoder.getDescriptionForNumber(number, Locale.ENGLISH).orEmpty() }

        PhoneInfo(
            input = raw.trim(),
            valid = util.isValidNumber(number),
            possible = util.isPossibleNumber(number),
            typeKey = typeKey(util.getNumberType(number)),
            carrier = carrier,
            regionCode = util.getRegionCodeForNumber(number).orEmpty(),
            location = location,
            timezones = tzMapper.getTimeZonesForNumber(number)?.toList().orEmpty(),
            e164 = util.format(number, PhoneNumberUtil.PhoneNumberFormat.E164),
            international = util.format(number, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL),
            national = util.format(number, PhoneNumberUtil.PhoneNumberFormat.NATIONAL),
            countryCode = number.countryCode,
            nationalNumber = number.nationalNumber,
        )
    }

    private fun typeKey(type: PhoneNumberUtil.PhoneNumberType): String = when (type) {
        PhoneNumberUtil.PhoneNumberType.MOBILE -> "mobile"
        PhoneNumberUtil.PhoneNumberType.FIXED_LINE -> "fixed_line"
        PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE -> "fixed_line_or_mobile"
        PhoneNumberUtil.PhoneNumberType.TOLL_FREE -> "toll_free"
        PhoneNumberUtil.PhoneNumberType.PREMIUM_RATE -> "premium_rate"
        PhoneNumberUtil.PhoneNumberType.SHARED_COST -> "shared_cost"
        PhoneNumberUtil.PhoneNumberType.VOIP -> "voip"
        PhoneNumberUtil.PhoneNumberType.PERSONAL_NUMBER -> "personal_number"
        PhoneNumberUtil.PhoneNumberType.PAGER -> "pager"
        PhoneNumberUtil.PhoneNumberType.UAN -> "uan"
        PhoneNumberUtil.PhoneNumberType.VOICEMAIL -> "voicemail"
        else -> "unknown"
    }
}

fun phoneTextReport(info: PhoneInfo): String = buildString {
    appendLine("GhostTrack phone report")
    appendLine("Input: ${info.input}")
    appendLine("Valid: ${info.valid}")
    appendLine("Type: ${info.typeKey}")
    if (info.carrier.isNotBlank()) appendLine("Carrier: ${info.carrier}")
    if (info.location.isNotBlank()) appendLine("Location: ${info.location}")
    if (info.regionCode.isNotBlank()) appendLine("Region: ${info.regionCode}")
    if (info.timezones.isNotEmpty()) appendLine("Timezones: ${info.timezones.joinToString(", ")}")
    appendLine("E.164: ${info.e164}")
    appendLine("International: ${info.international}")
    appendLine("National: ${info.national}")
}.trimEnd()
