package com.francoestaile.fotosfaceis.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSpaceTest {

    @Test
    fun `enough space requires needed bytes after keeping the safety margin`() {
        val mb = 1024L * 1024L
        assertTrue(StorageSpace.hasEnoughSpace(availableBytes = 100 * mb, neededBytes = 50 * mb))
        // 100 - 32 = 68 livres → 68 exatos ainda cabem
        assertTrue(StorageSpace.hasEnoughSpace(availableBytes = 100 * mb, neededBytes = 68 * mb))
        assertFalse(StorageSpace.hasEnoughSpace(availableBytes = 100 * mb, neededBytes = 69 * mb))
        // abaixo da margem de segurança → nada cabe
        assertFalse(StorageSpace.hasEnoughSpace(availableBytes = 20 * mb, neededBytes = 1))
        assertTrue(StorageSpace.hasEnoughSpace(availableBytes = 20 * mb, neededBytes = 1, safetyBytes = 8 * mb))
        // entradas inválidas → false, nunca lança
        assertFalse(StorageSpace.hasEnoughSpace(-1, 10))
        assertFalse(StorageSpace.hasEnoughSpace(100 * mb, -1))
        assertFalse(StorageSpace.hasEnoughSpace(0, 0))
        assertFalse(StorageSpace.hasEnoughSpace(StorageSpace.SAFETY_BYTES, 1))
        assertTrue(StorageSpace.hasEnoughSpace(40 * mb, 0))
    }

    @Test
    fun `photo estimate is at least the minimum and scales with resolution`() {
        // 512x512 = 262144 px → 131072 bytes < 512 KiB → mínimo
        assertEquals(StorageSpace.MIN_PHOTO_BYTES, StorageSpace.estimatedPhotoBytes(512, 512))
        assertEquals(StorageSpace.MIN_PHOTO_BYTES, StorageSpace.estimatedPhotoBytes(-10, 4000))
        // 4000x3000 = 12M px → 6.000.000 bytes
        assertEquals(6_000_000L, StorageSpace.estimatedPhotoBytes(4000, 3000))
        assertEquals(12_000_000L, StorageSpace.estimatedPhotosBytes(4000, 3000, 2))
        assertEquals(0L, StorageSpace.estimatedPhotosBytes(4000, 3000, 0))
        assertEquals(0L, StorageSpace.estimatedPhotosBytes(4000, 3000, -3))
    }

    @Test
    fun `video export estimate is 1_5x the source with a 32 MiB floor`() {
        val mb = 1024L * 1024L
        assertEquals(StorageSpace.MIN_VIDEO_EXPORT_BYTES, StorageSpace.estimatedVideoExportBytes(1 * mb))
        assertEquals(StorageSpace.MIN_VIDEO_EXPORT_BYTES, StorageSpace.estimatedVideoExportBytes(0))
        assertEquals(90L * mb, StorageSpace.estimatedVideoExportBytes(60 * mb))
        assertEquals(StorageSpace.MIN_VIDEO_EXPORT_BYTES, StorageSpace.estimatedVideoExportBytes(-5))
        // não estoura em valores gigantes
        assertTrue(StorageSpace.estimatedVideoExportBytes(Long.MAX_VALUE) > 0)
    }

    @Test
    fun `available bytes of a real folder is non negative`() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir")!!)
        assertTrue(StorageSpace.availableBytes(dir) >= 0L)
        assertTrue(StorageSpace.availableBytes(java.io.File("nao/existe/xyz")) >= 0L)
    }
}
