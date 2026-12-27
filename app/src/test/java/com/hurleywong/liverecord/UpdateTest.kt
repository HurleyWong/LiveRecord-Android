package com.hurleywong.liverecord

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    @Test fun compareNumericVersions() {
        assertTrue(GitHubReleases.compare("v0.0.10","0.0.9")>0)
        assertTrue(GitHubReleases.compare("1.0.0","0.99.99")>0)
        assertTrue(GitHubReleases.compare("0.9.10","0.10.1")<0)
        assertEquals(0,GitHubReleases.compare("V1.2.3","1.2.3"))
        for(tag in listOf("v1","1.0","v0.0.11-rc1","latest","../v0.0.10","v1.2.3?url=abc"))
            assertThrows(UpdateError::class.java) { GitHubReleases.compare(tag,"0.0.10") }
    }

    @Test fun restrictAssetRedirects() {
        assertTrue(GitHubReleases.allowedRedirect("https://release-assets.githubusercontent.com/path?token=sample"))
        for(url in listOf("http://objects.githubusercontent.com/1","https://github.com/file",
            "https://objects.githubusercontent.com.fake.invalid/1","https://evil@objects.githubusercontent.com/1",
            "https://objects.githubusercontent.com:8443/1","file:///tmp/redirect","//objects.githubusercontent.com/1"))
            assertFalse(GitHubReleases.allowedRedirect(url))
    }

    @Test fun rejectIncorrectDownloads() {
        val data="abc".toByteArray()
        val release=AppRelease("v1.0.0","1.0.0","",123,3,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        val file=File.createTempFile("download",".apk")
        try {
            var progress=0
            runBlocking {
                GitHubReleases.copyVerified(data.inputStream(),release,file) { progress=it }
            }
            assertEquals(100,progress)
            assertArrayEquals(data,file.readBytes())
            for(invalid in listOf(release.copy(size=2),release.copy(size=4),release.copy(digest=null),
                release.copy(digest="0".repeat(64)))) {
                assertThrows(UpdateError::class.java) {
                    runBlocking { GitHubReleases.copyVerified(data.inputStream(),invalid,file) {} }
                }
            }
        } finally { file.delete() }
    }

    @Test fun cleanupRemovesOnlyCachedUpdateApks() {
        val root = java.nio.file.Files.createTempDirectory("lr-cache").toFile()
        try {
            val updatesDir = File(root, AppUpdates.UPDATES_DIR).apply { mkdirs() }
            val apk1 = File(updatesDir, "LiveRecord-Android-0.0.15.apk").apply { writeText("apk") }
            val legacyApk = File(root, "update-12345.apk").apply { writeText("old") }
            val cardsDir = File(root, "cards").apply { mkdirs() }
            val card = File(cardsDir, "LiveRecord-card.png").apply { writeText("png") }
            val other = File(root, "keep.txt").apply { writeText("keep") }

            val removed = AppUpdates.cleanupStaleFiles(root)
            assertEquals(2, removed)
            assertFalse(apk1.exists())
            assertFalse(legacyApk.exists())
            assertTrue(card.exists())
            assertTrue(other.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
