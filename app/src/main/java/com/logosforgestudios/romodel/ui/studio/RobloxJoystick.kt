package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.math.Vec3
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Current normalized input state of [RobloxJoystick].
 *
 * - [forward]: +1f = Forward (up on stick), -1f = Backward (down on stick)
 * - [strafe]:  +1f = Right, -1f = Left
 * - [vertical]: +1f = Up, -1f = Down (when vertical buttons are used)
 */
data class JoystickInput(
    val forward: Float = 0f,
    val strafe: Float = 0f,
    val vertical: Float = 0f,
    val isActive: Boolean = false
)

/**
 * Roblox-style circular virtual thumbstick for smooth 360-degree Forward, Backward,
 * Left, and Right movement in the 3D viewport.
 *
 * Emits continuous per-frame updates via [onMoveFrame] while held so movement continues
 * smoothly even when the thumb is held stationary at an edge.
 *
 * @param modifier Modifier for positioning (e.g. `Modifier.align(Alignment.BottomStart).padding(16.dp)`).
 * @param size Diameter of the outer joystick ring.
 * @param knobSize Diameter of the draggable inner thumb knob.
 * @param deadZone Normalized radius (0..1) below which input snaps to 0.
 * @param showVerticalControls When true, displays compact Up/Down elevation buttons beside the stick.
 * @param onInputChanged Fires whenever the normalized (forward, strafe, vertical) vector changes.
 * @param onMoveFrame Fires every render frame while active with `(forward, strafe, vertical, dtSec)`.
 */
@Composable
fun RobloxJoystick(
    modifier: Modifier = Modifier,
    size: Dp = 128.dp,
    knobSize: Dp = 50.dp,
    deadZone: Float = 0.08f,
    showVerticalControls: Boolean = false,
    onInputChanged: (JoystickInput) -> Unit = {},
    onMoveFrame: (forward: Float, strafe: Float, vertical: Float, dtSec: Float) -> Unit
) {
    val density = LocalDensity.current
    val outerRadiusPx = with(density) { (size / 2).toPx() }
    val knobRadiusPx = with(density) { (knobSize / 2).toPx() }
    val maxTravelPx = (outerRadiusPx - knobRadiusPx * 0.65f).coerceAtLeast(1f)

    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    var isDragging by remember { mutableStateOf(false) }
    var forward by remember { mutableFloatStateOf(0f) }
    var strafe by remember { mutableFloatStateOf(0f) }
    var vertical by remember { mutableFloatStateOf(0f) }

    val latestOnMoveFrame by rememberUpdatedState(onMoveFrame)
    val latestOnInputChanged by rememberUpdatedState(onInputChanged)

    val isActive = isDragging || vertical != 0f

    // Notify discrete state listeners
    LaunchedEffect(forward, strafe, vertical, isActive) {
        latestOnInputChanged(
            JoystickInput(
                forward = forward,
                strafe = strafe,
                vertical = vertical,
                isActive = isActive
            )
        )
    }

    // Continuous 60fps+ movement loop while stick or vertical button is held
    LaunchedEffect(isActive) {
        if (!isActive) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNanos = now
            if (dtSec > 0f && (forward != 0f || strafe != 0f || vertical != 0f)) {
                latestOnMoveFrame(forward, strafe, vertical, dtSec)
            }
        }
    }

    val accentColor = MaterialTheme.colorScheme.primary
    val baseFillColor = Color(0xFF14171F).copy(alpha = if (isDragging) 0.58f else 0.42f)
    val ringBorderColor = if (isDragging) accentColor.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.32f)
    val chevronColor = Color.White.copy(alpha = if (isDragging) 0.55f else 0.30f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .pointerInput(maxTravelPx, deadZone) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val center = Offset(this.size.width / 2f, this.size.height / 2f)

                        fun updateFromPointer(pos: Offset) {
                            val dx = pos.x - center.x
                            val dy = pos.y - center.y
                            val dist = hypot(dx, dy)
                            val clampedDist = dist.coerceAtMost(maxTravelPx)
                            val scale = if (dist > 1e-4f) clampedDist / dist else 0f
                            val cx = dx * scale
                            val cy = dy * scale
                            knobOffset = Offset(cx, cy)

                            val normMag = (clampedDist / maxTravelPx).coerceIn(0f, 1f)
                            if (normMag < deadZone) {
                                strafe = 0f
                                forward = 0f
                            } else {
                                val rescaled = (normMag - deadZone) / (1f - deadZone)
                                val dirX = if (dist > 1e-4f) dx / dist else 0f
                                val dirY = if (dist > 1e-4f) dy / dist else 0f
                                strafe = (dirX * rescaled).coerceIn(-1f, 1f)
                                // Up on screen (negative Y) = Forward (+1f)
                                forward = (-dirY * rescaled).coerceIn(-1f, 1f)
                            }
                        }

                        isDragging = true
                        down.consume()
                        updateFromPointer(down.position)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
                            change.consume()
                            updateFromPointer(change.position)
                        }

                        isDragging = false
                        knobOffset = Offset.Zero
                        forward = 0f
                        strafe = 0f
                    }
                }
        ) {
            Canvas(modifier = Modifier.size(size)) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val outerR = this.size.minDimension / 2f - 2.dp.toPx()

                // Outer translucent base pad
                drawCircle(
                    color = baseFillColor,
                    radius = outerR,
                    center = center
                )

                // Outer ring border
                drawCircle(
                    color = ringBorderColor,
                    radius = outerR,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                // Inner subtle guide ring
                drawCircle(
                    color = Color.White.copy(alpha = 0.10f),
                    radius = outerR * 0.55f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Directional chevrons (Forward, Backward, Left, Right)
                val arrowDist = outerR * 0.78f
                val arrowSize = 5.dp.toPx()
                drawChevron(center + Offset(0f, -arrowDist), arrowSize, 0f, chevronColor)      // Forward
                drawChevron(center + Offset(0f, arrowDist), arrowSize, 180f, chevronColor)     // Backward
                drawChevron(center + Offset(-arrowDist, 0f), arrowSize, -90f, chevronColor)    // Left
                drawChevron(center + Offset(arrowDist, 0f), arrowSize, 90f, chevronColor)      // Right

                // Draggable Roblox-style inner thumb knob
                val knobCenter = center + knobOffset
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (isDragging) 0.92f else 0.72f),
                            if (isDragging) accentColor.copy(alpha = 0.78f) else Color(0xFFB8C0CC).copy(alpha = 0.55f)
                        ),
                        center = knobCenter - Offset(knobRadiusPx * 0.2f, knobRadiusPx * 0.2f),
                        radius = knobRadiusPx * 1.25f
                    ),
                    radius = knobRadiusPx,
                    center = knobCenter
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (isDragging) 0.95f else 0.55f),
                    radius = knobRadiusPx,
                    center = knobCenter,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        if (showVerticalControls) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                HoldButton(
                    label = "▲",
                    activeColor = accentColor,
                    onHoldChange = { pressed -> vertical = if (pressed) 1f else if (vertical > 0f) 0f else vertical }
                )
                HoldButton(
                    label = "▼",
                    activeColor = accentColor,
                    onHoldChange = { pressed -> vertical = if (pressed) -1f else if (vertical < 0f) 0f else vertical }
                )
            }
        }
    }
}

