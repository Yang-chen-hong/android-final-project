# 校园设备巡检 · Room Lab

一个基于 **Kotlin + Jetpack Compose + Room** 的 Android 校园设备巡检应用：按教室查询设备巡检任务，在表单中完成现场拍照或相册选图、填写备注与巡检地址，并把记录保存在本机；历史记录支持检索、筛选和按日期归档；「轨迹」页使用系统定位采集真实行进轨迹，通过高德地图展示并支持历史回放。

巡检记录、照片、轨迹和设置均保存在设备本地。教学后端只负责返回设备任务列表。

## 功能

### 巡检首页

- **教室查询**：输入教室编号并点击「查询」，通过 OkHttp 请求本地教学后端。示例数据中 `A203` 返回 8 台设备，`A204` 返回 2 台设备；查询过程中可以取消，失败后显示原因并可重试。
- **离线示例**：尚未加载任务时提供「打开本地示例设备」，不启动后端也可以体验表单、保存和历史的完整流程。
- **完成进度**：显示完成率圆环、已完成 / 待完成 / 总数；本轮从有未完成变为全部完成时给出完成提示。
- **完成判定**：以本机 Room 中是否存在同一 `taskId` 的巡检记录为准，不依赖服务端返回的 `status` 字段。同一设备可以多次巡检，历史记录不会互相覆盖。
- **搜索与筛选**：支持按设备名称、位置、任务编号搜索，以及「全部 / 待巡检 / 已完成」筛选；未启用筛选时按「待巡检」「已完成」分组展示，可折叠。
- **巡检员**：首页顶部显示并可就地修改当前巡检员姓名，保存在 DataStore 中，供巡检表单和轨迹记录使用。
- **设置入口**：首页右上角打开设置面板，可切换浅色 / 深色 / 跟随系统主题、查看应用信息，并在 Debug 构建中注入或清理测试数据。

### 填写巡检

- 顶部展示设备名称、位置、当前巡检员以及该设备的上次巡检时间。
- **现场照片**：最多 3 张；支持应用内拍照和系统相册多选。照片会立即复制到应用私有目录，以 UUID 命名，保存前可预览、删除或撤销删除。
- **备注**：选填，上限 200 字。
- **巡检地址**：默认带入任务的位置，可手动修改；地址为空时不能保存。
- **定位状态**：可请求一次系统定位并展示当前精度。定位仅作状态提示，不会自动回填地址，也不会写入巡检记录。
- **保存**：将任务 ID、设备名、地址、巡检员、备注和以换行分隔的照片文件名写入 Room；成功后播放保存动画并进入对应记录详情。保存失败时停留在表单并提示重试。
- 直接返回或放弃未保存的表单时，本次新加入的照片文件会被删除。

### 历史记录

- 展示记录总数、最近巡检时间和日期范围等概览。
- 可按设备 / 位置 / 备注 / 巡检员搜索，按「全部 / 有照片」筛选，按巡检员筛选；日期筛选使用底部滚轮选择器。
- 记录按日期分组（今天 / 昨天 / 更早日期），最新在前；日期分组可折叠，列表底部会如实显示当前可见条数。
- 列表行展示设备、位置、巡检员、时间、首张照片缩略图、照片数量；当备注中出现未被否定的「异常」或「故障」时显示异常标签（如「无异常」「未发现异常」不会误标）。
- 点击记录进入详情：设备信息、巡检信息、备注、照片网格、同一设备的其他巡检记录（最多 5 条）。照片支持全屏查看、左右翻页和缩略图跳转。

### 定位与轨迹

