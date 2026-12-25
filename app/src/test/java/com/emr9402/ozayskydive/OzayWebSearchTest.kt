package com.emr9402.ozayskydive

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class OzayWebSearchTest {

    private class MockHttpServer(
        private val handler: (path: String, query: String) -> Pair<Int, String>
    ) {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        val requests: MutableList<String> = CopyOnWriteArrayList()
        val port: Int get() = socket.localPort

        private val thread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    if (!running.get()) break else continue
                }
                client.use { conn ->
                    try {
                        conn.soTimeout = 4000
                        val reader = conn.getInputStream().bufferedReader(StandardCharsets.UTF_8)
                        val reqLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val target = reqLine.split(" ").getOrNull(1).orEmpty()
                        requests.add(target)
                        val path = target.substringBefore("?")
                        val query = target.substringAfter("?", "")
                        val (status, body) = handler(path, query)
                        val bytes = body.toByteArray(StandardCharsets.UTF_8)
                        val out = conn.getOutputStream()
                        val header = (
                            "HTTP/1.1 $status ${if (status == 200) "OK" else "Error"}\r\n" +
                                "Content-Type: text/html; charset=utf-8\r\n" +
                                "Content-Length: ${bytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(StandardCharsets.UTF_8)
                        out.write(header)
                        out.write(bytes)
                        out.flush()
                    } catch (_: Exception) {
                    }
                }
            }
        }, "OzayWebSearchMockServer").apply {
            isDaemon = true
            start()
        }

        fun stop() {
            running.set(false)
            try {
                socket.close()
            } catch (_: Exception) {
            }
            thread.join(1000)
        }
    }

    @Test
    fun parsesDuckDuckGoHtmlDecodesEntitiesSkipsAdsAndCapsAtFive() {
        val html = """
            <div class="result result--ad">
              <a class="result__a" href="https://duckduckgo.com/y.js?ad=1">Reklam Başlık</a>
              <a class="result__snippet">Reklam özet</a>
            </div>
            <div class="result">
              <a rel="nofollow" class="result__a" href="https://example.com/1"><b>İstanbul</b> &amp; Hava &quot;Durumu&quot;</a>
              <a class="result__snippet" href="https://example.com/1">Bugün ğüşiöç&#39;de hava açık&nbsp;ve güneşli.</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://example.com/2">Sonuç İki</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://example.com/3">Sonuç Üç</a>
              <div class="result__snippet">Üçüncü özet &lt;etiket&gt; &#x11F;</div>
            </div>
            <div class="result">
              <a class="result__a" href="https://example.com/4">Sonuç Dört</a>
              <a class="result__snippet">Dördüncü özet</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://example.com/5">Sonuç Beş</a>
              <a class="result__snippet">Beşinci özet</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://example.com/6">Sonuç Altı</a>
              <a class="result__snippet">Altıncı özet</a>
            </div>
        """.trimIndent()

        val parsed = OzayWebSearch.parseDuckDuckGoHtml(html, 5)
        assertEquals(5, parsed.size)
        assertEquals("İstanbul & Hava \"Durumu\"", parsed[0].title)
        assertEquals("Bugün ğüşiöç'de hava açık ve güneşli.", parsed[0].snippet)
        // Missing snippet on result 2 must NOT shift result 3's snippet onto result 2
        assertEquals("Sonuç İki", parsed[1].title)
        assertEquals("", parsed[1].snippet)
        assertEquals("Sonuç Üç", parsed[2].title)
        assertEquals("Üçüncü özet <etiket> ğ", parsed[2].snippet)
        assertEquals("Sonuç Beş", parsed[4].title)
    }

    @Test
    fun parsesWikipediaJsonAndStripsSearchMatchTags() {
        val raw = """
            {
              "query": {
                "search": [
                  {"title": "Türkiye", "snippet": "<span class=\"searchmatch\">Türkiye</span>, resmî adıyla Türkiye Cumhuriyeti &amp; başkenti Ankara."},
                  {"title": "Ankara", "snippet": "Ankara, <span class=\"searchmatch\">Türkiye</span>&#039;nin başkentidir."}
                ]
              }
            }
        """.trimIndent()

        val parsed = OzayWebSearch.parseWikipediaJson(raw, 5)
        assertEquals(2, parsed.size)
        assertEquals("Türkiye", parsed[0].title)
        assertEquals("Türkiye, resmî adıyla Türkiye Cumhuriyeti & başkenti Ankara.", parsed[0].snippet)
        assertEquals("Ankara, Türkiye'nin başkentidir.", parsed[1].snippet)
    }

    @Test
    fun searchJsonUsesDuckDuckGoFirstAndFallsBackOrTopsUpFromWikipedia() {
        val origDdg = OzayWebSearch.duckDuckGoBaseUrl
        val origWiki = OzayWebSearch.wikipediaBaseUrl

        // Case 1: DDG returns HTTP 202 (bot challenge) -> Wikipedia fallback fills results
        val fallbackServer = MockHttpServer { path, _ ->
            if (path.startsWith("/ddg")) {
                202 to "<html><body>challenge</body></html>"
            } else {
                200 to """{"query":{"search":[{"title":"Atatürk","snippet":"Türkiye Cumhuriyeti&#39;nin kurucusu."}]}}"""
            }
        }
        try {
            OzayWebSearch.duckDuckGoBaseUrl = "http://127.0.0.1:${fallbackServer.port}/ddg"
            OzayWebSearch.wikipediaBaseUrl = "http://127.0.0.1:${fallbackServer.port}/wiki"
            val jsonStr = OzayWebSearch.searchJson("Atatürk")
            val arr = JSONObject(jsonStr).getJSONArray("results")
            assertEquals(1, arr.length())
            assertEquals("Atatürk", arr.getJSONObject(0).getString("title"))
            assertEquals("Türkiye Cumhuriyeti'nin kurucusu.", arr.getJSONObject(0).getString("snippet"))
            assertTrue(fallbackServer.requests.any { it.startsWith("/ddg?q=") })
            assertTrue(fallbackServer.requests.any { it.startsWith("/wiki?action=query") })
        } finally {
            OzayWebSearch.duckDuckGoBaseUrl = origDdg
            OzayWebSearch.wikipediaBaseUrl = origWiki
            fallbackServer.stop()
        }

        // Case 2: DDG returns 5 valid results -> Wikipedia is NOT called
        val ddgOnlyServer = MockHttpServer { path, _ ->
            if (path.startsWith("/ddg")) {
                val items = (1..5).joinToString("\n") { i ->
                    """<div class="result"><a class="result__a" href="https://ex.com/$i">Başlık $i</a><a class="result__snippet">Özet $i</a></div>"""
                }
                200 to items
            } else {
                500 to "should not be called"
            }
        }
        try {
            OzayWebSearch.duckDuckGoBaseUrl = "http://127.0.0.1:${ddgOnlyServer.port}/ddg"
            OzayWebSearch.wikipediaBaseUrl = "http://127.0.0.1:${ddgOnlyServer.port}/wiki"
            val arr = JSONObject(OzayWebSearch.searchJson("test sorgu")).getJSONArray("results")
            assertEquals(5, arr.length())
            assertEquals(listOf("title", "snippet").sorted(), arr.getJSONObject(0).keys().asSequence().toList().sorted())
            assertFalse(ddgOnlyServer.requests.any { it.startsWith("/wiki") })
        } finally {
            OzayWebSearch.duckDuckGoBaseUrl = origDdg
            OzayWebSearch.wikipediaBaseUrl = origWiki
            ddgOnlyServer.stop()
        }

        // Case 3: Blank query -> empty results without network call
        assertEquals("""{"results":[]}""", OzayWebSearch.searchJson("   "))

        // Case 4: Both endpoints fail -> empty results safely
        val failServer = MockHttpServer { _, _ -> 503 to "down" }
        try {
            OzayWebSearch.duckDuckGoBaseUrl = "http://127.0.0.1:${failServer.port}/ddg"
            OzayWebSearch.wikipediaBaseUrl = "http://127.0.0.1:${failServer.port}/wiki"
            assertEquals("""{"results":[]}""", OzayWebSearch.searchJson("hata testi"))
        } finally {
            OzayWebSearch.duckDuckGoBaseUrl = origDdg
            OzayWebSearch.wikipediaBaseUrl = origWiki
            failServer.stop()
        }
    }

    @Test
    fun mainActivityExposesWebSearchOnOzayBridge() {
        val root = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

        val mainSrc = File(root, "app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt").readText()
        assertTrue(mainSrc.contains("inner class OzayBridge"))
        assertTrue(mainSrc.contains("fun webSearch(query: String?): String"))
        assertTrue(mainSrc.contains("OzayWebSearch.searchJson"))
    }
}
