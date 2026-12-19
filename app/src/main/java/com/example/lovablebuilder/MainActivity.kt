package com.example.lovablebuilder

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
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
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AppBuilderScreen()
            }
        }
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
    <h2>Live Preview Ready</h2>
    <p>Local fallback mode is active (no API key needed). Try "pomodoro timer", "counter", or "todo list".</p>
  </div>
</body>
</html>
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AppBuilderScreen() {
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var generatedHtml by remember { mutableStateOf(defaultHtml) }
    var isLoading by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("Mode: Local Mock (no API key)") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0F172A))) {

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lovable-Style Builder",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = statusBanner,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
            }
            TextButton(onClick = { showCode = !showCode }) {
                Text(if (showCode) "Show Preview" else "View Code", color = Color(0xFF38BDF8))
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (showCode) {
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
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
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
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage ?: "",
                color = Color(0xFFFCA5A5),
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E293B))
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                placeholder = { Text("Describe the app to build...") },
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
                    val currentPrompt = prompt.trim()
                    isLoading = true
                    errorMessage = null
                    scope.launch {
                        try {
                            val result = buildAppHtml(currentPrompt)
                            generatedHtml = result.html
                            statusBanner = result.modeLabel
                            showCode = false
                        } catch (e: Exception) {
                            errorMessage = "Error: ${e.localizedMessage}"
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
                    Text("Build")
                }
            }
        }
    }
}

private data class BuildResult(val html: String, val modeLabel: String)

private suspend fun buildAppHtml(userPrompt: String): BuildResult = withContext(Dispatchers.IO) {
    val apiUrl = "https://api.openai.com/v1/chat/completions"
    val apiKey = "YOUR_API_KEY_HERE"
    val model = "gpt-4o-mini"

    if (apiKey.isBlank() || apiKey == "YOUR_API_KEY_HERE") {
        return@withContext BuildResult(
            html = generateLocalTemplate(userPrompt),
            modeLabel = "Mode: Local Mock (no API key)"
        )
    }

    val html = generateHtmlFromAi(userPrompt, apiUrl, apiKey, model)
    BuildResult(html = html, modeLabel = "Mode: Live AI ($model)")
}

private fun generateLocalTemplate(userPrompt: String): String {
    val q = userPrompt.lowercase()
    val escapedPrompt = userPrompt
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    return when {
        "timer" in q || "pomodoro" in q -> """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { font-family: sans-serif; background: #0f172a; color: #f8fafc; display: flex; flex-direction: column;
                       align-items: center; justify-content: center; height: 100vh; margin: 0; gap: 16px; }
                #time { font-size: 56px; font-weight: bold; color: #38bdf8; }
                button { padding: 12px 20px; border: 0; border-radius: 10px; font-size: 16px; background: #0284c7; color: white; }
                .prompt { color: #94a3b8; font-size: 12px; max-width: 320px; text-align: center; }
              </style>
            </head>
            <body>
              <div id="time">25:00</div>
              <div>
                <button onclick="start()">Start</button>
                <button onclick="reset()">Reset</button>
              </div>
              <div class="prompt">Template for: $escapedPrompt</div>
              <script>
                let sec = 1500, iv = null;
                const render = () => {
                  const m = String(Math.floor(sec / 60)).padStart(2, '0');
                  const s = String(sec % 60).padStart(2, '0');
                  document.getElementById('time').textContent = m + ':' + s;
                };
                function start() {
                  if (iv) return;
                  iv = setInterval(() => { if (sec > 0) { sec--; render(); } }, 1000);
                }
                function reset() { clearInterval(iv); iv = null; sec = 1500; render(); }
              </script>
            </body>
            </html>
        """.trimIndent()

        "todo" in q || "task" in q || "notes" in q -> """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { font-family: sans-serif; background: #0f172a; color: #f8fafc; margin: 0; padding: 20px; }
                .row { display: flex; gap: 8px; margin-bottom: 16px; }
                input { flex: 1; padding: 10px; border-radius: 8px; border: 1px solid #334155; background: #1e293b; color: white; }
                button { padding: 10px 16px; border-radius: 8px; border: 0; background: #38bdf8; color: #0f172a; font-weight: bold; }
                li { background: #1e293b; margin-bottom: 8px; padding: 10px 12px; border-radius: 8px; list-style: none; }
                ul { padding: 0; margin: 0; }
              </style>
            </head>
            <body>
              <h2>Quick Tasks</h2>
              <div class="row">
                <input id="inp" placeholder="Add item..." />
                <button onclick="add()">Add</button>
              </div>
              <ul id="list"></ul>
              <script>
                function add() {
                  const inp = document.getElementById('inp');
                  if (!inp.value.trim()) return;
                  const li = document.createElement('li');
                  li.textContent = inp.value.trim();
                  li.onclick = () => li.remove();
                  document.getElementById('list').prepend(li);
                  inp.value = '';
                }
              </script>
            </body>
            </html>
        """.trimIndent()

        else -> """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { font-family: sans-serif; background: #0f172a; color: #f8fafc; display: flex; align-items: center;
                       justify-content: center; height: 100vh; margin: 0; padding: 20px; }
                .box { background: #1e293b; padding: 24px; border-radius: 16px; max-width: 360px; width: 100%; text-align: center; }
                #count { font-size: 48px; margin: 16px 0; color: #38bdf8; }
                button { padding: 12px 24px; border: 0; border-radius: 10px; background: #38bdf8; color: #0f172a; font-weight: bold; font-size: 16px; }
              </style>
            </head>
            <body>
              <div class="box">
                <h3>Generated Preview</h3>
                <p style="color:#cbd5e1;font-size:14px;">$escapedPrompt</p>
                <div id="count">0</div>
                <button onclick="document.getElementById('count').textContent = Number(document.getElementById('count').textContent) + 1">Tap Counter</button>
              </div>
            </body>
            </html>
        """.trimIndent()
    }
}

private fun generateHtmlFromAi(
    userPrompt: String,
    apiUrl: String,
    apiKey: String,
    model: String
): String {
    val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val messages = JSONArray().apply {
        put(
            JSONObject()
                .put("role", "system")
                .put(
                    "content",
                    "You are an expert mobile web developer. Return ONLY a single self-contained HTML file with inline CSS and JavaScript. Do not wrap the response in markdown code fences or include explanations."
                )
        )
        put(JSONObject().put("role", "user").put("content", userPrompt))
    }

    val payload = JSONObject()
        .put("model", model)
        .put("messages", messages)
        .put("temperature", 0.3)

    val request = Request.Builder()
        .url(apiUrl)
        .addHeader("Authorization", "Bearer $apiKey")
        .addHeader("Content-Type", "application/json")
        .post(payload.toString().toRequestBody("application/json".toMediaType()))
        .build()

    return client.newCall(request).execute().use { response ->
        val bodyString = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            throw RuntimeException("HTTP ${response.code}:$bodyString")
        }
        val json = JSONObject(bodyString)
        val rawContent = json
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")

        rawContent
            .replace(Regex("^```html\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^```\\s*"), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
    }
}
