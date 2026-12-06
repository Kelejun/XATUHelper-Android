package com.xatune.app

import com.xatune.app.data.XgYjService
import com.xatune.app.data.XgYjSessionSnapshot
import com.xatune.app.data.XgYjSessionStorage
import com.xatune.app.model.XgYjConstants
import com.xatune.app.model.XgYjFormat
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

private class InMemoryXgYjStorage : XgYjSessionStorage {
    var snapshot = XgYjSessionSnapshot()
    override fun load(): XgYjSessionSnapshot = snapshot
    override fun save(snapshot: XgYjSessionSnapshot) {
        this.snapshot = snapshot
    }
    override fun clear() {
        snapshot = XgYjSessionSnapshot()
    }
}

class XgYjServiceTest {
    private lateinit var server: MockWebServer
    private lateinit var storage: InMemoryXgYjStorage
    private lateinit var service: XgYjService

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        storage = InMemoryXgYjStorage()
        service = XgYjService(storage, baseUrl = server.url("/api/app/client/v1").toString())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginAndLocalStorageSeed() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":0,"msg":"ok","data":{"access_token":"tok_1"}}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"msg":"ok","data":{"id":123,"name":"张三","code":"220001","schoolId":"10699","schoolName":"西安工业大学","collegeName":"计算机学院","majorName":"软件工程","grade":"2022","hourUnit":"学时","waysConvert":"2"}}"""
            )
        )

        val info = service.login("220001", "secret123")
        assertEquals("张三", info.name)
        assertEquals("220001", info.code)
        assertEquals("学分", info.scoreUnit)
        assertEquals("学时", info.effectiveHourUnit)
        assertTrue(service.authState.value.isConfigured)

        val seed = service.localStorageSeed()
        assertNotNull(seed)
        assertEquals("tok_1", seed!!["Token"])
        assertEquals(XgYjConstants.SCHOOL_ID, seed["schoolId"])
        assertEquals("张三", seed["name"])

        val loginReq = server.takeRequest()
        assertEquals("POST", loginReq.method)
        assertTrue(loginReq.path!!.endsWith("/token"))
        val bodyDecoded = URLDecoder.decode(loginReq.body.readUtf8().removePrefix("params="), "UTF-8")
        assertTrue(bodyDecoded.contains("220001"))
        assertTrue(bodyDecoded.contains("10699"))

        val infoReq = server.takeRequest()
        assertEquals("GET", infoReq.method)
        assertEquals("tok_1", infoReq.getHeader("Authorization"))
    }

    @Test
    fun silentReloginOn10001And401() = runBlocking {
        storage.save(XgYjSessionSnapshot(account = "220001", password = "pwd", token = "old_tok"))
        service = XgYjService(storage, baseUrl = server.url("/api/app/client/v1").toString())

        server.enqueue(MockResponse().setBody("""{"code":10001,"msg":"expired"}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"msg":"ok","data":{"access_token":"new_tok"}}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"msg":"ok","data":{"id":"1","name":"李四","code":"220001"}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"msg":"ok","data":{"user":{"hours":18.5},"tags":[{"id":"t1","name":"思想成长","userValue":10,"minHours":12}]}}"""
            )
        )

        val summary = service.fetchAchievement()
        assertEquals("18.5", summary.totalScore)
        assertEquals(1, summary.modules.size)
        assertEquals("思想成长", summary.modules[0].name)
        assertEquals("10", summary.modules[0].earnedText)
        assertEquals("12", summary.modules[0].targetText)
        assertEquals("new_tok", storage.snapshot.token)
    }

    @Test
    fun parseTranscriptAndActivityAndFormat() = runBlocking {
        storage.save(XgYjSessionSnapshot(account = "220001", password = "pwd", token = "tok"))
        service = XgYjService(storage, baseUrl = server.url("/api/app/client/v1").toString())

        server.enqueue(
            MockResponse().setBody(
                """{"code":0,"data":{"records":[{"id":"1","classifyName":"志愿公益","rtHours":4.5,"minHours":6,"isQualified":0}],"total":1}}"""
            )
        )
        val transcript = service.fetchTranscript()
        assertEquals(1, transcript.list.size)
        assertEquals("还差 1.5", transcript.list[0].statusText)
        assertFalse(transcript.list[0].isQualified)

        val formatted = XgYjFormat.dateText("1700000000000")
        assertTrue(formatted.startsWith("2023.11.15 "))
        assertEquals("第一行\n第二行", XgYjFormat.stripHtml("<p>第一行<br/>第二行</p>"))
    }

    @Test
    fun clearSessionResetsState() {
        storage.save(XgYjSessionSnapshot(account = "220001", password = "pwd", token = "tok"))
        service = XgYjService(storage, baseUrl = server.url("/api/app/client/v1").toString())
        assertTrue(service.authState.value.isConfigured)
        service.clearSession(clearWebStorage = false)
        assertFalse(service.authState.value.isConfigured)
    }
}
