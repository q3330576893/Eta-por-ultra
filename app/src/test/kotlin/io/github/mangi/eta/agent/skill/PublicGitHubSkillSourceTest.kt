package io.github.mangi.eta.agent.skill

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PublicGitHubSkillSourceTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `inspection pins ref to commit tree and filters candidates by prefix`() {
        val requests = mutableListOf<Request>()
        val client = fakeClient { request ->
            requests += request
            when {
                request.url.encodedPath.endsWith("/commits/main") -> jsonResponse(
                    request,
                    commitJson(),
                )
                request.url.encodedPath.contains("/git/trees/$TREE_SHA") -> jsonResponse(
                    request,
                    JSONObject()
                        .put("truncated", false)
                        .put(
                            "tree",
                            JSONArray()
                                .put(treeEntry("SKILL.md"))
                                .put(treeEntry("skills/alpha/SKILL.md"))
                                .put(treeEntry("skills/beta/SKILL.md"))
                                .put(treeEntry("other/ignored/SKILL.md")),
                        ),
                )
                else -> error("unexpected URL ${request.url}")
            }
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)

        val inspection = source.inspect(
            GitHubSkillRepository("example", "skills", ref = "main", path = "skills"),
        )

        assertEquals(listOf("skills/alpha", "skills/beta"), inspection.candidates.map { it.path })
        assertEquals(COMMIT_SHA, inspection.commitSha)
        assertTrue(requests[1].url.queryParameter("recursive") == "1")
        assertTrue(requests[1].url.encodedPath.endsWith("/git/trees/$TREE_SHA"))
        requests.forEach { request -> assertNull(request.header("Authorization")) }
        source.close()
    }

    @Test
    fun `download uses fixed commit codeload host and deletes temporary archive`() {
        val requests = mutableListOf<Request>()
        val client = fakeClient { request ->
            requests += request
            when (request.url.host) {
                "api.github.com" -> jsonResponse(request, commitJson())
                "codeload.github.com" -> response(
                    request = request,
                    body = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
                        .toResponseBody("application/zip".toMediaType()),
                )
                else -> error("unexpected host ${request.url.host}")
            }
        }
        val cacheDirectory = File(temporaryFolder.root, "skill-github").also { it.mkdirs() }
        val staleArchive = File(cacheDirectory, "eta-skill-github-stale.zip").also {
            it.writeBytes(byteArrayOf(1))
            it.setLastModified(System.currentTimeMillis() - 25L * 60 * 60 * 1_000)
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)
        lateinit var archiveFile: File

        source.downloadArchive(GitHubSkillRepository("example", "skills", ref = "main"))
            .use { archive ->
                archiveFile = archive.file
                assertTrue(archiveFile.isFile)
                assertEquals(COMMIT_SHA, archive.commitSha)
            }

        assertFalse(archiveFile.exists())
        assertFalse(staleArchive.exists())
        val download = requests.single { it.url.host == "codeload.github.com" }
        assertEquals("/$OWNER/$REPOSITORY/zip/$COMMIT_SHA", download.url.encodedPath)
        source.close()
    }

    @Test
    fun `redirects are rejected instead of following an untrusted host`() {
        val client = fakeClient { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(302)
                .message("Found")
                .header("Location", "https://example.com/archive.zip")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)

        val failure = assertThrows(GitHubSkillSourceException::class.java) {
            source.inspect(GitHubSkillRepository(OWNER, REPOSITORY, ref = "main"))
        }

        assertEquals("GITHUB_REDIRECT_REJECTED", failure.code)
        source.close()
    }

    @Test
    fun `download skips redundant commit api call when ref is already a commit sha`() {
        val requests = mutableListOf<Request>()
        val pinned = "3".repeat(40)
        val source = PublicGitHubSkillSource(
            temporaryFolder.root,
            fakeClient { request ->
                requests += request
                when (request.url.host) {
                    "codeload.github.com" -> response(
                        request = request,
                        body = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
                            .toResponseBody("application/zip".toMediaType()),
                    )
                    else -> error("unexpected request ${request.url}")
                }
            },
        )

        source.downloadArchive(GitHubSkillRepository(OWNER, REPOSITORY, ref = pinned)).use { archive ->
            assertEquals(pinned, archive.commitSha)
            assertEquals(pinned, archive.ref)
            assertTrue(archive.file.isFile)
        }

        assertEquals(1, requests.size)
        assertEquals("codeload.github.com", requests.single().url.host)
        assertEquals("/$OWNER/$REPOSITORY/zip/$pinned", requests.single().url.encodedPath)
        source.close()
    }

    @Test
    fun `download cache rejects directory symlink`() {
        val external = temporaryFolder.newFolder("external-cache")
        val cacheDirectory = File(temporaryFolder.root, "skill-github")
        try {
            Files.createSymbolicLink(cacheDirectory.toPath(), external.toPath())
        } catch (error: Exception) {
            assumeNoException(error)
        }
        val source = PublicGitHubSkillSource(
            temporaryFolder.root,
            fakeClient { request -> jsonResponse(request, commitJson()) },
        )

        val failure = assertThrows(GitHubSkillSourceException::class.java) {
            source.downloadArchive(GitHubSkillRepository(OWNER, REPOSITORY, ref = "main"))
        }

        assertEquals("CACHE_UNAVAILABLE", failure.code)
        assertTrue(external.listFiles().orEmpty().isEmpty())
        source.close()
    }

    @Test
    fun `case variant skill files collapse into a single candidate per directory`() {
        val client = fakeClient { request ->
            when {
                request.url.encodedPath.endsWith("/commits/main") -> jsonResponse(request, commitJson())
                request.url.encodedPath.contains("/git/trees/$TREE_SHA") -> jsonResponse(
                    request,
                    JSONObject()
                        .put("truncated", false)
                        .put(
                            "tree",
                            JSONArray()
                                .put(treeEntry("skills/alpha/skill.md"))
                                .put(treeEntry("skills/alpha/SKILL.md"))
                                .put(treeEntry("skills/beta/Skill.MD"))
                                .put(treeEntry("skills/gamma/SKILL.md.bak"))
                                .put(treeEntry("skills/gamma/README.md")),
                        ),
                )
                else -> error("unexpected URL ${request.url}")
            }
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)

        val inspection = source.inspect(GitHubSkillRepository(OWNER, REPOSITORY, ref = "main"))

        assertEquals(listOf("skills/alpha", "skills/beta"), inspection.candidates.map { it.path })
        assertEquals(listOf("alpha", "beta"), inspection.candidates.map { it.name })
        source.close()
    }

    @Test
    fun `nested multi skill repository returns every skill root sorted`() {
        val client = fakeClient { request ->
            when {
                request.url.encodedPath.endsWith("/commits/main") -> jsonResponse(request, commitJson())
                request.url.encodedPath.contains("/git/trees/$TREE_SHA") -> jsonResponse(
                    request,
                    JSONObject()
                        .put("truncated", false)
                        .put(
                            "tree",
                            JSONArray()
                                .put(treeEntry("plugins/zeta/SKILL.md"))
                                .put(treeEntry("plugins/alpha/nested/deep/SKILL.md"))
                                .put(treeEntry("plugins/alpha/SKILL.md"))
                                .put(treeEntry("SKILL.md")),
                        ),
                )
                else -> error("unexpected URL ${request.url}")
            }
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)

        val inspection = source.inspect(GitHubSkillRepository(OWNER, REPOSITORY, ref = "main"))

        assertEquals(
            listOf(".", "plugins/alpha", "plugins/alpha/nested/deep", "plugins/zeta"),
            inspection.candidates.map { it.path },
        )
        // 仓库根用仓库名作为候选名，其余用目录名。
        assertEquals(REPOSITORY, inspection.candidates.first().name)
        assertEquals("deep", inspection.candidates[2].name)
        source.close()
    }

    @Test
    fun `rate limit failure explains the anonymous quota and the wait`() {
        val client = fakeClient { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden")
                .header("Retry-After", "120")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        val source = PublicGitHubSkillSource(temporaryFolder.root, client)

        val failure = assertThrows(GitHubSkillSourceException::class.java) {
            source.inspect(GitHubSkillRepository(OWNER, REPOSITORY, ref = "main"))
        }

        assertEquals("GITHUB_RATE_LIMITED", failure.code)
        assertTrue(failure.message.orEmpty(), "每小时 60 次" in failure.message.orEmpty())
        assertTrue(failure.message.orEmpty(), "120 秒" in failure.message.orEmpty())
        source.close()
    }

    @Test
    fun `missing repository and missing ref produce different actionable messages`() {
        // 仓库级 404：先请求默认分支元数据，失败点落在 repos/{owner}/{repo}。
        val repositoryNotFound = fakeClient { request ->
            val repositoryMetadata = request.url.encodedPath == "/repos/$OWNER/$REPOSITORY"
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(if (repositoryMetadata) 404 else 200)
                .message(if (repositoryMetadata) "Not Found" else "OK")
                .body(
                    if (repositoryMetadata) {
                        ByteArray(0).toResponseBody()
                    } else {
                        JSONObject().put("default_branch", "main").toString()
                            .toResponseBody("application/json".toMediaType())
                    },
                )
                .build()
        }
        val repositoryFailure = assertThrows(GitHubSkillSourceException::class.java) {
            PublicGitHubSkillSource(temporaryFolder.root, repositoryNotFound)
                .inspect(GitHubSkillRepository(OWNER, REPOSITORY))
        }
        assertEquals("GITHUB_NOT_FOUND", repositoryFailure.code)
        assertTrue(
            repositoryFailure.message.orEmpty(),
            "owner/repository" in repositoryFailure.message.orEmpty(),
        )

        // ref 级 404：仓库元数据成功，commits/{ref} 失败。
        val refOnlyNotFound = fakeClient { request ->
            val missing = request.url.encodedPath.contains("/commits/")
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(if (missing) 404 else 200)
                .message(if (missing) "Not Found" else "OK")
                .body(
                    if (missing) {
                        ByteArray(0).toResponseBody()
                    } else {
                        commitJson().toString().toResponseBody("application/json".toMediaType())
                    },
                )
                .build()
        }
        val refFailure = assertThrows(GitHubSkillSourceException::class.java) {
            PublicGitHubSkillSource(temporaryFolder.root, refOnlyNotFound)
                .inspect(GitHubSkillRepository(OWNER, REPOSITORY, ref = "release/2026"))
        }
        assertEquals("GITHUB_NOT_FOUND", refFailure.code)
        assertTrue(refFailure.message.orEmpty(), "ref" in refFailure.message.orEmpty())
        assertTrue(
            refFailure.message.orEmpty(),
            "默认分支" in refFailure.message.orEmpty(),
        )
    }

    // ---- GitHubGitTransport 纯函数测试（不联网） ----

    @Test
    fun `parseUploadPackRefs resolves head via symref capability`() {
        val resolved = GitHubGitTransport.parseUploadPackRefs(
            uploadPackAdvertisement(
                headSha = COMMIT_SHA,
                headSymref = "refs/heads/main",
                extraRefs = listOf(
                    "refs/heads/main" to COMMIT_SHA,
                    "refs/heads/dev" to "6".repeat(40),
                ),
            ),
            requestedRef = null,
        )

        assertEquals(ResolvedGitRef(ref = "main", commitSha = COMMIT_SHA), resolved)
    }

    @Test
    fun `parseUploadPackRefs returns requested branch tag or peeled annotated tag commit`() {
        val tagObjectSha = "4".repeat(40)
        val peeledCommitSha = "5".repeat(40)
        val releaseSha = "7".repeat(40)
        val bytes = uploadPackAdvertisement(
            headSha = COMMIT_SHA,
            headSymref = "refs/heads/main",
            extraRefs = listOf(
                "refs/heads/main" to COMMIT_SHA,
                "refs/heads/release/2026" to releaseSha,
                "refs/tags/v1.0.0" to tagObjectSha,
                "refs/tags/v1.0.0^{}" to peeledCommitSha,
            ),
        )

        assertEquals(
            ResolvedGitRef(ref = "release/2026", commitSha = releaseSha),
            GitHubGitTransport.parseUploadPackRefs(bytes, requestedRef = "release/2026"),
        )
        assertEquals(
            ResolvedGitRef(ref = "v1.0.0", commitSha = peeledCommitSha),
            GitHubGitTransport.parseUploadPackRefs(bytes, requestedRef = "v1.0.0"),
        )
    }

    @Test
    fun `parseUploadPackRefs accepts an already pinned commit sha without parsing packets`() {
        val pinned = "3".repeat(40)

        assertEquals(
            ResolvedGitRef(ref = pinned, commitSha = pinned),
            GitHubGitTransport.parseUploadPackRefs(ByteArray(0), requestedRef = pinned),
        )
    }

    @Test
    fun `parseUploadPackRefs rejects malformed advertisement and unknown refs with stable codes`() {
        val invalid = assertThrows(GitHubSkillSourceException::class.java) {
            GitHubGitTransport.parseUploadPackRefs("not-a-pkt-line".toByteArray(), requestedRef = null)
        }
        assertEquals("INVALID_GITHUB_RESPONSE", invalid.code)

        val bytes = uploadPackAdvertisement(
            headSha = COMMIT_SHA,
            headSymref = "refs/heads/main",
            extraRefs = listOf("refs/heads/main" to COMMIT_SHA),
        )
        val missing = assertThrows(GitHubSkillSourceException::class.java) {
            GitHubGitTransport.parseUploadPackRefs(bytes, requestedRef = "does-not-exist")
        }
        assertEquals("GITHUB_NOT_FOUND", missing.code)
    }

    @Test
    fun `buildCandidates filters by prefix names repository root and sorts by path`() {
        val candidates = GitHubGitTransport.buildCandidates(
            skillRoots = listOf("skills/beta", "skills/alpha/nested", ".", "other/ignored", "skills"),
            repositoryName = REPOSITORY,
            prefix = "skills",
            maxCandidates = 3,
        )

        assertEquals(
            listOf("skills", "skills/alpha/nested", "skills/beta"),
            candidates.map { it.path },
        )
        assertEquals(listOf("skills", "nested", "beta"), candidates.map { it.name })

        val rootCandidates = GitHubGitTransport.buildCandidates(
            skillRoots = listOf("."),
            repositoryName = REPOSITORY,
            prefix = null,
            maxCandidates = 3,
        )
        assertEquals(listOf(GitHubSkillCandidate(name = REPOSITORY, path = ".")), rootCandidates)
    }

    @Test
    fun `buildCandidates rejects more than the configured limit`() {
        val failure = assertThrows(GitHubSkillSourceException::class.java) {
            GitHubGitTransport.buildCandidates(
                skillRoots = listOf("a", "b"),
                repositoryName = REPOSITORY,
                prefix = null,
                maxCandidates = 1,
            )
        }

        assertEquals("TOO_MANY_SKILL_CANDIDATES", failure.code)
    }

    /** 构造公开 Git Smart HTTP `info/refs` 的 pkt-line 广告字节（纯数据，无网络）。 */
    private fun uploadPackAdvertisement(
        headSha: String,
        headSymref: String,
        extraRefs: List<Pair<String, String>>,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        fun writePkt(line: String) {
            val payload = line.toByteArray(Charsets.UTF_8)
            val length = payload.size + 4
            output.write(String.format("%04x", length).toByteArray(Charsets.US_ASCII))
            output.write(payload)
        }
        writePkt("# service=git-upload-pack\n")
        output.write("0000".toByteArray(Charsets.US_ASCII))
        writePkt("$headSha HEAD\u0000multi_ack thin-pack symref=HEAD:$headSymref agent=git/test\n")
        extraRefs.forEach { (refName, sha) -> writePkt("$sha $refName\n") }
        output.write("0000".toByteArray(Charsets.US_ASCII))
        return output.toByteArray()
    }

    private fun fakeClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun commitJson(): JSONObject = JSONObject()
        .put("sha", COMMIT_SHA)
        .put(
            "commit",
            JSONObject().put("tree", JSONObject().put("sha", TREE_SHA)),
        )

    private fun treeEntry(path: String): JSONObject = JSONObject()
        .put("type", "blob")
        .put("path", path)

    private fun jsonResponse(request: Request, body: JSONObject): Response = response(
        request,
        body.toString().toResponseBody("application/json".toMediaType()),
    )

    private fun response(request: Request, body: okhttp3.ResponseBody): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()

    private companion object {
        const val OWNER = "example"
        const val REPOSITORY = "skills"
        const val COMMIT_SHA = "1111111111111111111111111111111111111111"
        const val TREE_SHA = "2222222222222222222222222222222222222222"
    }
}
