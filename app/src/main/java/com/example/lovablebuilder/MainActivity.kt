package com.example.lovablebuilder

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

private enum class ViewTab { Chat, Preview, Code }

private val geminiHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()

private data class ChatMessage(
    val role: String, // "user" or "assistant"
    val text: String
)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                ttsReady = true
            }
        }

        setContent {
            MaterialTheme {
                AppBuilderScreen(
                    onSpeak = { text ->
                        if (ttsReady && text.isNotBlank()) {
                            val clean = text.substringBefore("```HTML_START```").trim().take(600)
                            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "reply_tts")
                        }
                    },
                    onStopSpeak = { tts?.stop() }
                )
            }
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

private val defaultHtml = """
<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <style>
    body { font-family: sans-serif; display: flex; align-items: center; justify-content: center;
           height: 100vh; margin: 0; background: #0f172a; color: #f8fafc; text-align: center; padding: 24px; }
    .card { background: #1e293b; padding: 24px; border-radius: 16px; max-width: 360px; }
    h2 { margin-top: 0; color: #38bdf8; }
  </style>
</head>
<body>
  <div class="card">
    <h2>Ready to Build</h2>
    <p>Add a Gemini API key in Key to chat live, or test prompts offline with Local Mock.</p>
  </div>
</body>
</html>
""".trimIndent()

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AppBuilderScreen(
    onSpeak: (String) -> Unit,
    onStopSpeak: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("lovable_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var apiKey by remember { mutableStateOf(prefs.getString("gemini_api_key", "") ?: "") }
    var draftKey by remember { mutableStateOf(apiKey) }
    var showKeySheet by remember { mutableStateOf(false) }

    var speakEnabled by remember { mutableStateOf(true) }
    var activeTab by remember { mutableStateOf(ViewTab.Preview) }
    var prompt by remember { mutableStateOf("") }
    var generatedHtml by remember { mutableStateOf(defaultHtml) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val messages = remember {
        mutableStateListOf(
            ChatMessage(
                "assistant",
                "Hey! Ask me to build an app or answer a question. Tap Key to add a Gemini API key, or try a local prompt like \"pomodoro timer\"."
            )
        )
    }

    val modeLabel = if (apiKey.isBlank()) {
        "Local Mock (no API key)"
    } else {
        "Live Gemini (gemini-2.5-flash)"
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0F172A))) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Builder", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(modeLabel, color = Color(0xFF94A3B8), fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = {
                    speakEnabled = !speakEnabled
                    if (!speakEnabled) onStopSpeak()
                }) {
                    Text(if (speakEnabled) "Voice On" else "Muted", color = Color(0xFF38BDF8), fontSize = 12.sp)
                }
                TextButton(onClick = {
                    draftKey = apiKey
                    showKeySheet = true
                }) {
                    Text("Key", color = Color(0xFF38BDF8), fontSize = 12.sp)
                }
                TextButton(onClick = { copyHtmlToClipboard(context, generatedHtml) }) {
                    Text("Copy", color = Color(0xFF38BDF8), fontSize = 12.sp)
                }
                TextButton(onClick = {
                    scope.launch {
                        val name = saveHtmlToDownloads(context, generatedHtml)
                        Toast.makeText(
                            context,
                            if (name != null) "Saved Downloads/$name" else "Save failed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) {
                    Text("Save", color = Color(0xFF38BDF8), fontSize = 12.sp)
                }
            }
        }

        // Tabs
        TabRow(
            selectedTabIndex = activeTab.ordinal,
            containerColor = Color(0xFF1E293B),
            contentColor = Color(0xFF38BDF8)
        ) {
            ViewTab.entries.forEach { tab ->
                Tab(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    text = { Text(tab.name) }
                )
            }
        }

        // Content area
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                ViewTab.Chat -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages) { msg ->
                            val isUser = msg.role == "user"
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                            ) {
                                Surface(
                                    color = if (isUser) Color(0xFF0284C7) else Color(0xFF1E293B),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.widthIn(max = 320.dp)
                                ) {
                                    Text(
                                        text = msg.text,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                ViewTab.Preview -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    settings.safeBrowsingEnabled = true
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest
                                    ): Boolean {
                                        val url = request.url
                                        return url.scheme != "https" || url.host != "localhost"
                                    }
                                }
                                webChromeClient = WebChromeClient()
                            }
                        },
                        update = { webView ->
                            webView.loadDataWithBaseURL(
                                "https://localhost/",
                                generatedHtml,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        }
                    )
                }

                ViewTab.Code -> {
                    Text(
                        text = generatedHtml,
                        color = Color(0xFFE2E8F0),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF020617))
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }
            }
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage ?: "",
                color = Color(0xFFFCA5A5),
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        // Prompt bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = { Text("Ask or describe an app...") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFF38BDF8),
                    unfocusedBorderColor = Color(0xFF475569)
                )
            )

            Button(
                enabled = prompt.isNotBlank() && !isLoading,
                onClick = {
                    val userText = prompt.trim()
                    prompt = ""
                    errorMessage = null
                    isLoading = true
                    messages.add(ChatMessage("user", userText))

                    val historySnapshot = messages.toList()
                    val currentKey = apiKey

                    scope.launch {
                        try {
                            val reply = withContext(Dispatchers.IO) {
                                if (currentKey.isBlank()) {
                                    val html = generateLocalTemplate(userText)
                                    "Built a local template for \"$userText\".\n```HTML_START```\n$html\n```HTML_END```"
                                } else {
                                    callGeminiWithMemory(currentKey, historySnapshot)
                                }
                            }

                            val extractedHtml = extractHtmlBlock(reply)
                            val spokenReply = reply.substringBefore("```HTML_START```").trim()
                                .ifBlank { "Updated the preview." }

                            messages.add(ChatMessage("assistant", spokenReply))
                            if (extractedHtml != null) {
                                generatedHtml = extractedHtml
                                activeTab = ViewTab.Preview
                            } else {
                                activeTab = ViewTab.Chat
                            }
                            if (speakEnabled) onSpeak(spokenReply)
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Request failed"
                            activeTab = ViewTab.Chat
                        } finally {
                            isLoading = false
                        }
                    }
                },
                modifier = Modifier.height(56.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Send")
                }
            }
        }
    }

    if (showKeySheet) {
        ModalBottomSheet(
            onDismissRequest = { showKeySheet = false },
            containerColor = Color(0xFF1E293B)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Gemini API Key", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Stored locally on this device only. Leave blank to stay in Local Mock mode.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { draftKey = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text("AIza...") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        apiKey = draftKey.trim()
                        prefs.edit().putString("gemini_api_key", apiKey).apply()
                        showKeySheet = false
                        Toast.makeText(context, "Saved API key", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("Save Key")
                    }
                    OutlinedButton(onClick = {
                        draftKey = ""
                        apiKey = ""
                        prefs.edit().remove("gemini_api_key").apply()
                        showKeySheet = false
                    }) {
                        Text("Clear")
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

private fun extractHtmlBlock(text: String): String? {
    val markerMatch = Regex("```HTML_START```\\s*([\\s\\S]*?)\\s*```HTML_END```").find(text)
    if (markerMatch != null) return markerMatch.groupValues[1].trim()

    val fenceMatch = Regex("```html\\s*([\\s\\S]*?)\\s*```", RegexOption.IGNORE_CASE).find(text)
    return fenceMatch?.groupValues?.get(1)?.trim()
}

private fun callGeminiWithMemory(apiKey: String, history: List<ChatMessage>): String {
    val contents = JSONArray()
    history.takeLast(12).forEach { msg ->
        val role = if (msg.role == "user") "user" else "model"
        contents.put(
            JSONObject()
                .put("role", role)
                .put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
        )
    }

    val systemInstruction = JSONObject().put(
        "parts",
        JSONArray().put(
            JSONObject().put(
                "text",
                "You are a helpful AI assistant and mobile web app builder. Reply conversationally and concisely. When the user asks to build or change a UI/app, include a single self-contained HTML document wrapped strictly between ```HTML_START``` and ```HTML_END```."
            )
        )
    )

    val payload = JSONObject()
        .put("system_instruction", systemInstruction)
        .put("contents", contents)

    val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
    val request = Request.Builder()
        .url(url)
        .addHeader("Content-Type", "application/json")
        .addHeader("x-goog-api-key", apiKey)
        .post(payload.toString().toRequestBody("application/json".toMediaType()))
        .build()

    return geminiHttpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            throw IOException("Gemini request failed (HTTP ${response.code})")
        }
        val json = JSONObject(body)
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw IOException("Gemini returned no response text")
        val text = (0 until parts.length())
            .mapNotNull { index -> parts.optJSONObject(index)?.optString("text")?.takeIf(String::isNotBlank) }
            .joinToString("\n")
        if (text.isBlank()) {
            throw IOException("Gemini returned no response text")
        }
        text
    }
}

private fun copyHtmlToClipboard(context: Context, html: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Generated HTML", html))
    Toast.makeText(context, "HTML copied", Toast.LENGTH_SHORT).show()
}

private suspend fun saveHtmlToDownloads(context: Context, html: String): String? =
    withContext(Dispatchers.IO) {
        val fileName = "lovable_app_${System.currentTimeMillis()}.html"
        val bytes = html.toByteArray(Charsets.UTF_8)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/html")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext null
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@withContext null
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                fileName
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).outputStream().use { it.write(bytes) }
                fileName
            }
        } catch (_: Exception) {
            null
        }
    }

