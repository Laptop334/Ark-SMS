package com.ironveil.arksms

import com.ironveil.arksms.ui.Credits
import kotlin.test.Test
import kotlin.test.assertTrue

class CreditsTest {
    @Test
    fun licenceTextsAreComplete() {
        assertTrue(Credits.mitText.contains("Copyright (c) 2015-present Ionic"))
        assertTrue(Credits.mitText.contains("shall be included in all copies or substantial portions"))
        assertTrue(Credits.apacheText.contains("Apache License"))
        assertTrue(Credits.apacheText.contains("END OF TERMS AND CONDITIONS"))
    }

    @Test
    fun everyCreditNamesALicenceWithItsText() {
        assertTrue(Credits.all.isNotEmpty())
        assertTrue(Credits.all.all { it.license == Credits.MIT || it.license == Credits.APACHE })
    }
}
