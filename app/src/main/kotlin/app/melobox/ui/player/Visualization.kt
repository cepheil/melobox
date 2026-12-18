package app.melobox.ui.player

import androidx.core.graphics.createBitmap
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.withTranslation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.melobox.R
import app.melobox.player.sound.AudioSpectrum
import app.melobox.player.sound.SpectrumFrame
import app.melobox.ui.common.Artwork
import app.melobox.ui.theme.Visualization
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** True when the system "Remove animations" is on: the player then keeps a still picture. */
@Composable
fun animationsOff(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Whether [uri] has a picture: null while it loads, so the player doesn't flash a visualization first. */
@Composable
fun rememberHasArtwork(uri: String?): Boolean? {
    val context = LocalContext.current
    val has by produceState(if (uri == null) false else Artwork.cached(uri)?.let { true }, uri) {
        value = uri?.let { Artwork.load(context.applicationContext, it) != null } ?: false
    }
    return has
}

/**
 * The player's square picture. Without a cover: the chosen visualization ([effect], OFF = the
 * placeholder). With one: the cover first, and ✦ always steps cover → 1 → … → 7 → cover for this
 * picture only (a new cover starts from the cover again); the effect shown there becomes the chosen one.
 * The system "Remove animations" keeps the still picture and hides ✦.
 */
@Composable
fun PlayerPicture(
    artUri: String?,
    hue: Float,
    playing: Boolean,
    effect: Visualization,
    onSet: (Visualization) -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    cover: @Composable () -> Unit,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val has = rememberHasArtwork(artUri)
    if (has == null || animationsOff()) return Box(modifier) { cover(); overlay() }
    // On a cover: null = the cover itself.
    var onCover by remember(artUri) { mutableStateOf<Visualization?>(null) }
    LaunchedEffect(Unit) { app.melobox.ui.DemoShots.effect.collect { if (it != null) onCover = it } }
    val shown = if (has) onCover else effect.takeIf { it != Visualization.OFF }
    var switchedAt by remember { mutableLongStateOf(0L) }
    Box(modifier.aspectRatio(1f).clip(shape).background(Color(0xFF0D0F14))) {
        if (shown == null) cover() else VisualizationCanvas(shown, hue, playing, Modifier.fillMaxSize())
        overlay()
        var nameVisible by remember { mutableStateOf(false) }
        LaunchedEffect(switchedAt) {
            if (switchedAt == 0L) return@LaunchedEffect
            nameVisible = true
            delay(1500)
            nameVisible = false
        }
        AnimatedVisibility(nameVisible, Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 16.dp), enter = fadeIn(), exit = fadeOut()) {
            val label = when {
                shown != null -> stringResource(R.string.viz_counter, stringResource(vizName(shown)), shown.ordinal + 1, Visualization.entries.size - 1)
                has -> stringResource(R.string.viz_cover)
                else -> stringResource(R.string.viz_off)
            }
            Text(
                label, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        IconButton(
            onClick = {
                if (has) {
                    onCover = when (val c = onCover) {
                        null -> Visualization.entries.first()
                        Visualization.SAND -> null
                        else -> c.next()
                    }
                    onCover?.let(onSet)
                } else {
                    onSet(effect.next())
                }
                switchedAt = System.nanoTime()
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(40.dp).background(Color.Black.copy(alpha = 0.3f), CircleShape),
        ) {
            Icon(painterResource(R.drawable.ic_sparkle), stringResource(R.string.cd_viz_next), tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
        }
    }
}

fun vizName(v: Visualization): Int = when (v) {
    Visualization.SCOPE -> R.string.viz_scope
    Visualization.LAVA -> R.string.viz_lava
    Visualization.FERRO -> R.string.viz_ferro
    Visualization.INK -> R.string.viz_ink
    Visualization.AURORA -> R.string.viz_aurora
    Visualization.RIPPLES -> R.string.viz_ripples
    Visualization.SAND -> R.string.viz_sand
    Visualization.OFF -> R.string.viz_off
}

@Composable
private fun VisualizationCanvas(effect: Visualization, hue: Float, playing: Boolean, modifier: Modifier) {
    val audio = remember { VizAudio() }
    val fx = remember(effect) { effectOf(effect) }
    val isPlaying by rememberUpdatedState(playing)
    var tick by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) {
        AudioSpectrum.watch()
        onDispose { AudioSpectrum.unwatch() }
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            // 30 frames a second is smooth enough for an ambient picture and halves the work.
            if (last != 0L && now - last < FRAME_NS) return@withFrameNanos
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.07f)
            last = now
            audio.update(dt, AudioSpectrum.current(), isPlaying)
            tick = now
        }
    }
    Canvas(modifier) {
        if (tick < 0) return@Canvas // read: redraw every frame
        with(fx) { draw(audio, hue, size.width / 600f) }
    }
}

/** Just under 1/30 s, so a 60 Hz screen draws every other frame. */
private const val FRAME_NS = 30_000_000L

/** The music as the effects see it: 16 smoothed bands, bass / mid / high, beats. */
class VizAudio {
    val bands = FloatArray(16)
    var t = 0f; private set
    var dt = 0f; private set
    var bass = 0f; private set
    var mid = 0f; private set
    var high = 0f; private set
    var level = 0f; private set
    var intensity = 0.5f; private set
    var flash = 0f; private set
    var kick = false; private set
    var playing = false; private set
    private var slowBass = 0f
    private var slowLevel = 0f
    private var lastKick = -1f

    fun update(dt: Float, frame: SpectrumFrame?, playing: Boolean) {
        this.dt = dt
        this.playing = playing
        t += dt
        val src = frame?.bands
        for (i in 0 until 16) {
            val x = src?.get(i) ?: 0f
            bands[i] += (x - bands[i]) * min(1f, dt * if (x > bands[i]) 28f else 6f)
        }
        bass = avg(0, 3); mid = avg(3, 12); high = avg(12, 16)
        level = (bass + mid + high) / 3f
        // A beat: the bass jumps well above its recent average.
        val raw = if (src == null) 0f else (src[0] + src[1] + src[2]) / 3f
        kick = src != null && raw > slowBass * 1.25f + 0.12f && t - lastKick > 0.28f
        if (kick) lastKick = t
        slowBass += (raw - slowBass) * min(1f, dt * 3f)
        slowLevel += (level - slowLevel) * min(1f, dt * 0.4f)
        intensity = 0.45f + 0.55f * (slowLevel * 1.6f).coerceIn(0f, 1f)
        flash = if (kick) 1f else flash * exp(-dt * 5f)
    }

    private fun avg(p: Int, q: Int): Float {
        var n = 0f
        for (i in p until q) n += bands[i]
        return n / (q - p)
    }
}

private interface Effect {
    fun DrawScope.draw(a: VizAudio, hue: Float, u: Float)
}

private fun effectOf(v: Visualization): Effect = when (v) {
    Visualization.SCOPE -> Scope()
    Visualization.LAVA -> Lava()
    Visualization.FERRO -> if (android.os.Build.VERSION.SDK_INT >= 33) FerroShader.create() ?: Ferro() else Ferro()
    Visualization.INK -> Ink()
    Visualization.AURORA -> Aurora()
    Visualization.RIPPLES -> Ripples()
    Visualization.SAND -> Sand()
    Visualization.OFF -> object : Effect { override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) = Unit }
}

