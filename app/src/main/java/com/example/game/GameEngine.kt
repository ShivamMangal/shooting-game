package com.example.game

import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

sealed class GamePlayMode {
    object MainMenu : GamePlayMode()
    object Skirmish : GamePlayMode() // Offline vs AI bots
    object HostLobby : GamePlayMode()
    object JoinLobby : GamePlayMode()
    object ClientMultiplayer : GamePlayMode() // Online Client
    object HostMultiplayer : GamePlayMode() // Online Host
}

class GameEngine {
    private val TAG = "GameEngine"
    private val scope = CoroutineScope(Dispatchers.Main)
    private var gameLoopJob: Job? = null
    private var netListenerJob: Job? = null
    
    // Play Style & Setup
    private val _gameMode = MutableStateFlow<GamePlayMode>(GamePlayMode.MainMenu)
    val gameMode: StateFlow<GamePlayMode> = _gameMode
    
    // Network Hook
    var networkManager: NetworkManager? = null
    
    // Core Collections (Thread-safe for compose state observing)
    val players = mutableStateListOf<Player>()
    val bullets = mutableStateListOf<Bullet>()
    val pickups = mutableStateListOf<Pickup>()
    val particles = mutableStateListOf<Particle>()
    val obstacles = mutableStateListOf<Obstacle>()
    val messageLog = mutableStateListOf<GameMessage>()

    // Local player properties
    var localPlayerId: String = ""
    val localPlayer: Player?
        get() = players.find { it.id == localPlayerId }
        
    // Server Authority Player List mapping for active slots
    private val clientPlayerIds = HashMap<String, String>() // Maps clientId -> playerId
    
    // Game Session states
    private val _matchTimer = MutableStateFlow(300) // 5 minutes matching countdown
    val matchTimer: StateFlow<Int> = _matchTimer
    private var matchTimerMs: Long = 300000L
    private var netSyncAccumulatorMs: Long = 0L
    
    private val _gameWinner = MutableStateFlow<String?>(null)
    val gameWinner: StateFlow<String?> = _gameWinner

    init {
        setupMapObstacles()
        setupPickups()
    }

    private fun setupMapObstacles() {
        obstacles.clear()
        // Center Fortress Block
        obstacles.add(Obstacle("O_CENTER", 900f, 900f, 200f, 200f, Color(0xFF1E293B)))
        
        // Quad Corner Obstacles
        obstacles.add(Obstacle("O_TL", 350f, 350f, 160f, 160f, Color(0xFF1E293B)))
        obstacles.add(Obstacle("O_TR", 1490f, 350f, 160f, 160f, Color(0xFF1E293B)))
        obstacles.add(Obstacle("O_BL", 350f, 1490f, 160f, 160f, Color(0xFF1E293B)))
        obstacles.add(Obstacle("O_BR", 1490f, 1490f, 160f, 160f, Color(0xFF1E293B)))
        
        // Defensive Walls blocking lines of sights
        obstacles.add(Obstacle("W_NORTH", 900f, 250f, 200f, 60f, Color(0xFF334155)))
        obstacles.add(Obstacle("W_SOUTH", 900f, 1690f, 200f, 60f, Color(0xFF334155)))
        obstacles.add(Obstacle("W_WEST", 250f, 900f, 60f, 200f, Color(0xFF334155)))
        obstacles.add(Obstacle("W_EAST", 1690f, 900f, 60f, 200f, Color(0xFF334155)))
    }

    private fun setupPickups() {
        pickups.clear()
        // Health Spawns
        pickups.add(Pickup("P_H1", PickupType.HEALTH, 1000f, 500f))
        pickups.add(Pickup("P_H2", PickupType.HEALTH, 1000f, 1500f))
        
        // Shield Spawns
        pickups.add(Pickup("P_S1", PickupType.SHIELD, 500f, 1000f))
        pickups.add(Pickup("P_S2", PickupType.SHIELD, 1500f, 1000f))
        
        // Quad Weapon spawn at the dangerous center!
        pickups.add(Pickup("P_Q", PickupType.QUAD_DAMAGE, 1000f, 1000f))
        
        // Mega statistics pads
        pickups.add(Pickup("P_M1", PickupType.MEGA_STATS, 180f, 180f))
        pickups.add(Pickup("P_M2", PickupType.MEGA_STATS, 1820f, 1820f))
    }

    fun startSkirmish(username: String, skinColor: String) {
        stopGame()
        _gameMode.value = GamePlayMode.Skirmish
        _gameWinner.value = null
        _matchTimer.value = 300
        matchTimerMs = 300000L
        netSyncAccumulatorMs = 0L
        
        players.clear()
        bullets.clear()
        particles.clear()
        messageLog.clear()
        setupPickups()

        // Create Human local player
        localPlayerId = "PLAYER_HUMAN"
        val p = Player(
            id = localPlayerId,
            name = username.ifEmpty { "Hero" },
            colorHex = skinColor,
            x = 800f,
            y = 1200f
        )
        players.add(p)

        // Spawn 6 Competitive Bots
        val names = GameConfig.BOT_NAMES.shuffled()
        val colors = GameConfig.SKIN_COLORS.shuffled()
        for (i in 0 until 6) {
            val botId = "BOT_${UUID.randomUUID().toString().take(6)}"
            val bot = Player(
                id = botId,
                name = names[i % names.size],
                colorHex = colors[i % colors.size],
                x = Random.nextFloat() * (GameConfig.ARENA_WIDTH - 200f) + 100f,
                y = Random.nextFloat() * (GameConfig.ARENA_HEIGHT - 200f) + 100f,
                isBot = true,
                ping = Random.nextInt(15, 60),
                currentWeapon = WeaponType.values()[Random.nextInt(WeaponType.values().size)]
            )
            // Make sure bots don't spawn inside walls immediately
            while (isPositionColliding(bot.x, bot.y, GameConfig.PLAYER_RADIUS)) {
                bot.x = Random.nextFloat() * (GameConfig.ARENA_WIDTH - 200f) + 100f;
                bot.y = Random.nextFloat() * (GameConfig.ARENA_HEIGHT - 200f) + 100f;
            }
            players.add(bot)
        }

        addLog("Offline skirmish started with 6 neon-bots!", Color(0xFF00E5FF))
        startGameLoop()
    }

