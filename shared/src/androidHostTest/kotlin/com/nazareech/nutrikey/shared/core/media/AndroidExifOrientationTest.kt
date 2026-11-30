package com.nazareech.nutrikey.shared.core.media

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidExifOrientationTest {

    @Test
    fun normalUndefinedAndUnknownOrientationsResolveToIdentity() {
        val identityCases = listOf(
            ExifInterface.ORIENTATION_UNDEFINED,
            ExifInterface.ORIENTATION_NORMAL,
            -1,
            99,
        )

        for (orientation in identityCases) {
            val transform = AndroidExifOrientation.resolveTransform(orientation)
            assertEquals(ExifOrientationTransform.IDENTITY, transform)
            assertTrue(transform.isIdentity)
            assertFalse(transform.swapsDimensions)
            assertEquals(0f, transform.rotationDegrees, 0.0001f)
            assertFalse(transform.flipHorizontal)
            assertFalse(transform.flipVertical)
        }
    }

    @Test
    fun pureRotationsMapToExactClockwiseDegreesAndDimensionSwaps() {
        val rot90 = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(90f, rot90.rotationDegrees, 0.0001f)
        assertFalse(rot90.flipHorizontal)
        assertFalse(rot90.flipVertical)
        assertFalse(rot90.isIdentity)
        assertTrue(rot90.swapsDimensions)

        val rot180 = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(180f, rot180.rotationDegrees, 0.0001f)
        assertFalse(rot180.flipHorizontal)
        assertFalse(rot180.flipVertical)
        assertFalse(rot180.isIdentity)
        assertFalse(rot180.swapsDimensions)

        val rot270 = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(270f, rot270.rotationDegrees, 0.0001f)
        assertFalse(rot270.flipHorizontal)
        assertFalse(rot270.flipVertical)
        assertFalse(rot270.isIdentity)
        assertTrue(rot270.swapsDimensions)
    }

    @Test
    fun flipsAndDiagonalReflectionsMapToExactRotationAndMirrorFlags() {
        val flipH = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertEquals(0f, flipH.rotationDegrees, 0.0001f)
        assertTrue(flipH.flipHorizontal)
        assertFalse(flipH.flipVertical)
        assertFalse(flipH.swapsDimensions)

        val flipV = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_FLIP_VERTICAL)
        assertEquals(0f, flipV.rotationDegrees, 0.0001f)
        assertFalse(flipV.flipHorizontal)
        assertTrue(flipV.flipVertical)
        assertFalse(flipV.swapsDimensions)

        // EXIF TRANSPOSE (5): (x, y) -> (y, x) = postRotate(90) then postScale(-1, 1)
        val transpose = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_TRANSPOSE)
        assertEquals(90f, transpose.rotationDegrees, 0.0001f)
        assertTrue(transpose.flipHorizontal)
        assertFalse(transpose.flipVertical)
        assertTrue(transpose.swapsDimensions)
        assertEquals(Pair(3, 1), applyPointTransform(1, 3, transpose))

        // EXIF TRANSVERSE (7): (x, y) -> (-y, -x) = postRotate(270) then postScale(-1, 1)
        val transverse = AndroidExifOrientation.resolveTransform(ExifInterface.ORIENTATION_TRANSVERSE)
        assertEquals(270f, transverse.rotationDegrees, 0.0001f)
        assertTrue(transverse.flipHorizontal)
        assertFalse(transverse.flipVertical)
        assertTrue(transverse.swapsDimensions)
        assertEquals(Pair(-3, -1), applyPointTransform(1, 3, transverse))
    }

    @Test
    fun emptyOrNonExifBytesSafelyDefaultToNormalOrientation() {
        assertEquals(ExifInterface.ORIENTATION_NORMAL, AndroidExifOrientation.readOrientation(ByteArray(0)))
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            AndroidExifOrientation.readOrientation(byteArrayOf(1, 2, 3, 4)),
        )
        val empty = ByteArray(0)
        assertTrue(AndroidExifOrientation.normalizeBytesOrientation(empty).isEmpty())
    }

    @Test
    fun readsExifOrientationTagDirectlyFromJpegBytes() {
        val orientations = listOf(
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_FLIP_VERTICAL,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        )

        for (expected in orientations) {
            val jpegWithExif = buildMinimalJpegWithExifOrientation(expected)
            assertEquals(
                "Failed to parse EXIF orientation $expected from JPEG byte stream",
                expected,
                AndroidExifOrientation.readOrientation(jpegWithExif),
            )
        }
    }

    /**
     * Builds a valid minimal JPEG byte array containing an APP1 EXIF big-endian TIFF header
     * with a single IFD0 entry for `TAG_ORIENTATION` (0x0112) set to [orientation].
     */
    private fun buildMinimalJpegWithExifOrientation(orientation: Int): ByteArray {
        val tiffPayload = byteArrayOf(
            // "Exif\0\0"
            0x45, 0x78, 0x69, 0x66, 0x00, 0x00,
            // TIFF header: Big-endian ("MM"), magic 0x002A, offset to IFD0 = 8
            0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
            // IFD0 entry count = 1
            0x00, 0x01,
            // Entry: Tag 0x0112 (Orientation), Type 3 (SHORT), Count 1, Value (2 bytes BE + 2 bytes pad)
            0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, orientation.toByte(), 0x00, 0x00,
            // Next IFD offset = 0
            0x00, 0x00, 0x00, 0x00,
        )
        val app1Length = tiffPayload.size + 2
        return byteArrayOf(
            // SOI
            0xFF.toByte(), 0xD8.toByte(),
            // APP1 marker + length
            0xFF.toByte(), 0xE1.toByte(),
            ((app1Length ushr 8) and 0xFF).toByte(),
            (app1Length and 0xFF).toByte(),
        ) + tiffPayload + byteArrayOf(
            // EOI
            0xFF.toByte(), 0xD9.toByte(),
        )
    }

    /**
     * Pure geometric simulation of Android [android.graphics.Matrix] (y-down screen coordinates):
     * clockwise rotation by 90° maps (x, y) -> (-y, x), followed by horizontal/vertical scale.
     */
    private fun applyPointTransform(x: Int, y: Int, transform: ExifOrientationTransform): Pair<Int, Int> {
        var (rx, ry) = when (transform.rotationDegrees) {
            90f -> Pair(-y, x)
            180f -> Pair(-x, -y)
            270f -> Pair(y, -x)
            else -> Pair(x, y)
        }
        if (transform.flipHorizontal) rx = -rx
        if (transform.flipVertical) ry = -ry
        return Pair(rx, ry)
    }
}