@Composable
private fun HoldButton(
    label: String,
    activeColor: Color,
    onHoldChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Surface(
        shape = CircleShape,
        color = if (pressed) activeColor.copy(alpha = 0.75f) else Color(0xFF14171F).copy(alpha = 0.48f),
        modifier = Modifier
            .size(38.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    onHoldChange(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                        change.consume()
                    }
                    pressed = false
                    onHoldChange(false)
                }
            }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(2.dp)) {
            Text(
                text = label,
                color = Color.White.copy(alpha = if (pressed) 1f else 0.8f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChevron(
    tip: Offset,
    size: Float,
    angleDeg: Float,
    color: Color
) {
    val rad = Math.toRadians(angleDeg.toDouble())
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()

    fun rot(x: Float, y: Float): Offset = Offset(
        tip.x + x * cosA - y * sinA,
        tip.y + x * sinA + y * cosA
    )

    val p0 = rot(-size, size * 0.85f)
    val p1 = rot(0f, -size * 0.5f)
    val p2 = rot(size, size * 0.85f)

    val path = Path().apply {
        moveTo(p0.x, p0.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
    }
    drawPath(path = path, color = color, style = Stroke(width = 1.8.dp.toPx()))
}

/**
 * Helper to convert Roblox joystick inputs into a world-space [Vec3] movement delta
 * relative to the camera's current yaw (and optionally pitch).
 *
 * Uses right-handed Y-up coordinates (matches Filament / glTF / Roblox):
 * - Forward moves along where the camera is looking
 * - Right moves perpendicular to the right of the camera
 * - Up/Down moves along world Y
 */
object JoystickCameraMath {

    fun computeMoveDelta(
        yawRad: Float,
        pitchRad: Float = 0f,
        forward: Float,
        strafe: Float,
        vertical: Float = 0f,
        moveSpeed: Float = 6.0f,
        dtSec: Float,
        flyAlongPitch: Boolean = false
    ): Vec3 {
        val fwdX = -sin(yawRad) * if (flyAlongPitch) cos(pitchRad) else 1f
        val fwdY = if (flyAlongPitch) sin(pitchRad) else 0f
        val fwdZ = -cos(yawRad) * if (flyAlongPitch) cos(pitchRad) else 1f

        val rightX = cos(yawRad)
        val rightZ = -sin(yawRad)

        val step = moveSpeed * dtSec
        return Vec3(
            x = (fwdX * forward + rightX * strafe) * step,
            y = (fwdY * forward + vertical) * step,
            z = (fwdZ * forward + rightZ * strafe) * step
        )
    }
}
