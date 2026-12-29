package com.keiichi.medguidelines.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** 画面を離れても残す入力値。検査値なので端末には保存せず、アプリが終わると消える */
private val inputs = mutableMapOf<String, Any>()

/**
 * 入力値の状態（mutableStateOf など）を、ほかの画面へ移って戻っても残るように覚えておく。
 * [key] は画面名と項目名で、アプリの中で重ならないように付ける。
 */
@Composable
fun <T : Any> rememberInput(key: String, create: () -> T): T = remember(key) {
    @Suppress("UNCHECKED_CAST")
    inputs.getOrPut(key, create) as T
}
