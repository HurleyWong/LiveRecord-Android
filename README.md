# LiveRecord Android

个人演出票夹和专辑收藏工具，基于 [LiveRecord iOS](https://github.com/HurleyWong/LiveRecord/tree/16bc016950bb39ab738fed6157b18536f726efaf) 的交互、图标和数据结构，用 Kotlin 与 Jetpack Compose 实现。

[下载 v0.0.1 安装包](https://github.com/HurleyWong/LiveRecord-Android/releases/tag/v0.0.1) · Android 8.0 及以上 · 本地 SQLite · 无需联网或注册

<p>
  <img src="docs/outer.png" height="400" alt="外屏票夹">
  <img src="docs/inner.png" height="400" alt="内屏列表与详情">
</p>

## 功能

- 票夹可记录场次、城市、场馆、类型、阵容、座位、票面与实付金额、其他费用、评分、备注和海报，支持想看、待看与已看状态。
- 专辑支持想要与拥有状态、艺术家、发行日期、曲目、封面、价格与听后感。
- 可搜索、筛选、按时间排序、切换海报墙和专辑墙。统计页汇总城市、演出类型、艺术家、状态与支出。支出只累计实付和其他费用。
- 调用系统分享面板发送图片。分享卡片省略座位、金额与备注。上传的原图若有票码，分享前请自行遮挡。
- 设置可切换浅色、深色和系统外观，导入或导出本地备份。

## OPPO Find N5

按可用窗口宽度布局，低于 660 dp 时单栏导航，达到 660 dp 时左侧保留列表，右侧显示详情、统计或编辑器。编辑内容和当前选择通过 ViewModel 在窗口变化时保留。未保存草稿不会写入磁盘，强制停止应用前请先保存。

依据 [OPPO 官方参数](https://www.oppo.com/cn/smartphones/series-find-n/find-n5/specs/) 在 Android 15 模拟器上以 1140 × 2616 和 2248 × 2480、440 dpi 模拟内外屏，截图使用虚构数据。未在 Find N5 真机或 ColorOS 上测试。

## 从 iOS 迁移

1. 从自己的 iOS 应用 Documents 目录取得完整的 liverecord.sqlite 副本。若在使用 WAL，先将数据库导出为包含全部已提交更改的单文件快照。
2. 将副本传到 Android，打开「设置 → 导入备份或 iOS 数据库」，选择该文件。仅导入可信文件。
3. 通过票夹和专辑核对数量，再用「导出备份」保存新副本。备份含原始图片和私人记录，未经加密。卸载应用会删除本地数据。

导入读取 iOS 的 records 和 albums 表，按本机时区显示时间。合并保留现有内容，比较字段和图片，补齐重复记录的数量。已修改的记录可能被当作新记录。单张数据库图片最大 24 MiB。独立 watchlist 表、在线购票和音乐链接解析、MusicKit、会员支付未移植。本版没有会员数量限制。

## 构建与测试

使用 JDK 21、Android SDK 37、Gradle Wrapper 9.3.1。可在 Android Studio 直接打开根目录。

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew installDebug installDebugAndroidTest
adb shell am instrument -w com.hurleywong.liverecord.test/com.hurleywong.liverecord.LibraryChecks
./gradlew assembleRelease
```

设备测试使用独立的 checks.sqlite，覆盖增删改查、大图、导入、导出、重复项、损坏文件与分享卡片。发布构建生成未签名 APK。正式更新须用同一私钥经 apksigner 签名，并递增 versionCode。不要把签名文件、密码或个人数据库提交到仓库。
