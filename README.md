# LiveRecord Android

个人演出票夹和专辑收藏工具，基于 [LiveRecord iOS](https://github.com/HurleyWong/LiveRecord/tree/16bc016950bb39ab738fed6157b18536f726efaf) 的交互、图标和数据结构，用 Kotlin 与 Jetpack Compose 实现。

[下载 v0.0.6 安装包](https://github.com/HurleyWong/LiveRecord-Android/releases/tag/v0.0.6) · Android 8.0 及以上 · 本地 SQLite · 日常记录可离线使用，导入链接需要联网

<p>
  <img src="docs/outer.png" height="400" alt="外屏票夹">
  <img src="docs/inner.png" height="400" alt="内屏列表与详情">
</p>

## 0.0.6 更新

- 票夹页左上角改为「我的票夹」。三个首页统一使用蓝色圆形图标和相同字号、字重的标题。
- 展开屏幕后，专辑墙用蓝色圆角卡片标出当前专辑，名称和艺人移到封面下方。列表模式用浅色底和左侧色条标记当前行。
- 右侧专辑详情增加唱片从封套滑出的动画，点击有图片的封面仍可查看大图。

可直接覆盖安装，原有记录和视图偏好会保留。[查看历史版本](https://github.com/HurleyWong/LiveRecord-Android/releases)

<p>
  <img src="docs/albums.png" height="440" alt="内屏专辑墙选中状态与右侧唱片详情">
</p>

## 功能

- 票夹可记录场次、城市、场馆、类型、阵容、座位、票面与实付金额、其他费用、评分、备注和海报，支持想看、待看与已看状态。
- 专辑支持想要与拥有状态、艺术家、发行日期、曲目、封面、价格与听后感。
- 可搜索、筛选、按时间排序、切换海报墙和专辑墙。统计页汇总城市、演出类型、艺术家、状态与支出。支出只累计实付和其他费用。
- 调用系统分享面板发送图片。分享卡片省略座位、金额与备注。上传的原图若有票码，分享前请自行遮挡。
- 设置可切换浅色、深色和系统外观，导入或导出本地备份。

## 使用技巧

- 点底部蓝色铅笔添加记录，点右上角「更多」切换列表和封面墙、调整排序或查看统计。
- 在演出详情点「地点」，使用城市和场馆名称在地图应用中搜索。未安装兼容应用时会打开高德地图网页版。此操作只传递地点信息，无需定位权限。
- 编辑演出时点「演出时间」，滚动日期、小时和分钟。补录往年的演出可先点「选择年月日」。点「确定」后记得保存记录。

<p>
  <img src="docs/time.png" height="380" alt="演出日期和时间滚轮">
  <img src="docs/card.png" height="380" alt="完整显示中英文演唱会名称的分享图">
</p>

## 导入链接

在票夹或专辑中添加、编辑记录时，点「导入链接」，粘贴详情页地址或含地址的分享文字，再点「解析」。预览时可选择是否使用图片。点「填入表单」后仍可修改，点「保存」才写入数据库。

| 入口 | 支持的页面 | 可读取的字段 |
| --- | --- | --- |
| 票夹 | 大麦、秀动演出详情页 | 演出名称、阵容、城市、场馆、日期时间、海报 |
| 专辑 | 豆瓣音乐、Apple Music 专辑页 | 专辑名称、艺术家、发行日期、曲目、封面 |

解析只替换识别出的字段，保留座位、票价、评分和备注。已有图片时默认不替换。页面缺少年份时，应用保留原日期和时间并显示提示。多场次请核对实际购票时间。豆瓣 App 的专辑分享链接可直接粘贴。其他不含条目编号的短链接请先在浏览器展开，再复制详情页地址。需要登录、验证或已下架的页面可能无法导入。

应用在本机提取编号，点击解析后访问对应平台和图片服务。大麦等动态页面使用 Android System WebView。Apple Music 优先使用 [Apple 的公开查询接口](https://developer.apple.com/library/archive/documentation/AudioVideo/Conceptual/iTuneSearchAPI/LookupExamples.html)，无需登录。应用不会将票夹、备注或备份上传到第三方服务器。

## OPPO Find N5

按可用窗口宽度布局，低于 660 dp 时单栏导航，达到 660 dp 时左侧保留列表，右侧显示详情、统计或编辑器。编辑内容和当前选择通过 ViewModel 在窗口变化时保留。未保存草稿不会写入磁盘，强制停止应用前请先保存。

依据 [OPPO 官方参数](https://www.oppo.com/cn/smartphones/series-find-n/find-n5/specs/) 在 Android 15 模拟器上以 1140 × 2616 和 2248 × 2480、440 dpi 模拟内外屏，截图使用虚构数据。未在 Find N5 真机或 ColorOS 上测试。

<p>
  <img src="docs/stats.png" height="400" alt="内屏深色模式与演出统计">
</p>

## 从 iOS 迁移

1. 从自己的 iOS 应用 Documents 目录取得完整的 liverecord.sqlite 副本。若在使用 WAL，先将数据库导出为包含全部已提交更改的单文件快照。
2. 将副本传到 Android，打开「设置 → 导入备份或 iOS 数据库」，选择该文件。仅导入可信文件。
3. 通过票夹和专辑核对数量，再用「导出备份」保存新副本。备份含原始图片和私人记录，未经加密。卸载应用会删除本地数据。

导入读取 iOS 的 records 和 albums 表，按本机时区显示时间。合并保留现有内容，比较字段和图片，补齐重复记录的数量。已修改的记录可能被当作新记录。单张数据库图片最大 24 MiB。独立 watchlist 表、MusicKit 播放与会员支付未移植。本版没有会员数量限制。

## 界面与开源组件

导航参考 [Telegram Android](https://telegram.org/blog/crafting-android-design-and-more)。日期时间面板基于 [Telegram Android 的 NumberPicker](https://github.com/DrKLO/Telegram/blob/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7/TMessagesProj/src/main/java/org/telegram/ui/Components/NumberPicker.java) 适配。来源、修改说明和许可见 [assets/licenses](app/src/main/assets/licenses)。

## 构建与测试

使用 JDK 21、Android SDK 37、Gradle Wrapper 9.3.1。可在 Android Studio 直接打开根目录。

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew installDebug installDebugAndroidTest
adb shell am instrument -w com.hurleywong.liverecord.test/com.hurleywong.liverecord.LibraryChecks
./gradlew assembleRelease
```

设备测试使用独立的 checks.sqlite，覆盖增删改查、大图、导入、导出、重复项、损坏文件、地图查询参数与分享卡片长标题。发布构建生成未签名 APK。正式更新须用同一私钥经 apksigner 签名，并递增 versionCode。不要把签名文件、密码或个人数据库提交到仓库。

可选的在线检查会访问四个平台的公开样例，其中豆瓣从 App 分享链接开始，验证专辑名称、艺术家、发行日期和曲目数量。若页面下架或网络不可用，检查可能失败。可在 LibraryChecks.kt 中换用有效编号。

```sh
adb shell am instrument -w -e online true com.hurleywong.liverecord.test/com.hurleywong.liverecord.LibraryChecks
```