    fun startHostingLobby() {
        stopGame()
        _gameMode.value = GamePlayMode.HostLobby
        players.clear()
        bullets.clear()
        particles.clear()
        messageLog.clear()
        _gameWinner.value = null
        
        // Local Host Player setup
        localPlayerId = "PLAYER_HOST"
        val hostPlayer = Player(
            id = localPlayerId,
            name = "Host_Player",
            colorHex = "#00E5FF",
            x = 800f,
            y = 1200f
        )
        players.add(hostPlayer)

        // Host collects network events to process client connections and actions
        netListenerJob?.cancel()
        netListenerJob = scope.launch {
            networkManager?.incomingEvents?.collect { event ->
                handleNetworkEvent(event)
            }
        }
    }

    fun setHostDetails(username: String, skinHex: String) {
        val hp = localPlayer ?: return
        hp.name = username.ifEmpty { "Host_Player" }
        hp.colorHex = skinHex
    }

    fun launchHostedMultiplayerGame() {
        if (_gameMode.value != GamePlayMode.HostLobby) return
        _gameMode.value = GamePlayMode.HostMultiplayer
        _matchTimer.value = 300 // 5m
        matchTimerMs = 300000L
        netSyncAccumulatorMs = 0L
        addLog("Online battle arena hosted successfully!", Color(0xFF00E676))
        
        // Broadcast Start Game setup
        networkManager?.serverBroadcast("MATCH_START:300")
        setupPickups()
        startGameLoop()
    }

    fun connectToHost(ip: String, port: Int, username: String, skinHex: String) {
        stopGame()
        _gameMode.value = GamePlayMode.JoinLobby
        players.clear()
        bullets.clear()
        particles.clear()
        messageLog.clear()
        _gameWinner.value = null

        // Connect client
        networkManager?.joinGame(ip, port, username, skinHex)
        localPlayerId = "" // Handled once WELCOME message is received
        
        // Hook listener for network
        netListenerJob?.cancel()
        netListenerJob = scope.launch {
            networkManager?.incomingEvents?.collect { event ->
                handleNetworkEvent(event)
            }
        }
    }

