package com.kkubunge.planlog.util

import com.kkubunge.planlog.model.SetupPayload
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * PC 웹과 Android 앱 간 GitHub 동기화 설정(저장소·브랜치·PAT)을
 * planlog://setup?data=... 딥링크 또는 설정 코드 문자열로 주고받기 위한 코덱.
 */
object SetupCodeCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encodeToCode(payload: SetupPayload): String {
        val jsonStr = json.encodeToString(payload)
        return jsonStr.encodeUtf8().base64Url()
    }

    fun encodeToDeepLink(payload: SetupPayload): String {
        val code = encodeToCode(payload)
        val encoded = URLEncoder.encode(code, Charsets.UTF_8.name())
        return "planlog://setup?data=$encoded"
    }

    fun decode(rawInput: String): SetupPayload? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val candidate = when {
            trimmed.startsWith("planlog://", ignoreCase = true) -> {
                extractParam(trimmed.substringAfter('?', ""), setOf("data", "setup")) ?: return null
            }
            trimmed.contains("#") -> {
                val hashPart = trimmed.substringAfter('#')
                extractParam(hashPart, setOf("setup", "data")) ?: hashPart
            }
            trimmed.startsWith("setup=", ignoreCase = true) || trimmed.startsWith("data=", ignoreCase = true) -> {
                extractParam(trimmed, setOf("setup", "data")) ?: return null
            }
            else -> trimmed
        }

        val urlDecoded = runCatching {
            URLDecoder.decode(candidate, Charsets.UTF_8.name())
        }.getOrDefault(candidate).trim()

        if (urlDecoded.startsWith("{")) {
            return parsePayloadJson(urlDecoded)
        }

        val normalizedBase64 = urlDecoded
            .replace('-', '+')
            .replace('_', '/')
            .let { raw ->
                val mod = raw.length % 4
                if (mod == 0) raw else raw + "=".repeat(4 - mod)
            }

        val decodedBytes = normalizedBase64.decodeBase64() ?: return null
        return parsePayloadJson(decodedBytes.utf8())
    }

    private fun extractParam(queryOrFragment: String, keys: Set<String>): String? {
        if (queryOrFragment.isBlank()) return null
        for (pair in queryOrFragment.split('&')) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx).lowercase()
            val value = pair.substring(eqIdx + 1)
            if (key in keys && value.isNotBlank()) {
                return value
            }
        }
        return null
    }

    private fun parsePayloadJson(jsonStr: String): SetupPayload? {
        return runCatching {
            val parsed = json.decodeFromString<SetupPayload>(jsonStr)
            if (parsed.repo.isBlank() || parsed.token.isBlank()) {
                null
            } else {
                parsed.copy(
                    repo = parsed.repo.trim(),
                    branch = parsed.branch.trim().ifBlank { "main" },
                    token = parsed.token.trim(),
                )
            }
        }.getOrNull()
    }
}
