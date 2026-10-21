package com.presenterpal.app.pairing

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

class PhonePreviewDecodeTest {
    @Test
    fun `iOS decodes lossy and lossless preview bytes before acknowledging them`() {
        for (image in listOf("UklGRkIAAABXRUJQVlA4IDYAAABQAgCdASoIAAUAAAAAJaACdLoB+AH6AfwAB5AA/v7I9P/+EArt43+f/CAf/5Yfj+pPP/lYgAA=",
            "UklGRh4AAABXRUJQVlA4TBEAAAAvBwABAAdQsnoUuf+BiOh/AAA=")) {
            assertEquals(8 to 5, decodePreviewSize(Base64.decode(image)))
        }
    }
}
