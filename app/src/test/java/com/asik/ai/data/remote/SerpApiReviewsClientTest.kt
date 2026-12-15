package com.asik.ai.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SerpApiReviewsClientTest {

    @Test
    fun parsePlaceSearchJson_extractsDataIdAndMetadata() {
        val json = """
            {
              "place_results": {
                "title": "Welasih Kopi",
                "data_id": "0x2dd7fb0012345678:0x9abcdef012345678",
                "address": "Surabaya, Jawa Timur",
                "rating": 4.8,
                "reviews": 89,
                "gps_coordinates": { "latitude": -7.2575, "longitude": 112.7521 }
              }
            }
        """.trimIndent()

        val meta = SerpApiReviewsClient.parsePlaceSearchJson(json)

        assertEquals("Welasih Kopi", meta.place.name)
        assertEquals("0x2dd7fb0012345678:0x9abcdef012345678", meta.dataId)
        assertEquals(4.8, meta.actualRating!!, 0.01)
        assertEquals(89, meta.totalReviewsCount)
    }

    @Test
    fun parseReviewsPageJson_extractsReviewsAndPaginationToken() {
        val json = """
            {
              "reviews": [
                {
                  "user": { "name": "Dina Sari" },
                  "rating": 5,
                  "snippet": "Kopi enak, suasana tenang, harga terjangkau."
                },
                {
                  "user": { "name": "Agus" },
                  "rating": 4,
                  "snippet": "Pelayanan ramah dan bersih."
                }
              ],
              "serpapi_pagination": {
                "next_page_token": "NEXT_TOKEN_ABC123"
              }
            }
        """.trimIndent()

        val page = SerpApiReviewsClient.parseReviewsPageJson(json)

        assertEquals(2, page.reviews.size)
        assertEquals("Dina Sari", page.reviews[0].author)
        assertEquals(5.0, page.reviews[0].starRating!!, 0.01)
        assertNotNull(page.nextPageToken)
        assertEquals("NEXT_TOKEN_ABC123", page.nextPageToken)
    }
}