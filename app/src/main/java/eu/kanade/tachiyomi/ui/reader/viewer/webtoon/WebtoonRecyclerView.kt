package eu.kanade.tachiyomi.ui.reader.viewer.webtoon

import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnEnd
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import eu.kanade.tachiyomi.ui.reader.viewer.GestureDetectorWithLongTap
import eu.kanade.tachiyomi.util.system.EinkMotion
import kotlin.math.abs

/**
 * Implementation of a [RecyclerView] used by the webtoon reader.
 */
class WebtoonRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : RecyclerView(context, attrs, defStyle) {

    private var isZooming = false
    private var atLastPosition = false
    private var atFirstPosition = false
    private var halfWidth = 0
    private var halfHeight = 0
    var originalHeight = 0
        private set
    private var heightSet = false
    private var firstVisibleItemPosition = 0
    private var lastVisibleItemPosition = 0
    private var currentScale = DEFAULT_RATE
    var zoomOutDisabled = false
        set(value) {
            field = value
            if (value && currentScale < DEFAULT_RATE) {
                zoom(currentScale, DEFAULT_RATE, x, 0f, y, 0f)
            }
        }
    private val minRate
        get() = if (zoomOutDisabled) DEFAULT_RATE else MIN_RATE

    private val listener = GestureListener()
    private val detector = Detector()

    var doubleTapZoom = true

    var tapListener: ((MotionEvent) -> Unit)? = null
    var longTapListener: ((MotionEvent) -> Boolean)? = null

    // Komiho: 双击缩放回滚钩子——第二击按下（onDoubleTap）时回调，由 viewer 撤销
    // 第一击的即时翻页，避免「先滚动再放大」。仅 doubleTapZoom 开启时触发。
    var doubleTapUndo: (() -> Unit)? = null

    private var isManuallyScrolling = false
    private var tapDuringManualScroll = false

    // Komiho: 本次手势（ACTION_DOWN..ACTION_UP）期间 RecyclerView 是否真的滚动过。
    // RecyclerView 一旦进入拖拽/产生滚动位移，就说明这是一次滑动手势，抬指时不能再判成点击。
    private var touchInProgress = false

    // Komiho: 已即时处理过的按下时间（downTime）。GestureDetector 的
    // onSingleTapConfirmed 约 300ms 后还会再来一次，用它跳过，避免一次点击翻两屏。
    private val immediateTapDownTimes = HashSet<Long>()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        halfWidth = MeasureSpec.getSize(widthSpec) / 2
        halfHeight = MeasureSpec.getSize(heightSpec) / 2
        if (!heightSet) {
            originalHeight = MeasureSpec.getSize(heightSpec)
            heightSet = true
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            touchInProgress = true
            tapDuringManualScroll = isManuallyScrolling
        }

