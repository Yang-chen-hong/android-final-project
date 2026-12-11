package com.example.campusinspection.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Android 官方模拟器中 10.0.2.2 指向开发电脑的回环地址；真机调试时改成电脑的局域网 IP。
private const val BASE_URL = "http://10.0.2.2:8765"

private val client = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .build()

/** 按教室请求设备接口，并把 JSON 解析成任务列表。 */
suspend fun loadInspectionTasks(room: String): List<InspectionTask> = withContext(Dispatchers.IO) {
    val url = "$BASE_URL/api/tasks".toHttpUrl().newBuilder()
        .addQueryParameter("room", room)
        .addQueryParameter("scenario", "normal")
        .addQueryParameter("key", UUID.randomUUID().toString())
        .build()
    val body = awaitBody(Request.Builder().url(url).build())
    val root = JSONObject(body)
    check(root.getString("room") == room) { "响应教室与请求不一致" }
    val array = root.getJSONArray("tasks")
    val tasks = ArrayList<InspectionTask>(array.length())
    for (i in 0 until array.length()) {
        val item = array.getJSONObject(i)
        tasks.add(
            InspectionTask(
                id = item.getString("id"),
                deviceName = item.getString("deviceName"),
                location = item.getString("location"),
                status = item.getString("status")
            )
        )
    }
    tasks
}

// 取消协程时同时取消 OkHttp Call，避免页面退出后请求泄漏。
private suspend fun awaitBody(request: Request): String =
    suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation {
            call.cancel()
            Log.i("CampusInspection", "HTTP_CANCEL ${request.url}")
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