private fun hsl(h: Float, s: Float, l: Float, a: Float = 1f) =
    Color.hsl(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f), a.coerceIn(0f, 1f))

private fun argb(r: Float, g: Float, b: Float): Int =
    (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)

/** An offscreen bitmap the size of a small pixel effect, drawn scaled up and smoothed. */
private class Pixels(val n: Int, val m: Int = n) {
    val px = IntArray(n * m)
    private val bmp = createBitmap(n, m)
    private val img = bmp.asImageBitmap()

    fun DrawScope.blit(x: Float, y: Float, w: Float, h: Float) {
        bmp.setPixels(px, 0, n, 0, 0, n, m)
        drawImage(img, IntOffset.Zero, IntSize(n, m), IntOffset(x.toInt(), y.toInt()), IntSize(w.toInt(), h.toInt()), filterQuality = FilterQuality.High)
    }
}

// 1. Oscilloscope: a soft glowing line in the cover's hues with a short fading trail; the band mix shapes it.
private class Scope : Effect {
    private val trail = ArrayDeque<FloatArray>()
    private val path = Path()

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        drawRect(Color(0xFF0D0F14))
        val pts = (w / (4 * u)).toInt().coerceAtLeast(8)
        val ys = FloatArray(pts + 1) { k ->
            val p = k.toFloat() / pts
            val env = sin(PI.toFloat() * p)
            var y = 0f
            var i = 0
            while (i < 16) { y += a.bands[i] * sin(p * (6 + i * 5.5f) + a.t * (4 + i)) * (1.1f - i / 18f); i += 2 }
            h / 2 + env * h * 0.11f * y
        }
        trail.addFirst(ys)
        while (trail.size > 6) trail.removeLast()
        val brush = Brush.horizontalGradient(listOf(hsl(hue, 0.85f, 0.62f), hsl(hue + 50, 0.9f, 0.66f), hsl(hue + 100, 0.85f, 0.62f)))
        trail.forEachIndexed { idx, line ->
            path.reset()
            for (k in line.indices) {
                val x = w * k / (line.size - 1)
                if (k == 0) path.moveTo(x, line[k]) else path.lineTo(x, line[k])
            }
            val fade = if (idx == 0) 1f else 0.28f * (1f - idx / 6f)
            // Glow: wide faint strokes under the line.
            if (idx == 0) {
                for ((wd, al) in listOf(26f to 0.06f, 14f to 0.12f)) {
                    drawPath(path, brush, alpha = al * (1 + a.flash), style = Stroke(wd * u * (1 + 0.5f * a.flash), cap = StrokeCap.Round), blendMode = BlendMode.Plus)
                }
            }
            drawPath(path, brush, alpha = 0.9f * fade, style = Stroke(3 * u, cap = StrokeCap.Round), blendMode = BlendMode.Plus)
        }
    }
}

// 2. Lava lamp: wax blobs rise and sink faster with louder music, swell with their own band, flash on the kick.
private class Lava : Effect {
    private val n = 96
    private val pix = Pixels(n)
    private class Ball(val x: Float, val r: Float, val sp: Float, var ph: Float, val band: Int) { var cx = 0f; var cy = 0f; var rr = 0f }
    private val balls = List(8) { i -> Ball(0.18f + 0.64f * Random.nextFloat(), 0.055f + 0.03f * (i % 3), 0.6f + 0.8f * Random.nextFloat(), Random.nextFloat() * 6.3f, 2 + (i * 5) % 13) }

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val speed = 0.12f + 1.6f * a.level.pow(1.3f)
        for (b in balls) {
            b.ph += a.dt * speed * b.sp
            b.cy = 0.52f + 0.44f * sin(b.ph)
            b.cx = b.x + 0.05f * sin(b.ph * 0.7f) + 0.04f * a.bands[b.band] * sin(a.t * 5 + b.sp * 9)
            b.rr = b.r * (1 + 0.55f * a.bands[b.band] + 0.25f * a.bass)
        }
        val l = 0.5f + 0.12f * a.flash
        val top = rgb(hue + 40, 0.9f, l + 0.1f); val bottom = rgb(hue - 15, 0.9f, l)
        val deep = rgb(hue + 20, 0.5f, 0.06f); val deep2 = rgb(hue - 20, 0.55f, 0.13f + 0.06f * a.bass)
        val wax = FloatArray(3); val back = FloatArray(3)
        for (j in 0 until n) {
            val y = j.toFloat() / n
            for (c in 0..2) { wax[c] = top[c] + (bottom[c] - top[c]) * y; back[c] = deep[c] + (deep2[c] - deep[c]) * y * y }
            for (i in 0 until n) {
                val x = i.toFloat() / n
                var f = 0f
                for (b in balls) { val dx = x - b.cx; val dy = (y - b.cy) * 0.9f; f += b.rr * b.rr / (dx * dx + dy * dy + 1e-4f) }
                val t = ((f - 0.85f) / 0.35f).coerceIn(0f, 1f)
                val k = t * t * (3 - 2 * t)
                val m = k + min(0.4f, f * 0.13f) * (1 - k)
                pix.px[j * n + i] = argb(back[0] + (wax[0] - back[0]) * m, back[1] + (wax[1] - back[1]) * m, back[2] + (wax[2] - back[2]) * m)
            }
        }
        with(pix) { blit(0f, 0f, size.width, size.height) }
        // The lamp's heater: a glow at the bottom that breathes with the bass.
        val c = Offset(size.width / 2, size.height * 1.05f)
        drawRect(
            Brush.radialGradient(listOf(hsl(hue + 10, 0.95f, 0.6f, 0.25f + 0.45f * a.bass), hsl(hue, 0.9f, 0.5f, 0f)), c, size.height * 0.6f),
            blendMode = BlendMode.Plus,
        )
    }

    private fun rgb(h: Float, s: Float, l: Float): FloatArray {
        val c = hsl(h, s, l)
        return floatArrayOf(c.red * 255, c.green * 255, c.blue * 255)
    }
}

