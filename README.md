# 智能终端应用课程大作业 · 校园设备巡检

基于 Kotlin + Jetpack Compose 的校园设备巡检 App：设置巡检员 → 按教室查询设备 → 填写记录并保存 → 回查历史，并提供独立的定位轨迹记录与地图回看。

## 技术栈

- Kotlin 2.2.10 · Jetpack Compose（Material 3）· Navigation Compose
- OkHttp + 协程（网络请求与 JSON 解析）
- Room（巡检记录、轨迹、轨迹点）
- Preferences DataStore（巡检员姓名）
- 高德地图 SDK 3D（轨迹折线绘制与回看）

## 模块与目录

```text
app/src/main/java/com/example/campusinspection/
├── data/
│   ├── InspectionApi.kt          # 教室设备接口请求与 JSON 解析
│   ├── InspectionModels.kt       # 任务模型与加载状态
│   ├── local/                    # Room 实体、DAO、数据库
│   └── prefs/InspectorPrefs.kt   # DataStore 保存巡检员姓名
├── location/TrackRecorder.kt     # 定位权限、连续定位、采样去重与距离统计
├── map/AmapTrackMap.kt           # 高德地图绘制轨迹（WGS-84 → GCJ-02）
└── ui/
    ├── nav/AppNav.kt             # 首页 / 列表 / 表单 / 历史 / 轨迹路由
    ├── home · list · form · history · track
```

## 运行步骤

1. 用 Android Studio 打开本仓库根目录，等待 Gradle 同步（项目已配置阿里云 Maven 镜像）。
2. 启动教师提供的教室设备接口（`server.py`，默认端口 8765）。模拟器通过 `10.0.2.2:8765` 访问；真机调试请把 `InspectionApi.kt` 中的地址改为电脑局域网 IP。
3. 配置高德 Key：在 `local.properties` 增加一行 `amap.key=你的Key`（该文件不入库），Key 需绑定应用包名 `com.example.campusinspection` 与签名 SHA1。
4. 连接真机或模拟器运行 `app` 模块。首次进入轨迹页会申请定位权限；模拟器中可在 Extended Controls → Location 导入/播放 GPX 轨迹来产生定位点。

## 已实现功能

- 巡检员姓名保存（DataStore，重启后保留）
- 按教室联网查询设备，区分加载 / 成功 / 空数据 / 失败并支持重试与取消
- 巡检记录填写与保存（Room），历史列表与详情回查
- 定位授权、开始 / 结束连续定位、采样去重与距离统计
- 轨迹保存（Room）与高德地图折线绘制、历史轨迹回看（含 WGS-84 → GCJ-02 坐标转换）

## 待补充

- 拍照 / 相册选图与缩略图预览（最多 3 张）及记录详情照片回看