    private fun handleNetworkEvent(rawEvent: String) {
        try {
            // Log.d(TAG, "Parsing incoming network event: $rawEvent")
            
            // 1. A client message from server or server connection feedback
            if (rawEvent.startsWith("CLIENT_MSG:") || rawEvent.startsWith("HOST_LOOPBACK:")) {
                val isLoopback = rawEvent.startsWith("HOST_LOOPBACK:")
                val body = if (isLoopback) {
                    rawEvent.substringAfter("HOST_LOOPBACK:")
                } else {
                    rawEvent.substringAfter("CLIENT_MSG:") // CLIENT_ID:BODY
                }
                
                val sourceClientId = if (isLoopback) "PLAYER_HOST" else body.substringBefore(":")
                val packet = if (isLoopback) body else body.substringAfter(":")

                processServerAction(sourceClientId, packet)
                return
            }

            if (rawEvent.startsWith("SERVER_EVENT:DISCONNECT:")) {
                val discClient = rawEvent.substringAfter("SERVER_EVENT:DISCONNECT:")
                val pid = clientPlayerIds[discClient] ?: return
                players.find { it.id == pid }?.let { p ->
                    addLog("${p.name} disconnected.", Color(0xFFFF1744))
                    players.remove(p)
                }
                clientPlayerIds.remove(discClient)
                // Broadcast updated players CSV state to all remaining clients in the lobby
                networkManager?.serverBroadcast("STATE:${buildServerStateCSV()}")
                return
            }

            // 2. Parsed messages handled by JOINING Client
            val parts = rawEvent.split(":")
            val action = parts[0]

            when (action) {
                "WELCOME" -> {
                    localPlayerId = parts[1]
                    addLog("Joined sector! Synced client ID: $localPlayerId", Color(0xFF00E5FF))
                }
                
                "MATCH_START" -> {
                    val duration = parts.getOrNull(1)?.toIntOrNull() ?: 300
                    _matchTimer.value = duration
                    matchTimerMs = duration * 1000L
                    netSyncAccumulatorMs = 0L
                    _gameMode.value = GamePlayMode.ClientMultiplayer
                    addLog("Match officially started by HOST!", Color(0xFF00E676))
                    startGameLoop()
                }
                
                "STATE" -> {
                    // Update all players in CSV state
                    if (parts.size < 2) return
                    val stateCsv = parts[1]
                    updateClientStateFromCSV(stateCsv)
                }

                "SPAWN_BULLET" -> {
                    // SPAWN_BULLET:bId:ownerId:ownerName:x:y:vx:vy:wTypeIdx:isQuad
                    if (parts.size < 10) return
                    val bId = parts[1]
                    val ownerId = parts[2]
                    val ownerName = parts[3]
                    val bx = parts[4].toFloatOrNull() ?: 0f
                    val by = parts[5].toFloatOrNull() ?: 0f
                    val bvx = parts[6].toFloatOrNull() ?: 0f
                    val bvy = parts[7].toFloatOrNull() ?: 0f
                    val wTypeIdx = parts[8].toIntOrNull() ?: 0
                    val isQuad = parts[9].toBoolean()

                    val weapon = WeaponType.values()[wTypeIdx]
                    
                    // Don't duplicate local Client bullet (which was spawned instantly for feel)
                    if (ownerId != localPlayerId) {
                        bullets.add(
                            Bullet(bId, ownerId, ownerName, bx, by, bvx, bvy, weapon.damage, weapon.bulletColor, GameConfig.BULLET_RADIUS, weapon, isQuadBoosted = isQuad)
                        )
                        SoundEngine.playLaserShoot(weapon)
                    }
                }

                "HIT_PLAYER" -> {
                    // HIT_PLAYER:bId:shooterId:victimId:hp:shield:damage
                    if (parts.size < 7) return
                    val victimId = parts[3]
                    val hp = parts[4].toIntOrNull() ?: 100
                    val shield = parts[5].toIntOrNull() ?: 0
                    val dmg = parts[6].toIntOrNull() ?: 10
                    
                    // Update client representation of player health
                    players.find { it.id == victimId }?.let { p ->
                        p.health = hp
                        p.shield = shield
                        
                        // Spawn sparks around victim
                        spawnHitParticles(p.x, p.y, p.getColor())
                    }
                    SoundEngine.playHitBeep()
                }

                "COLLECT_PICKUP" -> {
                    // COLLECT_PICKUP:pId:playerId:typeIdx
                    if (parts.size < 4) return
                    val pId = parts[1]
                    val pid = parts[2]
                    val tIdx = parts[3].toInt()
                    pickups.find { it.id == pId }?.let { pick ->
                        pick.active = false
                        val pType = PickupType.values()[tIdx]
                        players.find { it.id == pid }?.let { p ->
                            addLog("${p.name} grabbed ${pType.name} BOOST!", pType.color)
                        }
                    }
                    SoundEngine.playPickup(PickupType.values()[tIdx])
                }

                "RESPAWN_PICKUP" -> {
                    if (parts.size < 2) return
                    val pId = parts[1]
                    pickups.find { it.id == pId }?.let { it.active = true }
                }

                "KILL" -> {
                    // KILL:killerName:victimName:weaponStr
                    if (parts.size < 4) return
                    val killer = parts[1]
                    val victim = parts[2]
                    val weapon = parts[3]
                    addLog("$killer [$weapon] $victim", Color(0xFFFF1744))
                    SoundEngine.playExplosion()
                }

                "MATCH_TIME" -> {
                    val duration = parts[1].toIntOrNull() ?: 300
                    _matchTimer.value = duration
                    matchTimerMs = duration * 1000L
                }

                "GAME_OVER" -> {
                    _gameWinner.value = parts[1]
                    addLog("Match over! Winner: ${parts[1]}", Color(0xFFFFEA00))
                    SoundEngine.playExplosion()
                    _gameMode.value = GamePlayMode.MainMenu
                }

                "CHAT_ANNOUNCE" -> {
                    addLog(parts[1], Color(0xFFEEEEEE))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Network event compilation error", e)
        }
    }

    // Server-Side: Receive Client Packet
    private fun processServerAction(clientId: String, packet: String) {
        val parts = packet.split(":")
        val action = parts[0]
        
        when (action) {
            "JOIN" -> {
                // Client requesting slot: JOIN:username:colorHex
                val username = parts.getOrNull(1) ?: "NeonPlayer"
                val colorHex = parts.getOrNull(2) ?: "#00E5FF"
                
                val pId = "PLAYER_$clientId"
                clientPlayerIds[clientId] = pId
                
                val newP = Player(
                    id = pId,
                    name = username,
                    colorHex = colorHex,
                    x = Random.nextFloat() * (GameConfig.ARENA_WIDTH - 200f) + 100f,
                    y = Random.nextFloat() * (GameConfig.ARENA_HEIGHT - 200f) + 100f
                )
                players.add(newP)
                
                // Confirm welcome
                networkManager?.sendToClient(clientId, "WELCOME:$pId")
                addLog("$username connected!", Color(0xFF00E676))
                networkManager?.serverBroadcast("CHAT_ANNOUNCE:$username entered the grid.")
                // Broadcast updated players CSV state to all clients in the lobby so roster updates instantly
                networkManager?.serverBroadcast("STATE:${buildServerStateCSV()}")
            }

            "MOVE" -> {
                // MOVE:x:y:vx:vy:angle:isMoving
                val pid = clientPlayerIds[clientId] ?: return
                val p = players.find { it.id == pid } ?: return
                p.x = parts[1].toFloatOrNull() ?: p.x
                p.y = parts[2].toFloatOrNull() ?: p.y
                p.vx = parts[3].toFloatOrNull() ?: p.vx
                p.vy = parts[4].toFloatOrNull() ?: p.vy
                p.angle = parts[5].toFloatOrNull() ?: p.angle
                p.isMoving = parts[6].toBoolean()
            }

            "SHOOT" -> {
                // SHOOT:bx:by:bvx:bvy:wTypeIdx:isQuad
                val pid = clientPlayerIds[clientId] ?: return
                val shooter = players.find { it.id == pid } ?: return
                val bx = parts[1].toFloat()
                val by = parts[2].toFloat()
                val bvx = parts[3].toFloat()
                val bvy = parts[4].toFloat()
                val wIdx = parts[5].toInt()
                val isQuad = parts[6].toBoolean()
                val wType = WeaponType.values()[wIdx]
                
                val bulletId = "B_${UUID.randomUUID()}"
                bullets.add(
                    Bullet(bulletId, shooter.id, shooter.name, bx, by, bvx, bvy, wType.damage, wType.bulletColor, GameConfig.BULLET_RADIUS, wType, isQuadBoosted = isQuad)
                )
                // Broadcast bullet spawn to all other client nodes
                networkManager?.serverBroadcast("SPAWN_BULLET:$bulletId:${shooter.id}:${shooter.name}:$bx:$by:$bvx:$bvy:$wIdx:$isQuad")
            }

            "HIT" -> {
                // Client declaring they hit someone: HIT:victimId:damage:bulletId
                val victimId = parts[1]
                val dmg = parts[2].toInt()
                val bulletId = parts[3]
                
                // Bullet cleanup
                bullets.removeAll { it.id == bulletId }

                val victim = players.find { it.id == victimId } ?: return
                if (victim.isDead) return
                
                // Apply damage
                applyHostDamage(victim, dmg, clientPlayerIds[clientId] ?: "PLAYER_HOST", bulletId)
            }

            "CHAT" -> {
                val pid = clientPlayerIds[clientId] ?: return
                val player = players.find { it.id == pid } ?: return
                val msgMsg = parts[1]
                val display = "<${player.name}>: $msgMsg"
                addLog(display, player.getColor())
                networkManager?.serverBroadcast("CHAT_ANNOUNCE:$display")
            }

            "PING" -> {
                // Pong packet back to client
                // Simply handled internally via Client read
            }
        }
    }

    private fun applyHostDamage(victim: Player, rawDmg: Int, shooterId: String, bulletId: String) {
        val shooter = players.find { it.id == shooterId }
        val shooterName = shooter?.name ?: "Unknown"
        val weaponStr = shooter?.currentWeapon?.nameStr ?: "Plasma Rifle"

        var damage = rawDmg
        if (shooter?.quadDamageTimerMs ?: 0 > 0) {
            damage = (damage * 1.5).toInt()
        }

        // Shield absorption: absorption of 70% of raw damage, 30% penetrates directly to HP
        val shieldAbsorb = (damage * 0.7f).toInt().coerceAtMost(victim.shield)
        val hpDmg = damage - shieldAbsorb
        
        victim.shield -= shieldAbsorb
        victim.health = (victim.health - hpDmg).coerceAtLeast(0)

        // Broadcast health updates
        networkManager?.serverBroadcast("HIT_PLAYER:$bulletId:$shooterId:${victim.id}:${victim.health}:${victim.shield}:$damage")

        if (victim.health <= 0 && !victim.isDead) {
            victim.isDead = true
            victim.deaths++
            victim.respawnTimerMs = 4000L // 4 second respawn cooldown
            
            shooter?.let {
                it.kills++
                it.score += 150
            }

            addLog("$shooterName [$weaponStr] ${victim.name}", Color(0xFFFF1744))
            networkManager?.serverBroadcast("KILL:$shooterName:${victim.name}:$weaponStr")
            
            // Neon death blast spark effect
            spawnNeonDeathExplosion(victim.x, victim.y, victim.getColor())
        }
    }

    private fun updateClientStateFromCSV(csv: String) {
        // STATE: p1Data;p2Data
        // id,name,colorHex,x,y,angle,hp,shield,kills,weaponIdx,ammo,isDead,isShooting
        val rows = csv.split(";")
        rows.forEach { r ->
            if (r.isEmpty()) return@forEach
            val tokens = r.split(",")
            if (tokens.size < 13) return@forEach
            val pId = tokens[0]
            val name = tokens[1]
            val colHex = tokens[2]
            val xVal = tokens[3].toFloat()
            val yVal = tokens[4].toFloat()
            val angle = tokens[5].toFloat()
            val hp = tokens[6].toInt()
            val shield = tokens[7].toInt()
            val kills = tokens[8].toInt()
            val wIdx = tokens[9].toInt()
            val ammo = tokens[10].toInt()
            val isDead = tokens[11].toBoolean()
            val isShooting = tokens[12].toBoolean()

            var existing = players.find { it.id == pId }
            if (existing == null) {
                existing = Player(pId, name, colHex, xVal, yVal).apply {
                    this.angle = angle
                    this.health = hp
                    this.shield = shield
                    this.kills = kills
                    this.currentWeapon = WeaponType.values()[wIdx]
                    this.ammo = ammo
                    this.isDead = isDead
                    this.isShooting = isShooting
                }
                players.add(existing)
            } else {
                // Linear interpolation snap on remote player entities for movement synchronization
                if (pId != localPlayerId) {
                    existing.x = xVal
                    existing.y = yVal
                    existing.angle = angle
                }
                existing.name = name
                existing.colorHex = colHex
                existing.health = hp
                existing.shield = shield
                existing.kills = kills
                existing.currentWeapon = WeaponType.values()[wIdx]
                existing.ammo = ammo
                existing.isDead = isDead
                existing.isShooting = isShooting
            }
        }
    }

    private fun buildServerStateCSV(): String {
        return players.joinToString(";") { p ->
            "${p.id},${p.name},${p.colorHex},${p.x},${p.y},${p.angle},${p.health},${p.shield},${p.kills},${p.currentWeapon.ordinal},${p.ammo},${p.isDead},${p.isShooting}"
        }
    }

    // GAME LOOP DRIVER
    fun startGameLoop() {
        gameLoopJob?.cancel()
        gameLoopJob = scope.launch {
            var lastTime = System.currentTimeMillis()
            while (true) {
                val now = System.currentTimeMillis()
                val dt = now - lastTime
                lastTime = now
                
                tick(dt)
                delay(16) // ~60fps ticks
            }
        }
    }

    fun stopGame() {
        gameLoopJob?.cancel()
        gameLoopJob = null
        netListenerJob?.cancel()
        netListenerJob = null
        networkManager?.disconnect()
        _gameMode.value = GamePlayMode.MainMenu
    }

    private fun tick(dtMs: Long) {
        val currentPlayMode = _gameMode.value
        
        // 1. Tick match timer & checks (only handled locally or on host authority)
        if (currentPlayMode != GamePlayMode.ClientMultiplayer) {
            matchTimerCountDown(dtMs)
        }

        // 2. Physics & Player Position Loop
        players.forEach { p ->
            if (p.isDead) {
                p.respawnTimerMs -= dtMs
                if (p.respawnTimerMs <= 0 && (currentPlayMode == GamePlayMode.Skirmish || currentPlayMode == GamePlayMode.HostMultiplayer)) {
                    // Respawn player
                    respawnPlayer(p)
                }
                return@forEach
            }

            // Reloading updates
            if (p.reloadTimerMs > 0) {
                p.reloadTimerMs -= dtMs
                if (p.reloadTimerMs <= 0) {
                    p.ammo = p.currentWeapon.ammoCapacity
                    if (p.id == localPlayerId) {
                        addLog("Reloaded!", Color(0xFFFFEA00))
                    }
                }
            }

            // Power-up count decreases
            if (p.quadDamageTimerMs > 0) {
                p.quadDamageTimerMs -= dtMs
            }

            // Run smart Bot AI behaviors if offline skirmish or host authority
            if (p.isBot && (currentPlayMode == GamePlayMode.Skirmish || currentPlayMode == GamePlayMode.HostMultiplayer)) {
                tickBotAI(p, dtMs)
            }

            // Move players matching velocity vectors
            p.isMoving = p.vx != 0f || p.vy != 0f
            if (p.isMoving) {
                val nextX = p.x + p.vx * (dtMs / 16f)
                val nextY = p.y + p.vy * (dtMs / 16f)
                
                // Collision clips
                if (!isPositionCollidingWithWalls(nextX, p.y, GameConfig.PLAYER_RADIUS)) {
                    p.x = nextX.coerceIn(GameConfig.PLAYER_RADIUS, GameConfig.ARENA_WIDTH - GameConfig.PLAYER_RADIUS)
                } else if (p.isBot) {
                    // Bot struck wall, bounce vectors
                    p.vx = -p.vx * 0.5f
                }
                
                if (!isPositionCollidingWithWalls(p.x, nextY, GameConfig.PLAYER_RADIUS)) {
                    p.y = nextY.coerceIn(GameConfig.PLAYER_RADIUS, GameConfig.ARENA_HEIGHT - GameConfig.PLAYER_RADIUS)
                } else if (p.isBot) {
                    p.vy = -p.vy * 0.5f
                }
            }
        }

        // 3. Bullet Physics Loop
        val bulletsBackup = ArrayList(bullets)
        bulletsBackup.forEach { b ->
            b.x += b.vx * (dtMs / 16f)
            b.y += b.vy * (dtMs / 16f)
            b.lifeTimeMs -= dtMs

            var bulletRemoved = b.lifeTimeMs <= 0

            // Check walls collision
            if (!bulletRemoved && isPositionCollidingWithWalls(b.x, b.y, GameConfig.BULLET_RADIUS)) {
                bulletRemoved = true
                spawnHitParticles(b.x, b.y, b.color)
            }

            // Check dynamic player hit box collision (Server Authority or Offline Skirmish Mode handles hit registrations)
            if (!bulletRemoved && (currentPlayMode == GamePlayMode.Skirmish || currentPlayMode == GamePlayMode.HostMultiplayer)) {
                players.forEach { vic ->
                    if (!vic.isDead && vic.id != b.ownerId) {
                        val dx = vic.x - b.x
                        val dy = vic.y - b.y
                        val dist = sqrt(dx * dx + dy * dy)
                        if (dist <= GameConfig.PLAYER_RADIUS + GameConfig.BULLET_RADIUS) {
                            bulletRemoved = true
                            applyHostDamage(vic, b.damage, b.ownerId, b.id)
                        }
                    }
                }
            }

            // Client-side visual hit prediction feedback to trigger instant bullet puff and request verification
            if (!bulletRemoved && currentPlayMode == GamePlayMode.ClientMultiplayer && b.ownerId == localPlayerId) {
                players.forEach { vic ->
                    if (!vic.isDead && vic.id != b.ownerId) {
                        val dx = vic.x - b.x
                        val dy = vic.y - b.y
                        val dist = sqrt(dx * dx + dy * dy)
                        if (dist <= GameConfig.PLAYER_RADIUS + GameConfig.BULLET_RADIUS) {
                            bulletRemoved = true
                            // Ask server to declare hit
                            networkManager?.sendPayload("HIT:${vic.id}:${b.damage}:${b.id}")
                            spawnHitParticles(b.x, b.y, b.color)
                        }
                    }
                }
            }

            if (bulletRemoved) {
                bullets.remove(b)
            }
        }

        // 4. Pickup Spawns and Collisions
        pickups.forEach { pick ->
            if (!pick.active) {
                pick.respawnTimerMs -= dtMs
                if (pick.respawnTimerMs <= 0 && (currentPlayMode == GamePlayMode.Skirmish || currentPlayMode == GamePlayMode.HostMultiplayer)) {
                    pick.active = true
                    if (currentPlayMode == GamePlayMode.HostMultiplayer) {
                        networkManager?.serverBroadcast("RESPAWN_PICKUP:${pick.id}")
                    }
                }
                return@forEach
            }

            // Pick up collision checks
            if (currentPlayMode == GamePlayMode.Skirmish || currentPlayMode == GamePlayMode.HostMultiplayer) {
                players.forEach { p ->
                    if (!p.isDead) {
                        val dx = p.x - pick.x
                        val dy = p.y - pick.y
                        val dist = sqrt(dx * dx + dy * dy)
                        if (dist <= GameConfig.PLAYER_RADIUS + pick.radius) {
                            pick.active = false
                            pick.respawnTimerMs = 15000L // 15 seconds pads respawn cooldown
                            applyPickupToPlayer(p, pick)
                            
                            if (currentPlayMode == GamePlayMode.HostMultiplayer) {
                                networkManager?.serverBroadcast("COLLECT_PICKUP:${pick.id}:${p.id}:${pick.type.ordinal}")
                            }
                        }
                    }
                }
            }
        }

        // 5. Particles Update (Purely local visuals, highly optimized fluid updates)
        val partBackup = ArrayList(particles)
        partBackup.forEach { p ->
            p.update(dtMs)
            if (p.lifeTimeMs <= 0) {
                particles.remove(p)
            }
        }

        // 6. Network sync coordinates out from host or client
        netSyncAccumulatorMs += dtMs
        if (netSyncAccumulatorMs >= 32) { // Sync network state ~30Hz (32ms interval)
            netSyncAccumulatorMs = 0L
            if (currentPlayMode == GamePlayMode.HostMultiplayer) {
                val globalCordsCsv = buildServerStateCSV()
                networkManager?.serverBroadcast("STATE:$globalCordsCsv")
            } else if (currentPlayMode == GamePlayMode.ClientMultiplayer) {
                localPlayer?.let { p ->
                    networkManager?.sendPayload("MOVE:${p.x}:${p.y}:${p.vx}:${p.vy}:${p.angle}:${p.isMoving}")
                }
            }
        }
    }

    private fun tickBotAI(bot: Player, dtMs: Long) {
        bot.botDecisionTimerMs -= dtMs
        
        // Find nearest visible living player (Human or Bot)
        var nearestVic: Player? = null
        var recordDist = 650f // 650px alert radar target search
        players.forEach { other ->
            if (other.id != bot.id && !other.isDead) {
                val dist = getDistance(bot.x, bot.y, other.x, other.y)
                if (dist < recordDist) {
                    recordDist = dist
                    nearestVic = other
                }
            }
        }

        if (bot.botDecisionTimerMs <= 0) {
            bot.botDecisionTimerMs = Random.nextLong(200, 600) // update AI states after random spacing

            // If low on HP, prioritize searching active spawn pads
            val isLowHp = bot.health < 40
            var nearestPickup: Pickup? = null
            if (isLowHp) {
                var pickDist = 600f
                pickups.forEach { pick ->
                    if (pick.active) {
                        val d = getDistance(bot.x, bot.y, pick.x, pick.y)
                        if (d < pickDist) {
                            pickDist = d
                            nearestPickup = pick
                        }
                    }
                }
            }

            if (nearestPickup != null) {
                // Charge towards Pickup
                val angleToPick = atan2(nearestPickup!!.y - bot.y, nearestPickup!!.x - bot.x)
                val speed = 3.5f
                bot.vx = cos(angleToPick) * speed
                bot.vy = sin(angleToPick) * speed
                bot.angle = (angleToPick * 180 / Math.PI).toFloat()
            } else if (nearestVic != null) {
                // Found combat target! 
                val angleToVic = atan2(nearestVic!!.y - bot.y, nearestVic!!.x - bot.x)
                bot.angle = (angleToVic * 180 / Math.PI).toFloat()

                // Combat maneuver: Strafe sideways under target face, or pull closer
                val strafeAngle = angleToVic + if (Random.nextBoolean()) 1.2f else -1.2f
                val speed = 4f
                bot.vx = cos(strafeAngle) * speed
                bot.vy = sin(strafeAngle) * speed
                
                // Shoot weapon checks
                bot.isShooting = Random.nextFloat() < 0.65f // high trigger chance
            } else {
                // Roam around: search spots randomly and explore
                val roamAngle = Random.nextFloat() * 2 * Math.PI.toFloat()
                val speed = Random.nextFloat() * 1.5f + 1.5f
                bot.vx = cos(roamAngle) * speed
                bot.vy = sin(roamAngle) * speed
                bot.angle = (roamAngle * 180 / Math.PI).toFloat()
                bot.isShooting = false
            }
            
            // Randomly switch weapons to keep lobbies exciting!
            if (Random.nextFloat() < 0.05f) {
                val randomWeapon = WeaponType.values()[Random.nextInt(WeaponType.values().size)]
                bot.currentWeapon = randomWeapon
                bot.ammo = randomWeapon.ammoCapacity
            }
        }

        // Action: Execute shoot if weapon ready
        if (bot.isShooting && !bot.isDead) {
            triggerShootCommand(bot)
        }
    }

    private fun matchTimerCountDown(dtMs: Long) {
        // Decrement timer
        if (_gameWinner.value == null) {
            matchTimerMs -= dtMs
            val secsCap = (matchTimerMs / 1000L).coerceAtLeast(0L).toInt()
            if (secsCap != _matchTimer.value) {
                _matchTimer.value = secsCap
                
                // Broadcast ticks only on Host once per second!
                if (_gameMode.value == GamePlayMode.HostMultiplayer) {
                    networkManager?.serverBroadcast("MATCH_TIME:$secsCap")
                }
                
                if (secsCap == 0) {
                    // Times Up! Select highest frag score
                    val winner = players.maxByOrNull { it.kills }
                    val winnerName = winner?.name ?: "No One"
                    _gameWinner.value = winnerName
                    addLog("Match Ended! Winner is $winnerName with ${winner?.kills ?: 0} kills!", Color(0xFFFFEA00))
                    
                    if (_gameMode.value == GamePlayMode.HostMultiplayer) {
                        networkManager?.serverBroadcast("GAME_OVER:$winnerName")
                    }
                    
                    // Stop loop shortly
                    scope.launch {
                        delay(5000)
                        stopGame()
                    }
                }
            }
        }
    }

    // Dynamic fire weapons logic
    fun triggerShootCommand(player: Player) {
        if (player.isDead || player.reloadTimerMs > 0) return
        
        val now = System.currentTimeMillis()
        val weapon = player.currentWeapon
        if (now - player.lastShootTimeMs < weapon.fireRateMs) return
        
        if (player.ammo <= 0) {
            // Out of ammo, start reloads automatic
            player.reloadTimerMs = weapon.reloadTimeMs
            SoundEngine.playReload()
            if (player.id == localPlayerId) {
                addLog("Reloading ${weapon.nameStr}...", Color(0xFFFF9100))
            }
            return
        }

        player.lastShootTimeMs = now
        player.ammo--

        val isQuad = player.quadDamageTimerMs > 0
        val baseAngleRad = player.angle * Math.PI / 180.0
        val speed = weapon.bulletSpeed

        // Unique firing characteristics
        if (weapon == WeaponType.SHOTGUN) {
            // Fires 5 spreading bullets (Vortex shotgun)
            val spreadRad = weapon.spreadAngle * Math.PI / 180.0
            val bulletsCount = weapon.projectileCount
            
            for (i in 0 until bulletsCount) {
                val angleOffset = -spreadRad / 2.0 + (spreadRad / (bulletsCount - 1)) * i
                val finalAngleRad = baseAngleRad + angleOffset
                val bvx = cos(finalAngleRad).toFloat() * speed
                val bvy = sin(finalAngleRad).toFloat() * speed
                val bulletId = "B_${UUID.randomUUID()}"
                
                val dmg = if (isQuad) (weapon.damage * 1.5).toInt() else weapon.damage
                bullets.add(
                    Bullet(bulletId, player.id, player.name, player.x, player.y, bvx, bvy, dmg, weapon.bulletColor, GameConfig.BULLET_RADIUS, weapon, isQuadBoosted = isQuad)
                )

                if (_gameMode.value == GamePlayMode.HostMultiplayer && player.id == localPlayerId) {
                    networkManager?.serverBroadcast("SPAWN_BULLET:$bulletId:${player.id}:${player.name}:${player.x}:${player.y}:$bvx:$bvy:${weapon.ordinal}:$isQuad")
                }
            }
        } else if (weapon == WeaponType.BURST) {
            // Fires quick 3-shot burst
            scope.launch {
                for (b in 0 until 3) {
                    if (player.isDead) break
                    val bvx = cos(baseAngleRad).toFloat() * speed
                    val bvy = sin(baseAngleRad).toFloat() * speed
                    val bulletId = "B_${UUID.randomUUID()}"
                    
                    val dmg = if (isQuad) (weapon.damage * 1.5).toInt() else weapon.damage
                    bullets.add(
                        Bullet(bulletId, player.id, player.name, player.x, player.y, bvx, bvy, dmg, weapon.bulletColor, GameConfig.BULLET_RADIUS, weapon, isQuadBoosted = isQuad)
                    )

                    if (_gameMode.value == GamePlayMode.HostMultiplayer && player.id == localPlayerId) {
                        networkManager?.serverBroadcast("SPAWN_BULLET:$bulletId:${player.id}:${player.name}:${player.x}:${player.y}:$bvx:$bvy:${weapon.ordinal}:$isQuad")
                    } else if (_gameMode.value == GamePlayMode.ClientMultiplayer && player.id == localPlayerId) {
                        networkManager?.sendPayload("SHOOT:${player.x}:${player.y}:$bvx:$bvy:${weapon.ordinal}:$isQuad")
                    }
                    
                    SoundEngine.playLaserShoot(weapon)
                    delay(80) // 80ms interval inside burst laser
                }
            }
            return // Skip standard sound triggered below
        } else {
            // Standard point shot bullet
            val bvx = cos(baseAngleRad).toFloat() * speed
            val bvy = sin(baseAngleRad).toFloat() * speed
            val bulletId = "B_${UUID.randomUUID()}"
            
            val dmg = if (isQuad) (weapon.damage * 1.5).toInt() else weapon.damage
            bullets.add(
                Bullet(bulletId, player.id, player.name, player.x, player.y, bvx, bvy, dmg, weapon.bulletColor, GameConfig.BULLET_RADIUS, weapon, isQuadBoosted = isQuad)
            )

            if (_gameMode.value == GamePlayMode.HostMultiplayer && player.id == localPlayerId) {
                networkManager?.serverBroadcast("SPAWN_BULLET:$bulletId:${player.id}:${player.name}:${player.x}:${player.y}:$bvx:$bvy:${weapon.ordinal}:$isQuad")
            } else if (_gameMode.value == GamePlayMode.ClientMultiplayer && player.id == localPlayerId) {
                networkManager?.sendPayload("SHOOT:${player.x}:${player.y}:$bvx:$bvy:${weapon.ordinal}:$isQuad")
            }
        }

        SoundEngine.playLaserShoot(weapon)
    }

    private fun applyPickupToPlayer(p: Player, pick: Pickup) {
        addLog("${p.name} zapped the ${pick.type.name} BOOST!", pick.type.color)
        SoundEngine.playPickup(pick.type)

        when (pick.type) {
            PickupType.HEALTH -> {
                p.health = (p.health + 45).coerceAtMost(p.maxHealth)
            }
            PickupType.SHIELD -> {
                p.shield = (p.shield + 40).coerceAtMost(p.maxShield)
            }
            PickupType.QUAD_DAMAGE -> {
                p.quadDamageTimerMs = 12000L // 12 seconds quad boost duration
                if (p.id == localPlayerId) {
                    addLog("QUAD DAMAGE MODE LOADED!", Color(0xFFFFEA00))
                }
            }
            PickupType.MEGA_STATS -> {
                // Grant random weapon and boost caps!
                p.maxHealth = 130
                p.maxShield = 100
                p.health = 130
                p.shield = 100
                val customW = WeaponType.values()[Random.nextInt(WeaponType.values().size)]
                p.currentWeapon = customW
                p.ammo = customW.ammoCapacity
            }
        }
    }

    private fun isPositionColliding(px: Float, py: Float, radius: Float): Boolean {
        // Out of boundaries
        if (px - radius < 0 || px + radius > GameConfig.ARENA_WIDTH ||
            py - radius < 0 || py + radius > GameConfig.ARENA_HEIGHT) {
            return true
        }
        return isPositionCollidingWithWalls(px, py, radius)
    }

    private fun isPositionCollidingWithWalls(px: Float, py: Float, radius: Float): Boolean {
        obstacles.forEach { wall ->
            if (wall.contains(px, py, radius)) {
                return true
            }
        }
        return false
    }

    private fun respawnPlayer(p: Player) {
        p.isDead = false
        p.health = p.maxHealth
        p.shield = p.maxShield / 2
        p.reloadTimerMs = 0
        p.quadDamageTimerMs = 0
        p.currentWeapon = WeaponType.PLASMA
        p.ammo = WeaponType.PLASMA.ammoCapacity
        
        // Random Respawn pad spot
        p.x = Random.nextFloat() * (GameConfig.ARENA_WIDTH - 200f) + 100f
        p.y = Random.nextFloat() * (GameConfig.ARENA_HEIGHT - 200f) + 100f
        
        while (isPositionColliding(p.x, p.y, GameConfig.PLAYER_RADIUS)) {
            p.x = Random.nextFloat() * (GameConfig.ARENA_WIDTH - 200f) + 100f
            p.y = Random.nextFloat() * (GameConfig.ARENA_HEIGHT - 200f) + 100f
        }

        if (p.id == localPlayerId) {
            addLog("You respawned into the neon digital grid!", Color(0xFF00E5FF))
        }
    }

    // FX Effects Synthesizer Spark Spawners
    private fun spawnHitParticles(x: Float, y: Float, color: Color) {
        for (i in 0 until 12) {
            val angle = Random.nextFloat() * 2 * Math.PI.toFloat()
            val speed = Random.nextFloat() * 6f + 2f
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    color = color,
                    size = Random.nextFloat() * 8f + 3f,
                    lifeTimeMs = Random.nextLong(200, 450)
                )
            )
        }
    }

    private fun spawnNeonDeathExplosion(x: Float, y: Float, color: Color) {
        for (i in 0 until 35) {
            val angle = Random.nextFloat() * 2 * Math.PI.toFloat()
            val speed = Random.nextFloat() * 12f + 3f
            particles.add(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    color = color,
                    size = Random.nextFloat() * 14f + 4f,
                    lifeTimeMs = Random.nextLong(400, 800)
                )
            )
        }
    }

    fun addLog(msg: String, color: Color = Color.White) {
        scope.launch {
            messageLog.add(0, GameMessage(text = msg, color = color))
            if (messageLog.size > 20) {
                messageLog.removeAt(messageLog.size - 1)
            }
        }
    }

    private fun getDistance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        return sqrt(dx * dx + dy * dy)
    }
}