// 3. Ferrofluid in zero gravity: a glossy black sphere floating in the middle. Calm, it is nearly round;
// the music is a magnetic field — it stretches the drop along a slowly turning axis and raises spikes
// (on the outline and, seen head-on, on the face); hard beats throw droplets that the field pulls back.
private class Ferro : Effect {
    private val spikes = 26
    private val amp = FloatArray(spikes)
    /** Each spike's own height and band, so the crown is uneven like the real thing. */
    private val tall = FloatArray(spikes) { 0.55f + 0.65f * Random.nextFloat() }
    private val bandOf = IntArray(spikes) { 1 + Random.nextInt(13) }
    /** Spikes seen head-on: points on the sphere (Fibonacci), turned slowly. */
    private val dots = Array(140) { i ->
        val y = 1 - 2 * (i + 0.5f) / 140
        val r = sqrt(1 - y * y)
        val a = i * 2.3999632f
        floatArrayOf(cos(a) * r, y, sin(a) * r)
    }
    private class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float)
    private class Bump(val a: Float, val t0: Float, val size: Float)
    private val drops = ArrayList<Drop>()
    private val bumps = ArrayList<Bump>()
    private val path = Path()
    private val res = 360
    private val rad = FloatArray(res)
    private var field = 0f
    private var axis = 0f
    private var spin = 0f

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        val c = Offset(w / 2, h / 2)
        val big = w * 0.23f
        // Space around it: dark, a coloured light from below right and a cool one from above left.
        drawRect(Brush.radialGradient(listOf(hsl(hue, 0.25f, 0.16f), hsl(hue + 30, 0.3f, 0.05f)), c, w * 0.75f))
        drawRect(Brush.radialGradient(listOf(hsl(hue + 20, 0.7f, 0.5f, 0.18f), Color.Transparent), Offset(w * 0.85f, h * 0.9f), w * 0.6f))
        drawRect(Brush.radialGradient(listOf(Color(0x22DDE8FF), Color.Transparent), Offset(w * 0.15f, h * 0.1f), w * 0.5f))

        // The field follows the music, rising quickly and easing off slowly.
        // The field pulses with the beat: a base from the bass, a surge on each kick.
        val target = ((0.12f + 0.45f * a.bass + 0.7f * a.flash * (0.4f + a.bass)) * (0.6f + 0.5f * a.intensity)).coerceIn(0f, 1.2f)
        field += (target - field) * min(1f, a.dt * if (target > field) 10f else 2.2f)
        axis += a.dt * (0.12f + 0.4f * a.mid)
        spin += a.dt * 0.05f
        for (k in 0 until spikes) {
            val th = k * 2 * PI.toFloat() / spikes + spin
            val along = abs(cos(th - axis)).pow(4f)
            val band = a.bands[bandOf[k]]
            val t = big * field * tall[k] * (0.04f + 0.5f * band) * (0.08f + 0.92f * along)
            amp[k] += (t - amp[k]) * min(1f, a.dt * if (t > amp[k]) 14f else 4f)
        }
        val e = 0.1f * field
        val half = PI.toFloat() / spikes * 0.72f
        for (i in 0 until res) {
            val th = i * 2 * PI.toFloat() / res
            var r = big * (1 + e * cos(2 * (th - axis)) + 0.012f * sin(3 * th + a.t * 0.9f) + 0.008f * sin(5 * th - a.t * 1.3f))
            for (k in 0 until spikes) {
                var d = abs(th - (k * 2 * PI.toFloat() / spikes + spin)) % (2 * PI.toFloat())
                if (d > PI) d = 2 * PI.toFloat() - d
                if (d < half) {
                    val s = d / half
                    // Concave flanks, a sharp tip and a soft fillet into the surface.
                    r += amp[k] * ((1 - s).pow(3.2f) + 0.12f * exp(-s * s * 4) * (1 - s))
                }
            }
            for (b in bumps) {
                var d = abs(th - b.a) % (2 * PI.toFloat())
                if (d > PI) d = 2 * PI.toFloat() - d
                val age = a.t - b.t0
                r += b.size * exp(-age * 3) * cos(d * 14 - age * 10) * exp(-d * 6)
            }
            rad[i] = r
        }
        fun radiusAt(th: Float): Float {
            var x = th / (2 * PI.toFloat()) * res
            x -= floor(x / res) * res
            return rad[x.toInt() % res]
        }
        // Droplets: thrown from the tallest spikes on a hard beat, pulled back by the field.
        if (a.kick && a.bass > 0.45f && field > 0.3f && drops.size < 8) {
            val tall = (0 until spikes).sortedByDescending { amp[it] }.take(1 + Random.nextInt(2))
            for (k in tall) {
                val th = k * 2 * PI.toFloat() / spikes + spin
                val r0 = big + amp[k]
                val sp = w * (0.5f + 0.5f * a.bass)
                drops += Drop(c.x + cos(th) * r0, c.y + sin(th) * r0, cos(th) * sp + (Random.nextFloat() - 0.5f) * sp * 0.4f, sin(th) * sp + (Random.nextFloat() - 0.5f) * sp * 0.4f, u * (5 + Random.nextFloat() * 7))
            }
        }
        val iter = drops.iterator()
        while (iter.hasNext()) {
            val d = iter.next()
            val dx = d.x - c.x
            val dy = d.y - c.y
            val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val pull = 9f + 10 * field
            d.vx += (-dx * pull - d.vx * 1.2f) * a.dt
            d.vy += (-dy * pull - d.vy * 1.2f) * a.dt
            d.x += d.vx * a.dt
            d.y += d.vy * a.dt
            val th = atan2(dy, dx)
            if (dist < radiusAt(th) + d.r * 0.3f && (dx * d.vx + dy * d.vy) < 0) {
                bumps += Bump(th, a.t, d.r * 1.4f)
                iter.remove()
            }
        }
        bumps.removeAll { a.t - it.t0 > 1.6f }

        path.reset()
        for (i in 0 until res) {
            val th = i * 2 * PI.toFloat() / res
            val x = c.x + cos(th) * rad[i]
            val y = c.y + sin(th) * rad[i]
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        // A soft shadow-glow under the drop, then the body: black, a little lighter towards the light.
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), c, big * 1.5f), big * 1.5f, c)
        drawPath(path, Brush.radialGradient(0f to Color(0xFF2B2E36), 0.45f to Color(0xFF0B0C0F), 1f to Color(0xFF020203), center = Offset(c.x - big * 0.35f, c.y - big * 0.4f), radius = big * 1.7f))
        clipPath(path) {
            // Coloured light bouncing into the lower right; a cold sky in the upper left.
            drawRect(Brush.radialGradient(listOf(hsl(hue + 20, 0.75f, 0.55f, 0.42f), Color.Transparent), Offset(c.x + big * 0.95f, c.y + big * 0.95f), big * 1.1f))
            drawRect(Brush.radialGradient(listOf(Color(0x40C8D8FF), Color.Transparent), Offset(c.x - big * 0.9f, c.y - big * 0.9f), big * 0.9f))
            // Spikes on the face: cones standing out of the surface; near the middle we look down their
            // tips, towards the edge they lean over and show their length.
            val ca = cos(spin * 3)
            val sa = sin(spin * 3)
            val cone = Path()
            for (p in dots) {
                val x = p[0] * ca - p[2] * sa
                val z = p[0] * sa + p[2] * ca
                val y = p[1]
                if (z < 0.15f) continue
                val along = abs(x * cos(axis) + y * sin(axis)).pow(4f)
                val s2 = field * (0.06f + 0.94f * along) * (0.4f + a.bands[1 + ((x + 1) * 6).toInt().coerceIn(0, 12)])
                if (s2 < 0.08f) continue
                val bx = c.x + x * big * 0.97f
                val by = c.y + y * big * 0.97f
                val lean = sqrt(max(0f, 1 - z * z))
                val dl = sqrt(x * x + y * y).coerceAtLeast(1e-3f)
                val ux = x / dl
                val uy = y / dl
                val len = big * 0.2f * s2 * lean + big * 0.012f * s2
                val bw = big * 0.045f * s2 * (0.5f + 0.5f * z)
                val tx = bx + ux * len
                val ty = by + uy * len
                cone.reset()
                cone.moveTo(bx - uy * bw, by + ux * bw)
                cone.quadraticTo(bx + ux * len * 0.45f - uy * bw * 0.25f, by + uy * len * 0.45f + ux * bw * 0.25f, tx, ty)
                cone.quadraticTo(bx + ux * len * 0.45f + uy * bw * 0.25f, by + uy * len * 0.45f - ux * bw * 0.25f, bx + uy * bw, by - ux * bw)
                cone.close()
                drawPath(cone, Color(0xFF07080A))
                // The flank that faces the light (upper left) catches a thin glint.
                val lit = (-(ux - uy) * 0.7f).coerceIn(-1f, 1f)
                val side = if (lit >= 0) 1f else -1f
                drawLine(
                    Color.White.copy(alpha = (0.18f + 0.3f * z) * min(1f, s2 * 2)),
                    Offset(bx - uy * bw * 0.5f * side, by + ux * bw * 0.5f * side), Offset(tx, ty), strokeWidth = 0.9f * u,
                )
                if (z > 0.75f) drawCircle(Color.White.copy(alpha = 0.35f * z * min(1f, s2 * 2)), bw * 0.25f, Offset(tx - bw * 0.15f, ty - bw * 0.15f))
            }
            // The window reflection: a soft big glint and a sharp small one.
            val g = Offset(c.x - big * 0.38f, c.y - big * 0.42f)
            drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.32f), Color.Transparent), g, big * 0.45f), Offset(g.x - big * 0.45f, g.y - big * 0.3f), Size(big * 0.9f, big * 0.6f))
            drawOval(Color.White.copy(alpha = 0.7f), Offset(g.x - big * 0.1f, g.y - big * 0.06f), Size(big * 0.2f, big * 0.12f))
        }
        // Spikes on the outline: a bright edge on the side facing the light.
        drawPath(path, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent, Color.Transparent, hsl(hue + 20, 0.7f, 0.6f, 0.35f)), Offset(c.x - big, c.y - big), Offset(c.x + big, c.y + big)), style = Stroke(1.1f * u))
        for (d in drops) {
            val q = Offset(d.x, d.y)
            drawCircle(Brush.radialGradient(0f to Color(0xFF2A2D35), 1f to Color(0xFF030304), center = Offset(q.x - d.r * 0.3f, q.y - d.r * 0.3f), radius = d.r * 1.3f), d.r, q)
            drawCircle(Color.White.copy(alpha = 0.6f), d.r * 0.25f, Offset(q.x - d.r * 0.35f, q.y - d.r * 0.35f))
        }
    }
}

