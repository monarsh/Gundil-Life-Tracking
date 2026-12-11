package com.gundil.lifetracking.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Uses Robolectric so org.json is the real Android implementation. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class UpdateCheckerTest {
    private fun release(tag: String, pre: Boolean, draft: Boolean = false, apk: Boolean = true) = """
        {"tag_name":"$tag","prerelease":$pre,"draft":$draft,"body":"notes $tag","html_url":"https://x/$tag",
         "assets":[${if (apk) """{"name":"GundilLifeTracking-$tag.apk","browser_download_url":"https://x/$tag.apk","size":123,"digest":"sha256:abc"}""" else """{"name":"notes.txt"}"""}]}
    """.trimIndent()

    // GitHub does not list releases in version order (alpha.9 came before alpha.16).
    private val json = "[" + listOf(
        release("v1.0.0-alpha.9", true), release("v1.0.0-alpha.16", true), release("v1.0.0-alpha.17", true),
        release("v1.0.0-alpha.18", true, draft = true), release("v1.0.0-alpha.19", true, apk = false), release("v0.9.0", false),
    ).joinToString(",") + "]"

    @Test fun picksHighestVersionNotListOrder() {
        val all = UpdateChecker.parseReleases(json, includePreReleases = true)
        val newest = UpdateChecker.newest(all, SemVer.parse("1.0.0-alpha.16")!!)!!
        assertEquals("v1.0.0-alpha.17", newest.tag)
        assertEquals("abc", newest.sha256)
        assertEquals("https://x/v1.0.0-alpha.17.apk", newest.apkUrl)
    }

    @Test fun skipsDraftsAndReleasesWithoutApk() {
        val tags = UpdateChecker.parseReleases(json, includePreReleases = true).map { it.tag }
        assertEquals(listOf("v1.0.0-alpha.9", "v1.0.0-alpha.16", "v1.0.0-alpha.17", "v0.9.0"), tags)
    }

    @Test fun stableOnlyIgnoresPreReleases() {
        val all = UpdateChecker.parseReleases(json, includePreReleases = false)
        assertEquals(listOf("v0.9.0"), all.map { it.tag })
        assertNull(UpdateChecker.newest(all, SemVer.parse("1.0.0-alpha.16")!!))
    }

    @Test fun noUpdateWhenOnNewest() =
        assertNull(UpdateChecker.newest(UpdateChecker.parseReleases(json, true), SemVer.parse("1.0.0-alpha.17")!!))
}
