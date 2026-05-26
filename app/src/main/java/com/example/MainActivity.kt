package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.*
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme(dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0A0A0B) // Immersive dark slate background
                ) {
                    val networkManager = remember { NetworkManager() }
                    val engine = remember { GameEngine() }
                    
                    // Attach networking reference
                    LaunchedEffect(Unit) {
                        engine.networkManager = networkManager
                    }

                    // Clean shutdown when activity closes
                    DisposableEffect(Unit) {
                        onDispose {
                            engine.stopGame()
                        }
                    }

                    GameNavigationContainer(engine, networkManager)
                }
            }
        }
    }
}

@Composable
fun GameNavigationContainer(engine: GameEngine, networkManager: NetworkManager) {
    val playMode by engine.gameMode.collectAsState()
    val netState by networkManager.networkState.collectAsState()
    val context = LocalContext.current

    // Error listening to toast networks failures
    LaunchedEffect(netState) {
        if (netState is NetworkState.Error) {
            Toast.makeText(context, (netState as NetworkState.Error).message, Toast.LENGTH_LONG).show()
            engine.stopGame()
        }
    }

    when (playMode) {
        GamePlayMode.MainMenu -> {
            MainMenuScreen(engine, networkManager)
        }
        GamePlayMode.HostLobby -> {
            HostLobbyScreen(engine, networkManager)
        }
        GamePlayMode.JoinLobby -> {
            JoinLobbyScreen(engine, networkManager)
        }
        GamePlayMode.Skirmish, GamePlayMode.ClientMultiplayer, GamePlayMode.HostMultiplayer -> {
            MainGameScreen(
                engine = engine,
                onBackToMenu = {
                    engine.stopGame()
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainMenuScreen(engine: GameEngine, networkManager: NetworkManager) {
    var username by remember { mutableStateOf("Neon_Rider_" + kotlin.random.Random.nextInt(100, 999)) }
    var selectedSkin by remember { mutableStateOf(GameConfig.SKIN_COLORS[0]) }
    
    // Server join input caches
    var joinIp by remember { mutableStateOf(networkManager.getLocalIpAddress()) }
    var joinPort by remember { mutableStateOf("8900") }

    val infiniteTransition = rememberInfiniteTransition(label = "pulsing")
    val neonAuraOpacity by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "neon_logo"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0B))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(20.dp))
            
            // NEON TITLE SECTION
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "NEON ARENA",
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp,
                    color = Color(0xFF00E5FF),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                Text(
                    text = "TOP-DOWN MULTIPLAYER SHOOTER",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = Color(0xFFFF1744).copy(alpha = neonAuraOpacity),
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        // PROFILE EDITING PANEL
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "PLAYER IDENTITY",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier.align(Alignment.Start)
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    TextField(
                        value = username,
                        onValueChange = { if (it.length <= 15) username = it },
                        label = { Text("Enter Username") },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF1E293B),
                            unfocusedContainerColor = Color(0xFF1E293B),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedLabelColor = Color(0xFF00E5FF),
                            unfocusedLabelColor = Color.LightGray,
                            focusedIndicatorColor = Color(0xFF00E5FF)
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(18.dp))

                    // Skin Color list selection
                    Text(
                        text = "SELECT NEON SKIN COLOR",
                        color = Color.LightGray,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Start)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        GameConfig.SKIN_COLORS.forEach { hex ->
                            val skinColor = Color(android.graphics.Color.parseColor(hex))
                            val isSelected = selectedSkin == hex
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(skinColor)
                                    .border(
                                        3.dp,
                                        if (isSelected) Color.White else Color.Transparent,
                                        CircleShape
                                    )
                                    .clickable { selectedSkin = hex }
                            )
                        }
                    }
                }
            }
        }

        // SYSTEM LAUNCH OPTIONS GRIDS
        item {
            // Mode 1: Bot Skirmish
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "OFFLINE TRAINING SIMULATOR",
                        color = Color(0xFF00E676),
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Battle 6 elite artificial intelligence bots. Instant matching, complete weapon selections, and zero cellular latency.",
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            engine.startSkirmish(username, selectedSkin)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Launch Skirmish", tint = Color.Black)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("LAUNCH BOT SKIRMISH", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            // Mode 2: Host Room Server
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "HOST MULTIPLAYER SECTOR",
                        color = Color(0xFF00E5FF),
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Spin up a local background server. Share your network address and coordinate real-time connections to your match room.",
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            engine.startHostingLobby()
                            engine.setHostDetails(username, selectedSkin)
                            networkManager.hostGame()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E5FF)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Host Sector", tint = Color.Black)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("SPIN UP MULTIPLAYER ROOM", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            // Mode 3: Join Room Client Connect
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "JOIN ONLINE GRID ROOM",
                        color = Color(0xFFFF1744),
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextField(
                            value = joinIp,
                            onValueChange = { joinIp = it },
                            label = { Text("Server LAN IP") },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF1E293B),
                                unfocusedContainerColor = Color(0xFF1E293B),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1.5f),
                            singleLine = true
                        )
                        TextField(
                            value = joinPort,
                            onValueChange = { joinPort = it },
                            label = { Text("Port") },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color(0xFF1E293B),
                                unfocusedContainerColor = Color(0xFF1E293B),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(0.7f),
                            singleLine = true
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    
                    Button(
                        onClick = {
                            val portInt = joinPort.toIntOrNull() ?: 8900
                            engine.connectToHost(joinIp, portInt, username, selectedSkin)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF1744)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = "Join Grid", tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("CONNECT TO LOCAL SERVER", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(modifier = Modifier.height(30.dp))
        }
    }
}