- 使用 Android 系统 `LocationManager` 同时订阅 GPS 与网络定位，记录真实轨迹；不内置模拟轨迹数据。
- 开始记录时按需申请定位权限；记录中会做精度过滤和采样点去重（例如过滤精度过差的点、移动很小时不重复记点），并实时统计点数、距离和时长。
- 地图使用高德 3D 地图 SDK：绘制前将系统定位的 WGS-84 坐标转换为高德使用的 GCJ-02 坐标，并标记起点、终点。
- 结束记录后可命名并保存轨迹；保存失败保留采样点，可重试。取消保存后数据为「待保存」状态，可重新开始或清空。
- 保存成功后可以在历史轨迹中点击任意一条有采样点的轨迹回放：支持播放 / 暂停、重新播放、拖动进度和退出回放；同时显示该轨迹的统计。
- 离开轨迹页时会停止定位监听并清空尚未保存的采样点；未保存的点不会跨页面保留。

## 技术栈

| 类别 | 使用内容 |
| --- | --- |
| 语言与界面 | Kotlin 2.2.10、Jetpack Compose（BOM 2026.02.01）、Material 3 |
| 构建 | Gradle 9.4.1、Android Gradle Plugin 9.2.1、JDK 21、KSP 2.3.4 |
| Android 版本 | `compileSdk 37`、`minSdk 24`、`targetSdk 36` |
| 本地存储 | Room 2.7.0、DataStore Preferences 1.3.0 |
| 网络 | OkHttp 4.12.0、`org.json` |
| 地图与定位 | 高德 3D 地图 SDK 10.0.600、系统 `LocationManager` |
| 其他 | Kotlin Coroutines 1.9.0、系统相机 API、Android Photo Picker |
| 测试 | JUnit 4、AndroidX Test、Espresso、Compose UI Test |

## 项目结构

```text
room-lab/
├── app/
│   └── src/main/java/com/example/inspectionlab4/
│       ├── MainActivity.kt             应用入口、底部导航、页面切换与转场
│       ├── InspectionScreen.kt         巡检首页（查询、进度、搜索筛选）
│       ├── InspectionForm.kt           巡检表单与照片保存
│       ├── InspectionHistoryScreen.kt  历史列表与巡检详情
│       ├── InspectionCamera.kt         应用内相机
│       ├── PhotoViewer.kt              全屏照片查看器
│       ├── TrackScreen.kt              轨迹记录、保存与回放界面
│       ├── TrackRecorder.kt            定位采样、去重与距离统计
│       ├── AmapTrackMap.kt             高德地图轨迹绘制
│       ├── InspectionDatabase.kt       Room 数据库与迁移
│       ├── InspectionRecord.kt         巡检记录实体
│       ├── InspectionRecordDao.kt      巡检记录 DAO
│       ├── TrackEntities.kt            轨迹实体与 DAO
│       ├── InspectionNetwork.kt        OkHttp 教学接口请求
│       ├── InspectionController.kt     查询状态、取消与重试
│       ├── InspectionModels.kt         任务与加载状态模型
│       ├── InspectorNameStore.kt       巡检员姓名持久化
│       ├── AppTheme.kt                 主题模式与全局配色
│       ├── SettingsSheet.kt            设置面板
│       ├── DebugSeed.kt                Debug 测试记录
│       └── 其余 *.kt                     文本样式、通用组件与动效
├── app/src/androidTest/...              Room DAO 仪器测试
├── backend/server.py                    Python 无依赖教学接口
├── docs/screenshots/                    界面截图（01–11 早期版本，12–16 当前版本补充）
└── gradle/libs.versions.toml            依赖版本目录
```

界面层的整体结构是一个 Activity + Compose：`MainActivity.kt` 负责底部「巡检 / 历史记录 / 轨迹」三个标签页、表单和详情的切换，以及标签切换时的圆形扩散转场；表单页和详情页作为全屏内容覆盖在标签页之上。项目当前没有使用 ViewModel、依赖注入框架或 Navigation Compose，页面状态直接保存在 Compose 状态中，持久数据通过 DAO 的 Flow 驱动。

## 数据与本地存储

