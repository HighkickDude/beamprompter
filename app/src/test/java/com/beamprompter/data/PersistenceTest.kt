package com.beamprompter.data

import com.beamprompter.update.GitHubReleases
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
    }

    @Test
    fun `settings survive a save and load`() {
        val settings = PrompterSettings(
            mirrorHorizontal = false, fontSizeSp = 88f, lineSpacing = 1.8f, letterSpacingEm = 0.05f,
            font = FontChoice.SERIF, weight = WeightChoice.BOLD, textAlign = TextAlignChoice.CENTER, allCaps = true,
            sideMarginDp = 320f, highlightStyle = HighlightStyle.UNDERLINE, textColor = 0xFFFDE047,
            countdownEnabled = false, countdownSeconds = 7, micDeviceId = 42, audioSource = AudioSourceChoice.UNPROCESSED,
            githubToken = "github_pat_x", autoInstallUpdates = false
        )
        assertEquals(settings, SettingsJson.decode(SettingsJson.encode(settings)))
    }

    @Test
    fun `missing settings fall back to defaults`() {
        assertEquals(PrompterSettings(), SettingsJson.decode("{\"font\":\"NOT_A_FONT\"}"))
    }

    @Test
    fun `newest app build is picked, ignoring models and drafts`() {
        val json = """
            [
              {"tag_name":"model-nemotron-en-0.6b-160ms","prerelease":true,"draft":false,"assets":[{"id":1,"name":"encoder.onnx","size":5}]},
              {"tag_name":"build-12","prerelease":false,"draft":true,"assets":[{"id":2,"name":"BeamPrompter-build-12.apk","size":5}]},
              {"tag_name":"build-11","prerelease":false,"draft":false,"assets":[{"id":3,"name":"BeamPrompter-build-11.apk","size":40000000}]},
              {"tag_name":"build-9","prerelease":false,"draft":false,"assets":[{"id":4,"name":"BeamPrompter-build-9.apk","size":5}]},
              {"tag_name":"build-10","prerelease":false,"draft":false,"assets":[]}
            ]
        """.trimIndent()
        val latest = GitHubReleases.latestBuild(GitHubReleases.parseReleases(json))!!
        assertEquals(11, latest.number)
        assertEquals(3L, latest.apk.id)
        assertEquals(40000000L, latest.apk.size)
    }

    @Test
    fun `no builds means no update`() {
        assertNull(GitHubReleases.latestBuild(GitHubReleases.parseReleases("[]")))
    }
}