@Composable
fun HostLobbyScreen(engine: GameEngine, networkManager: NetworkManager) {
    val context = LocalContext.current
    val hostIp = networkManager.getLocalIpAddress()
    val players = engine.players

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040815))
            .statusBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "MULTIPLAYER ROOM SERVER",
            color = Color(0xFF00E5FF),
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.sp
        )

        // HOST IP SHARER WIDGET
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                .clickable {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Host IP", hostIp)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(context, "IP Address Copied to Clipboard!", Toast.LENGTH_SHORT).show()
                }
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "YOUR HOST CONNECT IP",
                    color = Color.LightGray,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "$hostIp : 8900",
                    color = Color(0xFFFFEA00),
                    fontSize = 26.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "TAP THIS CARD TO SHARE & COPY",
                    color = Color(0xFF00E5FF),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // INTRUCTIONS EXPLAINER
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF070709)),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF1E293B).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Info, contentDescription = "Info", tint = Color(0xFF38BDF8))
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    "To join, other players must connect to the same local Wi-Fi router / mobile hotspot and input your IP above.",
                    color = Color.LightGray,
                    fontSize = 11.sp
                )
            }
        }

        // CONNECTED PLAYERS LIST
        Text(
            text = "CONNECTED ROSTER MEMBERS (${players.size})",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Start)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F172A).copy(alpha = 0.5f))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(players) { p ->
                val skinColor = p.getColor()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(skinColor)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = p.name,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (p.id == engine.localPlayerId) "HOST AUTHOR" else "SYNCED CLIENT",
                        color = if (p.id == engine.localPlayerId) Color(0xFF00E5FF) else Color(0xFFFF1744),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // BATTLE TRIGGERS
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    engine.stopGame()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("CANCEL ROOM", color = Color.White)
            }
            
            Button(
                onClick = {
                    engine.launchHostedMultiplayerGame()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                modifier = Modifier.weight(1f)
            ) {
                Text("LAUNCH GRID BATTLE", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun JoinLobbyScreen(engine: GameEngine, networkManager: NetworkManager) {
    val netState by networkManager.networkState.collectAsState()
    val players = engine.players

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040815))
            .statusBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "ONLINE GRID LOBBY",
            color = Color(0xFFFF1744),
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.sp
        )

        // SYNC STATUS CORE
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0D0D0F)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (netState) {
                    is NetworkState.Connecting -> {
                        CircularProgressIndicator(color = Color(0xFFFF1744))
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            "Establishing P2P handshake sync...",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    is NetworkState.Connected -> {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = Color(0xFF00E676), modifier = Modifier.size(36.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "CONNECTED AND SYNCHRONIZED!",
                            color = Color(0xFF00E676),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Awaiting Host to start match grids...",
                            color = Color.LightGray,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    else -> {}
                }
            }
        }

        // LOBBY ROSTER
        Text(
            text = "LOBBY PLAYERS ROSTER (${players.size})",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Start)
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F172A).copy(alpha = 0.5f))
                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(players) { p ->
                val skinColor = p.getColor()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(skinColor)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = p.name,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (p.id == engine.localPlayerId) "YOU" else "SYNCED PLAYER",
                        color = if (p.id == engine.localPlayerId) Color(0xFF00E5FF) else Color.Gray,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Button(
            onClick = {
                engine.stopGame()
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("LEAVE SYNC LOBBY", color = Color.White)
        }
    }
}
