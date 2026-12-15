package moe.yumeyuka.markdown.compose

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.roundToInt
import kotlin.math.tan
import moe.yumeyuka.markdown.core.SvgLayer
import moe.yumeyuka.markdown.core.SvgScene
import moe.yumeyuka.markdown.core.SvgTrack

/** Prepare on a worker. Paths, paints and interpolation buffers are owned by one image instance. */
class NativeSvgScene private constructor(private val drawFrame: (Canvas, Long) -> Unit) {
    fun draw(canvas: Canvas, time: Long) = drawFrame(canvas, time)

    companion object {
        fun prepare(scene: SvgScene): NativeSvgScene? =
            try {
                val layers = scene.layers.map { Layer(it, emptyMap()) }
                NativeSvgScene { canvas, time ->
                    for (i in layers.indices) layers[i].draw(canvas, time, 1f)
                }
            } catch (_: RuntimeException) {
                null
            }
    }
}

private val numbers = Regex("""[\s,]+""")
private val functions = Regex("""([a-zA-Z]+)\(([^)]+)\)""")
private val inherited =
    setOf(
        "fill",
        "stroke",
        "stroke-width",
        "font-size",
        "font-weight",
        "font-family",
        "stroke-linecap",
        "fill-opacity",
        "stroke-opacity",
        "text-anchor",
        "dominant-baseline",
    )

private fun String.n() = removeSuffix("px").toFloat().also { require(it.isFinite()) }

private fun String.coords() = trim().split(numbers).map { it.n() }.toFloatArray()

private fun String.argb(): Int =
    when {
        startsWith("rgb(") ->
            removePrefix("rgb(").removeSuffix(")").coords().let {
                Color.rgb(it[0].toInt(), it[1].toInt(), it[2].toInt())
            }
        startsWith("#") && length == 4 ->
            Color.parseColor("#" + drop(1).map { "$it$it" }.joinToString(""))
        else -> Color.parseColor(this)
    }

private fun Matrix.operation(type: String, v: FloatArray, i: Int, count: Int) {
    val a = v[i]
    val b = if (count > 1) v[i + 1] else 0f
    when (type) {
        "translate" -> preTranslate(a, b)
        "scale" -> preScale(a, if (count > 1) b else a)
        "rotate" -> if (count == 3) preRotate(a, b, v[i + 2]) else preRotate(a)
        "skewX" -> preSkew(tan(Math.toRadians(a.toDouble())).toFloat(), 0f)
        "skewY" -> preSkew(0f, tan(Math.toRadians(a.toDouble())).toFloat())
        else -> error("Unsupported transform")
    }
}

private class Curve(val track: SvgTrack) {
    val values = FloatArray(track.parts.size - 1)
    val first
        get() = values[0]

    fun update(time: Long) = track.sample(time, values)
}

private class Transform(private val curve: Curve?, raw: String?) {
    private val matrix = Matrix()
    private val ops =
        functions
            .findAll(if (curve != null) curve.track.parts.joinToString("0") else raw.orEmpty())
            .map {
                it.groupValues[1] to it.groupValues[2].coords()
            }
            .toList()

    init {
        require(ops.isNotEmpty())
        if (curve == null) for ((name, args) in ops) matrix.operation(name, args, 0, args.size)
        else {
            require(ops.sumOf { it.second.size } == curve.values.size)
            update()
        }
    }

    fun update(): Matrix {
        if (curve == null) return matrix
        matrix.reset()
        var index = 0
        for (i in ops.indices) {
            val (name, args) = ops[i]
            matrix.operation(name, curve.values, index, args.size)
            index += args.size
        }
        return matrix
    }
}

private class Layer(private val layer: SvgLayer, parent: Map<String, String>) {
    private val style = parent + layer.attrs
    private val children =
        layer.children.map { Layer(it, style.filterKeys { key -> key in inherited }) }
    private val curves = layer.animations.mapValues { Curve(it.value) }
    private val samples = curves.values.toTypedArray()
    private val transform =
        if ("transform" in style || "transform" in curves)
            Transform(curves["transform"], style["transform"])
        else null

    private fun number(key: String, fallback: Float = 0f) = style[key]?.n() ?: fallback

    private val group = layer.tag == "g" || layer.tag == "svg"
    private val opacity = number("opacity", 1f)
    private val x = number(if (layer.tag == "line") "x1" else "x")
    private val y = number(if (layer.tag == "line") "y1" else "y")
    private val x2 = number("x2")
    private val y2 = number("y2")
    private val w = if (layer.tag == "rect") number("width") else 0f
    private val h = if (layer.tag == "rect") number("height") else 0f
    private val cx = number("cx")
    private val cy = number("cy")
    private val r = number("r")
    private val rx = number("rx")
    private val ry = number("ry", rx)
    private val clipRadius = number("clip-radius")
    private val clip = if (clipRadius > 0) Path() else null
    private val hole =
        if ("hole-cx" in style)
            Path().apply {
                val a = number("hole-cx")
                val b = number("hole-cy")
                val dx = number("hole-rx")
                val dy = number("hole-ry")
                addOval(a - dx, b - dy, a + dx, b + dy, Path.Direction.CW)
            }
        else null
    private val path =
        when (layer.tag) {
            "path" -> PathParser().parsePathString(style.getValue("d")).toPath().asAndroidPath()
            "polygon",
            "polyline" -> Path()
            "circle" ->
                if ("stroke-dashoffset" in curves)
                    Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                else null
            else -> null
        }
    private val points = curves["points"]?.values ?: style["points"]?.coords()
    private val dash =
        if ("stroke-dashoffset" in curves) style.getValue("stroke-dasharray").coords().single()
        else null
    private val measure = dash?.let { PathMeasure(requireNotNull(path), false) }
    private val segment = measure?.let { Path() }
    private val fillOpacity = number("fill-opacity", 1f)
    private val strokeOpacity = number("stroke-opacity", 1f)
    private val centered = style["dominant-baseline"] in listOf("middle", "central")

