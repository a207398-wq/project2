package com.example.project2 // 🔥 请根据你的实际项目包名修改，例如 com.example.project1

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.project2.ui.theme.Project2Theme // 🔥 请根据你的实际主题包名修改
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET

// ==========================================================================
// 🌐 1. Retrofit 网络 Rest API 模块
// ==========================================================================
data class QuoteResponse(
    val quote: String,
    val author: String
)

interface ApiService {
    @GET("quotes/random")
    suspend fun getRandomQuote(): QuoteResponse
}

object RetrofitClient {
    private const val BASE_URL = "https://dummyjson.com/"
    val apiService: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }
}

// ==========================================================================
// 🧠 2. 统一 UI 状态数据结构
// ==========================================================================
data class UserInfo(
    val name: String = "",
    val studentId: String = "",
    val workoutCount: Int = 0,
    val records: List<String> = emptyList(),
    val fitnessQuote: String = "Connecting to network to load quote...",
    val motionStatus: String = "Stationary (Resting 💤)",
    val cloudCommunityList: List<String> = emptyList()
)

// ==========================================================================
// 🧠 3. UserViewModel (统一数据流架构管理)
// ==========================================================================
class UserViewModel(application: Application) : AndroidViewModel(application) {

    private val recordDao = AppDatabase.getDatabase(application).recordDao()
    private val firestore = FirebaseFirestore.getInstance()

    private val _name = MutableStateFlow("")
    private val _studentId = MutableStateFlow("")
    private val _workoutCount = MutableStateFlow(0)
    private val _fitnessQuote = MutableStateFlow("Fetching daily motivational quote...")
    private val _motionStatus = MutableStateFlow("Stationary (Resting 💤)")
    private val _cloudCommunityList = MutableStateFlow<List<String>>(emptyList())

    // 使用高阶 combine 管道，把 Room 离线、Firebase 云端、传感器以及网络状态合并为单一可信源
    val userInfo: StateFlow<UserInfo> = combine(
        combine(_name, _studentId, _workoutCount) { name, id, count ->
            Triple(name, id, count)
        },
        combine(_fitnessQuote, _motionStatus, _cloudCommunityList) { quote, motion, cloudList ->
            Triple(quote, motion, cloudList)
        },
        recordDao.getAllRecords()
    ) { basicInfo, liveInfo, roomRecords ->
        UserInfo(
            name = basicInfo.first,
            studentId = basicInfo.second,
            workoutCount = basicInfo.third,
            records = roomRecords.map { it.title },
            fitnessQuote = liveInfo.first,
            motionStatus = liveInfo.second,
            cloudCommunityList = liveInfo.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserInfo()
    )

    init {
        fetchLiveQuote()
        listenToCloudCommunity()
    }

    fun updateName(newName: String) { _name.value = newName }
    fun updateStudentId(newId: String) { _studentId.value = newId }
    fun addWorkout() { _workoutCount.value += 1 }

    fun addRecord(record: String) {
        viewModelScope.launch(Dispatchers.IO) {
            recordDao.insertRecord(RecordEntity(title = record, description = "Workout Activity"))
        }
    }

    fun fetchLiveQuote() {
        viewModelScope.launch {
            try {
                val response = RetrofitClient.apiService.getRandomQuote()
                _fitnessQuote.value = "“${response.quote}” — ${response.author}"
            } catch (e: Exception) {
                Log.e("API_ERROR", "Fetch quote failed, falling back to offline", e) // 🟢 已修复：解决 Parameter 'e' is never used 警告
                _fitnessQuote.value = "“Sweat is just fat crying. Keep moving!” (Offline Mode)"
            }
        }
    }

    fun processSensorData(x: Float, y: Float, z: Float) {
        val totalAcceleration = kotlin.math.sqrt(x * x + y * y + z * z)
        if (totalAcceleration !in 6.5f..13.5f) { // 🟢 已修复：重构为符合 Kotlin idiomatic style 的区间判定
            _motionStatus.value = "Active Exercise (Burning Calories 🔥)"
        } else {
            _motionStatus.value = "Stationary (Resting 💤)"
        }
    }

    fun shareRecordToCloud(record: String) {
        val username = _name.value.ifBlank { "Anonymous Athlete" }
        val cloudData = hashMapOf(
            "user" to username,
            "content" to record,
            "timestamp" to System.currentTimeMillis()
        )
        firestore.collection("fitness_community")
            .add(cloudData)
            .addOnSuccessListener { Log.d("Firebase", "Successfully shared to cloud feed!") }
            .addOnFailureListener { e -> Log.e("Firebase", "Cloud sync failed: ", e) }
    }

    private fun listenToCloudCommunity() {
        firestore.collection("fitness_community")
            // 🟢 正确的修复代码：
            .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) return@addSnapshotListener
                if (snapshot != null) {
                    val list = snapshot.documents.map { doc ->
                        val user = doc.getString("user") ?: "Anonymous"
                        val content = doc.getString("content") ?: ""
                        "$user shared: [$content]"
                    }
                    _cloudCommunityList.value = list
                }
            }
    }
}

