package io.github.buildinprogresstech.expenses

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** The Drive backup target against a fake Drive API (MockWebServer). */
class DriveBackupTargetTest {
    private lateinit var server: MockWebServer
    private lateinit var target: DriveBackupTarget

    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()

    @Before
    fun start() {
        server = MockWebServer().apply { start() }
        target = DriveBackupTarget({ "tok" }, baseUrl = server.url("/").toString())
    }

    @After
    fun stop() = server.close()

    @Test
    fun listUsesTheExistingFolderAndSendsTheToken() = runTest {
        server.enqueue(json("""{"files":[{"id":"F1","name":"Expenses backups"}]}"""))
        server.enqueue(json("""{"files":[{"id":"a","name":"b1.json.gz"},{"id":"b","name":"b2.json.gz"}]}"""))
        assertEquals(listOf("b1.json.gz", "b2.json.gz"), target.list())
        val find = server.takeRequest()
        assertEquals("Bearer tok", find.headers["Authorization"])
        assertTrue(find.url.queryParameter("q")!!.contains("name = 'Expenses backups'"))
        assertTrue(server.takeRequest().url.queryParameter("q")!!.contains("'F1' in parents"))
    }

    @Test
    fun theFolderIsMadeOnFirstUseAndRemembered() = runTest {
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"id":"NEW"}"""))
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"files":[]}"""))
        target.list()
        target.list()
        server.takeRequest()
        val make = server.takeRequest()
        assertEquals("POST", make.method)
        assertTrue(make.body!!.utf8().contains("application/vnd.google-apps.folder"))
        assertTrue(server.takeRequest().url.queryParameter("q")!!.contains("'NEW' in parents"))
        assertTrue(server.takeRequest().url.queryParameter("q")!!.contains("'NEW' in parents"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun uploadPutsTheBytesInTheFolder() = runTest {
        server.enqueue(json("""{"files":[{"id":"F1","name":"Expenses backups"}]}"""))
        server.enqueue(json("""{"id":"x"}"""))
        target.upload("b3.json.gz", byteArrayOf(1, 2, 3))
        server.takeRequest()
        val up = server.takeRequest()
        assertEquals("multipart", up.url.queryParameter("uploadType"))
        val body = up.body!!.utf8()
        assertTrue(body.contains(""""name":"b3.json.gz""""))
        assertTrue(body.contains(""""parents":["F1"]"""))
    }

    @Test
    fun downloadFetchesTheFileByName() = runTest {
        server.enqueue(json("""{"files":[{"id":"F1","name":"Expenses backups"}]}"""))
        server.enqueue(json("""{"files":[{"id":"a","name":"b1.json.gz"}]}"""))
        server.enqueue(MockResponse.Builder().code(200).body(okio.Buffer().write(byteArrayOf(9, 8, 7))).build())
        assertArrayEquals(byteArrayOf(9, 8, 7), target.download("b1.json.gz"))
        server.takeRequest(); server.takeRequest()
        val get = server.takeRequest()
        assertEquals("/drive/v3/files/a", get.url.encodedPath)
        assertEquals("media", get.url.queryParameter("alt"))
    }

    @Test
    fun deleteRemovesTheNamedFileOnly() = runTest {
        server.enqueue(json("""{"files":[{"id":"F1","name":"Expenses backups"}]}"""))
        server.enqueue(json("""{"files":[{"id":"a","name":"b1.json.gz"},{"id":"b","name":"b2.json.gz"}]}"""))
        server.enqueue(MockResponse.Builder().code(204).build())
        target.delete("b2.json.gz")
        server.takeRequest(); server.takeRequest()
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertEquals("/drive/v3/files/b", del.url.encodedPath)
    }

    @Test
    fun aMissingFileIsAnIoError() = runTest {
        server.enqueue(json("""{"files":[{"id":"F1","name":"Expenses backups"}]}"""))
        server.enqueue(json("""{"files":[]}"""))
        try { target.download("gone.json.gz"); fail() } catch (e: IOException) { assertTrue(e.message!!.contains("gone.json.gz")) }
    }

    @Test
    fun driveErrorsBecomeIoErrorsWithGoogleMessage() = runTest {
        server.enqueue(json("""{"error":{"code":401,"message":"Invalid Credentials"}}""", 401))
        try { target.list(); fail() } catch (e: IOException) {
            assertTrue(e.message!!.contains("401")); assertTrue(e.message!!.contains("Invalid Credentials"))
        }
    }

    @Test
    fun namesWithQuotesAreEscapedInQueries() = runTest {
        val t = DriveBackupTarget({ "tok" }, baseUrl = server.url("/").toString(), folderName = "Bob's")
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"id":"N"}"""))
        server.enqueue(json("""{"files":[]}"""))
        t.list()
        assertTrue(server.takeRequest().url.queryParameter("q")!!.contains("name = 'Bob\\'s'"))
    }

    @Test
    fun twoCallsAtOnceMakeOnlyOneFolder() = runTest {
        server.enqueue(json("""{"files":[]}"""))
        server.enqueue(json("""{"id":"F9"}"""))
        repeat(4) { server.enqueue(json("""{"id":"x"}""")) }
        kotlinx.coroutines.coroutineScope {
            listOf("a", "b").map { n -> async(kotlinx.coroutines.Dispatchers.Default) { target.upload("$n.json.gz", byteArrayOf(1)) } }.awaitAll()
        }
        val folderPosts = (1..server.requestCount).map { server.takeRequest() }
            .count { it.method == "POST" && it.url.encodedPath == "/drive/v3/files" }
        assertEquals(1, folderPosts)
    }
}
