package com.example.inspectionlab4

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// 真机通过 USB 执行 adb reverse tcp:8765 tcp:8765 后，可用 127.0.0.1 访问电脑上的后端；
// Android官方模拟器中的10.0.2.2指向教师电脑的回环地址。应用按顺序自动尝试候选地址，并记住上次成功的地址。
private val BASE_URLS = listOf(
    "http://127.0.0.1:8765",
    "http://10.0.2.2:8765",
)
@Volatile
private var preferredBaseUrl: String? = null
private val client = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .build()

// AI 分析走电脑端后端转发大模型：读超时放宽到 40 秒（大模型生成较长文本时 15 秒不够），连接超时保持 5 秒。
private val aiClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(40, TimeUnit.SECONDS)
    .writeTimeout(10, TimeUnit.SECONDS)
    .build()

suspend fun loadInspectionTasks(
    room: String, scenario: DemoScenario, requestKey: String
): List<InspectionTask> = withContext(Dispatchers.IO) {
    val body = loadTasksBody(room, scenario, requestKey)
    val root = JSONObject(body)
    check(root.getString("room") == room) { "响应实验室与请求不一致" }
    val array = root.getJSONArray("tasks")
    List(array.length()) { index ->
        val item = array.getJSONObject(index)
        InspectionTask(
            item.getString("id"), item.getString("deviceName"),
            item.getString("location"), item.getString("status")
        )
    }
}

/**
 * 依次尝试候选后端地址（上次成功的优先）：
 * - 真机连 USB 时先走 127.0.0.1（需要 adb reverse tcp:8765 tcp:8765）；
 * - 模拟器上 127.0.0.1 不通时自动回退到 10.0.2.2。
 * 只有连接失败（IOException）才切换地址；HTTP 错误、数据校验错误直接抛出。
 */
private suspend fun loadTasksBody(
    room: String, scenario: DemoScenario, requestKey: String
): String {
    val candidates = buildList {
        preferredBaseUrl?.let(::add)
        addAll(BASE_URLS.filter { it != preferredBaseUrl })
    }
    var lastError: IOException? = null
    for (baseUrl in candidates) {
        val url = "$baseUrl/api/tasks".toHttpUrl().newBuilder()
            .addQueryParameter("room", room)
            .addQueryParameter("scenario", scenario.value)
            .addQueryParameter("key", requestKey).build()
        try {
            val body = awaitBody(Request.Builder().url(url).build())
            preferredBaseUrl = baseUrl
            return body
        } catch (e: IOException) {
            lastError = e
            Log.i("InspectionLab", "HTTP_FALLBACK $baseUrl -> ${e.message}")
        }
    }
    throw IOException(
        "无法连接巡检服务。请确认电脑已启动 backend/server.py；" +
            "真机还需执行 adb reverse tcp:8765 tcp:8765，或改用局域网 IP。",
        lastError,
    )
}

// 教师提供的桥接代码：取消协程时，同时取消OkHttp Call。
private suspend fun awaitBody(request: Request, httpClient: OkHttpClient = client): String =
    suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation {
            call.cancel()
            Log.i("InspectionLab", "HTTP_CANCEL ${request.url}")
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        it.body?.string() ?: throw IOException("响应正文为空")
                    }
                    if (continuation.isActive) continuation.resume(body)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

/**
 * 请求电脑端后端的 AI 分析接口 `/api/ai/analyze`。
 *
 * - 只把「程序算好的统计文本」发给后端，由后端调用大模型做解释、总结和建议；
 * - 请求体是 JSON（mode / question / intent / stats），不包含任何 SQL，也不允许大模型查询数据库；
 * - API Key 只保存在电脑端环境变量里，APK 内不存在任何 Key；
 * - 后端未配置大模型 / 未启动 / 超时 / 返回格式异常时返回 null，由调用方自动降级为本地规则分析；
 * - 与任务查询一致：按候选地址顺序尝试（上次成功的优先，真机 127.0.0.1、模拟器 10.0.2.2）。
 */
internal suspend fun requestAiAnalysis(payload: String): JSONObject? {
    val candidates = buildList {
        preferredBaseUrl?.let(::add)
        addAll(BASE_URLS.filter { it != preferredBaseUrl })
    }
    var lastError: IOException? = null
    for (baseUrl in candidates) {
        val request = Request.Builder()
            .url("$baseUrl/api/ai/analyze")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        try {
            val body = awaitBody(request, aiClient)
            preferredBaseUrl = baseUrl
            return JSONObject(body)
        } catch (e: IOException) {
            lastError = e
            Log.i("InspectionLab", "HTTP_AI_FALLBACK $baseUrl -> ${e.message}")
        } catch (e: Exception) {
            // 响应不是合法 JSON 等：不切地址重试，直接降级
            Log.i("InspectionLab", "AI_BAD_RESPONSE $baseUrl -> ${e.message}")
            return null
        }
    }
    Log.i("InspectionLab", "AI_UNAVAILABLE ${lastError?.message}")
    return null
}