    private fun paint(stroke: Boolean): Paint? {
        if (group || (!stroke && layer.tag == "line")) return null
        val key = if (stroke) "stroke" else "fill"
        val tint = style[key] ?: if (stroke) "none" else "black"
        if (tint == "none" && key !in curves) return null
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (key in curves) Color.BLACK else tint.argb()
            if (stroke) {
                this.style = Paint.Style.STROKE
                strokeWidth = number("stroke-width", 1f)
                strokeCap =
                    when (this@Layer.style["stroke-linecap"]) {
                        "round" -> Paint.Cap.ROUND
                        "square" -> Paint.Cap.SQUARE
                        else -> Paint.Cap.BUTT
                    }
            }
            if (layer.tag == "text") {
                textSize = number("font-size", 16f)
                val weight = this@Layer.style["font-weight"]
                val bold = weight == "bold" || (weight?.toIntOrNull() ?: 400) >= 600
                val family =
                    this@Layer.style["font-family"]?.substringAfterLast(',')?.trim()?.lowercase()
                typeface = Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
                textAlign =
                    when (this@Layer.style["text-anchor"]) {
                        "middle" -> Paint.Align.CENTER
                        "end" -> Paint.Align.RIGHT
                        else -> Paint.Align.LEFT
                    }
            }
        }
    }

    private val fill = paint(false)
    private val stroke = paint(true)

    init {
        if (style["fill-rule"] == "evenodd") path?.fillType = Path.FillType.EVEN_ODD
        if (points != null) require(points.size >= 4 && points.size % 2 == 0 && path != null)
        if (measure != null) require(dash!! > 0 && measure.length <= dash + 2)
        for ((key, curve) in curves) if (key == "fill" || key == "stroke")
            require(curve.values.size == 3)
    }

    fun draw(canvas: Canvas, time: Long, parentAlpha: Float) {
        for (curve in samples) curve.update(time)
        val alpha = parentAlpha * (curves["opacity"]?.first ?: opacity)
        if (alpha <= 0f) return
        val save = canvas.save()
        if (transform != null) canvas.concat(transform.update())
        if (layer.tag == "svg") canvas.translate(x, y)
        if (hole != null) canvas.clipOutPath(hole)
        curves["clipWidth"]?.let {
            if (clip == null) canvas.clipRect(0f, 0f, it.first, y + h)
            else {
                clip.rewind()
                clip.addRoundRect(
                    0f,
                    0f,
                    it.first,
                    y + h,
                    clipRadius,
                    clipRadius,
                    Path.Direction.CW,
                )
                canvas.clipPath(clip)
            }
        }
        if (points != null && path != null) {
            path.rewind()
            path.moveTo(points[0], points[1])
            var j = 2
            while (j < points.size) {
                path.lineTo(points[j], points[j + 1])
                j += 2
            }
            if (layer.tag == "polygon") path.close()
        }
        if (measure != null && segment != null) {
            segment.rewind()
            val length =
                (dash!! - curves.getValue("stroke-dashoffset").first).coerceIn(0f, measure.length)
            measure.getSegment(0f, length, segment, true)
        }
        if (fill != null)
            shape(
                canvas,
                fill,
                alpha * (curves["fill-opacity"]?.first ?: fillOpacity),
                curves["fill"],
            )
        if (stroke != null) {
            curves["stroke-width"]?.let { stroke.strokeWidth = it.first.coerceAtLeast(0f) }
            shape(
                canvas,
                stroke,
                alpha * (curves["stroke-opacity"]?.first ?: strokeOpacity),
                curves["stroke"],
            )
        }
        for (i in children.indices) children[i].draw(canvas, time, alpha)
        canvas.restoreToCount(save)
    }

    private fun shape(c: Canvas, p: Paint, alpha: Float, tint: Curve?) {
        if (alpha <= 0) return
        tint?.values?.let {
            p.color = Color.rgb(it[0].roundToInt(), it[1].roundToInt(), it[2].roundToInt())
        }
        p.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        val left = curves["x"]?.first ?: x
        val top = curves["y"]?.first ?: y
        when {
            path != null -> c.drawPath(if (p === stroke && segment != null) segment else path, p)
            layer.tag == "line" -> c.drawLine(x, y, x2, y2, p)
            layer.tag == "rect" ->
                c.drawRoundRect(
                    left,
                    top,
                    left + (curves["width"]?.first ?: w),
                    top + (curves["height"]?.first ?: h),
                    rx,
                    ry,
                    p,
                )
            layer.tag == "circle" ->
                c.drawCircle(
                    curves["cx"]?.first ?: cx,
                    curves["cy"]?.first ?: cy,
                    curves["r"]?.first ?: r,
                    p,
                )
            layer.tag == "ellipse" -> c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, p)
            layer.tag == "text" -> {
                curves["font-size"]?.let { p.textSize = it.first.coerceAtLeast(0f) }
                c.drawText(
                    layer.text,
                    left,
                    if (centered) top - (p.ascent() + p.descent()) / 2 else top,
                    p,
                )
            }
        }
    }
}
