package com.keiichi.medguidelines.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.keiichi.medguidelines.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * MedGemma 2 のモデル（約 4.7 GB）を、希望した人だけがアプリ内からダウンロードする。
 *
 * - 置き場所は Hugging Face の公開リポジトリ（元のファイルを変えずに再配布したもの）。
 * - 途中で切れても、次は続きから受け取る（HTTP Range）。
 * - 受け取ったら SHA-256 を確かめてから files/models/ に置く。壊れていたら消す。
 * - 画面を離れても続くように WorkManager の前景作業で動かす。
 */
object MedGemmaModelDownload {
    const val FILE_NAME = "medgemma-2-e4b-it.litertlm"
    const val URL_STRING =
        "https://huggingface.co/tamaikeiichi/medgemma-2-e4b-it-litert-lm/resolve/main/$FILE_NAME"
    const val SIZE_BYTES = 4_692_606_976L
    const val SHA256 = "559f7104cf562b26d201019879ab3f122b5566817915bdb3b86099c3e6f4d793"
    const val TERMS_URL = "https://developers.google.com/health-ai-developer-foundations/terms"
    const val PROHIBITED_USE_URL =
        "https://developers.google.com/health-ai-developer-foundations/prohibited-use-policy"

    /** 受け取りと確認のあいだ、作業用に余分に必要な空き */
    private const val SPACE_MARGIN_BYTES = 300L * 1024 * 1024
    private const val WORK_NAME = "medgemma-model-download"

    internal fun targetDir(context: Context) = File(context.filesDir, "models")
    internal fun partFile(context: Context) = File(targetDir(context), "$FILE_NAME.part")
    internal fun targetFile(context: Context) = File(targetDir(context), FILE_NAME)

    fun isInstalled(context: Context): Boolean = MedGemmaLabReader.findModel(context) != null

    /** 続きから受け取るときの、すでに受け取った量 */
    fun downloadedBytes(context: Context): Long = partFile(context).length()

    /** 足りない空き容量（足りていれば 0） */
    fun missingSpaceBytes(context: Context): Long {
        val dir = targetDir(context).apply { mkdirs() }
        val needed = SIZE_BYTES - downloadedBytes(context) + SPACE_MARGIN_BYTES
        return (needed - dir.usableSpace).coerceAtLeast(0)
    }

    fun start(context: Context) {
        val request = OneTimeWorkRequestBuilder<MedGemmaDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** 中止する。受け取った分は残すので、次は続きから始まる。 */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    /** モデルと途中のファイルを消す */
    suspend fun delete(context: Context) = withContext(Dispatchers.IO) {
        cancel(context)
        MedGemmaLabReader.release()
        partFile(context).delete()
        MedGemmaLabReader.modelDirs(context).forEach { dir ->
            dir.listFiles { f -> f.extension == "litertlm" }?.forEach { it.delete() }
        }
    }

    fun state(context: Context): Flow<DownloadState> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NAME).map { infos ->
            val info = infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull()
            when {
                isInstalled(context) -> DownloadState.Installed
                info == null -> DownloadState.NotInstalled(downloadedBytes(context))
                info.state == WorkInfo.State.RUNNING -> {
                    val p = info.progress
                    if (p.getBoolean(KEY_VERIFYING, false)) DownloadState.Verifying
                    else DownloadState.Downloading(p.getLong(KEY_BYTES, downloadedBytes(context)))
                }
                info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED ->
                    DownloadState.Waiting(downloadedBytes(context))
                info.state == WorkInfo.State.FAILED ->
                    DownloadState.Failed(
                        info.outputData.getString(KEY_ERROR) ?: "", downloadedBytes(context)
                    )
                else -> DownloadState.NotInstalled(downloadedBytes(context))
            }
        }

    internal const val KEY_BYTES = "bytes"
    internal const val KEY_VERIFYING = "verifying"
    internal const val KEY_ERROR = "error"
}

sealed interface DownloadState {
    data object Installed : DownloadState
    /** [partialBytes] > 0 なら途中まで受け取ってある */
    data class NotInstalled(val partialBytes: Long) : DownloadState
    /** 通信を待っている */
    data class Waiting(val partialBytes: Long) : DownloadState
    data class Downloading(val bytes: Long) : DownloadState
    data object Verifying : DownloadState
    data class Failed(val reason: String, val partialBytes: Long) : DownloadState
}

class MedGemmaDownloadWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val part = MedGemmaModelDownload.partFile(context)
        val target = MedGemmaModelDownload.targetFile(context)
        try {
            runCatching { setForeground(foregroundInfo(part.length())) }
            if (MedGemmaModelDownload.missingSpaceBytes(context) > 0) {
                return@withContext failure(REASON_SPACE)
            }
            download(part)
            setProgress(workDataOf(MedGemmaModelDownload.KEY_VERIFYING to true))
            runCatching { setForeground(foregroundInfo(null)) }
            if (part.length() != MedGemmaModelDownload.SIZE_BYTES || sha256(part) != MedGemmaModelDownload.SHA256) {
                // 壊れている。続きから受け取っても直らないので消す
                part.delete()
                return@withContext failure(REASON_CORRUPT)
            }
            if (!part.renameTo(target)) return@withContext failure(REASON_IO)
            Result.success()
        } catch (e: IOException) {
            // 通信が切れたなど。受け取った分は残し、通信が戻ったらやり直す
            if (runAttemptCount < MAX_RETRIES) Result.retry() else failure(REASON_NETWORK)
        }
    }

    private suspend fun download(part: File) {
        part.parentFile?.mkdirs()
        var offset = part.length()
        if (offset >= MedGemmaModelDownload.SIZE_BYTES) return
        val connection = (URL(MedGemmaModelDownload.URL_STRING).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            when (connection.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> Unit
                HttpURLConnection.HTTP_OK -> offset = 0 // 続きからに対応していないので最初から
                416 -> return // すでに全部ある
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                FileOutputStream(part, offset > 0).use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var received = offset
                    var lastReport = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        received += n
                        if (received - lastReport >= REPORT_EVERY_BYTES) {
                            lastReport = received
                            setProgress(workDataOf(MedGemmaModelDownload.KEY_BYTES to received))
                            runCatching { setForeground(foregroundInfo(received)) }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (part.length() < MedGemmaModelDownload.SIZE_BYTES) throw IOException("incomplete")
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun failure(reason: String) =
        Result.failure(workDataOf(MedGemmaModelDownload.KEY_ERROR to reason))

    /** 通知に進み具合を出す（[bytes] が null なら確認中） */
    private fun foregroundInfo(bytes: Long?): ForegroundInfo {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.medGemmaDownloadChannel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
        val total = MedGemmaModelDownload.SIZE_BYTES
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.medGemmaDownloadNotificationTitle))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (bytes == null) {
            builder.setContentText(context.getString(R.string.medGemmaDownloadVerifying)).setProgress(0, 0, true)
        } else {
            builder.setProgress(1000, (bytes * 1000 / total).toInt(), false)
                .setContentText(formatGigabytes(bytes) + " / " + formatGigabytes(total))
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, builder.build())
        }
    }

    companion object {
        const val REASON_SPACE = "space"
        const val REASON_CORRUPT = "corrupt"
        const val REASON_NETWORK = "network"
        const val REASON_IO = "io"
        private const val MAX_RETRIES = 5
        private const val REPORT_EVERY_BYTES = 8L * 1024 * 1024
        private const val CHANNEL_ID = "medgemma_download"
        private const val NOTIFICATION_ID = 4701
    }
}

/** 例: 1.2 GB */
fun formatGigabytes(bytes: Long): String =
    String.format(java.util.Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
