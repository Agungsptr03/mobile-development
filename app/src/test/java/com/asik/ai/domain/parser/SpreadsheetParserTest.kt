package com.asik.ai.domain.parser

import com.asik.ai.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadsheetParserTest {

    @Test
    fun parseCsvText_parsesStandardIndonesianCsvCorrectly() {
        val csv = """
            tanggal,kategori,tipe,nominal,deskripsi,ulasan
            2026-10-01,Penjualan Kopi,Pemasukan,"Rp 2.500.000",Penjualan harian,Kopi enak dan cepat
            2026-10-02,Bahan Baku,Pengeluaran,1200000,Beli biji kopi,
        """.trimIndent()

        val result = SpreadsheetParser.parseCsvText(csv)

        assertEquals(2, result.transactions.size)
        assertEquals(TransactionType.INCOME, result.transactions[0].type)
        assertEquals(2_500_000.0, result.transactions[0].amount, 0.01)
        assertEquals("Kopi enak dan cepat", result.transactions[0].customerFeedback)
        assertEquals(TransactionType.EXPENSE, result.transactions[1].type)
        assertEquals(1_200_000.0, result.transactions[1].amount, 0.01)
    }

    @Test
    fun parseCsvText_supportsSemicolonDelimiterAndDualColumns() {
        val csv = """
            tanggal;kategori;pemasukan;pengeluaran;keterangan
            2026-10-01;Omzet Harian;3500000;0;Penjualan gerai
            2026-10-02;Sewa Kios;0;1500000;Sewa bulanan
        """.trimIndent()

        val result = SpreadsheetParser.parseCsvText(csv)

        assertEquals(2, result.transactions.size)
        assertEquals(TransactionType.INCOME, result.transactions[0].type)
        assertEquals(3_500_000.0, result.transactions[0].amount, 0.01)
        assertEquals(TransactionType.EXPENSE, result.transactions[1].type)
        assertEquals(1_500_000.0, result.transactions[1].amount, 0.01)
    }

    @Test
    fun parseCsvText_sanitizesFormulaInjectionPrefixes() {
        val csv = """
            tanggal,kategori,tipe,nominal,deskripsi,ulasan
            2026-10-01,=CMD(),Pemasukan,500000,+SUM(A1:A2),@malicious note
        """.trimIndent()

        val result = SpreadsheetParser.parseCsvText(csv)
        val tx = result.transactions.first()

        assertFalse(tx.category.startsWith("="))
        assertFalse(tx.description.startsWith("+"))
        assertFalse(tx.customerFeedback.startsWith("@"))
    }

    @Test
    fun parseNumber_handlesIndonesianAndUsFormats() {
        assertEquals(1_500_000.5, SpreadsheetParser.parseNumber("Rp 1.500.000,50")!!, 0.01)
        assertEquals(1_500_000.5, SpreadsheetParser.parseNumber("1,500,000.50")!!, 0.01)
        assertEquals(-250_000.0, SpreadsheetParser.parseNumber("(250.000)")!!, 0.01)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseCsvText_throwsWhenNominalColumnMissing() {
        val csv = """
            tanggal,kategori,deskripsi
            2026-10-01,Penjualan,Tanpa angka
        """.trimIndent()

        SpreadsheetParser.parseCsvText(csv)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseCsvText_throwsWhenEmpty() {
        SpreadsheetParser.parseCsvText("   ")
    }

    @Test
    fun parseCsvText_recordsWarningWhenRowsSkipped() {
        val csv = """
            tanggal,kategori,tipe,nominal
            2026-10-01,Penjualan,Pemasukan,1000000
            2026-10-02,ErrorRow,Pengeluaran,bukan_angka
        """.trimIndent()

        val result = SpreadsheetParser.parseCsvText(csv)

        assertEquals(1, result.transactions.size)
        assertTrue(result.warnings.isNotEmpty())
    }
}