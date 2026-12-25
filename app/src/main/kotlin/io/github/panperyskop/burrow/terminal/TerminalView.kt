package io.github.panperyskop.burrow.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import io.github.panperyskop.burrow.R
import io.github.panperyskop.burrow.core.Match
import io.github.panperyskop.burrow.core.Spot
import io.github.panperyskop.burrow.data.Run
import io.github.panperyskop.burrow.data.Screen
import io.github.panperyskop.burrow.ui.Touch
import io.github.panperyskop.burrow.ui.code
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Selection(val from: Spot, val to: Spot) {
    fun ordered(): Selection = if (from.line < to.line || (from.line == to.line && from.column <= to.column)) this else Selection(to, from)
}

interface TerminalHost : Typist {
    fun resized(cols: Int, rows: Int)
    fun scrollTo(back: Int)
    fun wheel(up: Boolean, times: Int, column: Int, row: Int)
    fun tapped(column: Int, row: Int)
    fun wordAt(spot: Spot): Selection
    fun selected(selection: Selection?)
    fun zoomed(size: Float)
}

@SuppressLint("ViewConstructor")
class TerminalView(context: Context, private val host: TerminalHost) : View(context) {
    private val regular = ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular)!!
    private val bold = ResourcesCompat.getFont(context, R.font.jetbrains_mono_bold)!!
    private val italic = ResourcesCompat.getFont(context, R.font.jetbrains_mono_italic)!!
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    private val fill = Paint()
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var cellWidth = 1f
    private var cellHeight = 1f
    private var ascent = 0f
    private var cols = 0
    private var rows = 0
    private var fontSize = 0f

    var searching = false
    var touch = true
    var plainKeyboard = true
        set(value) {
            if (field != value) {
                field = value
                keyboard()?.restartInput(this)
            }
        }

    var palette: Palette = Palettes.first()
        set(value) {
            field = value
            setBackgroundColor(value.back)
            invalidate()
        }

    var screen: Screen? = null
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    var selection: Selection? = null
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    var matches: List<Match> = emptyList()
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    var current: Match? = null
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }

    private val scroller = OverScroller(context)
    private var scrollRest = 0f
    private var lastFling = 0
    private var grabbed: Int? = null
    private var selecting = false

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            scrollRest = 0f
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (selection != null) {
                host.selected(null)
            } else {
                performClick()
                host.tapped(columnAt(e.x), rowAt(e.y))
            }
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (pinch.isInProgress || grabbed != null) return
            feel(HapticFeedbackConstants.LONG_PRESS)
            selecting = true
            host.selected(host.wordAt(spotAt(e.x, e.y)))
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (pinch.isInProgress || selecting || abs(dx) > abs(dy) * 2) return false
            scrollBy(-dy, e2.x, e2.y)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (pinch.isInProgress || selecting || screen?.alternate == true || abs(vx) > abs(vy)) return false
            lastFling = 0
            scroller.fling(0, 0, 0, vy.toInt(), 0, 0, -1_000_000, 1_000_000)
            postInvalidateOnAnimation()
            return true
        }
    })

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val now = fontSize / resources.displayMetrics.density
            val next = (now * d.scaleFactor).coerceIn(MIN_FONT, MAX_FONT)
            if (next.roundToInt() != now.roundToInt()) feel(Touch.Step.code())
            host.zoomed(next)
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        defaultFocusHighlightEnabled = false
    }

    fun setFont(size: Float) {
        val px = size * resources.displayMetrics.density
        if (px == fontSize) return
        fontSize = px
        ink.typeface = regular
        ink.textSize = px
        cellWidth = ink.measureText("MMMMMMMMMM") / 10f
        val metrics = ink.fontMetrics
        cellHeight = ceil((metrics.descent - metrics.ascent) * LINE)
        ascent = (cellHeight - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent
        measure()
        invalidate()
    }

    private fun feel(code: Int) {
        if (touch) performHapticFeedback(code)
    }

    fun showKeyboard() {
        requestFocus()
        post { keyboard()?.showSoftInput(this, 0) }
    }

    fun hideKeyboard() {
        keyboard()?.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun keyboard(): InputMethodManager? = context.getSystemService(InputMethodManager::class.java)

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && !searching) requestFocus()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = measure()

    private fun measure() {
        if (width == 0 || height == 0 || fontSize == 0f) return
        val nextCols = max(8, ((width - paddingLeft - paddingRight) / cellWidth).toInt())
        val nextRows = max(3, ((height - paddingTop - paddingBottom) / cellHeight).toInt())
        if (nextCols != cols || nextRows != rows) {
            cols = nextCols
            rows = nextRows
            host.resized(cols, rows)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val s = screen ?: return
        val shift = max(0, s.rows - rows).let { over -> if (over > 0 && s.cursorRow >= rows) over else 0 }
        canvas.translate(paddingLeft.toFloat(), paddingTop - shift * cellHeight)
        for (row in s.lines.indices) drawBacks(canvas, s.lines[row], row)
        drawMatches(canvas, s)
        drawSelection(canvas, s)
        for (row in s.lines.indices) drawTexts(canvas, s.lines[row], row)
        drawCursor(canvas, s)
    }

    private fun drawBacks(canvas: Canvas, runs: Array<Run>, row: Int) {
        val top = row * cellHeight
        for (run in runs) {
            val back = if (run.has(Run.INVERSE)) palette.color(run.fg, palette.fore) else palette.color(run.bg, palette.back)
            if (back == palette.back) continue
            fill.color = back
            canvas.drawRect(run.start * cellWidth, top, (run.start + run.cells) * cellWidth, top + cellHeight, fill)
        }
    }

    private fun drawTexts(canvas: Canvas, runs: Array<Run>, row: Int) {
        val base = row * cellHeight + ascent
        for (run in runs) {
            if (run.text.isBlank() && !run.has(Run.UNDERLINE)) continue
            val color = if (run.has(Run.INVERSE)) palette.color(run.bg, palette.back) else palette.color(run.fg, palette.fore)
            ink.color = color
            if (run.has(Run.DIM)) ink.alpha = 150
            style(run)
            canvas.drawText(run.text, run.start * cellWidth, base, ink)
            if (run.has(Run.UNDERLINE)) {
                fill.color = ink.color
                val line = base + cellHeight * 0.12f
                canvas.drawRect(run.start * cellWidth, line, (run.start + run.cells) * cellWidth, line + max(1f, fontSize / 16f), fill)
            }
        }
    }

    private fun style(run: Run) {
        ink.typeface = when {
            run.has(Run.BOLD) -> bold
            run.has(Run.ITALIC) -> italic
            else -> regular
        }
    }

    private fun drawCursor(canvas: Canvas, s: Screen) {
        if (s.cursorHidden || s.back > 0 && s.cursorRow >= s.rows) return
        val left = s.cursorCol * cellWidth
        val top = s.cursorRow * cellHeight
        soft.color = palette.cursor
        box.set(left, top, left + cellWidth, top + cellHeight)
        val round = cellWidth * 0.28f
        if (!isFocused) {
            soft.style = Paint.Style.STROKE
            soft.strokeWidth = max(2f, fontSize / 12f)
            canvas.drawRoundRect(box, round, round, soft)
            soft.style = Paint.Style.FILL
            return
        }
        canvas.drawRoundRect(box, round, round, soft)
        val under = s.lines.getOrNull(s.cursorRow)?.find { s.cursorCol >= it.start && s.cursorCol < it.start + it.cells } ?: return
        val letter = if (under.has(Run.WIDE)) under.text else under.text.getOrNull(s.cursorCol - under.start)?.toString().orEmpty()
        if (letter.isBlank()) return
        style(under)
        ink.color = palette.back
        canvas.drawText(letter, left, top + ascent, ink)
    }

    private fun drawMatches(canvas: Canvas, s: Screen) {
        for (m in matches) {
            val row = (m.line - s.firstLine).toInt()
            if (row !in 0 until s.rows) continue
            fill.color = if (m == current) palette.colors[3] else (palette.colors[3] and 0xFFFFFF) or (0x55 shl 24)
            val left = m.column.toInt() * cellWidth
            canvas.drawRect(left, row * cellHeight, left + m.length.toInt() * cellWidth, (row + 1) * cellHeight, fill)
        }
    }

    private fun drawSelection(canvas: Canvas, s: Screen) {
        val (from, to) = selection?.ordered() ?: return
        fill.color = palette.selection
        for (row in 0 until s.rows) {
            val line = s.firstLine + row.toLong()
            if (line < from.line || line > to.line) continue
            val left = if (line == from.line) from.column.toInt() else 0
            val right = if (line == to.line) to.column.toInt() else s.cols
            canvas.drawRect(left * cellWidth, row * cellHeight, right * cellWidth, (row + 1) * cellHeight, fill)
        }
        soft.color = palette.cursor
        knob(canvas, s, from, true)
        knob(canvas, s, to, false)
    }

    private fun knob(canvas: Canvas, s: Screen, spot: Spot, start: Boolean) {
        val row = (spot.line - s.firstLine).toInt()
        if (row !in 0 until s.rows) return
        val x = spot.column.toInt() * cellWidth
        val y = (row + 1) * cellHeight
        val r = KNOB * resources.displayMetrics.density
        canvas.drawRect(x - r / 6, row * cellHeight, x + r / 6, y, soft)
        canvas.drawCircle(if (start) x - r * 0.8f else x + r * 0.8f, y + r * 0.8f, r, soft)
    }

    private fun columnAt(x: Float) = ((x - paddingLeft) / cellWidth).toInt().coerceIn(0, max(0, cols - 1))

    private fun rowAt(y: Float) = ((y - paddingTop) / cellHeight).toInt().coerceIn(0, max(0, rows - 1))

    private fun spotAt(x: Float, y: Float): Spot = Spot((screen?.firstLine ?: 0) + rowAt(y).toLong(), columnAt(x).toUInt())

    private fun edgeAt(x: Float, y: Float): Spot {
        val column = ((x - paddingLeft) / cellWidth + 0.5f).toInt().coerceIn(0, cols)
        return Spot((screen?.firstLine ?: 0) + rowAt(y).toLong(), column.toUInt())
    }

    private fun scrollBy(dy: Float, x: Float, y: Float) {
        scrollRest += dy
        val lines = (scrollRest / cellHeight).toInt()
        if (lines == 0) return
        scrollRest -= lines * cellHeight
        val s = screen ?: return
        if (s.alternate || s.mouse) {
            host.wheel(lines > 0, abs(lines), columnAt(x), rowAt(y))
        } else {
            host.scrollTo((s.back + lines).coerceIn(0, s.history))
        }
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val dy = scroller.currY - lastFling
        lastFling = scroller.currY
        scrollBy(dy.toFloat(), 0f, 0f)
        postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) grabbed = knobAt(e.x, e.y)
        if (grabbed != null || selecting) {
            drag(e)
            if (grabbed != null) return true
        }
        pinch.onTouchEvent(e)
        gestures.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) selecting = false
        return true
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(e)
        scrollBy(e.getAxisValue(MotionEvent.AXIS_VSCROLL) * cellHeight * 3, e.x, e.y)
        return true
    }

    private fun knobAt(x: Float, y: Float): Int? {
        val sel = selection?.ordered() ?: return null
        val s = screen ?: return null
        val reach = KNOB_REACH * resources.displayMetrics.density
        return listOf(sel.from, sel.to).indexOfFirst { spot ->
            val cx = paddingLeft + spot.column.toInt() * cellWidth
            val cy = paddingTop + (spot.line - s.firstLine + 1) * cellHeight
            abs(x - cx) < reach && abs(y - cy) < reach
        }.takeIf { it >= 0 }
    }

    private fun drag(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val now = selection?.ordered() ?: return
                val lift = if (grabbed != null) cellHeight * 0.8f else 0f
                val spot = edgeAt(e.x, e.y - lift)
                val which = grabbed ?: 1
                val next = if (which == 0) Selection(spot, now.to) else Selection(now.from, spot)
                if (next.from != next.to && next != now) {
                    if (next.ordered() != next) grabbed = grabbed?.let { 1 - it }
                    host.selected(next.ordered())
                    feel(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
                }
                val edge = cellHeight * 1.5f
                val s = screen ?: return
                if (e.y < edge && s.back < s.history) host.scrollTo(s.back + 1)
                if (e.y > height - edge && s.back > 0) host.scrollTo(max(0, s.back - 1))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> grabbed = null
        }
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection = connect(this, outAttrs, plainKeyboard, host)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isSystem) return super.onKeyDown(keyCode, event)
        return typeHardware(event, host) || super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.text = nearCursor()
        info.isEditable = true
    }

    private fun nearCursor(): String {
        val s = screen ?: return "Terminal"
        return (max(0, s.cursorRow - 12)..min(s.cursorRow, s.rows - 1)).joinToString("\n") { s.rowText(it).trimEnd() }.trim().ifEmpty { "Terminal" }
    }

    private companion object {
        const val LINE = 1.02f
        const val KNOB = 9f
        const val KNOB_REACH = 26f
        const val MIN_FONT = 7f
        const val MAX_FONT = 28f
    }
}
