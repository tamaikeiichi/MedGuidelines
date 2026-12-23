package com.keiichi.medguidelines.ai

import android.content.Context
import android.net.Uri
import com.keiichi.medguidelines.data.LabItemSpec

/** リリース版では何も保存しない（保存するのはデバッグ版だけ。src/debug の同名ファイル） */
object LabScanDebugStore {
    @Suppress("UNUSED_PARAMETER")
    suspend fun begin(context: Context, photo: Uri, specs: List<LabItemSpec>): Session? = null

    class Session private constructor() {
        @Suppress("UNUSED_PARAMETER")
        suspend fun result(stage: String, result: LabScanResult) = Unit

        @Suppress("UNUSED_PARAMETER")
        suspend fun error(stage: String, e: Exception) = Unit
    }
}