| 数据 | 存储位置 | 说明 |
| --- | --- | --- |
| 巡检记录 | Room 数据库 `inspection.db` 中的 `inspection_records` 表 | 字段包括自增 ID、`taskId`、设备名、地址、巡检员、记录时间、备注、`photoNames` |
| 轨迹摘要 | `tracks` 表 | 名称、巡检员、开始 / 结束时间、总距离、采样点数 |
| 轨迹采样点 | `track_points` 表 | 轨迹 ID、WGS-84 纬度 / 经度、时间、精度；外键关联 `tracks` 并级联删除 |
| 现场照片 | 应用私有目录 `files/inspection-photos/` | 文件名为 UUID；巡检记录中只保存文件名，用换行分隔 |
| 巡检员姓名 | DataStore `inspection_settings` | 键为 `inspector_name` |
| 外观主题 | DataStore `appearance_settings` | 键为 `theme_mode`，默认浅色 |

Room 数据库当前版本为 3，内置 1→2（增加备注和照片字段）与 2→3（增加轨迹表）的迁移。巡检记录和轨迹只增不改：目前没有编辑或删除入口。

## 运行指南

### 环境要求

- JDK 21（Gradle Daemon 工具链要求；模块源码 / 目标兼容级别为 Java 11）
- Android Studio，以及 Android SDK Platform 37
- Python 3（教学后端只使用标准库，无需 `pip install`）
- Android 模拟器或真机；体验拍照需要相机权限，体验轨迹需要定位权限和系统定位服务
- 高德地图 Android Key

### 1. 配置高德地图 Key

在仓库根目录的 `local.properties` 中加入：

```properties
amap.key=你的高德地图 Android Key
```

`local.properties` 已在 `.gitignore` 中，不会被提交。Key 需绑定应用的 `applicationId`（`com.example.inspectionlab4.roomlab`）和对应签名证书的 SHA-1。该文件通常还需要 Android Studio 生成的 `sdk.dir`。

未配置正确 Key 时应用仍可构建，但「定位与轨迹」页的高德地图无法正常加载。

### 2. 启动教学后端

在仓库根目录执行：

```bash
python backend/server.py
```

终端会输出 `Teaching server http://127.0.0.1:8765`。浏览器访问 `http://127.0.0.1:8765/health` 应返回 `{"status": "ok"}`。

后端默认监听 `127.0.0.1:8765`；可用 `--port` 改端口、`--bind` 改监听地址。

### 3. 构建并运行 App

在 Android Studio 中打开仓库并运行 `app`，或使用命令行构建 Debug APK：

```powershell
.\gradlew.bat :app:assembleDebug
```

macOS / Linux 使用 `./gradlew :app:assembleDebug`。生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

将应用运行在 Android 模拟器上，应用会通过 `http://10.0.2.2:8765` 访问宿主机上的教学后端：

1. 在「巡检」页确认或修改巡检员姓名。
2. 输入 `A203` 点击「查询」，应看到 8 台设备；`A204` 返回 2 台。未启动后端时，可点击「打开本地示例设备」。
3. 点开一台设备，拍照或从相册选择照片（最多 3 张），填写备注和地址后保存。
4. 保存成功会进入详情；切换到「历史记录」可以搜索、筛选并查看该记录。
5. 切换到「轨迹」页开始记录；模拟器可在 Extended Controls → Location 中播放路线来产生位置变化，真机则实际移动。结束后保存，再在历史轨迹中点击回放。

### 真机调试（可选）

网络地址和明文 HTTP 白名单按模拟器配置写死：

- `InspectionNetwork.kt` 中的 `BASE_URL` 是 `http://10.0.2.2:8765`；
- `app/src/main/res/xml/network_security_config.xml` 只为 `10.0.2.2` 放行明文 HTTP。

如果要在真机上连接电脑上的后端，需要同时：

1. 使用 `python backend/server.py --bind 0.0.0.0` 启动后端；
2. 将 `BASE_URL` 改为电脑的局域网 IP 和端口；
3. 在 `network_security_config.xml` 中为对应 IP 放行明文 HTTP（或改用 HTTPS）；
4. 确保电脑防火墙允许该端口访问。

## 教学后端接口

后端位于 `backend/server.py`，提供以下 GET 接口：

