package com.nazareech.nutrikey.shared.core.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AndroidMealPhotoStorageTest {

    private lateinit var tempRootDir: File

    @Before
    fun setUp() {
        tempRootDir = Files.createTempDirectory("nutrikey-meal-photo-test-").toFile()
    }

    @After
    fun tearDown() {
        tempRootDir.deleteRecursively()
    }

    @Test
    fun saveReadAndDeletePhotoRoundTripUsesRelativePath() = runTest {
        val storage = AndroidMealPhotoStorage(
            rootDir = tempRootDir,
            ioDispatcher = Dispatchers.Unconfined,
            idGenerator = { "test-uuid-001" },
        )
        val payload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)

        val relativePath = storage.savePhoto(payload).getOrThrow()
        assertEquals("meals/test-uuid-001.jpg", relativePath)
        assertFalse("Returned path must be relative, not absolute", relativePath.startsWith("/"))

        val storedFile = File(tempRootDir, relativePath)
        assertTrue(storedFile.exists())

        val readBack = storage.readPhoto(relativePath).getOrThrow()
        assertArrayEquals(payload, readBack)

        assertTrue(storage.deletePhoto(relativePath).isSuccess)
        assertFalse(storedFile.exists())
        assertNull(storage.readPhoto(relativePath).getOrThrow())

        // Idempotent delete on already-missing file succeeds cleanly.
        assertTrue(storage.deletePhoto(relativePath).isSuccess)
    }

    @Test
    fun readMissingPhotoReturnsNullAndRejectsEmptyUpload() = runTest {
        val storage = AndroidMealPhotoStorage(
            rootDir = tempRootDir,
            ioDispatcher = Dispatchers.Unconfined,
        )

        assertNull(storage.readPhoto("meals/non-existent-id.jpg").getOrThrow())

        val emptyResult = storage.savePhoto(ByteArray(0))
        assertTrue(emptyResult.isFailure)
        assertTrue(emptyResult.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun blocksPathTraversalOnReadAndDelete() = runTest {
        val outsideFile = File(tempRootDir, "sensitive.db").apply {
            writeText("do-not-touch")
        }
        val storage = AndroidMealPhotoStorage(
            rootDir = tempRootDir,
            ioDispatcher = Dispatchers.Unconfined,
        )

        val traversalCandidates = listOf(
            "meals/../sensitive.db",
            "../sensitive.db",
            "/etc/passwd",
            "meals/nested/photo.jpg",
            "meals\\photo.jpg",
        )

        traversalCandidates.forEach { path ->
            assertTrue("readPhoto must fail for '$path'", storage.readPhoto(path).isFailure)
            assertTrue("deletePhoto must fail for '$path'", storage.deletePhoto(path).isFailure)
        }
        assertTrue("Outside file must remain untouched", outsideFile.exists())
        assertEquals("do-not-touch", outsideFile.readText())
    }
}