// 4. Ink: heptapod-like logograms behind a pane of glass in a grey fog. Ink comes in patches, all over
// the ring at once — smoky blots that condense into a thin uneven ring with hairy splashes; older ones
// spread and fade while new ones arrive. Louder music, more splashes.
private class Ink : Effect {
    /** One blot of ink: where it ends up, how big, and when / from where it arrives. */
    private class Bit(val x: Float, val y: Float, val r: Float, val delay: Float, val fx: Float, val fy: Float, val dur: Float)
    private class Glyph(val born: Float, val cx: Float, val cy: Float, val bits: List<Bit>, val life: Float) {
        var cache: androidx.compose.ui.graphics.ImageBitmap? = null
        val formed: Float = bits.maxOf { it.delay + it.dur }
    }
    private val glyphs = ArrayList<Glyph>()
    private class Fog(val x: Float, val y: Float, val r: Float, val sp: Float, val ph: Float)
    private val fog = List(7) { Fog(Random.nextFloat(), Random.nextFloat(), 0.3f + 0.4f * Random.nextFloat(), 0.02f + 0.04f * Random.nextFloat(), Random.nextFloat() * 6.3f) }
    private val ink = Color(0xFF0B0B0E)

    private fun make(t: Float, w: Float, h: Float, u: Float, energy: Float): Glyph {
        val cx = w * (0.5f + (Random.nextFloat() - 0.5f) * 0.12f)
        val cy = h * (0.5f + (Random.nextFloat() - 0.5f) * 0.12f)
        val r = w * (0.24f + 0.06f * Random.nextFloat())
        val thick = r * (0.045f + 0.025f * Random.nextFloat())
        val bits = ArrayList<Bit>(3000)
        val ph = FloatArray(4) { Random.nextFloat() * 6.3f }
        // Ink drifts in from the fog: from further out, with a little swirl.
        val swirl = if (Random.nextBoolean()) 1f else -1f
        fun from(x: Float, y: Float): Pair<Float, Float> {
            val a = atan2(y, x) + swirl * (0.3f + 0.5f * Random.nextFloat())
            val d = r * (0.25f + 0.5f * Random.nextFloat())
            return (x + cos(a) * d) to (y + sin(a) * d)
        }
        fun add(x: Float, y: Float, rr: Float, delay: Float) {
            val (fx, fy) = from(x, y)
            bits += Bit(x, y, rr, delay, fx, fy, 0.5f + 0.7f * Random.nextFloat())
        }
        // The ring, in patches that each arrive at their own moment; sometimes with a gap.
        val gapAt = if (Random.nextFloat() < 0.35f) Random.nextFloat() * 6.28f else -10f
        val patch = FloatArray(16) { Random.nextFloat() * 1.4f }
        val step = thick * 0.18f / r
        var an = 0f
        while (an < 2 * PI) {
            var gd = abs(an - gapAt) % 6.28f
            if (gd > PI) gd = 6.28f - gd
            if (gd > 0.09f) {
                val n = 0.5f * sin(an * 3 + ph[0]) + 0.3f * sin(an * 7 + ph[1]) + 0.2f * sin(an * 13 + ph[2])
                val tk = thick * (0.75f + 0.45f * n) * (0.96f + 0.08f * Random.nextFloat())
                val rr = r * (1 + 0.012f * sin(an * 5 + ph[3]))
                add(cos(an) * rr, sin(an) * rr, tk / 2, patch[((an / (2 * PI)) * 16).toInt().coerceIn(0, 15)] + 0.15f * Random.nextFloat())
            }
            an += step
        }
        // Splash clusters: a heavier patch of ring, hairs that branch out (mostly outwards), droplets.
        val clusters = 2 + (energy * 5).toInt() + Random.nextInt(2)
        repeat(clusters) {
            val ca = Random.nextFloat() * 6.28f
            val side = if (Random.nextFloat() < 0.72f) 1f else -1f
            val weight = 0.5f + Random.nextFloat()
            val delay = Random.nextFloat() * 1.4f
            var b = -0.12f
            while (b < 0.12f) {
                val a2 = ca + b
                val k = 1 - abs(b) / 0.12f
                add(cos(a2) * (r + side * thick * k), sin(a2) * (r + side * thick * k), thick * (0.6f + 0.9f * k * weight), delay + Random.nextFloat() * 0.2f)
                b += step * 2.5f
            }
            val hairs = (6 + 14 * weight * (0.5f + energy)).toInt()
            repeat(hairs) {
                val a0 = ca + (Random.nextFloat() - 0.5f) * 0.28f
                var x = cos(a0) * r
                var y = sin(a0) * r
                var dir = a0 + (if (side > 0) 0f else PI.toFloat()) + (Random.nextFloat() - 0.5f) * 1.6f * (Random.nextFloat())
                val len = r * (0.04f + 0.32f * Random.nextFloat().pow(2)) * (0.6f + energy) * weight
                val bend = (Random.nextFloat() - 0.5f) * 3f / len
                var wdt = thick * (0.25f + 0.55f * Random.nextFloat())
                var walked = 0f
                var hd = delay + 0.15f + Random.nextFloat() * 0.3f
                while (walked < len) {
                    add(x, y, wdt / 2, hd)
                    val sp = max(1.1f * u, wdt * 0.45f)
                    x += cos(dir) * sp
                    y += sin(dir) * sp
                    dir += bend * sp
                    walked += sp
                    wdt = max(0.7f * u, wdt * (1 - sp / len * 0.9f))
                    hd += 0.012f
                    // A side hair now and then.
                    if (Random.nextFloat() < 0.04f) {
                        var sx = x
                        var sy = y
                        val sd = dir + (if (Random.nextBoolean()) 1 else -1) * (0.5f + Random.nextFloat() * 0.6f)
                        var sw = wdt * 0.7f
                        repeat((4 + Random.nextInt(8))) {
                            add(sx, sy, sw / 2, hd)
                            sx += cos(sd) * sp; sy += sin(sd) * sp
                            sw = max(0.6f * u, sw * 0.85f)
                        }
                    }
                }
                if (Random.nextFloat() < 0.35f) add(x + cos(dir) * 3 * u, y + sin(dir) * 3 * u, u * (1.2f + 1.6f * Random.nextFloat()), hd)
            }
            repeat((4 + 10 * energy).toInt()) {
                val a2 = ca + (Random.nextFloat() - 0.5f) * 0.5f
                val d = r + side * r * (0.05f + 0.35f * Random.nextFloat())
                add(cos(a2) * d, sin(a2) * d, u * (0.8f + 2f * Random.nextFloat()), delay + 0.3f + Random.nextFloat() * 0.5f)
            }
        }
        return Glyph(t, cx, cy, bits, 6.5f + 2 * Random.nextFloat())
    }

