package com.prism.downloadmanager

import com.prism.downloadmanager.data.BuiltinCategories
import com.prism.downloadmanager.engine.BatchExpander
import com.prism.downloadmanager.engine.FileNameResolver
import com.prism.downloadmanager.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrismCoreTests {

    @Test
    fun batchExpanderNumericAndCharRanges() {
        val nums = BatchExpander.expandPattern("https://example.com/part[001-003].zip")
        assertEquals(
            listOf(
                "https://example.com/part001.zip",
                "https://example.com/part002.zip",
                "https://example.com/part003.zip"
            ),
            nums
        )

        val chars = BatchExpander.expandPattern("https://example.com/vol_[a-c].rar")
        assertEquals(
            listOf(
                "https://example.com/vol_a.rar",
                "https://example.com/vol_b.rar",
                "https://example.com/vol_c.rar"
            ),
            chars
        )
    }

    @Test
    fun textLinkListParserIgnoresCommentsAndDuplicates() {
        val content = """
            # Sample links
            https://example.com/a.zip
            
            // ignored comment
            https://example.com/b.mp4
            https://example.com/a.zip
            Check this: https://example.com/c.pdf
        """.trimIndent()
        val parsed = BatchExpander.parseTextLinkList(content)
        assertEquals(
            listOf(
                "https://example.com/a.zip",
                "https://example.com/b.mp4",
                "https://example.com/c.pdf"
            ),
            parsed
        )
    }

    @Test
    fun categoryClassification() {
        assertEquals("video", BuiltinCategories.classify(BuiltinCategories.list, "movie.MKV"))
        assertEquals("programs", BuiltinCategories.classify(BuiltinCategories.list, "Prism.apk"))
        assertEquals("compressed", BuiltinCategories.classify(BuiltinCategories.list, "backup.tar.gz"))
        assertEquals("music", BuiltinCategories.classify(BuiltinCategories.list, "song.flac"))
        assertEquals("documents", BuiltinCategories.classify(BuiltinCategories.list, "guide.pdf"))
        assertEquals("other", BuiltinCategories.classify(BuiltinCategories.list, "README"))
    }

    @Test
    fun fileNameResolverContentDispositionAndSanitize() {
        assertEquals(
            "report.pdf",
            FileNameResolver.parseContentDisposition("""attachment; filename="report.pdf"""")
        )
        assertEquals(
            "my file.zip",
            FileNameResolver.parseContentDisposition("""attachment; filename*=UTF-8''my%20file.zip""")
        )
        assertEquals(
            "hello_world.txt",
            FileNameResolver.sanitize("hello/world.txt")
        )
    }

    @Test
    fun googlePhotosDownloadAllDetection() {
        assertTrue(Formatters.isGooglePhotosDownloadAll("https://photos.google.com/share/abc/download"))
        assertFalse(Formatters.isGooglePhotosDownloadAll("https://example.com/photo.jpg"))
    }

    @Test
    fun speedAxisUsesMbPerSec() {
        assertEquals("2.0 MB/s", Formatters.formatSpeedAxisMb(2L * 1024L * 1024L))
        assertEquals("0 MB/s", Formatters.formatSpeedAxisMb(0L))
    }

    @Test
    fun adBlockerBlocksAdsAndAllowsMedia() {
        assertTrue(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://sub.doubleclick.net/pixel"))
        assertTrue(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://cdn.adsterra.com/banner.js"))
        assertTrue(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://example.com/static/popunder.js"))
        assertTrue(com.prism.downloadmanager.engine.AdBlocker.isBlockedNavigation("intent://spam/#Intent;end"))

        assertFalse(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://github.com/FortoGraphy/prism-download-manager"))
        assertFalse(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://cdn.example.com/videos/sample.mp4"))
        assertFalse(com.prism.downloadmanager.engine.AdBlocker.isBlockedUrl("https://cdn.example.com/hls/master.m3u8"))
    }
}