        detector.onTouchEvent(e)
        val handled = super.onTouchEvent(e)

        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            touchInProgress = false
        }
        return handled
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        // Komiho: 手势期间只要产生了滚动位移，就取消本次手势的「点击」资格。
        if (touchInProgress && (dx != 0 || dy != 0)) {
            detector.markScrolled()
        }
        val layoutManager = layoutManager
        lastVisibleItemPosition =
            (layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition()
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        if (state == SCROLL_STATE_DRAGGING) {
            detector.markScrolled()
        }
        val layoutManager = layoutManager
        val visibleItemCount = layoutManager?.childCount ?: 0
        val totalItemCount = layoutManager?.itemCount ?: 0
        atLastPosition = visibleItemCount > 0 && lastVisibleItemPosition == totalItemCount - 1
        atFirstPosition = firstVisibleItemPosition == 0

        if (state == SCROLL_STATE_IDLE) {
            isManuallyScrolling = false
        }
    }

    private fun getPositionX(positionX: Float): Float {
        if (currentScale < 1) {
            return 0f
        }
        val maxPositionX = halfWidth * (currentScale - 1)
        return positionX.coerceIn(-maxPositionX, maxPositionX)
    }

    private fun getPositionY(positionY: Float): Float {
        if (currentScale < 1) {
            return (originalHeight / 2 - halfHeight).toFloat()
        }
        val maxPositionY = halfHeight * (currentScale - 1)
        return positionY.coerceIn(-maxPositionY, maxPositionY)
    }

    private fun zoom(
        fromRate: Float,
        toRate: Float,
        fromX: Float,
        toX: Float,
        fromY: Float,
        toY: Float,
    ) {
        isZooming = true
        val animatorSet = AnimatorSet()
        val translationXAnimator = ValueAnimator.ofFloat(fromX, toX)
        translationXAnimator.addUpdateListener { animation -> x = animation.animatedValue as Float }

        val translationYAnimator = ValueAnimator.ofFloat(fromY, toY)
        translationYAnimator.addUpdateListener { animation -> y = animation.animatedValue as Float }

        val scaleAnimator = ValueAnimator.ofFloat(fromRate, toRate)
        scaleAnimator.addUpdateListener { animation ->
            currentScale = animation.animatedValue as Float
            setScaleRate(currentScale)
        }
        animatorSet.playTogether(translationXAnimator, translationYAnimator, scaleAnimator)
        // Komiho: E-Ink 关动画 → 时长 0（AnimatorSet 立即跳终值，无中间帧残影）。
        animatorSet.duration = EinkMotion.duration(context, ANIMATOR_DURATION_TIME).toLong()
        animatorSet.interpolator = DecelerateInterpolator()
        animatorSet.start()
        animatorSet.doOnEnd {
            isZooming = false
            currentScale = toRate
        }
    }

    fun zoomFling(velocityX: Int, velocityY: Int): Boolean {
        if (currentScale <= 1f) return false

        val distanceTimeFactor = 0.4f
        val animatorSet = AnimatorSet()

        if (velocityX != 0) {
            val dx = (distanceTimeFactor * velocityX / 2)
            val newX = getPositionX(x + dx)
            val translationXAnimator = ValueAnimator.ofFloat(x, newX)
            translationXAnimator.addUpdateListener { animation -> x = getPositionX(animation.animatedValue as Float) }
            animatorSet.play(translationXAnimator)
        }
        if (velocityY != 0 && (atFirstPosition || atLastPosition)) {
            val dy = (distanceTimeFactor * velocityY / 2)
            val newY = getPositionY(y + dy)
            val translationYAnimator = ValueAnimator.ofFloat(y, newY)
            translationYAnimator.addUpdateListener { animation -> y = getPositionY(animation.animatedValue as Float) }
            animatorSet.play(translationYAnimator)
        }

        animatorSet.duration = EinkMotion.duration(context, ZOOM_FLING_DURATION).toLong()
        animatorSet.interpolator = DecelerateInterpolator()
        animatorSet.start()

        return true
    }

    private fun zoomScrollBy(dx: Int, dy: Int) {
        if (dx != 0) {
            x = getPositionX(x + dx)
        }
        if (dy != 0) {
            y = getPositionY(y + dy)
        }
    }

    private fun setScaleRate(rate: Float) {
        scaleX = rate
        scaleY = rate
    }

    fun onScale(scaleFactor: Float) {
        currentScale *= scaleFactor
        currentScale = currentScale.coerceIn(
            minRate,
            MAX_SCALE_RATE,
        )

        setScaleRate(currentScale)

        layoutParams.height = if (currentScale < 1) {
            (originalHeight / currentScale).toInt()
        } else {
            originalHeight
        }
        halfHeight = layoutParams.height / 2

        if (currentScale != DEFAULT_RATE) {
            x = getPositionX(x)
            y = getPositionY(y)
        } else {
            x = 0f
            y = 0f
        }

        requestLayout()
    }

    fun onScaleBegin() {
        if (detector.isDoubleTapping) {
            detector.isQuickScaling = true
        }
    }

    fun onScaleEnd() {
        if (scaleX < minRate) {
            zoom(currentScale, minRate, x, 0f, y, 0f)
        }
    }

    /**
     * Komiho (2026-10-04): E-Ink 关动画时不给惯性。
     *
     * 手指拖动本身是 1:1 直滚（没有「动画」可言），动画只发生在松手后的滑行 —— 而
     * ViewFlinger 是连续小步重绘，墨水屏上会叠出一层浅灰影。这里直接不启动它（返回 false
     * 表示没有消费该速度，列表就地停住）。自定义的捏合 / 双击缩放走 [zoom] / `zoomFling`，
     * 与 fling 无关，不受影响。
     */
    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        if (EinkMotion.isAnimationOff) return false
        return super.fling(velocityX, velocityY)
    }

    fun onManualScroll() {
        isManuallyScrolling = true
    }

    inner class GestureListener : GestureDetectorWithLongTap.Listener() {

        override fun onSingleTapConfirmed(ev: MotionEvent): Boolean {
            // 已在 ACTION_UP 即时处理过的点击不再重复触发（即时判定见 Detector.onTouchEvent）
            if (immediateTapDownTimes.remove(ev.downTime)) {
                return false
            }
            // Komiho: 本次手势已经滚动过，就不是点击（滑动手势绝不派发 tap）。
            if (detector.gestureScrolled) {
                return false
            }
            if (!tapDuringManualScroll) {
                tapListener?.invoke(ev)
            }
            return false
        }

        override fun onDoubleTap(ev: MotionEvent): Boolean {
            detector.isDoubleTapping = true
            // Komiho: 双击缩放——第二击按下的瞬间先撤销第一击的即时翻页，
            // 再等 ACTION_UP 的 onDoubleTapConfirmed 放大，观感即「直接放大」
            if (doubleTapZoom) {
                doubleTapUndo?.invoke()
            }
            return false
        }

        fun onDoubleTapConfirmed(ev: MotionEvent) {
            if (!isZooming && doubleTapZoom) {
                if (scaleX != DEFAULT_RATE) {
                    zoom(currentScale, DEFAULT_RATE, x, 0f, y, 0f)
                    layoutParams.height = originalHeight
                    halfHeight = layoutParams.height / 2
                    requestLayout()
                } else {
                    val toScale = 2f
                    val toX = (halfWidth - ev.x) * (toScale - 1)
                    val toY = (halfHeight - ev.y) * (toScale - 1)
                    zoom(DEFAULT_RATE, toScale, 0f, toX, 0f, toY)
                }
            }
        }

        override fun onLongTapConfirmed(ev: MotionEvent) {
            if (longTapListener?.invoke(ev) == true) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    inner class Detector : GestureDetectorWithLongTap(context, listener) {

        private var scrollPointerId = 0
        private var downX = 0
        private var downY = 0
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private val touchSlopSq = touchSlop.toFloat() * touchSlop.toFloat()
        private var isZoomDragging = false
        var isDoubleTapping = false
        var isQuickScaling = false

        // Komiho: 本次手势是否已经滚动过 / 是否出现过多指。
        // 滚动过的手势绝不判为点击（否则短促轻扫会被当成 tap 触发菜单或翻页）。
        var gestureScrolled = false
            private set
        private var multiPointer = false
        // Komiho: 本次手势全过程的最大位移（相对按下点），而不是只看抬起时的终点，
        // 避免「划出去再划回来」被误判为原地点击。阈值与 RecyclerView 的 touchSlop 对齐。
        private var tapDownX = 0f
        private var tapDownY = 0f
        private var maxMoveSq = 0f

        fun markScrolled() {
            gestureScrolled = true
        }

        private fun updateTapMovement(x: Float, y: Float) {
            val dx = x - tapDownX
            val dy = y - tapDownY
            val distSq = dx * dx + dy * dy
            if (distSq > maxMoveSq) {
                maxMoveSq = distSq
            }
            if (distSq > touchSlopSq) {
                gestureScrolled = true
            }
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            val action = ev.actionMasked
            val actionIndex = ev.actionIndex

            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    scrollPointerId = ev.getPointerId(0)
                    downX = (ev.x + 0.5f).toInt()
                    downY = (ev.y + 0.5f).toInt()
                    tapDownX = ev.x
                    tapDownY = ev.y
                    maxMoveSq = 0f
                    gestureScrolled = false
                    multiPointer = false
                    // 防止集合无限增长（正常情况 300ms 后就会被引擎消费掉）
                    if (immediateTapDownTimes.size > 16) {
                        immediateTapDownTimes.clear()
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multiPointer = true
                    scrollPointerId = ev.getPointerId(actionIndex)
                    downX = (ev.getX(actionIndex) + 0.5f).toInt()
                    downY = (ev.getY(actionIndex) + 0.5f).toInt()
                }
                MotionEvent.ACTION_MOVE -> {
                    updateTapMovement(ev.x, ev.y)
                    if (isDoubleTapping && isQuickScaling) {
                        return true
                    }

                    val index = ev.findPointerIndex(scrollPointerId)
                    if (index < 0) {
                        return false
                    }

                    val x = (ev.getX(index) + 0.5f).toInt()
                    val y = (ev.getY(index) + 0.5f).toInt()
                    var dx = x - downX
                    var dy = if (atFirstPosition || atLastPosition) y - downY else 0

                    if (!isZoomDragging && currentScale > 1f) {
                        var startScroll = false

                        if (abs(dx) > touchSlop) {
                            if (dx < 0) {
                                dx += touchSlop
                            } else {
                                dx -= touchSlop
                            }
                            startScroll = true
                        }
                        if (abs(dy) > touchSlop) {
                            if (dy < 0) {
                                dy += touchSlop
                            } else {
                                dy -= touchSlop
                            }
                            startScroll = true
                        }

                        if (startScroll) {
                            isZoomDragging = true
                        }
                    }

                    if (isZoomDragging) {
                        zoomScrollBy(dx, dy)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    updateTapMovement(ev.x, ev.y)
                    // Komiho: 点击即时翻页/菜单（对齐 ComicScreen）——GestureDetector 的
                    // onSingleTapConfirmed 要等双击判定超时（约 300ms）才回调，点击会有
                    // 肉眼可见的停顿。这里在抬手时自行判定：按压够短、全程位移未超过
                    // touchSlop、且本次手势没有滚动过，才立刻派发，并记下 downTime 让
                    // 300ms 后的 confirmed 跳过。真正滑动过的手势绝不触发点击。
                    if (!isDoubleTapping && !isQuickScaling && !isZoomDragging &&
                        !tapDuringManualScroll && !gestureScrolled && !multiPointer
                    ) {
                        val pressDuration = ev.eventTime - ev.downTime
                        if (pressDuration in 0..IMMEDIATE_TAP_MAX_DURATION_MS &&
                            maxMoveSq <= touchSlopSq
                        ) {
                            immediateTapDownTimes.add(ev.downTime)
                            tapListener?.invoke(ev)
                        }
                    }
                    if (isDoubleTapping && !isQuickScaling) {
                        listener.onDoubleTapConfirmed(ev)
                    }
                    isZoomDragging = false
                    isDoubleTapping = false
                    isQuickScaling = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    isZoomDragging = false
                    isDoubleTapping = false
                    isQuickScaling = false
                }
            }
            return super.onTouchEvent(ev)
        }
    }
}

private const val ANIMATOR_DURATION_TIME = 200

/** 捏合后惯性缩放（[WebtoonRecyclerView.zoomFling]）的常规时长（ms）。 */
private const val ZOOM_FLING_DURATION = 400

// Komiho: 即时点击的判定阈值 —— 按压时长上限 420ms；位移阈值与 RecyclerView 的
// scaledTouchSlop 对齐（超过即视为滑动，交给 RecyclerView 滚动，绝不判为点击）。
private const val IMMEDIATE_TAP_MAX_DURATION_MS = 420L
private const val MIN_RATE = 0.5f
private const val DEFAULT_RATE = 1f
private const val MAX_SCALE_RATE = 3f