    /** A soft round puff of ink (radial fade), drawn scaled for arriving smoke. */
    private var puff: androidx.compose.ui.graphics.ImageBitmap? = null

    private fun DrawScope.puffImage(): androidx.compose.ui.graphics.ImageBitmap = puff ?: androidx.compose.ui.graphics.ImageBitmap(64, 64).also { img ->
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(img), Size(64f, 64f)) {
            drawCircle(Brush.radialGradient(0f to ink, 0.35f to ink.copy(alpha = 0.6f), 1f to ink.copy(alpha = 0f), center = Offset(32f, 32f), radius = 32f), 32f, Offset(32f, 32f))
        }
        puff = img
    }

    private fun DrawScope.bits(g: Glyph, age: Float, alpha: Float) {
        val soft = puffImage()
        for (b in g.bits) {
            val p = ((age - b.delay) / b.dur).coerceIn(0f, 1f)
            if (p <= 0f) continue
            val e = 1 - (1 - p).pow(3)
            val x = g.cx + b.fx + (b.x - b.fx) * e
            val y = g.cy + b.fy + (b.y - b.fy) * e
            if (p < 0.85f) {
                // Arriving ink is smoke: a soft faint puff that tightens as it comes.
                val rr = b.r * (1.5f + 2.5f * (1 - e)) + 1f
                drawImage(
                    soft, IntOffset.Zero, IntSize(64, 64), IntOffset((x - rr).toInt(), (y - rr).toInt()), IntSize((2 * rr).toInt().coerceAtLeast(1), (2 * rr).toInt().coerceAtLeast(1)),
                    alpha = alpha * (0.05f + 0.5f * p),
                )
            }
            if (p > 0.6f) drawCircle(ink, b.r, Offset(x, y), alpha = alpha * ((p - 0.6f) / 0.4f))
        }
    }

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        // The fog behind the glass: grey, slowly drifting lighter clouds.
        drawRect(Brush.verticalGradient(listOf(hsl(hue, 0.06f, 0.62f), hsl(hue + 20, 0.05f, 0.74f), hsl(hue, 0.06f, 0.58f))))
        for (f in fog) {
            val x = (f.x + 0.12f * sin(a.t * f.sp + f.ph)) * w
            val y = (f.y + 0.08f * cos(a.t * f.sp * 0.7f + f.ph)) * h
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.32f), Color.Transparent), Offset(x, y), f.r * w), f.r * w, Offset(x, y))
        }
        val last = glyphs.lastOrNull()
        // One sharp sign at a time: the next comes when the last one starts to dissolve.
        if (a.playing && glyphs.size < 2 && (last == null || (a.t - last.born > last.life - 0.6f && (a.kick || a.t - last.born > last.life + 0.6f)))) {
            glyphs += make(a.t, w, h, u, (a.level * 1.5f).coerceIn(0f, 1f))
        }
        glyphs.removeAll { a.t - it.born > it.life + 3.5f }
        for (g in glyphs) {
            val age = a.t - g.born
            if (age < g.formed) {
                bits(g, age, 0.95f)
                continue
            }
            // Formed: kept as a picture; it spreads and fades at the end.
            val img = g.cache ?: androidx.compose.ui.graphics.ImageBitmap(w.toInt(), h.toInt()).also { bmp ->
                androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(bmp), size) { bits(g, g.formed, 0.95f) }
                g.cache = bmp
            }
            val q = ((age - g.life) / 3.5f).coerceIn(0f, 1f)
            val al = 1 - q
            if (q > 0) {
                for ((s, k) in listOf(1.008f to 0.22f, 1.018f to 0.16f, 1.032f to 0.1f)) {
                    val sc = 1 + (s - 1) * (1 + 4 * q)
                    scale(sc, Offset(g.cx, g.cy)) { drawImage(img, alpha = al * k) }
                }
            }
            drawImage(img, alpha = al * (1 - 0.3f * q))
        }
        // The glass in front: a faint sheen and a few smudges.
        drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.18f), 0.35f to Color.Transparent, 0.7f to Color.Transparent, 1f to Color.White.copy(alpha = 0.1f), start = Offset.Zero, end = Offset(w, h)))
        drawRect(Color(0x0DFFFFFF))
    }
}

