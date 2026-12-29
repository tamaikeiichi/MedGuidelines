package com.keiichi.medguidelines.ui.component

import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.keiichi.medguidelines.R
import kotlin.math.roundToInt

/** 今の倍率（テスト用） */
val ZoomKey = SemanticsPropertyKey<Float>("Zoom")

private const val MAX_ZOOM = 8f
private const val DOUBLE_TAP_ZOOM = 3f
private const val WINDOW_ALPHA = 0.7f

/**
 * 画面の上に浮かぶ半透明のウィンドウ。下の画面はそのままスクロールや入力ができる。
 * 上の帯か、拡大していない中身（[content]、縦横比 [aspectRatio]）をドラッグすると動く。
 * 中身はピンチで拡大し、拡大中のドラッグは中身のほうを動かす。ダブルタップで拡大と元の大きさを切り替えられる。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FloatingZoomWindow(
    aspectRatio: Float,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val screen = LocalConfiguration.current
    val width = min(screen.screenWidthDp.dp - 16.dp, 560.dp)
    // 細長い画像でも拡大して見る余地があるように、高さに下限を付ける
    val height = (width / aspectRatio).coerceIn(140.dp, maxOf(140.dp, screen.screenHeightDp.dp * 0.45f))

    // null のうちは初めの位置（下のほうの中央。結果の表示と重なりにくい）
    var position by remember { mutableStateOf<IntOffset?>(null) }
    val positionProvider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
                val p = position ?: IntOffset(maxX / 2, (maxY * 0.8f).roundToInt())
                // 画面の外に出して見失わないようにする
                return IntOffset(p.x.coerceIn(0, maxX), p.y.coerceIn(0, maxY)).also { shown = it }
            }

            var shown = IntOffset.Zero
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            modifier = Modifier.width(width).alpha(WINDOW_ALPHA),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            // ウィンドウごと動くので、ウィンドウの中の座標ではなく画面の座標（raw）で動いた量を測る
            val drag = remember { WindowDrag() }
            // 端で止まった分を持ち越さない
            fun endDrag() {
                if (position != null) position = positionProvider.shown
            }
            Column {
                // 下の画面と見分けやすいように、帯だけ濃い色にする
                Row(
                    modifier = Modifier.background(MaterialTheme.colorScheme.primary),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val barContentColor = MaterialTheme.colorScheme.onPrimary
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .pointerInteropFilter { event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> drag.start(event, positionProvider.shown)
                                    MotionEvent.ACTION_MOVE -> position = drag.positionAt(event)
                                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
                                }
                                true
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.DragHandle, contentDescription = null,
                            Modifier.size(20.dp).testTag("dragHandle"), tint = barContentColor,
                        )
                    }
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Filled.Close, contentDescription = stringResource(R.string.labScanCloseImage),
                            tint = barContentColor,
                        )
                    }
                }
                val touchSlop = LocalViewConfiguration.current.touchSlop
                ZoomArea(
                    aspectRatio, Modifier.fillMaxWidth().height(height),
                    onTouch = { event, zoomed ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                drag.start(event, positionProvider.shown)
                                drag.allowed = !zoomed
                            }
                            // ピンチになったら、指を全部離すまでウィンドウは動かさない
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                drag.allowed = false
                                endDrag()
                            }
                            MotionEvent.ACTION_MOVE ->
                                if (drag.allowed && drag.passed(event, touchSlop)) position = drag.positionAt(event)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
                        }
                    },
                    content = content,
                )
            }
        }
    }
}

private class WindowDrag {
    private var touch = Offset.Zero
    private var window = IntOffset.Zero
    private var moving = false
    var allowed = true

    fun start(event: MotionEvent, windowPosition: IntOffset) {
        touch = Offset(event.rawX, event.rawY)
        window = windowPosition
        moving = false
    }

    /** タップの小さなぶれ（[slop] 以下）では動かさない */
    fun passed(event: MotionEvent, slop: Float): Boolean {
        if (!moving) moving = (Offset(event.rawX, event.rawY) - touch).getDistance() > slop
        return moving
    }

    fun positionAt(event: MotionEvent) =
        window + IntOffset((event.rawX - touch.x).roundToInt(), (event.rawY - touch.y).roundToInt())
}

/** [onTouch] には、触れた動きと、今拡大しているかを渡す */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ZoomArea(
    aspectRatio: Float,
    modifier: Modifier,
    onTouch: (MotionEvent, zoomed: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) } // 中身の左上の位置
    var area by remember { mutableStateOf(Size.Zero) }

    // 拡大していないときの中身の大きさ（枠に収まる最大）
    fun contentSize(): Size =
        if (area.width / aspectRatio <= area.height) Size(area.width, area.width / aspectRatio)
        else Size(area.height * aspectRatio, area.height)

    /** 枠より小さい向きは中央に、大きい向きは余白が出ない範囲に置く */
    fun clamp(p: Offset, z: Float): Offset {
        val size = contentSize() * z
        fun axis(v: Float, room: Float) = if (room >= 0) room / 2 else v.coerceIn(room, 0f)
        return Offset(axis(p.x, area.width - size.width), axis(p.y, area.height - size.height))
    }

    /** [at] の下にある場所を動かさずに拡大する */
    fun zoomTo(newZoom: Float, at: Offset, move: Offset = Offset.Zero) {
        val z = newZoom.coerceIn(1f, MAX_ZOOM)
        val old = clamp(pan, zoom)
        pan = clamp(at + move - (at - old) * (z / zoom), z)
        zoom = z
    }

    Box(
        modifier = modifier
            .testTag("zoomArea")
            .semantics { set(ZoomKey, zoom) }
            .clipToBounds()
            .onSizeChanged { area = it.toSize() }
            .motionEventSpy { onTouch(it, zoom > 1.01f) }
            .pointerInput(aspectRatio) {
                detectTransformGestures { centroid, move, change, _ -> zoomTo(zoom * change, centroid, move) }
            }
            .pointerInput(aspectRatio) {
                detectTapGestures(onDoubleTap = { zoomTo(if (zoom > 1.05f) 1f else DOUBLE_TAP_ZOOM, it) })
            },
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    val p = clamp(pan, zoom)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = zoom
                    scaleY = zoom
                    translationX = p.x
                    translationY = p.y
                }
                .aspectRatio(aspectRatio)
                .fillMaxSize()
        ) { content() }
    }
}
