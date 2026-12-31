package com.nuvio.tv.core.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class PhonePageServerTest {
    private lateinit var server: CustomPosterConfigServer
    private var pattern = "secret"

    @Before
    fun start() {
        server = CustomPosterConfigServer.startOnAvailablePort({ pattern }, { pattern = it }, startPort = 18200)!!
    }

    @After
    fun stop() = server.stop()

    private fun open(url: String, cookie: String? = null, method: String = "GET") = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        if (cookie != null) setRequestProperty("Cookie", cookie)
    }

    @Test
    fun `nothing is given or changed without the code`() {
        val root = "http://127.0.0.1:${server.listeningPort}"
        for (path in listOf("/", "/wrong", "/api/pattern")) assertEquals(403, open(root + path).responseCode)
        assertEquals(403, open("$root/api/clear", method = "POST").responseCode)
        assertEquals("secret", pattern)
    }

    @Test
    fun `the address on the TV opens the page and everything on it`() {
        val root = "http://127.0.0.1:${server.listeningPort}"
        val page = open(server.address("127.0.0.1"))
        assertEquals(200, page.responseCode)
        val cookie = page.getHeaderField("Set-Cookie").substringBefore(';')
        val answer = open("$root/api/pattern", cookie)
        assertEquals(200, answer.responseCode)
        assertTrue("secret" in answer.inputStream.bufferedReader().readText())
    }
}