// 5. Aurora: curtains of light over a night sky; their height follows the bands, stars twinkle with the hi-hats.
private class Aurora : Effect {
    private val stars = List(70) { floatArrayOf(Random.nextFloat(), Random.nextFloat() * 0.75f, Random.nextFloat() * 6.3f, 0.5f + Random.nextFloat()) }

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(0f to Color(0xFF03040A), 0.7f to hsl(225f, 0.45f, 0.09f), 1f to hsl(215f, 0.4f, 0.14f)))
        for (st in stars) {
            val al = (0.25f + 0.6f * (0.5f + 0.5f * sin(a.t * 3 * st[3] + st[2])) * (0.4f + a.high)).coerceIn(0f, 1f)
            drawRect(Color.White.copy(alpha = al), Offset(st[0] * w, st[1] * h), Size(u * 1.6f * st[3], u * 1.6f * st[3]))
        }
        val step = 5 * u
        for (c in 0..2) {
            val hh = floatArrayOf(150f, 175f, 285f)[c] + (hue - 200) * 0.15f
            val c0 = hsl(hh + 40, 0.9f, 0.6f, 0f); val c1 = hsl(hh + 20, 0.9f, 0.62f, 0.5f); val c2 = hsl(hh, 0.95f, 0.7f, 1f); val c3 = hsl(hh, 0.95f, 0.7f, 0f)
            var x = 0f
            while (x < w) {
                val p = x / w
                val yb = h * (0.62f + 0.07f * c) + sin(p * 4 + a.t * 0.4f + c * 2) * h * 0.08f + sin(p * 13 - a.t * 0.8f + c) * h * 0.02f * (1 + 2 * a.mid)
                val band = a.bands[3 + ((p * 9 + c * 3).toInt() % 9)]
                val hgt = h * (0.15f + 0.4f * band + 0.12f * a.bass)
                val al = (0.1f + 0.25f * (0.5f + 0.5f * sin(p * 23 + a.t * 1.7f + c * 4))) * (0.35f + 0.9f * a.level)
                drawRect(
                    Brush.verticalGradient(0f to c0, 0.55f to c1, 0.88f to c2, 1f to c3, startY = yb - hgt, endY = yb),
                    Offset(x, yb - hgt), Size(step * 1.6f, hgt), alpha = al.coerceIn(0f, 1f), blendMode = BlendMode.Plus,
                )
                x += step
            }
        }
    }
}

// 6. Ripples: rain on dark water — a big drop on every beat, small ones with the hi-hats.
private class Ripples : Effect {
    private class Ring(val x: Float, val y: Float, val t0: Float, val big: Boolean, val s: Float)
    private val rings = ArrayList<Ring>()

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        drawRect(Brush.radialGradient(listOf(hsl(hue, 0.45f, 0.22f), hsl(hue + 20, 0.5f, 0.08f)), Offset(w * 0.5f, h * 0.45f), w * 0.75f))
        if (a.kick) rings += Ring(0.2f + 0.6f * Random.nextFloat(), 0.2f + 0.6f * Random.nextFloat(), a.t, true, min(1f, 0.5f + a.bass))
        if (a.playing && Random.nextFloat() < a.high * a.dt * 8) rings += Ring(Random.nextFloat(), Random.nextFloat(), a.t, false, 0.6f)
        rings.removeAll { a.t - it.t0 > if (it.big) 3.5f else 1.6f }
        for (r in rings) {
            val age = a.t - r.t0
            val life = if (r.big) 3.5f else 1.6f
            val big = if (r.big) w * 0.17f else w * 0.08f
            val al = (1 - age / life).pow(1.5f) * r.s
            val c = Offset(r.x * w, r.y * h)
            for (k in 0 until if (r.big) 4 else 2) {
                val rr = age * big - k * u * 16
                if (rr <= 0) continue
                drawOval(hsl(hue + 20, 0.7f, 0.78f, al * 0.55f * (1 - k * 0.22f)), Offset(c.x - rr, c.y - rr * 0.92f), Size(rr * 2, rr * 1.84f), style = Stroke(u * if (r.big) 2.6f else 1.6f))
                val ro = rr + u * 3.5f
                drawOval(Color.Black.copy(alpha = (al * 0.3f).coerceIn(0f, 1f)), Offset(c.x - ro, c.y - ro * 0.92f), Size(ro * 2, ro * 1.84f), style = Stroke(u * 3))
            }
            if (age < 0.15f) drawCircle(hsl(hue + 20, 0.6f, 0.85f, 0.6f), u * if (r.big) 6 else 3, c)
        }
        drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.08f), 0.5f to Color.Transparent, 1f to Color.White.copy(alpha = 0.04f), start = Offset.Zero, end = Offset(w, h)))
    }
}

// 7. Sand (Chladni figures): sand on a vibrating metal plate. Grains jump where the plate moves and
// come to rest on its still lines, so a figure grows. Every figure is new: two plate modes mixed with
// random signs and weights; it flows into another one on a beat every 7–14 s. Low music gives large
// simple figures, high music finer ones.
private class Sand : Effect {
    /** f = (1 − w)·(cos nπx·cos mπy ± cos mπx·cos nπy) + w·(the same for a second mode). */
    private class Figure(val n1: Int, val m1: Int, val s1: Float, val n2: Int, val m2: Int, val s2: Float, val w: Float)
    private val count = 4000
    private val px = FloatArray(count) { Random.nextFloat() }
    private val py = FloatArray(count) { Random.nextFloat() }
    private val points = ArrayList<Offset>(count)
    private var fig = random(6)
    private var old = fig
    private var mix = 1f
    private var since = 0f
    private var nextIn = 8f
    private var gx = 0f
    private var gy = 0f

    private fun pair(complexity: Int): Pair<Int, Int> {
        val c = (complexity + Random.nextInt(-2, 3)).coerceIn(3, 15)
        val n = Random.nextInt(1, (c + 1) / 2 + 1).coerceAtMost(c - 1)
        return n to (c - n).coerceAtLeast(n + 1)
    }

    private fun random(complexity: Int): Figure {
        val (n1, m1) = pair(complexity)
        val (n2, m2) = pair(complexity + Random.nextInt(-2, 3))
        return Figure(
            n1, m1, if (Random.nextBoolean()) 1f else -1f, n2, m2, if (Random.nextBoolean()) 1f else -1f,
            if (Random.nextFloat() < 0.35f) 0f else 0.15f + 0.35f * Random.nextFloat(),
        )
    }

    /** One mode's value; adds its gradient (times [k]) to gx / gy. */
    private fun mode(n: Int, m: Int, sg: Float, x: Float, y: Float, k: Float): Float {
        val pi = PI.toFloat()
        val cnx = cos(n * pi * x); val cmy = cos(m * pi * y); val cmx = cos(m * pi * x); val cny = cos(n * pi * y)
        val snx = sin(n * pi * x); val smy = sin(m * pi * y); val smx = sin(m * pi * x); val sny = sin(n * pi * y)
        gx += k * (-n * pi * snx * cmy - sg * m * pi * smx * cny)
        gy += k * (-m * pi * cnx * smy - sg * n * pi * cmx * sny)
        return cnx * cmy + sg * cmx * cny
    }