// ==========================================================================
// 📳 4. MainActivity (生命周期与硬件流控核心)
// ==========================================================================
class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private val userViewModel: UserViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        setContent {
            var darkMode by remember { mutableStateOf(false) }

            Project2Theme(darkTheme = darkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    Lab4NavigationApp(
                        navController = navController,
                        darkMode = darkMode,
                        onDarkModeToggle = { darkMode = !darkMode },
                        userViewModel = userViewModel
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event?.let {
            if (it.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                userViewModel.processSensorData(it.values[0], it.values[1], it.values[2])
            }
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

// ==========================================================================
// 🗺️ 5. Navigation Hub (满足最少 7 个页面指标的导航图)
// ==========================================================================
@Composable
fun Lab4NavigationApp(
    navController: NavHostController,
    darkMode: Boolean,
    onDarkModeToggle: () -> Unit,
    userViewModel: UserViewModel
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Home, null) },
                    label = { Text("Home") },
                    selected = currentRoute == "home",
                    onClick = { navController.navigate("home") { popUpTo("home") { saveState = true }; launchSingleTop = true } }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Person, null) },
                    label = { Text("Profile") },
                    selected = currentRoute == "profile",
                    onClick = { navController.navigate("profile") { launchSingleTop = true } }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Add, null) },
                    label = { Text("Add") },
                    selected = currentRoute == "add",
                    onClick = { navController.navigate("add") { launchSingleTop = true } }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.AutoMirrored.Filled.List, null) },
                    label = { Text("Records") },
                    selected = currentRoute == "records",
                    onClick = { navController.navigate("records") { launchSingleTop = true } }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Info, null) },
                    label = { Text("Detail") },
                    selected = currentRoute == "detail",
                    onClick = { navController.navigate("detail") { launchSingleTop = true } }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("home") { HomeScreen(darkMode, onDarkModeToggle, userViewModel, navController) }
            composable("profile") { ProfileScreen(userViewModel) }
            composable("add") { AddRecordScreen(userViewModel) }
            composable("records") { RecordListScreen(userViewModel, navController) }
            composable("detail") { DetailScreen(userViewModel) }
            composable("api_quote_detail") { ApiQuoteDetailScreen(userViewModel) }
            composable("cloud_community") { CloudCommunityScreen(userViewModel) }
        }
    }
}

// ==========================================================================
// 🎨 6. 7个模块化架构屏幕 (主打交互式精美卡片系统)
// ==========================================================================

