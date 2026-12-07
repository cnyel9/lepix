package com.nuvio.app.features.idlix

/**
 * Pembantu jejak Diagnostik: potongan isi respons yang aman dicetak.
 *
 * Nilai rahasia TIDAK pernah dicetak: field token dan klaim pada JSON
 * disamarkan menjadi ***, dan URL absolut dipotong sampai host saja.
 * Yang tersisa adalah bentuk respons (nama field, kode, pesan galat),
 * persis bukti yang dibutuhkan untuk membaca penolakan server seperti
 * HTTP 403 pada claim.
 */
private val sensitiveFieldRegex = Regex(
    "\"(gateToken|claim|renewalToken|access_token|accessToken|refresh_token|refreshToken|token)\"\\s*:\\s*\"[^\"]*\"",
)
private val absoluteUrlRegex = Regex(
    "\"(url)\"\\s*:\\s*\"(https?://[^\"/]+)[^\"]*\"",
)
private val whitespaceRegex = Regex("\\s+")

/** Potongan isi respons maksimal [maxChars] karakter, nilai rahasia disamarkan. */
internal fun idlixTraceSnippet(body: String, maxChars: Int = 300): String {
    var text = sensitiveFieldRegex.replace(body) { match ->
        "\"${match.groupValues[1]}\":\"***\""
    }
    text = absoluteUrlRegex.replace(text) { match ->
        "\"${match.groupValues[1]}\":\"${match.groupValues[2]}/...\""
    }
    return text.replace(whitespaceRegex, " ").trim().take(maxChars)
}
