@file:Suppress("DEPRECATION")

package com.example.inspectionlab4

import android.hardware.Camera
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun InspectionCamera(onBack: () -> Unit, onPhoto: (ByteArray) -> Unit) {
    var camera by remember { mutableStateOf<Camera?>(null) }
    var shooting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val photoCallback by rememberUpdatedState(onPhoto)

    fun releaseCamera() {
        camera?.release()
        camera = null
        shooting = false
    }

    DisposableEffect(Unit) { onDispose { releaseCamera() } }
    Column(Modifier.fillMaxSize().background(AppColors.PageBackground), horizontalAlignment = Alignment.CenterHorizontally) {
        PageHeading("拍照", onBack)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = AppDimens.PagePadding)
                .padding(top = AppDimens.CardGap)
                .clip(RoundedCornerShape(AppDimens.CardCorner))
                .background(Color(0xFF0F172A)),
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

        Column(
            Modifier.fillMaxWidth().padding(horizontal = AppDimens.PagePadding, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "拍摄后照片会加入本次巡检记录",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
            )
            Button(
                enabled = camera != null && !shooting,
                modifier = Modifier.size(76.dp).testTag("shutter"),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Primary,
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFFCBD5E1),
                    disabledContentColor = Color.White,
                ),
                contentPadding = PaddingValues(0.dp),
                onClick = {
                    val activeCamera = camera ?: return@Button
                    shooting = true
                    try {
                        activeCamera.takePicture(null, null) { data, source ->
                            if (camera === source) photoCallback(data)
                        }
                    } catch (_: Exception) {
                        releaseCamera()
                        error = "拍照失败，请返回后重试"
                    }
                },
            ) {
                if (shooting) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.5.dp)
                } else {
                    Icon(
                        painterResource(R.drawable.ic_camera),
                        contentDescription = "拍照",
                        modifier = Modifier.size(30.dp),
                        tint = Color.White,
                    )
                }
            }
            Text(
                "拍照",
                style = MaterialTheme.typography.labelMedium,
                color = AppColors.TextSecondary,
            )
        }
    }
}