| 接口 | 说明 |
| --- | --- |
| `/health` | 健康检查，返回 `{"status":"ok"}` |
| `/api/tasks?room=A203` | 返回指定教室的设备任务列表 |
| `/api/tasks?room=A204` | 返回 A204 的设备任务列表 |

响应结构为 `{"room":"A203","tasks":[{"id":"...","deviceName":"...","location":"...","status":"..."}]}`。`A203` 有 8 条、`A204` 有 2 条任务；其他教室返回 HTTP 400，未知路径返回 404。

接口还接受两个可选参数，便于课堂演示接口异常与状态处理：

- `scenario`：`normal`（默认）、`empty`、`error`（HTTP 500）、`retry`（同一 `key` 第一次失败、后续成功）、`slow`（延迟约 6 秒）、`malformed`（返回缺少字段的任务）。
- `key`：用于 `retry` 场景区分同一次重试请求。

当前 App 始终以 `scenario=normal` 请求；其他场景可在浏览器或命令行中直接请求接口验证。

## 权限与隐私

应用声明的权限：

| 权限 | 用途 |
| --- | --- |
| `INTERNET` | 请求教学后端、加载高德地图 |
| `CAMERA` | 应用内拍照 |
| `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION` | 表单单次定位提示、轨迹记录 |

- 相机和定位权限都在实际使用时才申请，不在启动时弹出。相册选图使用系统 Photo Picker，不需要存储权限。
- 巡检记录、照片文件和轨迹保存在应用私有存储中，教学后端只返回任务列表，不接收巡检记录、照片或轨迹。
- 除 `10.0.2.2` 的本地明文接口外，应用默认禁止明文 HTTP 流量，详见 `network_security_config.xml`。

## 测试与调试

- **Debug 测试数据**：在 Debug 构建的「巡检」页进入设置，使用「注入多日期记录」可以生成 7 条覆盖今天、昨天和 3 天前的测试记录（含无照片和带照片的情况）；「清理测试记录」按 `debug-seed-` 前缀清理测试数据，不影响真实巡检记录。
- **DAO 仪器测试**：`app/src/androidTest/java/com/example/inspectionlab4/InspectionRecordDaoTest.kt` 验证同一任务可以插入多条记录，以及关闭并重新打开数据库后记录仍然存在。连接模拟器或真机后运行：

  ```powershell
  .\gradlew.bat :app:connectedDebugAndroidTest
  ```

## 已知限制

- 巡检记录和轨迹没有编辑、删除、导出和云同步功能；删除应用数据或卸载应用会清空本机数据。
- 表单里的定位只显示精度，不会把坐标保存进巡检记录，也不会自动把位置转换成地址。
- 轨迹记录仅在前台进行；离开轨迹页会停止记录并丢弃未保存的采样点。回放按采样点顺序播放，并非按原始采集时间间隔原速重放。
- 高德地图需要有效 Key 和网络；后端地址、明文 HTTP 白名单按 Android 模拟器写死。
- 应用内相机使用系统旧版 `android.hardware.Camera` API，模拟器上的相机表现可能与真机不同，必要时可改用相册选图。

> 说明：`docs/screenshots/` 中 01–11 为项目早期版本界面截图，当前界面和交互以代码及实际构建结果为准；12–16 为最新补充的运行截图：
> - `12_home_dark.png`：深色主题首页（完成率进度卡、查询区、筛选胶囊与分组列表）
> - `13_form_current.png`：当前版本填写巡检页上半部（现场照片空态、备注 0/200、标记为异常开关、固定底栏保存）
> - `14_form_fields.png`：当前版本填写巡检页下半部（巡检地址输入与清除按钮、定位状态卡「尚未定位」）
> - `15_history_dark.png`：深色主题历史记录页（记录统计、搜索、日期与巡检员筛选、分组列表）
> - `16_track_dark.png`：深色主题定位与轨迹页（浮动统计、开始记录、历史轨迹回放列表）