    private fun value(f: Figure, x: Float, y: Float, k: Float): Float =
        (1 - f.w) * mode(f.n1, f.m1, f.s1, x, y, k * (1 - f.w)) + (if (f.w > 0) f.w * mode(f.n2, f.m2, f.s2, x, y, k * f.w) else 0f)

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val h = size.height
        since += a.dt
        if (a.playing && since > nextIn && (a.kick || since > nextIn + 3)) {
            // Where the energy sits sets how fine the next figure is.
            var lo = 0f
            var hi = 0f
            for (i in 0 until 16) if (i < 6) lo += a.bands[i] else hi += a.bands[i]
            val complexity = (4 + 9 * (hi / (lo + hi + 1e-3f))).toInt()
            old = fig
            fig = random(complexity)
            mix = 0f
            since = 0f
            nextIn = 7f + 7f * Random.nextFloat()
        }
        mix = min(1f, mix + a.dt * 0.7f)
        val energy = if (a.playing) (0.25f + a.level * 1.2f).coerceAtMost(1.2f) else 0f
        val toss = if (a.kick) 0.012f * a.bass else 0f
        for (i in 0 until count) {
            val x = px[i]
            val y = py[i]
            gx = 0f; gy = 0f
            val v = if (mix < 1f) value(old, x, y, 1 - mix) * (1 - mix) + value(fig, x, y, mix) * mix else value(fig, x, y, 1f)
            val jump = abs(v) * energy * 0.012f + toss
            var nx = x + (Random.nextFloat() - 0.5f) * jump - v * gx * energy * 0.00015f
            var ny = y + (Random.nextFloat() - 0.5f) * jump - v * gy * energy * 0.00015f
            if (nx < 0.01f) nx = 0.02f - nx
            if (nx > 0.99f) nx = 1.98f - nx
            if (ny < 0.01f) ny = 0.02f - ny
            if (ny > 0.99f) ny = 1.98f - ny
            px[i] = nx
            py[i] = ny
        }
        // The plate: brushed dark metal with a light from above, the driver's bolt in the middle.
        drawRect(Brush.radialGradient(listOf(hsl(hue, 0.08f, 0.24f), hsl(hue + 20, 0.1f, 0.1f)), Offset(w * 0.4f, h * 0.3f), w * 0.95f))
        for (k in 0 until 40) {
            val y = h * k / 40f
            drawLine(Color.White.copy(alpha = 0.012f + 0.01f * ((k * 7) % 3)), Offset(0f, y), Offset(w, y + h * 0.02f), strokeWidth = u * 0.8f)
        }
        drawCircle(Brush.radialGradient(listOf(Color(0xFF5A5E66), Color(0xFF1A1B1F)), Offset(w / 2 - 3 * u, h / 2 - 3 * u), 14 * u), 12 * u, Offset(w / 2, h / 2))
        // Grains: a shadow, then the sand in the cover's tint.
        points.clear()
        for (i in 0 until count) points += Offset(px[i] * w + 0.7f * u, py[i] * h + 0.9f * u)
        drawPoints(points, androidx.compose.ui.graphics.PointMode.Points, Color.Black.copy(alpha = 0.45f), strokeWidth = 2.2f * u, cap = StrokeCap.Round)
        points.clear()
        for (i in 0 until count) points += Offset(px[i] * w, py[i] * h)
        drawPoints(points, androidx.compose.ui.graphics.PointMode.Points, hsl(hue + 30, 0.35f, 0.82f), strokeWidth = 1.9f * u, cap = StrokeCap.Round)
        // A soft light over the plate that breathes with the music.
        drawRect(Brush.radialGradient(listOf(hsl(hue, 0.6f, 0.7f, 0.06f + 0.08f * a.level), Color.Transparent), Offset(w / 2, h / 2), w * 0.7f), blendMode = BlendMode.Plus)
    }
}

/**
 * Ferrofluid on the GPU (Android 13+): every pixel is the spiky sphere in 3D — spikes as cones along
 * [SPIKES] directions, normals from the surface, a studio softbox and a coloured floor reflected with
 * Fresnel — so spikes everywhere catch glossy highlights like the real liquid. Droplets and the
 * background are drawn by Canvas as in [Ferro].
 */
