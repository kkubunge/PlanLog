package com.kkubunge.planlog.network

import com.kkubunge.planlog.model.SavedPlaceBookmark
import com.kkubunge.planlog.model.TripPlan
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

data class RepoConnectionInfo(
    val fullName: String,
    val isPrivate: Boolean,
    val canPush: Boolean,
    val defaultBranch: String,
)

@Serializable
private data class PutContentRequest(
    val message: String,
    val content: String,
    val branch: String,
    val sha: String? = null,
)

@Serializable
private data class DeleteContentRequest(
    val message: String,
    val sha: String,
    val branch: String,
)

@Serializable
private data class CreateRepoRequest(
    val name: String,
    val description: String,
    val private: Boolean,
    val auto_init: Boolean,
)

class GitHubSyncClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun testConnection(repo: String, token: String): Result<RepoConnectionInfo> = runCatching {
        val normalized = normalizeRepo(repo)
        val req = baseRequest("https://api.github.com/repos/$normalized", token).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val fullName = obj["full_name"]?.jsonPrimitive?.content ?: normalized
            val isPrivate = obj["private"]?.jsonPrimitive?.booleanOrNull ?: false
            val defaultBranch = obj["default_branch"]?.jsonPrimitive?.content ?: "main"
            val canPush = obj["permissions"]?.jsonObject?.get("push")?.jsonPrimitive?.booleanOrNull ?: true
            RepoConnectionInfo(
                fullName = fullName,
                isPrivate = isPrivate,
                canPush = canPush,
                defaultBranch = defaultBranch,
            )
        }
    }

    fun createPrivateRepo(repoInput: String, token: String): Result<RepoConnectionInfo> = runCatching {
        val repoName = repoInput.trim().substringAfterLast('/')
        require(repoName.isNotBlank()) { "저장소 이름을 입력해 주세요." }

        val payload = json.encodeToString(
            CreateRepoRequest(
                name = repoName,
                description = "PlanLog private trip sync repository",
                private = true,
                auto_init = true,
            ),
        )
        val req = baseRequest("https://api.github.com/user/repos", token)
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            RepoConnectionInfo(
                fullName = obj["full_name"]?.jsonPrimitive?.content ?: repoName,
                isPrivate = obj["private"]?.jsonPrimitive?.booleanOrNull ?: true,
                canPush = true,
                defaultBranch = obj["default_branch"]?.jsonPrimitive?.content ?: "main",
            )
        }
    }

    fun fetchTripTree(repo: String, branch: String, token: String): Result<Map<String, String>> = runCatching {
        val normalized = normalizeRepo(repo)
        val refUrl = "https://api.github.com/repos/$normalized/git/ref/heads/${branch.trim()}"
        val refReq = baseRequest(refUrl, token).get().build()

        val commitSha = client.newCall(refReq).execute().use { resp ->
            if (resp.code == 404 || resp.code == 409) {
                return@runCatching emptyMap()
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            obj["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.content
                ?: throw IllegalStateException("브랜치 커밋 SHA를 찾을 수 없습니다.")
        }

        val treeUrl = "https://api.github.com/repos/$normalized/git/trees/$commitSha?recursive=1"
        val treeReq = baseRequest(treeUrl, token).get().build()
        client.newCall(treeReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val entries = root["tree"]?.jsonArray.orEmpty()
            val tripShas = linkedMapOf<String, String>()
            for (el in entries) {
                val item = el.jsonObject
                if (item["type"]?.jsonPrimitive?.content != "blob") continue
                val path = item["path"]?.jsonPrimitive?.content.orEmpty()
                val sha = item["sha"]?.jsonPrimitive?.content.orEmpty()
                if (path.startsWith("trips/") && path.endsWith(".json") && sha.isNotBlank()) {
                    val tripId = path.removePrefix("trips/").removeSuffix(".json")
                    tripShas[tripId] = sha
                }
            }
            tripShas
        }
    }

    fun fetchTripByBlobSha(repo: String, sha: String, token: String): Result<TripPlan> = runCatching {
        val normalized = normalizeRepo(repo)
        val url = "https://api.github.com/repos/$normalized/git/blobs/$sha"
        val req = baseRequest(url, token).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val base64Raw = obj["content"]?.jsonPrimitive?.content
                ?.replace("\n", "")
                ?.replace("\r", "")
                .orEmpty()
            val decoded = base64Raw.decodeBase64()?.utf8()
                ?: throw IllegalStateException("여행 데이터 Base64 디코딩 실패")
            json.decodeFromString<TripPlan>(decoded)
        }
    }

    fun putTripFile(
        repo: String,
        branch: String,
        trip: TripPlan,
        message: String,
        token: String,
        existingSha: String? = null,
    ): Result<String> = runCatching {
        val normalized = normalizeRepo(repo)
        val path = "trips/${trip.id}.json"
        val encodedPath = encodeRepoPath(path)
        val url = "https://api.github.com/repos/$normalized/contents/$encodedPath"
        val contentBytes = json.encodeToString(trip).toByteArray(Charsets.UTF_8)
        val base64Content = contentBytes.toByteString().base64()

        var shaToUse = existingSha?.takeIf { it.isNotBlank() }
        if (shaToUse == null) {
            shaToUse = fetchFileSha(normalized, branch, encodedPath, token)
        }

        val firstAttempt = executePut(url, branch, base64Content, message, token, shaToUse)
        if (firstAttempt.isSuccess) {
            return@runCatching firstAttempt.getOrThrow()
        }

        val freshSha = fetchFileSha(normalized, branch, encodedPath, token)
        if (freshSha != null && freshSha != shaToUse) {
            return@runCatching executePut(url, branch, base64Content, message, token, freshSha).getOrThrow()
        }
        throw firstAttempt.exceptionOrNull() ?: IllegalStateException("여행 일정 업로드 실패")
    }

    fun deleteTripFile(
        repo: String,
        branch: String,
        tripId: String,
        knownSha: String?,
        message: String,
        token: String,
    ): Result<Unit> = runCatching {
        val normalized = normalizeRepo(repo)
        val encodedPath = encodeRepoPath("trips/$tripId.json")
        var sha = knownSha?.takeIf { it.isNotBlank() }
            ?: fetchFileSha(normalized, branch, encodedPath, token)
            ?: return@runCatching

        val url = "https://api.github.com/repos/$normalized/contents/$encodedPath"
        val firstAttempt = executeDelete(url, branch, sha, message, token)
        if (firstAttempt.isSuccess) return@runCatching

        val freshSha = fetchFileSha(normalized, branch, encodedPath, token) ?: return@runCatching
        if (freshSha != sha) {
            executeDelete(url, branch, freshSha, message, token).getOrThrow()
            return@runCatching
        }
        throw firstAttempt.exceptionOrNull() ?: IllegalStateException("여행 삭제 동기화 실패")
    }

    private fun executeDelete(
        url: String,
        branch: String,
        sha: String,
        message: String,
        token: String,
    ): Result<Unit> = runCatching {
        val payload = json.encodeToString(
            DeleteContentRequest(
                message = message,
                sha = sha,
                branch = branch.trim(),
            ),
        )
        val req = baseRequest(url, token)
            .delete(payload.toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@runCatching
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
        }
    }

    fun fetchBookmarksFile(
        repo: String,
        branch: String,
        token: String,
    ): Result<Pair<String, List<SavedPlaceBookmark>>?> = runCatching {
        val normalized = normalizeRepo(repo)
        val url = "https://api.github.com/repos/$normalized/contents/bookmarks.json?ref=${branch.trim()}"
        val req = baseRequest(url, token).get().build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@runCatching null
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val sha = obj["sha"]?.jsonPrimitive?.content.orEmpty()
            val base64Raw = obj["content"]?.jsonPrimitive?.content
                ?.replace("\n", "")
                ?.replace("\r", "")
                .orEmpty()
            val decoded = base64Raw.decodeBase64()?.utf8()
                ?: throw IllegalStateException("북마크 Base64 디코딩 실패")
            val list = json.decodeFromString<List<SavedPlaceBookmark>>(decoded)
            sha to list
        }
    }

    fun putBookmarksFile(
        repo: String,
        branch: String,
        bookmarks: List<SavedPlaceBookmark>,
        message: String,
        token: String,
        existingSha: String? = null,
    ): Result<String> = runCatching {
        val normalized = normalizeRepo(repo)
        val url = "https://api.github.com/repos/$normalized/contents/bookmarks.json"
        val contentBytes = json.encodeToString(bookmarks).toByteArray(Charsets.UTF_8)
        val base64Content = contentBytes.toByteString().base64()

        var shaToUse = existingSha?.takeIf { it.isNotBlank() }
        if (shaToUse == null) {
            shaToUse = fetchFileSha(normalized, branch, "bookmarks.json", token)
        }

        val firstAttempt = executePut(url, branch, base64Content, message, token, shaToUse)
        if (firstAttempt.isSuccess) {
            return@runCatching firstAttempt.getOrThrow()
        }

        val freshSha = fetchFileSha(normalized, branch, "bookmarks.json", token)
        if (freshSha != null && freshSha != shaToUse) {
            return@runCatching executePut(url, branch, base64Content, message, token, freshSha).getOrThrow()
        }
        throw firstAttempt.exceptionOrNull() ?: IllegalStateException("북마크 업로드 실패")
    }

    private fun executePut(
        url: String,
        branch: String,
        base64Content: String,
        message: String,
        token: String,
        sha: String?,
    ): Result<String> = runCatching {
        val payload = json.encodeToString(
            PutContentRequest(
                message = message,
                content = base64Content,
                branch = branch.trim(),
                sha = sha,
            ),
        )
        val req = baseRequest(url, token)
            .put(payload.toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(formatHttpError(resp.code, resp.body?.string()))
            }
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            obj["content"]?.jsonObject?.get("sha")?.jsonPrimitive?.content.orEmpty()
        }
    }

    private fun fetchFileSha(
        normalizedRepo: String,
        branch: String,
        encodedPath: String,
        token: String,
    ): String? {
        val url = "https://api.github.com/repos/$normalizedRepo/contents/$encodedPath?ref=${branch.trim()}"
        val req = baseRequest(url, token).get().build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["sha"]?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    private fun baseRequest(url: String, token: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${token.trim()}")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "PlanLog-Android")
    }

    private fun normalizeRepo(repo: String): String {
        return repo.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix(".git")
            .trim('/')
    }

    private fun encodeRepoPath(path: String): String {
        return path.trim('/')
            .split('/')
            .joinToString("/") { segment ->
                java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
    }

    private fun formatHttpError(code: Int, rawBody: String?): String {
        val apiMessage = runCatching {
            val obj: JsonObject = json.parseToJsonElement(rawBody.orEmpty()).jsonObject
            obj["message"]?.jsonPrimitive?.content
        }.getOrNull()
        return when (code) {
            401 -> "GitHub 토큰 인증에 실패했습니다. 토큰을 다시 확인해 주세요."
            403 -> "GitHub 접근 권한이 부족하거나 요청 한도를 초과했습니다. (${apiMessage ?: "403"})"
            404 -> "저장소 또는 브랜치를 찾을 수 없습니다. (HTTP 404)"
            else -> "GitHub API 오류 (HTTP $code${if (!apiMessage.isNullOrBlank()) ": $apiMessage" else ""})"
        }
    }
}
