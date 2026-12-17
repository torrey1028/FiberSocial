package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals

class PickedImageTypeTest {

    private val uuid = "123E4567-E89B-12D3-A456-426614174000"

    @Test
    fun fileNameDropsTheWholeUuidPrefix() {
        assertEquals("IMG_0001.HEIC", pickedImageFileName("/tmp/dir/$uuid-IMG_0001.HEIC"))
    }

    @Test
    fun fileNameKeepsHyphensOfTheOriginalName() {
        assertEquals("my-yarn-photo.png", pickedImageFileName("/tmp/$uuid-my-yarn-photo.png"))
    }

    @Test
    fun webFormatsUploadVerbatimWithTheirType() {
        assertEquals(PickedImageType.Verbatim("image/jpeg"), pickedImageType("a.jpg"))
        assertEquals(PickedImageType.Verbatim("image/jpeg"), pickedImageType("a.jpeg"))
        assertEquals(PickedImageType.Verbatim("image/png"), pickedImageType("a.png"))
        assertEquals(PickedImageType.Verbatim("image/gif"), pickedImageType("a.gif"))
    }

    @Test
    fun extensionMatchIgnoresCase() {
        assertEquals(PickedImageType.Verbatim("image/jpeg"), pickedImageType("A.JPG"))
        assertEquals(PickedImageType.Verbatim("image/png"), pickedImageType("A.Png"))
    }

    @Test
    fun heicAndUnknownTypesTranscodeToJpeg() {
        assertEquals(PickedImageType.TranscodeToJpeg, pickedImageType("a.heic"))
        assertEquals(PickedImageType.TranscodeToJpeg, pickedImageType("a.webp"))
        assertEquals(PickedImageType.TranscodeToJpeg, pickedImageType("noextension"))
        assertEquals(PickedImageType.TranscodeToJpeg, pickedImageType(""))
    }

    @Test
    fun transcodedNameSwapsTheExtensionForJpg() {
        assertEquals("IMG_0001.jpg", transcodedJpegName("IMG_0001.HEIC"))
        assertEquals("a.b.jpg", transcodedJpegName("a.b.heic"))
    }

    @Test
    fun transcodedNameFallsBackToImageWhenTheBaseNameIsEmpty() {
        assertEquals("image.jpg", transcodedJpegName(".heic"))
        assertEquals("image.jpg", transcodedJpegName(""))
    }
}
