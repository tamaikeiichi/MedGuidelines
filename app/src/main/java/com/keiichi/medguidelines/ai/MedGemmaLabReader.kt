package com.keiichi.medguidelines.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * MedGemma 2 E4B (LiteRT-LM) を端末内で動かし、検査結果から切り出した行の画像を読む。
 *
 * モデルはアプリに同梱しない。希望した人だけが [MedGemmaModelDownload] で files/models/ に入れる。
 * 開発中は adb で次のどちらかに置いてもよい:
 *   アプリ内部:  files/models/<任意の名前>.litertlm（run-as で書き込む）
 *   外部:        /sdcard/Android/data/com.keiichi.medguidelines/files/models/
 */
object MedGemmaLabReader {
    private const val TAG = "MedGemmaLabReader"

    private val mutex = Mutex()
    private var engine: Engine? = null

    /**
     * 画像を何トークンで読むか（モデルには 280 / 560 / 1120 の解像度がある）。
     * 指定しないと最大解像度まで拡大され、Pixel 10 Pro Fold では写真 1 枚に 77 秒かかった。
     * 写真全体を読ませると 560 でも T-Bil と D-Bil を取り違えたが、今は OCR で選んだ行だけを
     * 切り出して渡すので、字が大きく写る 280 にする。
     */
    var visualTokenBudget: Int? = 280
        set(value) {
            if (field != value) {
                field = value
                engine?.close()
                engine = null
            }
        }

    /** 撮影している間にモデルを読み込んでおく。失敗しても読み取りのときにやり直すので無視する。 */
    suspend fun prewarm(context: Context) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val model = findModel(context) ?: return@withLock
            runCatching { obtainEngine(context, model) }
        }
    }

    fun modelDir(context: Context): File = File(context.getExternalFilesDir(null), "models")

    fun modelDirs(context: Context): List<File> =
        listOf(File(context.filesDir, "models"), modelDir(context))

    /** モデルを消す前に呼ぶ。読み取り中なら終わるまで待つ。 */
    suspend fun release() = mutex.withLock {
        engine?.close()
        engine = null
        configIndex = 0
    }

    fun findModel(context: Context): File? = modelDirs(context).firstNotNullOfOrNull { dir ->
        dir.listFiles { f -> f.extension == "litertlm" && f.canRead() }?.maxByOrNull { it.length() }
    }

    /** 画像（切り出した行など）と指示を渡す */
    suspend fun readBitmap(context: Context, bitmap: Bitmap, prompt: String): String =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val model = findModel(context) ?: throw ModelNotFoundException(modelDir(context))
                val image = File.createTempFile("strip", ".png", context.cacheDir)
                try {
                    image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    withFallback(context, model, prompt, image)
                } finally {
                    image.delete()
                }
            }
        }

    private fun withFallback(context: Context, model: File, prompt: String, image: File?): String {
        var lastError: Throwable? = null
        // 今の設定で失敗したら（GPU の不具合など）、次の設定でやり直す
        while (configIndex < CONFIGS.size) {
            try {
                return ask(obtainEngine(context, model), image, prompt)
            } catch (e: Exception) {
                Log.w(TAG, "inference failed with ${CONFIGS[configIndex].name}", e)
                lastError = e
                engine?.close()
                engine = null
                configIndex++
            }
        }
        throw IllegalStateException("MedGemma inference failed: ${lastError?.message}", lastError)
    }

    private fun ask(engine: Engine, image: File?, prompt: String): String =
        engine.createConversation(
            ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0))
        ).use {
            val reply = it.sendMessage(
                if (image == null) Contents.of(Content.Text(prompt))
                else Contents.of(Content.ImageFile(image.absolutePath), Content.Text(prompt))
            )
            reply.contents.contents.filterIsInstance<Content.Text>()
                .joinToString("") { text -> text.text }
                // 返答には検査値（患者情報）が入るのでログに出さない
                .also { Log.d(TAG, "answered with ${CONFIGS[configIndex].name}: ${reply.executorStats}") }
        }

    private class BackendConfig(val name: String, val text: () -> Backend, val vision: () -> Backend)

    /**
     * 試す順番。Pixel 10 (PowerVR) では画像エンコーダを GPU で動かすと
     * clEnqueueMapBuffer で失敗したため、画像は CPU で処理する。
     */
    private val CONFIGS = listOf(
        BackendConfig("text=GPU, vision=CPU", { Backend.GPU() }, { Backend.CPU() }),
        BackendConfig("text=CPU, vision=CPU", { Backend.CPU() }, { Backend.CPU() }),
    )
    private var configIndex = 0

    /** 計測用: 試す設定の開始位置を変える（0 = 文章 GPU, 1 = すべて CPU）。 */
    fun startFromConfig(index: Int) {
        engine?.close()
        engine = null
        configIndex = index
    }

    @OptIn(ExperimentalApi::class)
    private fun obtainEngine(context: Context, model: File): Engine {
        engine?.let { return it }
        ExperimentalFlags.visualTokenBudget = visualTokenBudget
        while (configIndex < CONFIGS.size) {
            val config = CONFIGS[configIndex]
            val created = runCatching {
                Engine(
                    EngineConfig(
                        modelPath = model.absolutePath,
                        backend = config.text(),
                        visionBackend = config.vision(),
                        cacheDir = context.cacheDir.path,
                    )
                ).also { it.initialize() }
            }.onFailure { Log.w(TAG, "engine init failed with ${config.name}", it) }.getOrNull()
            if (created != null) {
                Log.i(TAG, "engine ready with ${config.name}")
                engine = created
                return created
            }
            configIndex++
        }
        throw IllegalStateException("MedGemma could not be started")
    }

}

class ModelNotFoundException(val dir: File) : Exception("model not found in $dir")
