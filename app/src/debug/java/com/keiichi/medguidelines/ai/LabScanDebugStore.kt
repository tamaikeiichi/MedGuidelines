package com.keiichi.medguidelines.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.keiichi.medguidelines.data.Box
import com.keiichi.medguidelines.data.LabItemSpec
import com.keiichi.medguidelines.data.OcrRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * デバッグ版だけ: 撮影した写真と読み取りの結果を、1 回の撮影につき 1 フォルダに残す。
 *
 * 患者の情報が写っていることがあるので、ほかのアプリから見えず、バックアップもされない
 * no_backup/lab_debug に置く。PC へは tools/pull-lab-debug.sh で取り出す。
 * 保存に失敗しても、読み取りはそのまま続ける。
 */
object LabScanDebugStore {
    private const val TAG = "LabScanDebugStore"

    /** 写真を写しておく。読み取りの前に呼ぶので、読み取りの途中で落ちても写真は残る */
    suspend fun begin(context: Context, photo: Uri, specs: List<LabItemSpec>): Session? =
        withContext(Dispatchers.IO) {
            runCatching {
                val name = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
                val dir = File(context.noBackupFilesDir, "lab_debug/$name")
                check(dir.mkdirs()) { "mkdirs failed: $dir" }
                context.contentResolver.openInputStream(photo)!!.use { input ->
                    File(dir, "photo.jpg").outputStream().use { input.copyTo(it) }
                }
                Session(dir, specs.map { it.key })
            }.onFailure { Log.w(TAG, "could not save photo", it) }.getOrNull()
        }

    class Session internal constructor(private val dir: File, private val specKeys: List<String>) {

        /** [stage] は "rules"（OCR とルール）か "medgemma"（確認のあと） */
        suspend fun result(stage: String, result: LabScanResult) = save {
            result.strip?.let { strip ->
                val file = File(dir, "strip.png")
                if (!file.exists()) file.outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val found = JSONObject()
            result.found.forEach { (key, v) ->
                found.put(
                    key, JSONObject()
                        .put("value", v.value)
                        .put("printed", v.printed)
                        .put("unit", v.unit ?: JSONObject.NULL)
                        .put("upperLimit", v.upperLimit ?: JSONObject.NULL)
                        .put("label", v.label)
                        .put("uncertain", v.uncertain)
                )
            }
            val checks = JSONObject()
            result.checks.forEach { (key, c) ->
                checks.put(
                    key, when (c) {
                        Check.Confirmed -> "confirmed"
                        Check.NotFound -> "not found"
                        is Check.Different -> "different: ${c.medGemmaValue}"
                        is Check.Replaced -> "replaced: ${c.ocrValue}"
                    }
                )
            }
            val json = JSONObject()
                .put("items", JSONArray(specKeys))
                .put("missing", JSONArray(specKeys.filter { it !in result.found }))
                .put("found", found)
                .put("venous", result.venous)
                .put("handwriting", JSONObject(result.handwritingReadings.mapValues { JSONArray(it.value) }))
                .put("medGemmaAvailable", result.medGemmaAvailable)
                .put("checks", checks)
                .put("fromMedGemma", JSONArray(result.fromMedGemma.toList()))
                .put("stripRows", JSONArray(result.stripRows.map { it.text }))
            File(dir, "$stage.json").writeText(json.toString(2))

            // OCR の生の結果。語の位置もあるので、写真が無くても行のまとめ方や抽出を試し直せる
            if (stage == "rules") {
                val ocr = JSONObject()
                result.ocrReadings.forEach { (name, rows) -> ocr.put(name, JSONArray(rows.map(::rowJson))) }
                File(dir, "ocr.json").writeText(ocr.toString(1))
                File(dir, "ocr.txt").writeText(
                    result.ocrReadings.entries.joinToString("\n\n") { (name, rows) ->
                        "== $name ==\n" + rows.joinToString("\n") { it.text }
                    }
                )
            }
        }

        suspend fun error(stage: String, e: Exception) = save {
            File(dir, "error_$stage.txt").writeText(e.stackTraceToString())
        }

        private suspend fun save(block: () -> Unit) {
            withContext(Dispatchers.IO) {
                runCatching(block).onFailure { Log.w(TAG, "could not save to $dir", it) }
            }
        }
    }

    private fun rowJson(row: OcrRow) = JSONObject()
        .put("text", row.text)
        .put("words", JSONArray(row.words.map { JSONObject().put("text", it.text).put("box", boxJson(it.box)) }))

    private fun boxJson(b: Box) = JSONArray(listOf(b.left, b.top, b.right, b.bottom).map { it.toDouble() })
}
