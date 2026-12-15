package com.asik.ai.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object FormatUtils {

    private val idSymbols = DecimalFormatSymbols(Locale("id", "ID")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }

    private val rupiahFormatter = DecimalFormat("#,##0", idSymbols)
    private val percentFormatter = DecimalFormat("0.0", idSymbols)

    fun formatRupiah(amount: Double): String {
        val rounded = amount.roundToLong()
        val prefix = if (rounded < 0) "-Rp " else "Rp "
        return prefix + rupiahFormatter.format(abs(rounded))
    }

    fun formatCompactRupiah(amount: Double): String {
        val absVal = abs(amount)
        val sign = if (amount < 0) "-" else ""
        return when {
            absVal >= 1_000_000_000.0 -> "${sign}Rp ${percentFormatter.format(absVal / 1_000_000_000.0)} M"
            absVal >= 1_000_000.0 -> "${sign}Rp ${percentFormatter.format(absVal / 1_000_000.0)} Jt"
            absVal >= 1_000.0 -> "${sign}Rp ${rupiahFormatter.format((absVal / 1_000.0).roundToLong())} Rb"
            else -> formatRupiah(amount)
        }
    }

    fun formatPercent(value: Double): String {
        return "${percentFormatter.format(value)}%"
    }

    fun formatTimestamp(epochMs: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID"))
        return sdf.format(Date(epochMs))
    }
}