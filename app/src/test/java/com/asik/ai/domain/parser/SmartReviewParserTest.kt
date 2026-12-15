package com.asik.ai.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartReviewParserTest {

    @Test
    fun parseRawPastedText_stripsGoogleMapsUiNoiseAndKeepsReviews() {
        val messyDump = """
            Rizky Pratama
            Local Guide · 42 ulasan · 15 foto
            2 bulan lalu
            Kopinya enak dan tempatnya nyaman banget buat kerja.
            Makan di tempat
            Rp 25.000-50.000
            Suka
            Bagikan
            Tanggapan dari pemilik
            2 bulan lalu
            Terima kasih kak sudah berkunjung!

            Nadia Putri
            5 ulasan
            3 minggu lalu
            Barista ramah tapi antrean kasir agak lama saat malam minggu.
            Suka
            Bagikan
        """.trimIndent()

        val parsed = SmartReviewParser.parseRawPastedText(messyDump)

        assertEquals(2, parsed.size)
        assertEquals("Rizky Pratama", parsed[0].author)
        assertTrue(parsed[0].text.contains("Kopinya enak"))
        assertEquals("Nadia Putri", parsed[1].author)
        assertTrue(parsed[1].text.contains("antrean kasir"))
    }

    @Test
    fun parseReviewsCsvText_parsesAuthorsRatingsAndComments() {
        val csv = """
            nama,rating,ulasan
            Andi,5,"Kopi susu aren enak, wangi, dan pelayanan cepat"
            Budi,2,"Tempat agak panas dan pengiriman lambat"
        """.trimIndent()

        val parsed = SmartReviewParser.parseReviewsCsvText(csv)

        assertEquals(2, parsed.size)
        assertEquals("Andi", parsed[0].author)
        assertEquals(5.0, parsed[0].starRating!!, 0.01)
        assertEquals("Budi", parsed[1].author)
        assertEquals(2.0, parsed[1].starRating!!, 0.01)
    }
}