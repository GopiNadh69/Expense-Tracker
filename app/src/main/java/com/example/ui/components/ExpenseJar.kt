package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.model.ExpenseCategory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class PieSliceData(
    val category: ExpenseCategory,
    val amount: Double,
    val percentage: Float,
    val color: Color
)

data class JarBallSpec(
    val id: Int,
    val category: ExpenseCategory,
    val color: Color,
    val radiusDp: Float,
    val amount: Double,
    val percentage: Float
)

internal fun generateJarBalls(
    slices: List<PieSliceData>,
    targetTotalBalls: Int = 20
): List<JarBallSpec> {
    val validSlices = slices.filter { it.percentage > 0f && it.amount > 0.0 }
    if (validSlices.isEmpty()) return emptyList()

    val effectiveTotal = max(targetTotalBalls, validSlices.size)
    val remainingSlots = (effectiveTotal - validSlices.size).coerceAtLeast(0)
    val percentageSum = validSlices.sumOf { it.percentage.toDouble() }.coerceAtLeast(0.0001)

    // Guarantee at least 1 ball per active category, distribute rest proportionally
    val rawExtras = validSlices.map { slice ->
        remainingSlots * (slice.percentage.toDouble() / percentageSum)
    }
    val counts = rawExtras.map { 1 + it.toInt() }.toMutableList()
    var leftover = effectiveTotal - counts.sum()
    if (leftover > 0) {
        val remainders = rawExtras.mapIndexed { index, value ->
            index to (value - value.toInt())
        }.sortedByDescending { it.second }
        for (i in 0 until min(leftover, remainders.size)) {
            counts[remainders[i].first] += 1
        }
    }

    val specs = mutableListOf<JarBallSpec>()
    var nextId = 0
    validSlices.forEachIndexed { index, slice ->
        val count = counts[index]
        val normalizedShare = (slice.percentage / percentageSum.toFloat()).coerceIn(0f, 1f)
        // Compact marble radii sized to stack cleanly inside a phone-friendly jar
        val radiusDp = (10.5f + normalizedShare * 4.0f).coerceIn(10.5f, 14.5f)
        repeat(count) {
            specs.add(
                JarBallSpec(
                    id = nextId++,
                    category = slice.category,
                    color = slice.color,
                    radiusDp = radiusDp,
                    amount = slice.amount,
                    percentage = slice.percentage
                )
            )
        }
    }
    return specs
}

private class JarBallBody(
    val spec: JarBallSpec,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radiusPx: Float
)

private data class JarBounds(
    val bodyLeft: Float,
    val bodyTop: Float,
    val bodyRight: Float,
    val bodyBottom: Float,
    val cornerRadius: Float,
    val neckLeft: Float,
    val neckRight: Float,
    val neckTop: Float,
    val lidRect: Rect
)

private fun computeJarBounds(width: Float, height: Float, density: Float): JarBounds {
    val lidHeight = 13f * density
    val neckHeight = 12f * density
    val topPadding = 6f * density
    val bottomPadding = 10f * density

    val jarWidth = min(width * 0.58f, 184f * density).coerceAtLeast(126f * density)
    val bodyLeft = (width - jarWidth) / 2f
    val bodyRight = bodyLeft + jarWidth

    val lidTop = topPadding
    val neckTop = lidTop + lidHeight
    val bodyTop = neckTop + neckHeight
    val bodyBottom = (height - bottomPadding).coerceAtLeast(bodyTop + 100f * density)
    val cornerRadius = min(jarWidth * 0.17f, 28f * density)

    val neckInset = jarWidth * 0.15f
    val neckLeft = bodyLeft + neckInset
    val neckRight = bodyRight - neckInset

    val lidInset = neckInset * 0.65f
    val lidRect = Rect(
        left = bodyLeft + lidInset,
        top = lidTop,
        right = bodyRight - lidInset,
        bottom = neckTop + 2f * density
    )

    return JarBounds(
        bodyLeft = bodyLeft,
        bodyTop = bodyTop,
        bodyRight = bodyRight,
        bodyBottom = bodyBottom,
        cornerRadius = cornerRadius,
        neckLeft = neckLeft,
        neckRight = neckRight,
        neckTop = neckTop,
        lidRect = lidRect
    )
}

