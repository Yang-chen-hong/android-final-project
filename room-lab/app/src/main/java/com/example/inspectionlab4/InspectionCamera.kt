@file:Suppress("DEPRECATION")

package com.example.inspectionlab4

import android.hardware.Camera
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/**
 * 相机页（对应 Figma `Camera.tsx` 的视觉）。
 *
 * 相机实现保持原样：仍使用系统 `android.hardware.Camera`（已在真机验证通过），
 * 本次只调整取景框、九宫格、快门与底部的视觉。
 */
@Composable
internal fun InspectionCamera(remaining: Int, onBack: () -> Unit, onPhoto: (ByteArray) -> Unit) {
    var camera by remember { mutableStateOf<Camera?>(null) }
    var shooting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var captured by remember { mutableStateOf<ByteArray?>(null) }
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(flash) {
        if (flash) {
            delay(180)
            flash = false
        }
    }
    val photoCallback by rememberUpdatedState(onPhoto)

    fun releaseCamera() {
        camera?.release()
        camera = null
        shooting = false
    }

    DisposableEffect(Unit) { onDispose { releaseCamera() } }

    Column(Modifier.fillMaxSize().background(Color.Black), horizontalAlignment = Alignment.CenterHorizontally) {
        // 顶部：返回 + 标题（深色底用白色图标）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    modifier = Modifier.size(22.dp),
                    tint = Color.White,
                )
            }
            Text(
                "拍照",
                style = AppText.Section,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                "还可拍 $remaining 张",
                style = AppText.num(AppText.Caption),
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.padding(end = 12.dp).testTag("camera_remaining"),
            )
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = AppDimens.PagePadding)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0B0F0E)),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    SurfaceView(context).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                try {
                                    val info = Camera.CameraInfo()
                                    val id = (0 until Camera.getNumberOfCameras()).first { index ->
                                        Camera.getCameraInfo(index, info)
                                        info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
                                    }
                                    val opened = Camera.open(id)
                                    camera = opened
                                    val rotation = when (display?.rotation) {
                                        Surface.ROTATION_90 -> 90
                                        Surface.ROTATION_180 -> 180
                                        Surface.ROTATION_270 -> 270
                                        else -> 0
                                    }
                                    val angle = (info.orientation - rotation + 360) % 360
                                    opened.setDisplayOrientation(angle)
                                    opened.parameters = opened.parameters.apply { setRotation(angle) }
                                    opened.setPreviewDisplay(holder)
                                    opened.startPreview()
                                } catch (_: Exception) {
                                    releaseCamera()
                                    error = "相机暂时无法打开，可返回使用相册"
                                }
                            }

                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                            override fun surfaceDestroyed(holder: SurfaceHolder) { releaseCamera() }
                        })
                    }
                },
            )

            // 九宫格参考线（纯视觉）
            Canvas(Modifier.fillMaxSize()) {
                val line = Color.White.copy(alpha = 0.18f)
                val third = size.width / 3f
                val thirdH = size.height / 3f
                repeat(2) { index ->
                    drawLine(line, androidx.compose.ui.geometry.Offset((index + 1) * third, 0f), androidx.compose.ui.geometry.Offset((index + 1) * third, size.height), strokeWidth = 1.dp.toPx())
                    drawLine(line, androidx.compose.ui.geometry.Offset(0f, (index + 1) * thirdH), androidx.compose.ui.geometry.Offset(size.width, (index + 1) * thirdH), strokeWidth = 1.dp.toPx())
                }
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.35f),
                    style = Stroke(2.dp.toPx()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                )
            }

            // 拍照闪光反馈（对应 Figma 的 flash 白屏）
            if (flash) {
                Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.85f)))
            }
        }

        if (error != null) {
            Box(Modifier.padding(horizontal = AppDimens.PagePadding, vertical = 6.dp)) {
                MessagePanel(
                    text = error!!,
                    isError = true,
                    iconRes = R.drawable.ic_warning,
                )
            }
        }

        if (captured != null) {
            // 拍摄确认：重拍 / 使用照片（对应 Figma 的确认态）
            Row(
                Modifier.fillMaxWidth().padding(horizontal = AppDimens.PagePadding, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(AppDimens.ButtonCorner))
                        .background(Color.White.copy(alpha = 0.16f))
                        .clickable(role = Role.Button) { captured = null }
                        .testTag("camera_retake"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("重拍", style = AppText.Button, color = Color.White)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(AppDimens.ButtonCorner))
                        .background(AppColors.Accent)
                        .clickable(role = Role.Button) {
                            val bytes = captured
                            if (bytes != null) {
                                captured = null
                                onPhoto(bytes)
                            }
                        }
                        .testTag("camera_use"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("使用照片", style = AppText.Button, color = AppColors.OnAccent)
                }
            }
        }

        if (captured == null) Column(
            Modifier.fillMaxWidth().padding(horizontal = AppDimens.PagePadding, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .clickable(
                        enabled = camera != null && !shooting,
                        role = Role.Button,
                    ) {
                        val activeCamera = camera ?: return@clickable
                        shooting = true
                        try {
                            activeCamera.takePicture(null, null) { data, source ->
                                if (camera === source) {
                                    captured = data
                                    flash = true
                                    shooting = false
                                }
                            }
                        } catch (_: Exception) {
                            releaseCamera()
                            error = "拍照失败，请返回后重试"
                        }
                    }
                    .semantics {
                        contentDescription = "拍照快门"
                        if (shooting) stateDescription = "正在拍摄"
                    }
                    .testTag("shutter"),
                contentAlignment = Alignment.Center,
            ) {
                if (shooting) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.5.dp)
                } else {
                    Box(Modifier.size(58.dp).clip(CircleShape).background(Color.White))
                }
            }
            Text(
                "快门",
                style = AppText.Label,
                color = Color.White.copy(alpha = 0.6f),
            )
            Text(
                "拍摄后照片会加入本次巡检记录",
                style = AppText.Caption,
                color = Color.White.copy(alpha = 0.5f),
            )
        }
    }
}
