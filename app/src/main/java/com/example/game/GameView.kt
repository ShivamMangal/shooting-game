package com.example.game

import android.util.Log
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
fun MainGameScreen(
    engine: GameEngine,
    onBackToMenu: () -> Unit
) {
    val playMode by engine.gameMode.collectAsState()
    val matchTimer by engine.matchTimer.collectAsState()
    val winner by engine.gameWinner.collectAsState()
    
    val focusRequester = remember { FocusRequester() }
    
    // Joystick touch coordinates
    var moveJoystickCenter by remember { mutableStateOf(Offset.Zero) }
    var moveJoystickInput by remember { mutableStateOf(Offset.Zero) }
    var isMovingJoystickActive by remember { mutableStateOf(false) }

    var aimJoystickCenter by remember { mutableStateOf(Offset.Zero) }
    var aimJoystickInput by remember { mutableStateOf(Offset.Zero) }
    var isAimingJoystickActive by remember { mutableStateOf(false) }

    val volumeState = remember { mutableStateOf(SoundEngine.isMuted()) }

    // Breathing float effect for pickups
    val infiniteTransition = rememberInfiniteTransition(label = "pickups")
    val pickupFloatOffset by infiniteTransition.animateFloat(
        initialValue = -6f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pickups_float"
    )

    // Keyboard controls cache
    val activeKeys = remember { mutableStateListOf<Key>() }

    LaunchedEffect(playMode) {
        if (playMode == GamePlayMode.Skirmish || playMode == GamePlayMode.ClientMultiplayer || playMode == GamePlayMode.HostMultiplayer) {
            focusRequester.requestFocus()
        }
    }

    // Keyboard states integration
    LaunchedEffect(activeKeys.size) {
        val player = engine.localPlayer ?: return@LaunchedEffect
        if (player.isDead) return@LaunchedEffect
        
        var vx = 0f
        var vy = 0f
        val speed = 5.5f

        if (Key.W in activeKeys || Key.DirectionUp in activeKeys) vy -= speed
        if (Key.S in activeKeys || Key.DirectionDown in activeKeys) vy += speed
        if (Key.A in activeKeys || Key.DirectionLeft in activeKeys) vx -= speed
        if (Key.D in activeKeys || Key.DirectionRight in activeKeys) vx += speed

        player.vx = vx
        player.vy = vy
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0B))
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                val key = keyEvent.key
                when (keyEvent.type) {
                    KeyEventType.KeyDown -> {
                        if (key == Key.R) {
                            // Manual reload shortcut
                            engine.localPlayer?.let { p ->
                                if (p.ammo < p.currentWeapon.ammoCapacity && p.reloadTimerMs <= 0) {
                                    p.reloadTimerMs = p.currentWeapon.reloadTimeMs
                                    SoundEngine.playReload()
                                }
                            }
                        }
                        if (key == Key.One || key == Key.Two || key == Key.Three || key == Key.Four || key == Key.Five) {
                            val idx = when (key) {
                                Key.One -> 0
                                Key.Two -> 1
                                Key.Three -> 2
                                Key.Four -> 3
                                Key.Five -> 4
                                else -> 0
                            }
                            engine.localPlayer?.let { p ->
                                val w = WeaponType.values()[idx]
                                p.currentWeapon = w
                                p.ammo = w.ammoCapacity
                                SoundEngine.playReload()
                            }
                        }
                        if (key !in activeKeys) {
                            activeKeys.add(key)
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        activeKeys.remove(key)
                        // Stop movement if no moves pressed
                        if (activeKeys.none { it in listOf(Key.W, Key.A, Key.S, Key.D, Key.DirectionUp, Key.DirectionLeft, Key.DirectionDown, Key.DirectionRight) }) {
                            engine.localPlayer?.let {
                                if (!isMovingJoystickActive) {
                                    it.vx = 0f
                                    it.vy = 0f
                                }
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        // Human player anchor
        val primaryPlayer = engine.localPlayer

        if (primaryPlayer != null) {
            // Main game canvas drawing Arena elements with responsive Cam offset translation
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 80.dp, bottom = 145.dp, start = 12.dp, end = 12.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0D0D0F))
                    .border(1.5.dp, Color(0xFF1E293B), RoundedCornerShape(24.dp))
                    .pointerInput(Unit) {
                        // Desktop Mouse aiming action
                        detectTapGestures(
                            onPress = { offset ->
                                val p = engine.localPlayer
                                if (p != null && !p.isDead) {
                                    // Calculate center of screen
                                    val centerX = size.width / 2f
                                    val centerY = size.height / 2f
                                    val dx = offset.x - centerX
                                    val dy = offset.y - centerY
                                    p.angle = (atan2(dy, dx) * 180 / Math.PI).toFloat()
                                    engine.triggerShootCommand(p)
                                }
                            }
                        )
                    }
            ) {
                val viewportW = constraints.maxWidth.toFloat()
                val viewportH = constraints.maxHeight.toFloat()

                // Smooth following Cam
                val camX = (primaryPlayer.x - viewportW / 2).coerceIn(0f, GameConfig.ARENA_WIDTH - viewportW)
                val camY = (primaryPlayer.y - viewportH / 2).coerceIn(0f, GameConfig.ARENA_HEIGHT - viewportH)

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val scaleX = size.width / viewportW
                    val scaleY = size.height / viewportH
                    
                    // Draw glowing cyber background grid
                    drawCyberGrid(camX, camY, size)

                    // Draw Obstacles
                    engine.obstacles.forEach { obstacle ->
                        val screenX = obstacle.x - camX
                        val screenY = obstacle.y - camY
                        
                        // Draw outer neon border glow
                        drawRoundRect(
                            color = Color(0xFF38BDF8).copy(alpha = 0.2f),
                            topLeft = Offset(screenX - 4f, screenY - 4f),
                            size = Size(obstacle.width + 8f, obstacle.height + 8f),
                            cornerRadius = CornerRadius(12f, 12f),
                            style = Stroke(3f)
                        )
                        
                        // Solid inner wall body
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color(0xFF0F172A), Color(0xFF1E293B))
                            ),
                            topLeft = Offset(screenX, screenY),
                            size = Size(obstacle.width, obstacle.height),
                            cornerRadius = CornerRadius(10f, 10f)
                        )
                    }

                    // Draw Spawn Pickup Pads
                    engine.pickups.forEach { pad ->
                        val screenX = pad.x - camX
                        val screenY = pad.y - camY
                        
                        // Glowing base halo pad
                        drawCircle(
                            color = pad.type.color.copy(alpha = 0.15f),
                            radius = pad.radius * 1.5f,
                            center = Offset(screenX, screenY)
                        )
                        drawCircle(
                            color = pad.type.color.copy(alpha = 0.4f),
                            radius = pad.radius,
                            center = Offset(screenX, screenY),
                            style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f))
                        )

                        if (pad.active) {
                            // Floating item with hover bouncing
                            val floatY = screenY + pickupFloatOffset
                            
                            drawCircle(
                                color = pad.type.color,
                                radius = 14f,
                                center = Offset(screenX, floatY)
                            )
                            
                            // Draw inner geometric detail symbol or weapon icon
                            drawCircle(
                                color = Color.White,
                                radius = 7f,
                                center = Offset(screenX, floatY),
                                style = Stroke(2f)
                            )
                        } else {
                            // Pad is empty, draw reload progress loop
                            val percent = 1f - (pad.respawnTimerMs.toFloat() / 15000f).coerceIn(0f, 1f)
                            drawArc(
                                color = Color.Gray.copy(alpha = 0.4f),
                                startAngle = -90f,
                                sweepAngle = 360f * percent,
                                useCenter = false,
                                topLeft = Offset(screenX - 10f, screenY - 10f),
                                size = Size(20f, 20f),
                                style = Stroke(2f)
                            )
                        }
                    }

                    // Draw Bullets with sleek futuristic visual tail stretch lines
                    engine.bullets.forEach { bullet ->
                        val screenX = bullet.x - camX
                        val screenY = bullet.y - camY
                        
                        // Direction vectors unit length
                        val speedNorm = sqrt(bullet.vx * bullet.vx + bullet.vy * bullet.vy)
                        val dx = if (speedNorm > 0) bullet.vx / speedNorm else 0f
                        val dy = if (speedNorm > 0) bullet.vy / speedNorm else 0f
                        
                        // Bullet neon spark trail lines
                        drawLine(
                            color = bullet.color.copy(alpha = 0.6f),
                            start = Offset(screenX, screenY),
                            end = Offset(screenX - dx * 32f, screenY - dy * 32f),
                            strokeWidth = 4f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(screenX, screenY),
                            end = Offset(screenX - dx * 10f, screenY - dy * 10f),
                            strokeWidth = 2f,
                            cap = StrokeCap.Round
                        )

                        // Glowing head
                        drawCircle(
                            color = Color.White,
                            radius = bullet.radius,
                            center = Offset(screenX, screenY)
                        )
                        drawCircle(
                            color = bullet.color,
                            radius = bullet.radius + 3f,
                            center = Offset(screenX, screenY),
                            style = Stroke(1.5f)
                        )
                    }

                    // Draw Particles sparks
                    engine.particles.forEach { part ->
                        val screenX = part.x - camX
                        val screenY = part.y - camY
                        
                        drawCircle(
                            color = part.color.copy(alpha = part.alpha),
                            radius = part.size * part.alpha,
                            center = Offset(screenX, screenY)
                        )
                    }

                    // Draw Players
                    engine.players.forEach { p ->
                        if (p.isDead) return@forEach // Don't draw active bodies for dead players

                        val screenX = p.x - camX
                        val screenY = p.y - camY
                        val baseColor = p.getColor()

                        // A. Draw outer quad damage visual aura glow
                        if (p.quadDamageTimerMs > 0) {
                            drawCircle(
                                color = Color(0xFFFFEA00).copy(alpha = 0.25f),
                                radius = GameConfig.PLAYER_RADIUS + 12f,
                                center = Offset(screenX, screenY)
                            )
                        }

                        // B. Shield Outer Ring HUD
                        if (p.shield > 0) {
                            val shieldPercent = p.shield.toFloat() / p.maxShield.toFloat()
                            drawCircle(
                                color = Color(0xFF00E5FF).copy(alpha = 0.7f),
                                radius = GameConfig.PLAYER_RADIUS + 5f,
                                center = Offset(screenX, screenY),
                                style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 10f), 0f))
                            )
                        }

                        // C. Aim Directional Gun Turret
                        val angleRad = p.angle * Math.PI / 180.0
                        val barrelLen = GameConfig.PLAYER_RADIUS + 18f
                        val barrelEndX = screenX + cos(angleRad).toFloat() * barrelLen
                        val barrelEndY = screenY + sin(angleRad).toFloat() * barrelLen
                        
                        // Draw neon gun barrel pointer line
                        drawLine(
                            color = baseColor,
                            start = Offset(screenX, screenY),
                            end = Offset(barrelEndX, barrelEndY),
                            strokeWidth = 10f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(screenX, screenY),
                            end = Offset(screenX + cos(angleRad).toFloat() * (barrelLen - 2f), screenY + sin(angleRad).toFloat() * (barrelLen - 2f)),
                            strokeWidth = 4f,
                            cap = StrokeCap.Round
                        )

                        // D. Solid body of character with subtle dynamic depth rings
                        drawCircle(
                            color = baseColor.copy(alpha = 0.3f),
                            radius = GameConfig.PLAYER_RADIUS + 2f,
                            center = Offset(screenX, screenY)
                        )
                        drawCircle(
                            color = baseColor,
                            radius = GameConfig.PLAYER_RADIUS,
                            center = Offset(screenX, screenY)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = GameConfig.PLAYER_RADIUS * 0.6f,
                            center = Offset(screenX, screenY),
                            style = Stroke(2f)
                        )

                        // Highlight client local body with subtle flashing white ring
                        if (p.id == primaryPlayer.id) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.8f),
                                radius = GameConfig.PLAYER_RADIUS + 8f,
                                center = Offset(screenX, screenY),
                                style = Stroke(1.5f)
                            )
                        }

                        // E. Draw Name Tag, Health and Ammo float labels above body
                        val tagY = screenY - GameConfig.PLAYER_RADIUS - 20f
                        
                        // Miniature gauge line directly below name label
                        val gW = 60f
                        val gH = 4f
                        val gx = screenX - (gW / 2)
                        val gy = tagY + 6f
                        
                        // HP fill Red background, green bar
                        drawRect(
                            color = Color.Red.copy(alpha = 0.5f),
                            topLeft = Offset(gx, gy),
                            size = Size(gW, gH)
                        )
                        val hpPercent = p.health.toFloat() / p.maxHealth.toFloat()
                        drawRect(
                            color = Color(0xFF00E676),
                            topLeft = Offset(gx, gy),
                            size = Size(gW * hpPercent, gH)
                        )
                    }
                }

                // Native HUD floating floating labels Overlay
                engine.players.forEach { p ->
                    if (p.isDead) return@forEach
                    val screenX = p.x - camX
                    val screenY = p.y - camY
                    
                    // Floating text label requires standard layout compositor coordinates
                    LocalFloatingTags(
                        p = p,
                        offset = IntOffset(screenX.toInt(), (screenY - GameConfig.PLAYER_RADIUS - 30f).toInt())
                    )
                }
            }

            // DUAL-JOYSTICK CONTROLLER PANELS ON ANDROID TOUCHSCREEN
            Box(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                
                // Bottom Left: Movement Joystick area
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.5f)
                        .fillMaxWidth(0.5f)
                        .align(Alignment.BottomStart)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    moveJoystickCenter = offset
                                    isMovingJoystickActive = true
                                },
                                onDrag = { change, dragAmount ->
                                    val limit = 110f
                                    val currentVec = (change.position - moveJoystickCenter)
                                    val dist = min(currentVec.getDistance(), limit)
                                    
                                    val dir = if (currentVec.getDistance() > 0) currentVec / currentVec.getDistance() else Offset.Zero
                                    moveJoystickInput = dir * dist
                                    
                                    // Map to local player velocity vectors
                                    val speed = 5.2f
                                    primaryPlayer.vx = dir.x * speed
                                    primaryPlayer.vy = dir.y * speed
                                },
                                onDragEnd = {
                                    moveJoystickInput = Offset.Zero
                                    isMovingJoystickActive = false
                                    primaryPlayer.vx = 0f
                                    primaryPlayer.vy = 0f
                                }
                            )
                        }
                ) {
                    if (isMovingJoystickActive) {
                        JoystickBody(moveJoystickCenter, moveJoystickInput)
                    } else {
                        // Quick hint circle overlay to encourage touching
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .offset(16.dp, 10.dp)
                                .border(1.5.dp, Color(0xFF00E5FF).copy(alpha = 0.15f), CircleShape)
                                .align(Alignment.CenterStart),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("MOVE STICK", color = Color(0xFF00E5FF).copy(alpha = 0.25f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Bottom Right: Aiming & Shooting Joystick area
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.5f)
                        .fillMaxWidth(0.5f)
                        .align(Alignment.BottomEnd)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    aimJoystickCenter = offset
                                    isAimingJoystickActive = true
                                },
                                onDrag = { change, dragAmount ->
                                    val limit = 110f
                                    val currentVec = (change.position - aimJoystickCenter)
                                    val dist = min(currentVec.getDistance(), limit)
                                    
                                    val dir = if (currentVec.getDistance() > 0) currentVec / currentVec.getDistance() else Offset.Zero
                                    aimJoystickInput = dir * dist
                                    
                                    // Rotate aiming angle
                                    val angleDeg = (atan2(dir.y, dir.x) * 180 / Math.PI).toFloat()
                                    primaryPlayer.angle = angleDeg
                                    
                                    // Fire bullets automatic if dragged far enough
                                    primaryPlayer.isShooting = dist > 35f
                                    if (primaryPlayer.isShooting) {
                                        engine.triggerShootCommand(primaryPlayer)
                                    }
                                },
                                onDragEnd = {
                                    aimJoystickInput = Offset.Zero
                                    isAimingJoystickActive = false
                                    primaryPlayer.isShooting = false
                                }
                            )
                        }
                ) {
                    if (isAimingJoystickActive) {
                        JoystickBody(aimJoystickCenter, aimJoystickInput)
                    } else {
                        // Shooter dynamic hint
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .offset((-16).dp, 10.dp)
                                .border(1.5.dp, Color(0xFFFF1744).copy(alpha = 0.15f), CircleShape)
                                .align(Alignment.CenterEnd),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("AIM & SHOOT", color = Color(0xFFFF1744).copy(alpha = 0.25f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // NEW TOP HUD ROW (IMMERSIVE UI DESIGN DESIGNATION)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // A. Left Side: Level Badge + Identity
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF22D3EE).copy(alpha = 0.15f))
                            .border(1.dp, Color(0xFF22D3EE).copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val playerLevel = (primaryPlayer.kills / 2 + 1).coerceAtMost(9)
                        Text(
                            text = "LV$playerLevel",
                            color = Color(0xFF22D3EE),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Column {
                        Text(
                            text = "PLAYER IDENTITY",
                            color = Color(0xFF94A3B8),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = primaryPlayer.name,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // B. Center: Match remaining time pill with glowing dot
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val infiniteTimePulse = rememberInfiniteTransition(label = "pulse_handshake")
                    val pulseAlpha by infiniteTimePulse.animateFloat(
                        initialValue = 0.4f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1000, easing = EaseInOutSine),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "pulse"
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFF0F172A).copy(alpha = 0.85f))
                            .border(1.dp, Color(0xFF334155).copy(alpha = 0.5f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444).copy(alpha = pulseAlpha))
                        )
                        val formattedTime = String.format("%02d:%02d", matchTimer / 60, matchTimer % 60)
                        Text(
                            text = formattedTime,
                            color = Color(0xFFFFEA00),
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "TIME REMAINING",
                        color = Color(0xFF64748B),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }

                // C. Right Side: Ping Badge + Action buttons
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "NETWORK LATENCY",
                            color = Color(0xFF94A3B8),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "${primaryPlayer.ping}ms",
                            color = Color(0xFF4ADE80),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Sound Toggle
                    IconButton(
                        onClick = {
                            volumeState.value = SoundEngine.toggleMute()
                        },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0D0D0F))
                            .border(1.dp, Color(0xFF1E293B), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (volumeState.value) Icons.Default.VolumeMute else Icons.Default.VolumeUp,
                            contentDescription = "Mute Toggle",
                            tint = if (volumeState.value) Color.Gray else Color(0xFF22D3EE),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Close button
                    IconButton(
                        onClick = { onBackToMenu() },
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444).copy(alpha = 0.15f))
                            .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Exit Match",
                            tint = Color(0xFFFCA5A5),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // D. Floating Live Leaderboard (Padded inside Top Right of Arena frame)
            Box(
                modifier = Modifier
                    .padding(top = 92.dp, end = 24.dp)
                    .width(165.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(16.dp))
                    .padding(10.dp)
                    .align(Alignment.TopEnd)
            ) {
                Column {
                    Text(
                        "LIVE MATCH STANDINGS",
                        color = Color(0xFF94A3B8),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    
                    val leaders = engine.players.sortedByDescending { it.kills }.take(4)
                    leaders.forEachIndexed { index, p ->
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (p.id == primaryPlayer.id) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${index + 1}. ${p.name}",
                                color = p.getColor(),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "${p.kills}K",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            // E. System Feedback Com-Log Live Feed Overlay (Padded inside Bottom Left of Arena frame)
            Box(
                modifier = Modifier
                    .padding(bottom = 158.dp, start = 24.dp)
                    .size(240.dp, 120.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Color(0xFF1E293B).copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    .padding(8.dp)
                    .align(Alignment.BottomStart)
            ) {
                Column {
                    Text(
                        text = "COMS FEED SIGNALS",
                        color = Color(0xFF64748B),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column {
                            val visibleLogs = engine.messageLog.take(4)
                            visibleLogs.forEach { log ->
                                Text(
                                    text = log.text,
                                    color = log.color,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            // NEW IMMERSIVE COCKPIT HUD (BOTTOM OF SCREEN)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(135.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Cockpit Left: Vitals Status
                Column(
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Health Gauges
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                "INTEGRITY VIABILITY",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                "${((primaryPlayer.health.toFloat() / primaryPlayer.maxHealth) * 100).toInt()}%",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1E293B))
                                .border(0.5.dp, Color.White.copy(alpha = 0.1f), CircleShape)
                        ) {
                            val activePercent = (primaryPlayer.health.toFloat() / primaryPlayer.maxHealth).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(activePercent)
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color(0xFF00E676), Color(0xFF0284C7))
                                        )
                                    )
                            )
                        }
                    }

                    // Shield Gauges
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                "ARMOR SYNCHRONIZER",
                                color = Color(0xFF00E5FF).copy(alpha = 0.6f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                "${((primaryPlayer.shield.toFloat() / primaryPlayer.maxShield) * 100).toInt()}%",
                                color = Color(0xFF22D3EE),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF0F172A))
                                .border(0.5.dp, Color.White.copy(alpha = 0.05f), CircleShape)
                        ) {
                            val activePercent = (primaryPlayer.shield.toFloat() / primaryPlayer.maxShield).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(activePercent)
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color(0xFF06B6D4), Color(0xFFFF007F))
                                        )
                                    )
                            )
                        }
                    }

                    // Ammunition Gauges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column {
                            Text(
                                text = "AMMUNITION",
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Text(
                                    text = "${primaryPlayer.ammo}",
                                    color = if (primaryPlayer.ammo <= 5) Color(0xFFEF4444) else Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black,
                                    fontStyle = FontStyle.Italic
                                )
                                Text(
                                    text = "/${primaryPlayer.currentWeapon.ammoCapacity}",
                                    color = Color.White.copy(alpha = 0.4f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 1.dp)
                                )
                            }
                        }

                        // Physical bullet cylinders visual ticker
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            val cap = primaryPlayer.currentWeapon.ammoCapacity
                            val rem = primaryPlayer.ammo
                            val totalTicks = 8
                            val activeTicks = if (cap > 0) ((rem.toFloat() / cap) * totalTicks).roundToInt() else 0

                            for (i in 0 until totalTicks) {
                                val isActive = i < activeTicks
                                val bulletOpacity = if (isActive) {
                                    if (activeTicks <= 2) 0.9f else 1f - (i * 0.08f)
                                } else 0.15f
                                val bulletColor = if (isActive) {
                                    if (activeTicks <= 2) Color(0xFFEF4444) else Color(0xFF22D3EE)
                                } else Color(0xFF475569)

                                Box(
                                    modifier = Modifier
                                        .size(3.dp, 12.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(bulletColor.copy(alpha = bulletOpacity.coerceIn(0.1f, 1.0f)))
                                )
                            }
                        }
                    }
                }

                // Cockpit Center: Weapon Slots
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F172A).copy(alpha = 0.85f))
                            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        WeaponType.values().forEach { type ->
                            val isSelected = primaryPlayer.currentWeapon == type
                            Box(
                                modifier = Modifier
                                    .size(34.dp, 34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) type.bulletColor.copy(alpha = 0.18f) else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (isSelected) type.bulletColor else Color.Transparent,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        primaryPlayer.currentWeapon = type
                                        primaryPlayer.ammo = type.ammoCapacity
                                        SoundEngine.playReload()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = type.nameStr.substringBefore(" ").take(3),
                                        color = if (isSelected) Color.White else Color.Gray,
                                        fontSize = 7.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    Spacer(modifier = Modifier.height(1.8.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp, 3.dp)
                                            .background(type.bulletColor)
                                    )
                                }
                            }
                        }

                        // Hot trigger reload button
                        Box(
                            modifier = Modifier
                                .size(34.dp, 34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF1E293B))
                                .clickable {
                                    if (primaryPlayer.ammo < primaryPlayer.currentWeapon.ammoCapacity && primaryPlayer.reloadTimerMs <= 0) {
                                        primaryPlayer.reloadTimerMs = primaryPlayer.currentWeapon.reloadTimeMs
                                        SoundEngine.playReload()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("RLD", color = Color(0xFFFFEA00), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Cockpit Right: Dash & Fire controllers simulation
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Tactile DASH trigger pad
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1E293B).copy(alpha = 0.62f))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                            .clickable {
                                // Execute speed dash step!
                                val doubleVx = primaryPlayer.vx * 2f
                                val doubleVy = primaryPlayer.vy * 2f
                                primaryPlayer.x = (primaryPlayer.x + doubleVx * 3f).coerceIn(GameConfig.PLAYER_RADIUS, GameConfig.ARENA_WIDTH - GameConfig.PLAYER_RADIUS)
                                primaryPlayer.y = (primaryPlayer.y + doubleVy * 3f).coerceIn(GameConfig.PLAYER_RADIUS, GameConfig.ARENA_HEIGHT - GameConfig.PLAYER_RADIUS)
                                SoundEngine.playHitBeep() // flash sparks signal
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "DASH",
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Simulated tactile glowing pink FIRE button crosshair controller
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEC4899).copy(alpha = 0.15f))
                            .border(2.dp, Color(0xFFEC4899).copy(alpha = 0.5f), CircleShape)
                            .clickable {
                                // Touch fire triggered!
                                engine.triggerShootCommand(primaryPlayer)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xFFF472B6), Color(0xFFDB2777))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(3.dp)
                                        .background(Color.White, CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        }

        // RESPAWNING NOTIFIER FLOATING CARD (IF DEAD)
        if (primaryPlayer?.isDead == true) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .width(300.dp)
                        .border(2.dp, Color(0xFFFF1744), RoundedCornerShape(16.dp))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "YOU WIPED OUT!",
                            color = Color(0xFFFF1744),
                            fontWeight = FontWeight.Black,
                            fontSize = 24.sp,
                            letterSpacing = 2.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Respawning into the neon grid shortly...",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        
                        // Respawn load loop
                        CircularProgressIndicator(
                            color = Color(0xFFFF1744),
                            strokeWidth = 4.dp,
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }
            }
        }

        // MATCH WINNER DIALOG OVERLAY (IF COMPLETED)
        AnimatedVisibility(
            visible = winner != null,
            enter = fadeIn(tween(500)),
            exit = fadeOut(tween(500)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .width(360.dp)
                    .border(2.dp, Color(0xFFFFEA00), RoundedCornerShape(24.dp))
                    .padding(16.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        "GRID MATRICES OVER",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        "🏆 CHAMPION 🏆",
                        color = Color(0xFFFFEA00),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = winner ?: "",
                        color = Color(0xFF00E5FF),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = { onBackToMenu() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E5FF))
                    ) {
                        Text("BACK TO GRID SELECTION", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// 2D grid lines visualizer supporting offset sweeps
private fun DrawScope.drawCyberGrid(camX: Float, camY: Float, canvasSize: Size) {
    val gridSize = GameConfig.MAP_GRID_SIZE
    val startX = -(camX % gridSize)
    val startY = -(camY % gridSize)
    
    // Width limits
    val limitX = canvasSize.width
    val limitY = canvasSize.height
    
    // Draw vertical columns
    var x = startX
    while (x <= limitX) {
        val thickness = if (abs(x + camX) % (gridSize * 5) < 1f) 1.5f else 0.5f
        val opacity = if (abs(x + camX) % (gridSize * 5) < 1f) 0.55f else 0.25f
        
        drawLine(
            color = Color(0xFF1A1A1E).copy(alpha = opacity),
            start = Offset(x, 0f),
            end = Offset(x, limitY),
            strokeWidth = thickness
        )
        x += gridSize
    }
    
    // Draw horizontal lines
    var y = startY
    while (y <= limitY) {
        val thickness = if (abs(y + camY) % (gridSize * 5) < 1f) 1.5f else 0.5f
        val opacity = if (abs(y + camY) % (gridSize * 5) < 1f) 0.55f else 0.25f
        
        drawLine(
            color = Color(0xFF1A1A1E).copy(alpha = opacity),
            start = Offset(0f, y),
            end = Offset(limitX, y),
            strokeWidth = thickness
        )
        y += gridSize
    }
}

// Draw Floating Text Labels above players
@Composable
fun LocalFloatingTags(p: Player, offset: IntOffset) {
    Box(
        modifier = Modifier
            .offset { offset }
            .width(140.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Player Tag text
            Text(
                text = "${p.name} #${p.ping}ms",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
            // Bullet boost warning
            if (p.quadDamageTimerMs > 0) {
                Text(
                    text = "QUAD MAX x1.5",
                    color = Color(0xFFFFEA00),
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

// Custom Virtual Joystick drawer Composable
@Composable
fun JoystickBody(center: Offset, dragOffset: Offset) {
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        val centerDpX = with(LocalDensity.current) { center.x.toDp() }
        val centerDpY = with(LocalDensity.current) { center.y.toDp() }
        
        // Outer pad bounding disk
        Box(
            modifier = Modifier
                .offset(centerDpX - 55.dp, centerDpY - 55.dp)
                .size(110.dp)
                .clip(CircleShape)
                .background(Color(0xFF0F172A).copy(alpha = 0.5f))
                .border(2.dp, Color(0xFF00E5FF).copy(alpha = 0.4f), CircleShape)
        )

        val innerDpX = with(LocalDensity.current) { (center.x + dragOffset.x).toDp() }
        val innerDpY = with(LocalDensity.current) { (center.y + dragOffset.y).toDp() }

        // Joystick knob
        Box(
            modifier = Modifier
                .offset(innerDpX - 24.dp, innerDpY - 24.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFFFF1744), Color(0xFFD500F9))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
        )
    }
}
