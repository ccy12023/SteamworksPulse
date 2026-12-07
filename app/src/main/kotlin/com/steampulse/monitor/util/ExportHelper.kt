package com.steampulse.monitor.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.WishlistDayRecord
import java.io.File
import java.util.Locale

object ExportHelper {

    fun buildSalesCsv(
        gameName: String,
        records: List<DailySalesRecord>,
        usdToCnyRate: Double,
        steamCutPercent: Int
    ): String {
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("游戏,日期,总销量(份),退款(份),净销量(份),毛收入(USD),Steam净收入(USD),扣${steamCutPercent}%预估到手(USD),预估到手(CNY),主要地区")
        for (r in records) {
            val estUsd = r.netRevenueUsd * (1.0 - steamCutPercent / 100.0)
            val estCny = estUsd * usdToCnyRate
            val countries = r.topCountries.entries.joinToString(" ") { "${it.key}:${it.value}" }
            sb.append(csvEscape(gameName)).append(',')
            sb.append(csvEscape(r.date)).append(',')
            sb.append(r.grossUnits).append(',')
            sb.append(r.returnedUnits).append(',')
            sb.append(r.netUnits).append(',')
            sb.append(String.format(Locale.US, "%.2f", r.grossRevenueUsd)).append(',')
            sb.append(String.format(Locale.US, "%.2f", r.netRevenueUsd)).append(',')
            sb.append(String.format(Locale.US, "%.2f", estUsd)).append(',')
            sb.append(String.format(Locale.US, "%.2f", estCny)).append(',')
            sb.appendLine(csvEscape(countries))
        }
        return sb.toString()
    }

    fun buildWishlistCsv(
        gameName: String,
        records: List<WishlistDayRecord>
    ): String {
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("游戏,日期,新增愿望单,删除,净增,购买转化,礼物,Windows,macOS,Linux,主要地区")
        for (r in records) {
            val net = r.adds - r.deletes
            val countries = r.topCountries.entries.joinToString(" ") { "${it.key}:${it.value}" }
            sb.append(csvEscape(gameName)).append(',')
            sb.append(csvEscape(r.date)).append(',')
            sb.append(r.adds).append(',')
            sb.append(r.deletes).append(',')
            sb.append(net).append(',')
            sb.append(r.purchases).append(',')
            sb.append(r.gifts).append(',')
            sb.append(r.addsWindows).append(',')
            sb.append(r.addsMac).append(',')
            sb.append(r.addsLinux).append(',')
            sb.appendLine(csvEscape(countries))
        }
        return sb.toString()
    }

    fun writeCsvFile(context: Context, fileName: String, content: String): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    fun launchCsvShare(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "导出 CSV 报表").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareCsv(context: Context, fileName: String, content: String) {
        launchCsvShare(context, writeCsvFile(context, fileName, content))
    }

    private fun csvEscape(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
