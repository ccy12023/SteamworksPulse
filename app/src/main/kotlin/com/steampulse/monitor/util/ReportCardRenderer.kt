package com.steampulse.monitor.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.steampulse.monitor.data.model.DailySalesRecord
import com.steampulse.monitor.data.model.MonitorState
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportCardRenderer {

    fun renderReportImageFile(
        context: Context,
        state: MonitorState,
        records: List<DailySalesRecord>,
        rangeLabel: String
    ): File {
        val telemetry = state.activeTelemetry()
        val cfg = state.config
        val gameName = cfg.gameName.ifBlank { "App ${cfg.appId}" }

        val bitmap = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#171A21"))

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B2838")
        }
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#243447")
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5ECF4")
            textSize = 54f
            typeface = Typeface.DEFAULT_BOLD
        }
        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#66C0F4")
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
        }
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A4D007")
            textSize = 52f
            typeface = Typeface.DEFAULT_BOLD
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8F98A0")
            textSize = 30f
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5ECF4")
            textSize = 48f
            typeface = Typeface.DEFAULT_BOLD
        }

        // Header card
        canvas.drawRoundRect(RectF(48f, 52f, 1032f, 250f), 28f, 28f, cardPaint)
        canvas.drawText("SteamPulse 开发者战报", 84f, 114f, bluePaint)
        canvas.drawText("$gameName ($rangeLabel)", 84f, 182f, titlePaint)
        val genDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        canvas.drawText("生成时间：$genDate", 84f, 224f, mutedPaint)

        val netUnits = records.sumOf { it.netUnits }
        val grossUnits = records.sumOf { it.grossUnits }
        val refunds = records.sumOf { it.returnedUnits }
        val netUsd = records.sumOf { it.netRevenueUsd }
        val estTakeUsd = netUsd * (1.0 - cfg.steamCutPercent / 100.0)
        val estTakeCny = estTakeUsd * cfg.usdToCnyRate

        val wl7Adds = telemetry.wishlistHistory.take(7).sumOf { it.adds }
        val wl7Buys = telemetry.wishlistHistory.take(7).sumOf { it.purchases }
        val reviewsTotal = telemetry.reviews?.totalReviews ?: 0
        val peakCcu = telemetry.ccu?.peakPlayers ?: 0

        // 2x2 KPI Grid
        drawKpiBox(canvas, highlightPaint, mutedPaint, greenPaint, 48f, 282f, 524f, 502f,
            "预估到手 (扣${cfg.steamCutPercent}%)",
            "¥${String.format(Locale.US, "%.0f", estTakeCny)}",
            "\$${String.format(Locale.US, "%.2f", estTakeUsd)}")

        drawKpiBox(canvas, highlightPaint, mutedPaint, valuePaint, 556f, 282f, 1032f, 502f,
            "区间净销量",
            "$netUnits 份",
            "总售 $grossUnits · 退 $refunds")

        drawKpiBox(canvas, highlightPaint, mutedPaint, valuePaint, 48f, 530f, 524f, 750f,
            "近 7 日愿望单",
            "+$wl7Adds",
            "购买转化 $wl7Buys")

        drawKpiBox(canvas, highlightPaint, mutedPaint, valuePaint, 556f, 530f, 1032f, 750f,
            "评测与峰值在线",
            "$reviewsTotal 条评测",
            "在线峰值 $peakCcu 人")

        // Bar chart card
        canvas.drawRoundRect(RectF(48f, 784f, 1032f, 1220f), 28f, 28f, cardPaint)
        val chartRecords = records.take(10).reversed()
        canvas.drawText("近 ${chartRecords.size} 日净销量趋势", 84f, 848f, bluePaint)

        if (chartRecords.isNotEmpty()) {
            val maxU = chartRecords.maxOf { maxOf(0, it.netUnits) }.coerceAtLeast(1)
            val chartLeft = 84f
            val chartBottom = 1150f
            val chartHeight = 250f
            val barWidth = (864f - (chartRecords.size - 1) * 16f) / chartRecords.size
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

            chartRecords.forEachIndexed { idx, rec ->
                val ratio = maxOf(0, rec.netUnits).toFloat() / maxU.toFloat()
                val h = (chartHeight * ratio).coerceAtLeast(8f)
                val left = chartLeft + idx * (barWidth + 16f)
                barPaint.color = if (idx == chartRecords.lastIndex) {
                    Color.parseColor("#A4D007")
                } else {
                    Color.parseColor("#66C0F4")
                }
                canvas.drawRoundRect(
                    RectF(left, chartBottom - h, left + barWidth, chartBottom),
                    10f,
                    10f,
                    barPaint
                )
            }
            canvas.drawText(
                "${chartRecords.first().date}  →  ${chartRecords.last().date}（单日峰值 $maxU 份）",
                84f,
                1194f,
                mutedPaint
            )
        } else {
            canvas.drawText("暂无历史日销量数据", 84f, 1000f, mutedPaint)
        }

        canvas.drawText("Powered by SteamPulse · Android 本地实时监控", 84f, 1296f, mutedPaint)

        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "steampulse_report_${cfg.appId}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bitmap.recycle()
        return file
    }

    fun launchImageShare(context: Context, file: File, gameName: String, rangeLabel: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "$gameName Steam 战报 ($rangeLabel)")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "分享战报长图").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareReportImage(
        context: Context,
        state: MonitorState,
        records: List<DailySalesRecord>,
        rangeLabel: String
    ) {
        val cfg = state.config
        val gameName = cfg.gameName.ifBlank { "App ${cfg.appId}" }
        val file = renderReportImageFile(context, state, records, rangeLabel)
        launchImageShare(context, file, gameName, rangeLabel)
    }

    private fun drawKpiBox(
        canvas: Canvas,
        bgPaint: Paint,
        labelPaint: Paint,
        valPaint: Paint,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        label: String,
        mainVal: String,
        subVal: String
    ) {
        canvas.drawRoundRect(RectF(left, top, right, bottom), 24f, 24f, bgPaint)
        canvas.drawText(label, left + 28f, top + 52f, labelPaint)
        canvas.drawText(mainVal, left + 28f, top + 124f, valPaint)
        canvas.drawText(subVal, left + 28f, top + 178f, labelPaint)
    }
}