@Composable
fun InteractiveExpenseJar(
    slices: List<PieSliceData>,
    totalAmount: Double,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current.density

    var selectedCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var physicsActive by remember { mutableStateOf(true) }

    val ballSpecs = remember(slices) { generateJarBalls(slices) }
    val bodies = remember { mutableStateListOf<JarBallBody>() }

    // Keep selectedCategory valid if timeframe/data changes
    LaunchedEffect(slices) {
        if (selectedCategory != null && slices.none { it.category == selectedCategory }) {
            selectedCategory = null
        }
    }

    // Spawn or update balls whenever data or canvas dimensions change
    LaunchedEffect(ballSpecs, canvasSize) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@LaunchedEffect
        val bounds = computeJarBounds(canvasSize.width.toFloat(), canvasSize.height.toFloat(), density)
        val innerWidth = (bounds.bodyRight - bounds.bodyLeft) - 16f * density
        val centerX = (bounds.bodyLeft + bounds.bodyRight) / 2f

        bodies.clear()
        val rng = Random(ballSpecs.size * 31 + totalAmount.roundToInt())
        val cols = 4
        val spacing = (innerWidth * 0.72f) / cols

        ballSpecs.forEachIndexed { idx, spec ->
            val radiusPx = spec.radiusDp * density
            val col = idx % cols
            val row = idx / cols
            val startX = centerX + (col - (cols - 1) / 2f) * spacing + (rng.nextFloat() - 0.5f) * 8f * density
            val startY = (bounds.bodyTop + radiusPx + 8f * density + row * (radiusPx * 1.45f))
                .coerceAtMost(bounds.bodyBottom - radiusPx - 6f * density)
            bodies.add(
                JarBallBody(
                    spec = spec,
                    x = startX.coerceIn(bounds.bodyLeft + radiusPx + 6f, bounds.bodyRight - radiusPx - 6f),
                    y = startY,
                    vx = (rng.nextFloat() - 0.5f) * 240f * density,
                    vy = rng.nextFloat() * 60f * density,
                    radiusPx = radiusPx
                )
            )
        }
        physicsActive = true
        frameTick++
    }

    // Frame-driven 2D rigid-circle physics simulation inside the jar
    LaunchedEffect(physicsActive, canvasSize) {
        if (!physicsActive || canvasSize.width <= 0 || canvasSize.height <= 0 || bodies.isEmpty()) {
            return@LaunchedEffect
        }
        val bounds = computeJarBounds(canvasSize.width.toFloat(), canvasSize.height.toFloat(), density)
        val wallInset = 5f * density
        val minX = bounds.bodyLeft + wallInset
        val maxX = bounds.bodyRight - wallInset
        val minY = bounds.bodyTop + wallInset
        val maxY = bounds.bodyBottom - wallInset

        val gravity = 1550f * density
        val restitution = 0.44f
        val friction = 0.985f

        var lastNanos = 0L
        var calmFrames = 0

        while (physicsActive) {
            withFrameNanos { nanos ->
                if (lastNanos == 0L) {
                    lastNanos = nanos
                    return@withFrameNanos
                }
                val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.028f)
                lastNanos = nanos

                // 1. Integrate gravity and motion
                for (i in 0 until bodies.size) {
                    val b = bodies[i]
                    b.vy += gravity * dt
                    b.vx *= friction
                    b.vy *= 0.996f
                    b.x += b.vx * dt
                    b.y += b.vy * dt
                }

                // 2. Iterative circle-circle and jar-wall collision solver (4 passes for stable stacking)
                repeat(4) {
                    for (i in 0 until bodies.size) {
                        val a = bodies[i]
                        for (j in i + 1 until bodies.size) {
                            val b = bodies[j]
                            val dx = b.x - a.x
                            val dy = b.y - a.y
                            val minDist = a.radiusPx + b.radiusPx + 1.5f
                            val distSq = dx * dx + dy * dy
                            if (distSq < minDist * minDist) {
                                val dist = sqrt(distSq).coerceAtLeast(0.001f)
                                val nx = dx / dist
                                val ny = dy / dist
                                val overlap = minDist - dist

                                // Separate circles equally
                                val correction = overlap * 0.5f
                                a.x -= nx * correction
                                a.y -= ny * correction
                                b.x += nx * correction
                                b.y += ny * correction

                                // Relative velocity impulse along normal
                                val rvx = b.vx - a.vx
                                val rvy = b.vy - a.vy
                                val velAlongNormal = rvx * nx + rvy * ny
                                if (velAlongNormal < 0f) {
                                    val impulse = -(1f + restitution) * velAlongNormal * 0.5f
                                    a.vx -= impulse * nx
                                    a.vy -= impulse * ny
                                    b.vx += impulse * nx
                                    b.vy += impulse * ny
                                }
                            }
                        }

                        // Jar wall containment
                        if (a.x - a.radiusPx < minX) {
                            a.x = minX + a.radiusPx
                            if (a.vx < 0f) a.vx = -a.vx * restitution
                        } else if (a.x + a.radiusPx > maxX) {
                            a.x = maxX - a.radiusPx
                            if (a.vx > 0f) a.vx = -a.vx * restitution
                        }

                        if (a.y + a.radiusPx > maxY) {
                            a.y = maxY - a.radiusPx
                            if (a.vy > 0f) a.vy = -a.vy * restitution
                            a.vx *= 0.94f
                        } else if (a.y - a.radiusPx < minY) {
                            a.y = minY + a.radiusPx
                            if (a.vy < 0f) a.vy = -a.vy * restitution
                        }

                        // Keep balls inside rounded bottom-left and bottom-right glass corners
                        val innerCornerR = (bounds.cornerRadius - wallInset).coerceAtLeast(a.radiusPx + 2f)
                        val leftCornerCx = minX + innerCornerR
                        val rightCornerCx = maxX - innerCornerR
                        val cornerCy = maxY - innerCornerR

                        if (a.y > cornerCy && a.x < leftCornerCx) {
                            val dx = a.x - leftCornerCx
                            val dy = a.y - cornerCy
                            val dist = hypot(dx, dy).coerceAtLeast(0.001f)
                            val maxAllowed = innerCornerR - a.radiusPx
                            if (dist > maxAllowed && maxAllowed > 0f) {
                                val nx = dx / dist
                                val ny = dy / dist
                                a.x = leftCornerCx + nx * maxAllowed
                                a.y = cornerCy + ny * maxAllowed
                                val vn = a.vx * nx + a.vy * ny
                                if (vn > 0f) {
                                    a.vx -= (1f + restitution) * vn * nx
                                    a.vy -= (1f + restitution) * vn * ny
                                }
                            }
                        } else if (a.y > cornerCy && a.x > rightCornerCx) {
                            val dx = a.x - rightCornerCx
                            val dy = a.y - cornerCy
                            val dist = hypot(dx, dy).coerceAtLeast(0.001f)
                            val maxAllowed = innerCornerR - a.radiusPx
                            if (dist > maxAllowed && maxAllowed > 0f) {
                                val nx = dx / dist
                                val ny = dy / dist
                                a.x = rightCornerCx + nx * maxAllowed
                                a.y = cornerCy + ny * maxAllowed
                                val vn = a.vx * nx + a.vy * ny
                                if (vn > 0f) {
                                    a.vx -= (1f + restitution) * vn * nx
                                    a.vy -= (1f + restitution) * vn * ny
                                }
                            }
                        }
                    }
                }

                // 3. Sleep check so settled marbles stay crisp without micro-jitter
                var maxSpeed = 0f
                for (i in 0 until bodies.size) {
                    val b = bodies[i]
                    val speed = hypot(b.vx, b.vy)
                    if (speed > maxSpeed) maxSpeed = speed
                }
                if (maxSpeed < 12f * density) {
                    calmFrames++
                    if (calmFrames > 35) {
                        for (i in 0 until bodies.size) {
                            bodies[i].vx = 0f
                            bodies[i].vy = 0f
                        }
                        physicsActive = false
                    }
                } else {
                    calmFrames = 0
                }

                frameTick++
            }
        }
    }

    fun boostCategory(category: ExpenseCategory?) {
        val rng = Random(System.nanoTime())
        for (i in 0 until bodies.size) {
            val b = bodies[i]
            if (category == null || b.spec.category == category) {
                b.vy -= (340f + rng.nextFloat() * 240f) * density
                b.vx += (rng.nextFloat() - 0.5f) * 280f * density
            }
        }
        physicsActive = true
        frameTick++
    }

    fun shakeJar() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val rng = Random(System.nanoTime())
        for (i in 0 until bodies.size) {
            val b = bodies[i]
            b.vy = -(520f + rng.nextFloat() * 440f) * density
            b.vx = (rng.nextFloat() - 0.5f) * 760f * density
        }
        physicsActive = true
        frameTick++
    }

    val outlineColor = MaterialTheme.colorScheme.outline
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface

    if (slices.isEmpty() || totalAmount <= 0.0) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val emptyJarHeight = (maxWidth * 0.50f).coerceIn(160.dp, 185.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(emptyJarHeight),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "Empty spending jar" }
                ) {
                    val bounds = computeJarBounds(size.width, size.height, this.density)
                    drawGlassJarBack(bounds, surfaceVariantColor, outlineColor)
                    drawGlassJarFront(bounds, outlineColor, surfaceVariantColor, primaryColor)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 20.dp, start = 40.dp, end = 40.dp)
                ) {
                    Text(
                        text = "Jar is empty",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Add expenses manually, via bank SMS, or scan receipts to fill the jar",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        return
    }

    val activeSlice = selectedCategory?.let { cat -> slices.firstOrNull { it.category == cat } }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Readout Header + Shake Control
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (activeSlice != null) {
                    activeSlice.color.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeSlice != null) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(activeSlice.color)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSlice?.category?.displayName ?: "Total Spent",
                            style = MaterialTheme.typography.labelMedium,
                            color = activeSlice?.color ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = "₹${String.format(Locale.US, "%.2f", activeSlice?.amount ?: totalAmount)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (activeSlice != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "(${String.format(Locale.US, "%.1f", activeSlice.percentage * 100f)}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (activeSlice != null) {
                        IconButton(
                            onClick = { selectedCategory = null },
                            modifier = Modifier.testTag("clear_jar_selection_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear selected category",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            FilledTonalButton(
                onClick = { shakeJar() },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("shake_jar_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Vibration,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Shake",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Interactive Glass Jar Canvas (responsive to available phone width)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            val jarCanvasHeight = (maxWidth * 0.56f).coerceIn(184.dp, 212.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(jarCanvasHeight),
                contentAlignment = Alignment.Center
            ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("expense_jar_canvas")
                    .semantics {
                        contentDescription = "Interactive spending jar with colored category balls. Tap a ball or drag inside the jar to stir."
                    }
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(ballSpecs) {
                        detectTapGestures { tapOffset ->
                            // Hit test from top-drawn ball backwards
                            var hit: JarBallBody? = null
                            for (i in bodies.size - 1 downTo 0) {
                                val b = bodies[i]
                                if (hypot(tapOffset.x - b.x, tapOffset.y - b.y) <= b.radiusPx * 1.25f) {
                                    hit = b
                                    break
                                }
                            }
                            if (hit != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val nextCategory = if (selectedCategory == hit.spec.category) {
                                    null
                                } else {
                                    hit.spec.category
                                }
                                selectedCategory = nextCategory
                                boostCategory(nextCategory ?: hit.spec.category)
                            } else {
                                selectedCategory = null
                                // Gentle tap nudge to balls closest to tap
                                for (i in 0 until bodies.size) {
                                    val b = bodies[i]
                                    val dx = b.x - tapOffset.x
                                    val dy = b.y - tapOffset.y
                                    val d = hypot(dx, dy).coerceAtLeast(1f)
                                    if (d < 120f * density) {
                                        val push = (1f - d / (120f * density)) * 280f * density
                                        b.vx += (dx / d) * push
                                        b.vy -= abs(dy / d) * push + 140f * density
                                    }
                                }
                                physicsActive = true
                                frameTick++
                            }
                        }
                    }
                    .pointerInput(ballSpecs) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val pos = change.position
                            val influenceRadius = 90f * density
                            for (i in 0 until bodies.size) {
                                val b = bodies[i]
                                val d = hypot(b.x - pos.x, b.y - pos.y)
                                if (d < influenceRadius) {
                                    val strength = (1f - d / influenceRadius).coerceIn(0.2f, 1f)
                                    b.vx += dragAmount.x * 26f * strength
                                    b.vy += dragAmount.y * 26f * strength - 25f * density * strength
                                }
                            }
                            physicsActive = true
                            frameTick++
                        }
                    }
            ) {
                // Read frameTick inside draw scope so animation invalidates draw without recomposing parent
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val bounds = computeJarBounds(size.width, size.height, this.density)

                // 1. Soft shelf shadow under jar
                drawOval(
                    color = outlineColor.copy(alpha = 0.14f),
                    topLeft = Offset(bounds.bodyLeft + 10.dp.toPx(), bounds.bodyBottom - 4.dp.toPx()),
                    size = Size(
                        (bounds.bodyRight - bounds.bodyLeft) - 20.dp.toPx(),
                        12.dp.toPx()
                    )
                )

                // 2. Jar interior backdrop
                drawGlassJarBack(bounds, surfaceVariantColor, outlineColor)

                // 3. Clipped glossy marbles inside jar
                val interiorPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = bounds.bodyLeft + 3.dp.toPx(),
                            top = bounds.bodyTop + 2.dp.toPx(),
                            right = bounds.bodyRight - 3.dp.toPx(),
                            bottom = bounds.bodyBottom - 3.dp.toPx(),
                            cornerRadius = CornerRadius(
                                (bounds.cornerRadius - 3.dp.toPx()).coerceAtLeast(8.dp.toPx())
                            )
                        )
                    )
                }

                clipPath(interiorPath) {
                    val sel = selectedCategory
                    for (i in 0 until bodies.size) {
                        val b = bodies[i]
                        val isSelected = sel == b.spec.category
                        val isDimmed = sel != null && !isSelected
                        val alpha = if (isDimmed) 0.34f else 1f

                        val baseColor = b.spec.color.copy(alpha = alpha)
                        val highlightColor = lerp(b.spec.color, Color.White, 0.58f).copy(alpha = alpha)
                        val shadowColor = lerp(b.spec.color, Color.Black, 0.32f).copy(alpha = alpha)

                        if (isSelected) {
                            drawCircle(
                                color = surfaceColor,
                                radius = b.radiusPx + 2.5.dp.toPx(),
                                center = Offset(b.x, b.y)
                            )
                            drawCircle(
                                color = b.spec.color.copy(alpha = 0.55f),
                                radius = b.radiusPx + 4.dp.toPx(),
                                center = Offset(b.x, b.y),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }

                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(highlightColor, baseColor, shadowColor),
                                center = Offset(
                                    b.x - b.radiusPx * 0.32f,
                                    b.y - b.radiusPx * 0.32f
                                ),
                                radius = b.radiusPx * 1.35f
                            ),
                            radius = b.radiusPx,
                            center = Offset(b.x, b.y)
                        )

                        // Tiny glossy specular dot
                        drawCircle(
                            color = Color.White.copy(alpha = if (isDimmed) 0.22f else 0.55f),
                            radius = b.radiusPx * 0.2f,
                            center = Offset(b.x - b.radiusPx * 0.34f, b.y - b.radiusPx * 0.34f)
                        )
                    }
                }

                // 4. Glass reflections, rim, neck & lid
                drawGlassJarFront(bounds, outlineColor, surfaceVariantColor, primaryColor)
            }
            }
        }

        Text(
            text = "Tap a ball to inspect • Drag to stir • Shake to bounce",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Interactive 2-column Category Legend
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            slices.chunked(2).forEach { rowSlices ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowSlices.forEach { slice ->
                        val isSelected = selectedCategory == slice.category
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) {
                                        slice.color.copy(alpha = 0.14f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .border(
                                    width = if (isSelected) 1.dp else 0.dp,
                                    color = if (isSelected) slice.color.copy(alpha = 0.5f) else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val next = if (isSelected) null else slice.category
                                    selectedCategory = next
                                    boostCategory(next ?: slice.category)
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("jar_legend_${slice.category.name.lowercase(Locale.US)}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Canvas(modifier = Modifier.size(11.dp)) {
                                drawCircle(color = slice.color)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = slice.category.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${String.format(Locale.US, "%.1f", slice.percentage * 100f)}%",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) slice.color else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (rowSlices.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassJarBack(
    bounds: JarBounds,
    surfaceVariantColor: Color,
    outlineColor: Color
) {
    // Glass neck fill
    drawRect(
        color = surfaceVariantColor.copy(alpha = 0.25f),
        topLeft = Offset(bounds.neckLeft, bounds.neckTop),
        size = Size(bounds.neckRight - bounds.neckLeft, bounds.bodyTop - bounds.neckTop + 4.dp.toPx())
    )

    // Main jar body fill
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                surfaceVariantColor.copy(alpha = 0.18f),
                surfaceVariantColor.copy(alpha = 0.34f)
            ),
            startY = bounds.bodyTop,
            endY = bounds.bodyBottom
        ),
        topLeft = Offset(bounds.bodyLeft, bounds.bodyTop),
        size = Size(bounds.bodyRight - bounds.bodyLeft, bounds.bodyBottom - bounds.bodyTop),
        cornerRadius = CornerRadius(bounds.cornerRadius)
    )

    // Subtle neck collar line
    drawLine(
        color = outlineColor.copy(alpha = 0.2f),
        start = Offset(bounds.neckLeft, bounds.bodyTop),
        end = Offset(bounds.neckRight, bounds.bodyTop),
        strokeWidth = 1.5.dp.toPx()
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassJarFront(
    bounds: JarBounds,
    outlineColor: Color,
    surfaceVariantColor: Color,
    primaryColor: Color
) {
    val jarWidth = bounds.bodyRight - bounds.bodyLeft
    val jarHeight = bounds.bodyBottom - bounds.bodyTop

    // Vertical left specular glass highlight
    drawLine(
        color = Color.White.copy(alpha = 0.42f),
        start = Offset(bounds.bodyLeft + jarWidth * 0.11f, bounds.bodyTop + bounds.cornerRadius * 0.65f),
        end = Offset(bounds.bodyLeft + jarWidth * 0.11f, bounds.bodyBottom - bounds.cornerRadius * 0.65f),
        strokeWidth = 5.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White.copy(alpha = 0.22f),
        start = Offset(bounds.bodyRight - jarWidth * 0.08f, bounds.bodyTop + bounds.cornerRadius),
        end = Offset(bounds.bodyRight - jarWidth * 0.08f, bounds.bodyBottom - bounds.cornerRadius),
        strokeWidth = 2.5.dp.toPx(),
        cap = StrokeCap.Round
    )

    // Crisp outer glass jar silhouette
    val jarPath = Path().apply {
        val neckTop = bounds.neckTop
        val bodyTop = bounds.bodyTop
        val bodyLeft = bounds.bodyLeft
        val bodyRight = bounds.bodyRight
        val bodyBottom = bounds.bodyBottom
        val cr = bounds.cornerRadius

        moveTo(bounds.neckLeft, neckTop)
        lineTo(bounds.neckLeft, bodyTop - 4.dp.toPx())
        quadraticTo(bounds.neckLeft, bodyTop, bodyLeft + cr * 0.65f, bodyTop)
        quadraticTo(bodyLeft, bodyTop, bodyLeft, bodyTop + cr * 0.65f)
        lineTo(bodyLeft, bodyBottom - cr)
        quadraticTo(bodyLeft, bodyBottom, bodyLeft + cr, bodyBottom)
        lineTo(bodyRight - cr, bodyBottom)
        quadraticTo(bodyRight, bodyBottom, bodyRight, bodyBottom - cr)
        lineTo(bodyRight, bodyTop + cr * 0.65f)
        quadraticTo(bodyRight, bodyTop, bodyRight - cr * 0.65f, bodyTop)
        quadraticTo(bounds.neckRight, bodyTop, bounds.neckRight, bodyTop - 4.dp.toPx())
        lineTo(bounds.neckRight, neckTop)
    }

    drawPath(
        path = jarPath,
        color = outlineColor.copy(alpha = 0.55f),
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
    )

    // Screw-top lid
    val lid = bounds.lidRect
    drawRoundRect(
        brush = Brush.horizontalGradient(
            colors = listOf(
                lerp(primaryColor, surfaceVariantColor, 0.45f),
                lerp(primaryColor, Color.White, 0.35f),
                lerp(primaryColor, surfaceVariantColor, 0.55f)
            ),
            startX = lid.left,
            endX = lid.right
        ),
        topLeft = lid.topLeft,
        size = lid.size,
        cornerRadius = CornerRadius(6.dp.toPx())
    )
    drawRoundRect(
        color = outlineColor.copy(alpha = 0.55f),
        topLeft = lid.topLeft,
        size = lid.size,
        cornerRadius = CornerRadius(6.dp.toPx()),
        style = Stroke(width = 1.6.dp.toPx())
    )
}
