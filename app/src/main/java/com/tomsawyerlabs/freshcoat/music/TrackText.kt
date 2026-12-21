package com.tomsawyerlabs.freshcoat.music

private val ENTITY = Regex("&(amp|lt|gt|quot|apos|#\\d{1,7}|#[xX][0-9a-fA-F]{1,6});")

/**
 * A track's title or artist as people write it. Some players (WiiM) report
 * them still XML-escaped: `I&apos;m Not Over`. One pass, so an escaped
 * escape loses only its outer layer; anything else is left as it came.
 */
fun trackText(raw: String): String = ENTITY.replace(raw) { match ->
    when (val name = match.groupValues[1]) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos" -> "'"
        else -> {
            val code = if (name[1] in "xX") name.drop(2).toInt(16) else name.drop(1).toInt()
            if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
        }
    }
}