private fun generateLocalTemplate(userPrompt: String): String {
    val q = userPrompt.lowercase()
    val escaped = userPrompt.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return when {
        "timer" in q || "pomodoro" in q -> """
            <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1.0">
            <style>body{font-family:sans-serif;background:#0f172a;color:#f8fafc;display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;margin:0;gap:16px}#t{font-size:56px;color:#38bdf8}button{padding:12px 20px;border:0;border-radius:10px;background:#0284c7;color:#fff}</style></head>
            <body><div id="t">25:00</div><div><button onclick="go()">Start</button><button onclick="rst()">Reset</button></div><p>$escaped</p>
            <script>let s=1500,iv=null;const r=()=>t.textContent=String(s/60|0).padStart(2,'0')+':'+String(s%60).padStart(2,'0');function go(){if(!iv)iv=setInterval(()=>{if(s>0){s--;r()}},1000)}function rst(){clearInterval(iv);iv=null;s=1500;r()}</script></body></html>
        """.trimIndent()
        else -> """
            <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1.0">
            <style>body{font-family:sans-serif;background:#0f172a;color:#f8fafc;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;padding:20px}.box{background:#1e293b;padding:24px;border-radius:16px;text-align:center}#c{font-size:48px;color:#38bdf8;margin:16px 0}button{padding:12px 24px;border:0;border-radius:10px;background:#38bdf8;color:#0f172a;font-weight:bold}</style></head>
            <body><div class="box"><h3>$escaped</h3><div id="c">0</div><button onclick="c.textContent=+c.textContent+1">Tap</button></div></body></html>
        """.trimIndent()
    }
}
