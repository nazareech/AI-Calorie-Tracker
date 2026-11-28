package com.nazareech.nutrikey.shared.core.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImageResizeAndPathValidatorTest {

    @Test
    fun downscalesLandscapeAndPortraitPreservingAspectRatio() {
        val landscape = ImageResizeCalculator.calculateTargetDimensions(
            originalWidth = 4032,
            originalHeight = 3024,
            maxLongSidePx = 1024,
        )
        assertEquals(ImageDimensions(width = 1024, height = 768), landscape)

        val portrait = ImageResizeCalculator.calculateTargetDimensions(
            originalWidth = 3024,
            originalHeight = 4032,
            maxLongSidePx = 1024,
        )
        assertEquals(ImageDimensions(width = 768, height = 1024), portrait)

        val square = ImageResizeCalculator.calculateTargetDimensions(
            originalWidth = 2048,
            originalHeight = 2048,
            maxLongSidePx = 1024,
        )
        assertEquals(ImageDimensions(width = 1024, height = 1024), square)
    }

    @Test
    fun neverUpscalesImagesWithinMaxLongSide() {
        assertEquals(
            ImageDimensions(width = 640, height = 480),
            ImageResizeCalculator.calculateTargetDimensions(640, 480, 1024),
        )
        assertEquals(
            ImageDimensions(width = 1024, height = 768),
            ImageResizeCalculator.calculateTargetDimensions(1024, 768, 1024),
        )
        assertEquals(
            ImageDimensions(width = 800, height = 1024),
            ImageResizeCalculator.calculateTargetDimensions(800, 1024, 1024),
        )
    }

    @Test
    fun clampsExtremeAspectRatioShortSideToAtLeastOnePixel() {
        val wideStrip = ImageResizeCalculator.calculateTargetDimensions(10_000, 3, 1024)
        assertEquals(ImageDimensions(width = 1024, height = 1), wideStrip)

        val tallStrip = ImageResizeCalculator.calculateTargetDimensions(3, 10_000, 1024)
        assertEquals(ImageDimensions(width = 1, height = 1024), tallStrip)
    }

    @Test
    fun calculatesPowerOfTwoInSampleSize() {
        assertEquals(1, ImageResizeCalculator.calculateInSampleSize(1024, 768, 1024))
        assertEquals(1, ImageResizeCalculator.calculateInSampleSize(1999, 1000, 1024))
        assertEquals(2, ImageResizeCalculator.calculateInSampleSize(2048, 1536, 1024))
        assertEquals(2, ImageResizeCalculator.calculateInSampleSize(4032, 3024, 1024))
        assertEquals(4, ImageResizeCalculator.calculateInSampleSize(4096, 3072, 1024))
        assertEquals(8, ImageResizeCalculator.calculateInSampleSize(8192, 4096, 1024))
    }

    @Test
    fun rejectsNonPositiveDimensions() {
        assertFailsWith<IllegalArgumentException> {
            ImageResizeCalculator.calculateTargetDimensions(0, 100, 1024)
        }
        assertFailsWith<IllegalArgumentException> {
            ImageResizeCalculator.calculateTargetDimensions(100, -10, 1024)
        }
        assertFailsWith<IllegalArgumentException> {
            ImageResizeCalculator.calculateTargetDimensions(100, 100, 0)
        }
        assertFailsWith<IllegalArgumentException> {
            ImageResizeCalculator.calculateInSampleSize(-1, 500, 1024)
        }
    }

    @Test
    fun pathValidatorAcceptsValidRelativeMealPathsAndBlocksTraversal() {
        val built = MealPhotoPathValidator.buildRelativePath("550e8400-e29b-41d4-a716-446655440000")
        assertEquals("meals/550e8400-e29b-41d4-a716-446655440000.jpg", built)
        assertTrue(MealPhotoPathValidator.isValidRelativePath("meals/photo_01-abc.jpg"))

        val unsafePaths = listOf(
            "",
            "   ",
            "../secret.jpg",
            "meals/../nutrikey.db",
            "meals/../../etc/passwd.jpg",
            "/meals/photo.jpg",
            "meals/sub/photo.jpg",
            "meals\\photo.jpg",
            "meals/photo.png",
            "meals/photo.jpeg",
            "meals/.jpg",
            "other/photo.jpg",
        )
        unsafePaths.forEach { unsafe ->
            assertFalse(
                MealPhotoPathValidator.isValidRelativePath(unsafe),
                "Expected path to be rejected: '$unsafe'",
            )
            assertFailsWith<IllegalArgumentException> {
                MealPhotoPathValidator.requireValidRelativePath(unsafe)
            }
        }
    }
}