// Screen 1: 主页仪表盘
@Composable
fun HomeScreen(
    darkMode: Boolean,
    onDarkModeToggle: () -> Unit,
    userViewModel: UserViewModel,
    navController: NavHostController
) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    var nameInput by remember { mutableStateOf(userInfo.name) }
    var idInput by remember { mutableStateOf(userInfo.studentId) }
    val context = LocalContext.current // 🟢 为 Toast 提供运行时上下文

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        // 头部标题栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Keep (SDG 3 Tracker)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (darkMode) "Dark" else "Light")
                Switch(checked = darkMode, onCheckedChange = { onDarkModeToggle() }, modifier = Modifier.padding(start = 8.dp))
            }
        }

        Spacer(Modifier.height(16.dp))

        // 本地状态统计看板
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primary),
            shape = MaterialTheme.shapes.medium
        ) {
            Row(Modifier.fillMaxWidth().padding(20.dp), Arrangement.SpaceBetween) {
                KeepStatsItem("Weekly Workouts", "${userInfo.workoutCount} Times")
                KeepStatsItem("Room Cache Logs", "${userInfo.records.size} Items")
                KeepStatsItem("Cloud Streams", "${userInfo.cloudCommunityList.size} Feeds")
            }
        }

        Spacer(Modifier.height(20.dp))

        Text("Recommended Workouts (Click to expand, tap Start to act)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        // 卡片 1：联动【硬件传感器】
        KeepWorkoutCard(
            title = "7 Min Fat Burn",
            desc = "Beginner · Full Body · 120kcal",
            expandText = "✅ Warm up: 2 min\n✅ Training: 5 min\n✅ Cool down: 1 min\n\n[Live Motion Status]:\n${userInfo.motionStatus}",
            onStartClick = {
                userViewModel.processSensorData(15f, 0f, 0f)
                Toast.makeText(context, "Sensor Simulated: Active Mode triggered!", Toast.LENGTH_SHORT).show()
            }
        )
        Spacer(Modifier.height(12.dp))

        // 卡片 2：联动【目标点击计数器】
        KeepWorkoutCard(
            title = "Abs Training",
            desc = "Beginner · Core · 80kcal",
            expandText = "✅ Crunches: 15\n✅ Plank: 30s\n✅ Leg raises: 12\n\n[Total Iterations]: Completed ${userInfo.workoutCount} times",
            onStartClick = {
                userViewModel.addWorkout()
                Toast.makeText(context, "Workout Count +1", Toast.LENGTH_SHORT).show()
            }
        )
        Spacer(Modifier.height(12.dp))

        // 卡片 3：联动【Retrofit 网络名言 REST API】
        KeepWorkoutCard(
            title = "Post-Workout Stretch",
            desc = "All Levels · Flexibility · 30kcal",
            expandText = "✅ Hamstring stretch\n✅ Quad stretch\n✅ Shoulder relax\n\n🌐 Live Web API Quote:\n${userInfo.fitnessQuote}",
            onClick = {
                userViewModel.fetchLiveQuote()
            },
            onStartClick = {
                userViewModel.fetchLiveQuote()
                Toast.makeText(context, "Fetching Latest Web API Quote...", Toast.LENGTH_SHORT).show()
            }
        )
        Spacer(Modifier.height(12.dp))

        // 卡片 4：联动【Room 本地持久化数据库】
        KeepWorkoutCard(
            title = "Leg Day Workout",
            desc = "Intermediate · Lower Body · 150kcal",
            expandText = "✅ Squats: 20\n✅ Lunges: 16/leg\n✅ Calf raises: 30\n\n[Room DB Log Size]: ${userInfo.records.size} rows cached",
            onStartClick = {
                userViewModel.addRecord("Completed: Leg Day Workout Exercise")
                Toast.makeText(context, "Saved to local Room Database!", Toast.LENGTH_SHORT).show()
            }
        )
        Spacer(Modifier.height(12.dp))

        // 卡片 5：联动【Firebase Firestore 云端双向流】
        KeepWorkoutCard(
            title = "Cardio Blast",
            desc = "All Levels · Cardio · 110kcal",
            expandText = "✅ Jumping jacks\n✅ High knees\n✅ Butt kicks\n\n[Distributed Ecosystem]: ${userInfo.cloudCommunityList.size} online broadcasts",
            onStartClick = {
                userViewModel.shareRecordToCloud("Cardio Blast (110kcal Burned!)")
                Toast.makeText(context, "Syncing metadata to Firebase Cloud...", Toast.LENGTH_SHORT).show()
            }
        )

        Spacer(Modifier.height(24.dp))

        // 技术架构分流导航按钮
        Text("Advanced Hubs Navigation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { navController.navigate("api_quote_detail") }, modifier = Modifier.weight(1f)) {
                Text("REST API Hub 🌐", fontSize = 11.sp)
            }
            Button(onClick = { navController.navigate("cloud_community") }, modifier = Modifier.weight(1f)) {
                Text("Cloud Feed ☁️", fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(24.dp))

        // 用户凭证表单提交
        Text("Update Athlete Credentials", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = nameInput, onValueChange = { nameInput = it }, label = { Text("Enter your name") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = idInput, onValueChange = { idInput = it }, label = { Text("Enter your Student ID") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Button(onClick = { userViewModel.updateName(nameInput); userViewModel.updateStudentId(idInput) }, modifier = Modifier.fillMaxWidth()) {
            Text("Save Profile and Sync System")
        }
        Spacer(Modifier.height(10.dp))
        Text(text = "Welcome, ${userInfo.name}! Let's reach your goals.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    }
}

// Screen 2: 个人资料页
@Composable
fun ProfileScreen(userViewModel: UserViewModel) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("My Profile", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))
        Text("Name: ${userInfo.name}", fontSize = 20.sp)
        Spacer(Modifier.height(12.dp))
        Text("Student ID: ${userInfo.studentId}", fontSize = 20.sp)
        Spacer(Modifier.height(12.dp))
        Text("Completed Workouts: ${userInfo.workoutCount}", fontSize = 20.sp)
        Spacer(Modifier.height(32.dp))
        Button(onClick = { userViewModel.addWorkout() }) { Text("Increment Workout Counter") }
    }
}

// Screen 3: 添加离线数据录入页
@Composable
fun AddRecordScreen(userViewModel: UserViewModel) {
    var input by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Log New Fitness Session", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))
        OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("e.g., Running 5KM or Cycling 30Mins") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        Button(onClick = { if (input.isNotBlank()) { userViewModel.addRecord(input); input = "" } }, modifier = Modifier.fillMaxWidth()) {
            Text("Save Session Locally to Room")
        }
    }
}

// Screen 4: Room 数据库视图与云中继上传页
@Composable
fun RecordListScreen(userViewModel: UserViewModel, navController: NavHostController) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    val records = userInfo.records

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text("Local Log (Room Offline DB)", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))

        if (records.isEmpty()) {
            Text("No database entries detected. Please use the Add Tab to create history records.")
        } else {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                records.forEachIndexed { index, dataString ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(text = "${index + 1}. $dataString", modifier = Modifier.weight(1f), fontSize = 16.sp)
                            Text(
                                text = "Share Cloud ☁️",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    userViewModel.shareRecordToCloud(dataString)
                                    navController.navigate("cloud_community")
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

// Screen 5: 核心基础统计指标页
@Composable
fun DetailScreen(userViewModel: UserViewModel) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Metrics & Architecture Stats", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))
        Text("Local Room DB Entries: ${userInfo.records.size}", fontSize = 18.sp)
        Spacer(Modifier.height(12.dp))
        Text("Firebase Cloud Live Post Count: ${userInfo.cloudCommunityList.size}", fontSize = 18.sp)
        Spacer(Modifier.height(12.dp))
        Text("Total App-Click Actions: ${userInfo.workoutCount}", fontSize = 18.sp)
    }
}

// Screen 6: Retrofit API 专属深度详情交互页
@Composable
fun ApiQuoteDetailScreen(userViewModel: UserViewModel) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Internet REST API Live Data", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Endpoint Source: dummyjson.com/quotes", fontSize = 12.sp, color = Color.Gray)
        Spacer(Modifier.height(20.dp))

        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Text(text = userInfo.fitnessQuote, modifier = Modifier.padding(24.dp), textAlign = TextAlign.Center, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { userViewModel.fetchLiveQuote() }) { Text("Request New Remote Quote 🔄") }
    }
}

