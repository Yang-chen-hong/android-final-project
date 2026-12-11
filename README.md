# 智能终端应用课程大作业 · 校园设备巡检

基于 Kotlin + Jetpack Compose 的校园设备巡检 App：设置巡检员 → 按教室联网查询设备 → 填写记录、拍照 → 保存并回查历史；另有独立的定位轨迹页，可开始/结束连续定位、保存轨迹并在地图上回看。

## 工程位置

```text
room-lab/                       # Android 工程（用 Android Studio 打开这一层）
├── app/src/main/java/com/example/inspectionlab4/
│   ├── MainActivity.kt         # 底部导航：巡检 / 历史记录 / 轨迹
│   ├── InspectionScreen.kt     # 设备查询（加载/成功/空/失败）
│   ├── InspectionForm.kt       # 巡检表单
│   ├── InspectionCamera.kt     # 拍照与相册选图
│   ├── InspectionHistoryScreen.kt / InspectionRecord*   # Room 历史与详情
│   ├── InspectorNameStore.kt   # DataStore 保存巡检员姓名
│   ├── TrackRecorder.kt        # 定位权限、连续定位、采样去重、距离统计
│   ├── TrackEntities.kt        # Room 轨迹表与轨迹点表
│   ├── TrackScreen.kt          # 轨迹页：开始/结束/保存/回看
│   └── AmapTrackMap.kt         # 高德地图绘制轨迹（WGS-84 → GCJ-02）
├── backend/server.py           # 教室设备接口（教学用）
└── gradle/                     # 版本目录与 wrapper
```

## 技术栈

Kotlin 2.2.10 · Jetpack Compose（Material 3）· Room 2.7 · Preferences DataStore · OkHttp + 协程 · 高德地图 SDK 3D · Gradle 9.4.1 / AGP 9.2.1

## 运行步骤

1. 用 Android Studio 打开 `room-lab/` 目录，等待 Gradle 同步。
2. 启动教室设备接口：`python backend/server.py`（默认 `127.0.0.1:8765`）。模拟器通过 `10.0.2.2:8765` 访问；真机调试请把 `InspectionNetwork.kt` 中的地址改成电脑局域网 IP。
3. 配置高德 Key：在 `room-lab/local.properties` 增加一行 `amap.key=你的Key`（该文件不入库）。Key 需绑定包名 `com.example.inspectionlab4.roomlab` 与该签名的 SHA1，否则地图空白。
4. 运行 `app` 模块。巡检页首次拍照会申请相机权限，轨迹页首次进入会申请定位权限。
5. 模拟器上没有真实 GPS：Extended Controls → Location → 导入/播放 GPX 轨迹，即可产生定位点并看到折线绘制。

## 分工

| 成员 | 负责内容 | 成果位置 |
| --- | --- | --- |
| 成员A | 统一界面与导航、拍照与相册 | `InspectionScreen.kt`、`InspectionForm.kt`、`InspectionCamera.kt`、`MainActivity.kt` |
| 成员B | 联网查询、Room 历史与详情、DataStore | `InspectionNetwork.kt`、`InspectionRecord*`、`InspectionDatabase.kt`、`InspectorNameStore.kt` |
| 成员C | 定位与轨迹、地图绘制、报告统稿与联调 | `TrackRecorder.kt`、`TrackEntities.kt`、`TrackScreen.kt`、`AmapTrackMap.kt`、`docs/` |
