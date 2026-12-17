package com.ultratv.tv.nativeapp.ui.detail

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val ISO = Regex("(19|20)\\d\\d-\\d\\d-\\d\\d.*")

/** « 2024-03-15 » → « 15 mars 2024 » dans la langue de l'appli ; null si la date n'est pas complète (l'année reste alors affichée). */
internal fun fullDate(raw: String?, locale: Locale): String? {
    val s = raw?.trim()?.takeIf { ISO.matches(it) } ?: return null
    val utc = TimeZone.getTimeZone("UTC")
    val date = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = utc; isLenient = false }.parse(s.take(10)) }.getOrNull() ?: return null
    return DateFormat.getDateInstance(DateFormat.LONG, locale).apply { timeZone = utc }.format(date)
}