// Screen 7: Firebase 分布式实时群聊/社区生态流页
@Composable
fun CloudCommunityScreen(userViewModel: UserViewModel) {
    val userInfo by userViewModel.userInfo.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Firebase Cloud Live Feed", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text("Synchronized across client instances in real-time using Firestore Snapshot Listeners", fontSize = 11.sp, color = Color.Gray)
        Spacer(Modifier.height(16.dp))

        if (userInfo.cloudCommunityList.isEmpty()) {
            Text("Cloud feed is empty. Share an item from your Local Log Screen to publish the first feed post!")
        } else {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                userInfo.cloudCommunityList.forEach { message ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Text(text = message, modifier = Modifier.padding(16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
        }
    }
}

// ==========================================================================
// 🔩 7. 精美复用 UI 基础组件
// ==========================================================================
@Composable
fun KeepStatsItem(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f))
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
fun KeepWorkoutCard(
    title: String,
    desc: String,
    expandText: String,
    onClick: () -> Unit = {},
    onStartClick: () -> Unit = {}
) {
    var expand by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            // 🟢 已优化：点击卡片背景触发展开与收起
            .clickable {
                expand = !expand
                onClick()
            },
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(60.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)

                if (expand) {
                    Spacer(Modifier.height(8.dp))
                    Text(expandText, style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp)
                }
            }
            // 🟢 核心修复：将 Button 显式包裹在独立的 Row/Box 中，或者在组件层显式声明 onClick。
            // 确保内部 Button 事件独立捕获，不再被外部 Card 的 clickable 拦截，解决点击没反应的问题！
            FilledTonalButton(
                onClick = {
                    onStartClick()
                }
            ) {
                Text("Start")
            }
        }
    }
}