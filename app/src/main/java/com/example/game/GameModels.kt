package com.example.game

import androidx.compose.ui.graphics.Color
import kotlin.random.Random

enum class WeaponType(
    val nameStr: String,
    val fireRateMs: Long,
    val ammoCapacity: Int,
    val damage: Int,
    val bulletSpeed: Float,
    val reloadTimeMs: Long,
    val bulletColor: Color,
    val spreadAngle: Float = 0f,
    val projectileCount: Int = 1
) {
    PLASMA("Plasma Rifle", 150L, 30, 12, 18f, 1200L, Color(0xFF00E5FF)),
    BURST("Burst Laser", 400L, 24, 15, 20f, 1500L, Color(0xFFFFEA00)), // Custom 3-burst handling in engine
    SHOTGUN("Vortex Shotgun", 600L, 8, 8, 14f, 1800L, Color(0xFFFF1744), 25f, 5),
    RAILGUN("Hyper Railgun", 1000L, 5, 45, 30f, 2000L, Color(0xFFD500F9)),
    ROCKET("Fusion Launcher", 800L, 4, 30, 10f, 2200L, Color(0xFF1DE9B6))
}

enum class PickupType(val color: Color) {
    HEALTH(Color(0xFF00E676)),
    SHIELD(Color(0xFF2979FF)),
    QUAD_DAMAGE(Color(0xFFFFEA00)),
    MEGA_STATS(Color(0xFFD500F9)) // health + shield max bonus
}

data class Player(
    val id: String,
    var name: String,
    var colorHex: String, // Hex string representation
    var x: Float,
    var y: Float,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var angle: Float = 0f, // facing angle in degrees
    var health: Int = 100,
    var maxHealth: Int = 100,
    var shield: Int = 50,
    var maxShield: Int = 100,
    var kills: Int = 0,
    var deaths: Int = 0,
    var score: Int = 0,
    var currentWeapon: WeaponType = WeaponType.PLASMA,
    var ammo: Int = WeaponType.PLASMA.ammoCapacity,
    val isBot: Boolean = false,
    var isDead: Boolean = false,
    var respawnTimerMs: Long = 0L,
    var reloadTimerMs: Long = 0L,
    var lastShootTimeMs: Long = 0L,
    var ping: Int = 30,
    var isShooting: Boolean = false,
    var quadDamageTimerMs: Long = 0L, // boost duration
    var botTargetX: Float = 0f,
    var botTargetY: Float = 0f,
    var botDecisionTimerMs: Long = 0,
    var isMoving: Boolean = false
) {
    fun getColor(): Color {
        return try {
            Color(android.graphics.Color.parseColor(colorHex))
        } catch (e: Exception) {
            Color(0xFF00E5FF)
        }
    }
}

data class Bullet(
    val id: String,
    val ownerId: String,
    val ownerName: String,
    var x: Float,
    var y: Float,
    val vx: Float,
    val vy: Float,
    val damage: Int,
    val color: Color,
    val radius: Float,
    val type: WeaponType,
    var lifeTimeMs: Long = 2000L, // expires after some time
    val isQuadBoosted: Boolean = false
)

data class Pickup(
    val id: String,
    val type: PickupType,
    val x: Float,
    val y: Float,
    val radius: Float = 24f,
    var active: Boolean = true,
    var respawnTimerMs: Long = 0L,
    val specialWeapon: WeaponType? = null
)

data class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val color: Color,
    var size: Float,
    var alpha: Float = 1f,
    var lifeTimeMs: Long = 500L,
    val maxLifeTimeMs: Long = 500L
) {
    fun update(dtMs: Long) {
        x += vx * (dtMs / 16f)
        y += vy * (dtMs / 16f)
        vx *= 0.95f
        vy *= 0.95f
        lifeTimeMs -= dtMs
        alpha = (lifeTimeMs.toFloat() / maxLifeTimeMs.toFloat()).coerceIn(0f, 1f)
    }
}

data class Obstacle(
    val id: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val color: Color = Color(0xFF263238)
) {
    // Check if a point hits the obstacle
    fun contains(px: Float, py: Float, radius: Float): Boolean {
        return px + radius >= x && px - radius <= x + width &&
               py + radius >= y && py - radius <= y + height
    }
}

data class GameMessage(
    val id: String = Random.nextInt(100000).toString(),
    val text: String,
    val color: Color = Color(0xFFEEEEEE),
    val timestamp: Long = System.currentTimeMillis()
)

object GameConfig {
    const val ARENA_WIDTH = 2000f
    const val ARENA_HEIGHT = 2000f
    const val PLAYER_RADIUS = 28f
    const val BULLET_RADIUS = 6f
    const val MAP_GRID_SIZE = 80f
    
    // Default system colors for neon skin selections
    val SKIN_COLORS = listOf(
        "#00E5FF", // Cyan Glow
        "#FF1744", // Crimson Pulse
        "#00E676", // Acid Lime
        "#FFEA00", // Laser Gold
        "#D500F9", // Neon Purple
        "#FF9100"  // Blaze Orange
    )
    
    val BOT_NAMES = listOf(
        "Pulse_Viper", "Giga_Vortex", "Neon_Spectre", "Synth_Slayer",
        "Apex_Glitch", "Krypton", "Velo_City", "Cipher_Zero",
        "Doom_Bringer", "Zero_Cool", "Laser_Fist", "Chrome_Rider"
    )
}
