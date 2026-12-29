package com.beamprompter.data

import com.beamprompter.engine.ModelCatalog
import com.beamprompter.engine.ModelTier
import com.beamprompter.update.GitHubReleases
import org.json.JSONObject
import org.junit.Assert.assertTrue
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersistenceTest {

    @Test
    fun `library survives a save and load`() {
        val library = Library(
            projects = listOf(Project("p1", "Client A", 1L), Project("p2", "YouTube", 2L)),
            scripts = listOf(
                Script("s1", "p1", "Intro", "Hello \"world\"\nLine two", 10L),
                Script("s2", "p2", "", "Untitled body", 20L)
            )
        )
        assertEquals(library, LibraryJson.decode(LibraryJson.encode(library)))
    }

    @Test
    fun `scripts are listed per project, newest first`() {
        val library = Library(
            projects = listOf(Project("p1", "A", 0)),
            scripts = listOf(Script("old", "p1", "", "a", 1), Script("new", "p1", "", "b", 5), Script("x", "p2", "", "c", 9))
        )
        assertEquals(listOf("new", "old"), library.scriptsIn("p1").map { it.id })
    }

    @Test
    fun `untitled scripts show their first line`() {
        assertEquals("First line", Script("s", "p", "", "\n  First line  \nSecond", 0).displayTitle)
        assertEquals(3, Script("s", "p", "", " one two\nthree ", 0).wordCount)
        assertEquals(2, Script("s", "p", "", "[SMILE] one [BEAT] two", 0).wordCount)
    }

    @Test
    fun `model catalog is complete`() {
        val json = File("src/main/assets/models.json").readText()
        val models = ModelCatalog.parse(json)
        assertEquals(models.size, models.map { it.id }.toSet().size)
        ModelTier.entries.forEach { tier -> assertTrue("no $tier model", models.any { it.tier == tier }) }
        // The first builds downloaded this model under this id; it must stay.
        assertTrue(models.any { it.id == ModelCatalog.LEGACY_DEFAULT_ID })
        val raw = JSONObject(json).getJSONArray("models")
        for (i in 0 until raw.length()) {
            val files = raw.getJSONObject(i).getJSONObject("files")
            assertEquals(ModelCatalog.FILES.toSet(), files.keys().asSequence().toSet())
            assertTrue(raw.getJSONObject(i).getString("package").startsWith("sherpa-onnx-"))
        }
        models.filter { it.languageOptions.isNotEmpty() }.forEach { assertEquals("auto", it.languageOptions.first().code) }
    }

    @Test
    fun `settings survive a save and load`() {
        val settings = PrompterSettings(
            mirrorHorizontal = false, fontSizeSp = 88f, lineSpacing = 1.8f, letterSpacingEm = 0.05f,
            font = FontChoice.SERIF, weight = WeightChoice.BOLD, textAlign = TextAlignChoice.CENTER, allCaps = true,
            sideMarginDp = 320f, highlightStyles = setOf(HighlightStyle.UNDERLINE, HighlightStyle.BOX),
            eyeLineColor = 0xFF4ADE80, markerShape = MarkerShape.CHEVRON, markerSides = MarkerSides.LEFT, markerSizeDp = 30f,
            eyeLineThicknessDp = 3f, eyeLineOpacity = 0.6f, eyeLineDashed = true, readingBand = true, textColor = 0xFFFDE047,
            retakeLookback = RetakeLookback.FIVE_SENTENCES, retakeSensitivity = RetakeSensitivity.STRICT,
            countdownEnabled = false, countdownSeconds = 7, micDeviceId = 42, audioSource = AudioSourceChoice.UNPROCESSED,
            autoInstallUpdates = false
        )
        assertEquals(settings, SettingsJson.decode(SettingsJson.encode(settings)))
    }

    @Test
    fun `upgrading settings discards old credentials and preserves user choices`() {
        val old = JSONObject().put("githubToken", "legacy-value").put("activeModelId", "kroko-de")
            .put("mirrorHorizontal", true).put("autoCheckUpdates", false)
        val loaded = SettingsJson.decode(old.toString())
        assertEquals("kroko-de", loaded.activeModelId)
        assertTrue(loaded.mirrorHorizontal)
        assertTrue(!loaded.autoCheckUpdates)
        val stored = SettingsJson.encode(loaded)
        assertTrue("githubToken" !in stored && "legacy-value" !in stored)
    }

    @Test
    fun `older single highlight style is carried over`() {
        assertEquals(setOf(HighlightStyle.BOX), SettingsJson.decode("{\"highlightStyle\":\"BOX\"}").highlightStyles)
        assertEquals(emptySet<HighlightStyle>(), SettingsJson.decode("{\"highlightStyle\":\"NONE\"}").highlightStyles)
        assertEquals(emptySet<HighlightStyle>(), SettingsJson.decode("{\"highlightStyles\":[]}").highlightStyles)
    }

    @Test
    fun `missing settings fall back to defaults`() {
        assertEquals(PrompterSettings(), SettingsJson.decode("{\"font\":\"NOT_A_FONT\"}"))
    }

    @Test
    fun `newest app build is picked, ignoring models and drafts`() {
        val json = """
            [
              {"tag_name":"model-nemotron-en-0.6b-160ms","prerelease":true,"draft":false,"assets":[{"id":1,"name":"encoder.onnx","browser_download_url":"https://github.com/example/app/releases/download/model-demo/encoder.onnx","size":5}]},
              {"tag_name":"build-12","prerelease":false,"draft":true,"assets":[{"id":2,"name":"BeamPrompter-build-12.apk","browser_download_url":"https://github.com/example/app/releases/download/build-12/BeamPrompter-build-12.apk","size":5}]},
              {"tag_name":"build-11","prerelease":false,"draft":false,"assets":[{"id":3,"name":"BeamPrompter-build-11.apk","browser_download_url":"https://github.com/example/app/releases/download/build-11/BeamPrompter-build-11.apk","size":40000000}]},
              {"tag_name":"build-9","prerelease":false,"draft":false,"assets":[{"id":4,"name":"BeamPrompter-build-9.apk","browser_download_url":"https://github.com/example/app/releases/download/build-9/BeamPrompter-build-9.apk","size":5}]},
              {"tag_name":"build-10","prerelease":false,"draft":false,"assets":[]}
            ]
        """.trimIndent()
        val latest = GitHubReleases.latestBuild(GitHubReleases.parseReleases(json))!!
        assertEquals(11, latest.number)
        assertEquals("BeamPrompter-build-11.apk", latest.apk.name)
        assertEquals("https://github.com/example/app/releases/download/build-11/BeamPrompter-build-11.apk", latest.apk.downloadUrl)
        assertEquals(40000000L, latest.apk.size)
    }

    @Test
    fun `no builds means no update`() {
        assertNull(GitHubReleases.latestBuild(GitHubReleases.parseReleases("[]")))
    }
}