@androidx.annotation.RequiresApi(33)
private class FerroShader private constructor(private val shader: android.graphics.RuntimeShader) : Effect {
    private val paint = android.graphics.Paint().apply { shader = this@FerroShader.shader }
    private val node = android.graphics.RenderNode("ferrofluid").apply { setUseCompositingLayer(true, null) }
    private val base = Array(SPIKES) { i ->
        val y = 1 - 2 * (i + 0.5f) / SPIKES
        val r = sqrt(1 - y * y)
        val a = i * 2.3999632f
        floatArrayOf(cos(a) * r, y, sin(a) * r)
    }
    private val dirs = FloatArray(SPIKES * 3)
    private val h = FloatArray(SPIKES)
    private val tall = FloatArray(SPIKES) { 0.6f + 0.6f * Random.nextFloat() }
    private val bandOf = IntArray(SPIKES) { 1 + Random.nextInt(13) }
    private var field = 0f
    private var axis = 0.6f
    private var spin = 0f
    private class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float)
    private val drops = ArrayList<Drop>()

    override fun DrawScope.draw(a: VizAudio, hue: Float, u: Float) {
        val w = size.width
        val hh = size.height
        val c = Offset(w / 2, hh / 2)
        val big = w * 0.25f
        drawRect(Brush.radialGradient(listOf(hsl(hue, 0.22f, 0.15f), hsl(hue + 30, 0.3f, 0.04f)), c, w * 0.75f))
        drawRect(Brush.radialGradient(listOf(hsl(hue + 20, 0.7f, 0.5f, 0.16f), Color.Transparent), Offset(w * 0.85f, hh * 0.92f), w * 0.6f))
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent), c, big * 1.6f), big * 1.6f, c)

        // Sensitive: the bass and every beat drive the field hard; it falls back quickly between them.
        val target = (0.1f + 0.75f * a.bass + 0.35f * a.mid + 1.0f * a.flash * (0.5f + a.bass)).coerceIn(0f, 1.5f)
        field += (target - field) * min(1f, a.dt * if (target > field) 16f else 3.5f)
        axis += a.dt * (0.1f + 0.35f * a.mid)
        spin += a.dt * (0.08f + 0.1f * a.level)
        val ax = cos(axis)
        val ay = sin(axis)
        val cs = cos(spin)
        val sn = sin(spin)
        for (k in 0 until SPIKES) {
            // Turn the lattice slowly about the vertical, so spikes travel across the face.
            val b = base[k]
            val x = b[0] * cs + b[2] * sn
            val z = -b[0] * sn + b[2] * cs
            val y = b[1]
            dirs[k * 3] = x; dirs[k * 3 + 1] = y; dirs[k * 3 + 2] = z
            val along = abs(x * ax + y * ay).pow(2f)
            val t = (field * tall[k] * (0.1f + 1.0f * a.bands[bandOf[k]]) * (0.2f + 0.8f * along)).coerceAtMost(0.9f)
            h[k] += (t - h[k]) * min(1f, a.dt * if (t > h[k]) 20f else 5f)
        }
        val tint = hsl(hue + 20, 0.75f, 0.55f)
        shader.setFloatUniform("axis", axis)
        shader.setFloatUniform("stretch", 0.18f * field)
        shader.setFloatUniform("dirs", dirs)
        shader.setFloatUniform("h", h)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
        shader.setFloatUniform("reach", (1 + h.max() * 1.1f) * (1 + 0.18f * field) + 0.04f)
        // The sphere is computed in a half-size layer and drawn scaled up: a quarter of the pixels.
        val side = big * ((1 + h.max() * 1.1f) * (1 + 0.18f * field) + 0.05f)
        val px = (side * 2 / SCALE).toInt().coerceAtLeast(2)
        node.setPosition(0, 0, px, px)
        shader.setFloatUniform("center", px / 2f, px / 2f)
        shader.setFloatUniform("R", big / SCALE)
        val rc = node.beginRecording(px, px)
        rc.drawPaint(paint)
        node.endRecording()
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            if (!nc.isHardwareAccelerated) return@drawIntoCanvas
            nc.withTranslation(c.x - side, c.y - side) {
                scale(SCALE, SCALE)
                drawRenderNode(node)
            }
        }

        // Droplets from the tallest spikes on a hard beat, pulled back by the field.
        if (a.kick && a.bass > 0.45f && field > 0.3f && drops.size < 6) {
            val k = (0 until SPIKES).filter { abs(dirs[it * 3 + 2]) < 0.4f }.maxByOrNull { h[it] }
            if (k != null) {
                val dx = dirs[k * 3]
                val dy = dirs[k * 3 + 1]
                val l = sqrt(dx * dx + dy * dy).coerceAtLeast(0.1f)
                val r0 = big * (1 + h[k])
                val sp = w * (0.45f + 0.5f * a.bass)
                drops += Drop(c.x + dx / l * r0, c.y + dy / l * r0, dx / l * sp, dy / l * sp, u * (5 + Random.nextFloat() * 6))
            }
        }
        val iter = drops.iterator()
        while (iter.hasNext()) {
            val d = iter.next()
            val dx = d.x - c.x
            val dy = d.y - c.y
            val pull = 9f + 10 * field
            d.vx += (-dx * pull - d.vx * 1.2f) * a.dt
            d.vy += (-dy * pull - d.vy * 1.2f) * a.dt
            d.x += d.vx * a.dt
            d.y += d.vy * a.dt
            if (sqrt(dx * dx + dy * dy) < big * 1.02f && (dx * d.vx + dy * d.vy) < 0) iter.remove()
        }
        for (d in drops) {
            val q = Offset(d.x, d.y)
            drawCircle(Brush.radialGradient(0f to Color(0xFF2A2D35), 1f to Color(0xFF030304), center = Offset(q.x - d.r * 0.3f, q.y - d.r * 0.3f), radius = d.r * 1.3f), d.r, q)
            drawCircle(Color.White.copy(alpha = 0.7f), d.r * 0.22f, Offset(q.x - d.r * 0.35f, q.y - d.r * 0.35f))
        }
    }

    companion object {
        const val SPIKES = 48
        const val SCALE = 2f

        fun create(): Effect? = runCatching { FerroShader(android.graphics.RuntimeShader(SRC)) }
            .onFailure { android.util.Log.w("Melobox", "ferrofluid shader: " + it.message) }.getOrNull()

        private val SRC = """
            uniform float2 center;
            uniform float R;
            uniform float axis;
            uniform float stretch;
            uniform float3 dirs[48];
            uniform float h[48];
            uniform float3 tint;
            uniform float reach;     // 1 + the tallest spike, with the stretch: nothing lies beyond

            const float W = 0.26;      // a spike's angular half-width at its base
            const float COSW = 0.9664;  // cos(W)

            // How far the surface stands out along unit direction d (in sphere radii, .w) and its
            // gradient along the surface (.xyz), in one pass over the spikes.
            float4 disp(float3 d) {
                float s = 0.0;
                float3 g = float3(0.0);
                for (int k = 0; k < 48; k++) {
                    float hk = h[k];
                    if (hk < 0.003) continue;
                    float c = dot(d, dirs[k]);
                    if (c > COSW) {
                        float ang = acos(min(c, 1.0));
                        float t = 1.0 - ang / W;
                        // Concave flanks and a sharp tip, plus a little fillet at the base.
                        s += hk * (t * t * t + 0.08 * t);
                        float3 v = dirs[k] - c * d;
                        float l = length(v);
                        if (l > 1e-4) g += (hk * (3.0 * t * t + 0.08) / W) * (v / l);
                    }
                }
                return float4(g, s);
            }

            float3 env(float3 r) {
                // A dark studio: a big softbox up left, a coloured floor glow down right, a faint rim light.
                float3 col = float3(0.015, 0.016, 0.02);
                float2 sky = r.xy / (1.0 + max(r.z, 0.0));
                float2 b = abs(sky - float2(-0.42, -0.48)) - float2(0.2, 0.13);
                float box = 1.0 - smoothstep(-0.02, 0.05, max(b.x, b.y));
                col += float3(1.6, 1.62, 1.7) * box;
                col += float3(0.25, 0.28, 0.35) * smoothstep(0.55, 1.0, dot(r, normalize(float3(-0.6, -0.7, 0.4))));
                col += tint * 0.9 * smoothstep(0.35, 1.0, dot(r, normalize(float3(0.65, 0.75, 0.15))));
                col += float3(0.08, 0.09, 0.12) * smoothstep(0.2, 1.0, -r.z);
                return col;
            }

            half4 main(float2 fc) {
                float2 q = fc - center;
                float ca = cos(axis);
                float sa = sin(axis);
                // Undo the stretch along the field axis, into the unit sphere's frame.
                float2 a2 = float2(ca * q.x + sa * q.y, -sa * q.x + ca * q.y);
                a2.x /= (1.0 + stretch);
                a2.y /= (1.0 - stretch * 0.4);
                float2 p = float2(ca * a2.x - sa * a2.y, sa * a2.x + ca * a2.y) / R;
                float rho = length(p);
                if (rho > reach) return half4(0.0);
                float3 n;
                float alpha = 1.0;
                if (rho < 1.0) {
                    float3 d = float3(p, sqrt(1.0 - rho * rho));
                    float4 D = disp(d);
                    n = normalize(d * (1.0 + D.w) - D.xyz);
                } else {
                    float2 u2 = p / rho;
                    float3 d = float3(u2, 0.0);
                    float4 D = disp(d);
                    float edge = (1.0 + D.w - rho) * R;
                    if (edge <= -1.0) return half4(0.0);
                    alpha = clamp(edge + 1.0, 0.0, 1.0);
                    float3 nn = normalize(d * (1.0 + D.w) - D.xyz);
                    n = normalize(float3(nn.xy, 0.25));
                }
                float3 v = float3(0.0, 0.0, 1.0);
                float3 r = 2.0 * n.z * n - v;
                float fres = 0.05 + 0.95 * pow(1.0 - max(n.z, 0.0), 4.0);
                float3 col = float3(0.008, 0.008, 0.01) + env(r) * (0.18 + 0.82 * fres);
                col = col / (1.0 + col * 0.35);
                return half4(half3(col) * alpha, alpha);
            }
        """.trimIndent()
    }
}

