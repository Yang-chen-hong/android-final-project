package com.example.inspectionlab4

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.CoordinateConverter
import com.amap.api.maps.MapView
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions

/**
 * 高德地图轨迹视图。
 *
 * 坐标来源：系统定位返回的是 WGS-84；高德底图使用 GCJ-02（火星坐标）。
 * 绘制前统一用 CoordinateConverter 做 WGS-84 → GCJ-02 转换，避免轨迹整体偏移几百米。
 */
@Composable
fun AmapTrackMap(points: List<TrackPoint>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mapView = remember {
        // 高德合规要求：声明隐私政策展示并同意后才能初始化地图
        MapsInitializer.updatePrivacyShow(context, true, true)
        MapsInitializer.updatePrivacyAgree(context, true)
        MapView(context).apply { onCreate(null) }
    }
    // 每帧重绘前先移除上一次的折线与起终点标记
    val overlays = remember { mutableListOf<() -> Unit>() }
    var centered by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDestroy()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val aMap = view.map
            if (aMap != null) {
                // 轨迹页 Hero 自带状态胶囊/工具按钮/统计卡（Figma），关闭高德默认缩放、指南针、
                // 定位按钮与比例尺控件，避免与 Hero 浮层重叠；合规 Logo 保留。
                runCatching {
                    aMap.uiSettings?.apply {
                        setZoomControlsEnabled(false)
                        setCompassEnabled(false)
                        setMyLocationButtonEnabled(false)
                        setRotateGesturesEnabled(false)
                        setTiltGesturesEnabled(false)
                    }
                }
                overlays.forEach { it() }
                overlays.clear()

                if (points.isNotEmpty()) {
                    val latLngs = points.map { toGcj02(context, it) }
                    val polyline = aMap.addPolyline(
                        PolylineOptions()
                            .addAll(latLngs)
                            .width(14f)
                            .color(0xFF1E6BB8.toInt())
                    )
                    overlays += { polyline.remove() }
                    val start = aMap.addMarker(
                        MarkerOptions()
                            .position(latLngs.first())
                            .title("起点")
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
                    )
                    overlays += { start.remove() }
                    val end = aMap.addMarker(
                        MarkerOptions()
                            .position(latLngs.last())
                            .title("终点")
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
                    )
                    overlays += { end.remove() }

                    val target = latLngs.last()
                    if (centered) {
                        aMap.moveCamera(CameraUpdateFactory.newLatLng(target))
                    } else {
                        aMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 17f))
                        centered = true
                    }
                }
            }
        }
    )
}

private fun toGcj02(context: Context, point: TrackPoint): LatLng {
    val converter = CoordinateConverter(context)
    converter.from(CoordinateConverter.CoordType.GPS)
    converter.coord(LatLng(point.latitude, point.longitude))
    return converter.convert()
}
