# LiveRecord Android

个人演出票夹和专辑收藏工具，基于 [LiveRecord iOS](https://github.com/HurleyWong/LiveRecord/tree/16bc016950bb39ab738fed6157b18536f726efaf) 的交互、图标和数据结构，用 Kotlin 与 Jetpack Compose 实现。

[下载 v0.0.19 安装包](https://github.com/HurleyWong/LiveRecord-Android/releases/tag/v0.0.19) · Android 8.0 及以上（arm64-v8a） · 本地 SQLite · 离线截图识别可用，联网搜索演出与海报、AI 视觉识别、导入链接与匹配在线曲库需要联网

<p>
  <img src="docs/outer.png" height="400" alt="外屏票夹">
  <img src="docs/inner.png" height="400" alt="内屏列表与详情">
</p>

## 0.0.19 更新

- 移除「同步猫眼网页订单」模块界面与入口，精简设置页与导入流程（推荐使用「联网搜索演出与海报」与截图识别）。
- 调整「本机数据」导入策略：界面精简为「导入备份」，并在导入校验中仅接受本应用导出的 Android `.sqlite` 备份文件，明确拦截并提示不支持导入 iOS 数据库。

## 0.0.18 更新

- **应用深度瘦身（安装包体积缩减 60.6%）**：
  - Release 包精准保留 64 位主流架构 `arm64-v8a`（剔除模拟器 `x86` / `x86_64` 与旧 32 位 `.so` 冗余库），裁剪多余语言资源（`resources.arsc` 由 278 KiB 降至 50 KiB）与调试元数据，开启 R8 日志剥离，安装包体积由 `20.25 MiB` 大幅降至 `7.99 MiB`（解压体积由 `45.58 MiB` 降至 `16.73 MiB`），同时完整保留离线中文截图 OCR 与全部功能。
- **底部导航切换「设置」动画彻底顺滑**：
  - 重构底部悬浮胶囊 `Dock` 架构：取消胶囊宽度伸缩与 `BoxWithConstraints` 子组合重排，切换至「设置」时右侧书写按钮纯 GPU `graphicsLayer` 柔滑淡出缩放，底部胶囊保持恒定宽度并平滑居中滑移，彻底消除动画掉帧与二次回弹卡顿。
- **全链路性能优化**：
  - 新增内存解码图片 `LruCache` 缓存与按条精准失效，票夹/专辑列表滚动与切换 Tab 零闪烁瞬间出图；列表缩略图按需轻量解码大幅降低内存占用。
  - 优化 SQLite 读取（WAL 模式、循环外提升列索引、512 KiB 以内海报单次查询直出）。
  - 将「设置」页升级为 `LazyColumn` 按需渲染，移除筛选条与外观切换条的 `BoxWithConstraints` 子组合，并通过 `drawWithCache` 缓存详情页底纹路径绘制。

## 0.0.17 更新

- 全面重构「演出纪念票」与「专辑典藏卡」分享图样式：
  - 自动从演出海报或专辑封面提取主色调，生成深邃氛围光影暗色背景、植物枝叶剪影、双层 3D 叠卡层次与柔和渐变丝绸质感票面。
  - 采用锯齿撕裂虚线、两侧半圆缺口、底部波浪花边副券、多彩渐变月桂叶徽饰、专属 6 位纪念编号，以及带弧形环绕文字的镭射虹彩圆形印章（仍严格隐藏座位、价格与备注等隐私信息）。
  - 专辑分享图新增黑胶唱片从方形封套右侧探出的视觉设计，并展示艺术家、发行日期、曲目数、星级评分与精选曲目预览。
  - 点击「分享图片」后新增高清全屏纪念票预览页，支持一键「保存到相册」（`Pictures/LiveRecord`）或调用系统分享面板发送。

## 0.0.16 更新

- 全新应用图标：将设置页「关于 LiveRecord」的双层蓝调演出票根 + 声波图标正式作为应用桌面图标，新增 Android 自适应图标（Adaptive Icon）与 Material You 单色主题图标，同步更新无海报分享卡默认图标。
- 参考 [thesysdev/openui](https://github.com/thesysdev/openui) 设计语言全面焕新界面：
  - 浅色 / 深色双主题切换为高对比中性墨色与纯净画布体系（深色模式告别偏蓝底色），全站卡片统一为 1dp 极细描边与轻量层次。
  - 状态筛选条与设置页外观切换升级为 OpenUI 分段胶囊控件（SegmentedControl），底部悬浮导航与主操作按钮同步重构为高对比胶囊样式。
  - 票夹列表海报改用圆角竖版缩略图展示完整画面，状态与来源标签统一为柔和浅底徽章（Badge），日期、金额与统计数字采用等宽对齐数字（tabular figures），统计分布新增比例进度条。
  - 统一编辑页、联网搜索、海报预览、日期滚轮、AI 识别与更新弹窗的输入框、圆角胶囊按钮与弹窗视觉语言。

## 0.0.15 更新

- 升级应用内更新体验：检查更新下载并校验完安装包后，不再要求手动保存到文件管理，而是直接调起 Android 系统安装器进行覆盖安装（首次需按提示授予「安装未知应用」权限，返回后自动调起）。
- 新增安装包自动清理：更新安装完成后通过系统替换广播与启动自检自动删除临时 APK，取消安装时也会立刻清理，不占用手机存储空间。

## 0.0.14 更新

- 大幅扩充在线海报数量：多组关键词并行检索并优先排序目标城市与竖版海报，首屏最多返回 45 张候选海报，并支持「展开全部」与「加载更多海报」继续翻页，同时改用高速缩略图加载，告别列表转圈。
- 新增海报全屏大图预览：点击任意候选海报即可进入全屏大图模式（自动加载高清原图、支持双击与双指缩放平移、底部显示来源标题与上一张/下一张切换），方便看清海报上的城市、场馆和日期小字后再点「使用这张海报」。

## 0.0.13 更新

- 新增「联网搜索演出并补全」：不限购票平台（无论包厢票、转赠票、纷玩岛、猫眼、大麦或已下架的老演出），只需输入歌手、演出名称、城市或年份中的任意线索，即可并行检索猫眼/纷玩岛/票星球目录与全网公开历史演出资讯，自动补全完整演出名称、艺人、城市、场馆、场次日期与参考票档。
- 新增「官方海报在线挑选」：搜索演出时同步检索多张高清候选海报供横向点选；编辑页海报栏新增「在线搜海报」按钮，彻底解决离线识别或手动录入后海报空白的问题。
- 升级截图识别后的「全网匹配信息与官方海报」：即使历史演出已在票务平台下架，也能通过全网检索补齐海报与缺失字段；如配置了 AI 密钥，还可自动对全网搜索摘要进行精细整理。

## 0.0.12 更新

- 新增「同步猫眼历史订单」：在票夹右上角「更多」、添加演出页或「设置 → 导入」中打开内置浏览器，自行登录猫眼 H5 订单页后即可一键分页读取全部历史与待看演出订单，自动过滤已退款/关闭订单和重复记录，并批量下载海报导入。登录态仅存本机，可随时清除。
- 升级截图识别与批量导入：
  - 新增可选的「AI 视觉识别」（设置 → 导入 → AI 视觉识别），支持配置通义千问 VL、Gemini、智谱 GLM、豆包视觉、OpenAI 或自定义 OpenAI 兼容接口；API Key 使用 Android Keystore 加密存本机、不经第三方中转，支持单张订单/电子票截图与多场票夹列表长图一次识别。
  - 优化本机离线 OCR：适配猫眼与纷玩岛订单/电子票版面，自动合并左右成对字段（实付款、票面价、座位号等）、屏蔽下单/支付时间干扰，并支持单张或批量识别后「联网匹配官方海报与信息」。
  - 新增「批量识别历史截图」及多图系统分享接收，一次最多可选 20 张历史订单/票夹截图统一核对导入。

## 0.0.11 更新

- 专辑详情页的「分享图片」下方不再显示「不包含座位、费用和备注」。演出票的提示保持不变。
- 专辑分享图左上角只显示「LiveRecord」，去掉了「/ ALBUM」后缀。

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

## 检查更新

点「设置」→「检查更新」。应用会查询 [GitHub 最新正式版](https://github.com/HurleyWong/LiveRecord-Android/releases/latest)，核对版本号和对应的 APK。仅在手动操作时联网检查，不会在后台下载或自动安装。

私有仓库需要授权才能在应用内检查。也可点「直接查看 GitHub 发布页」，使用有仓库访问权限的 GitHub 账号登录后手动下载。

1. 点「设置」→「GitHub 授权」→「前往 GitHub 创建令牌」。
2. 在 GitHub 创建细粒度个人访问令牌。选择适当的有效期，在 **Repository access** 中点 **Only select repositories**，只勾选 **LiveRecord-Android**。将 **Contents** 设为 **Read-only**，无需写入权限。[GitHub 令牌设置说明](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
3. 仅把令牌粘贴到手机上的授权框，点「保存并检查」。验证成功后，令牌使用 [Android Keystore](https://developer.android.com/privacy-and-security/keystore) 管理的密钥在本机加密保存，不包含在票夹备份中。可随时「移除本机授权」，彻底撤销令牌请在 GitHub 上删除。
4. 发现新版本后，点「下载并安装」。通过文件大小、SHA-256、包名、版本和应用签名校验后，应用会直接调起系统安装器完成覆盖安装（首次会引导开启「安装未知应用」权限），安装完成或取消后自动删除临时安装包。

授权失效、网络异常、请求受限或发布页缺少对应安装包时会单独提示。没有可用校验值时，可前往 GitHub 核对发布信息。

<img src="docs/updates.png" height="410" alt="设置页的检查更新和 GitHub 授权入口">

## 使用技巧

- 点底部蓝色铅笔添加记录，点右上角「更多」切换列表和封面墙、调整排序或查看统计。
- 在演出详情点「地点」，使用城市和场馆名称在地图应用中搜索。未安装兼容应用时会打开高德地图网页版。此操作只传递地点信息，无需定位权限。
- 编辑演出时点「演出时间」，滚动日期、小时和分钟。补录往年的演出可先点「选择年月日」。点「确定」后记得保存记录。

<p>
  <img src="docs/time.png" height="380" alt="演出日期和时间滚轮">
  <img src="docs/card.png" height="380" alt="完整显示中英文演唱会名称的分享图">
</p>

## 从剪贴板新增

1. 在大麦、秀动、纷玩岛或猫眼复制演出详情链接，或者在豆瓣音乐、Apple Music 复制专辑链接。可以直接复制含链接的分享文字。
2. 打开或切回 LiveRecord。无论当前在哪一页，应用都会识别链接类型并询问是否新增。若正在编辑，提示会等到编辑结束再出现。
3. 点「新增演出」或「新增专辑」后，应用才会联网读取详情。核对预览，点「填入表单」再保存。微信小程序短链会引导你选择截图。

点「暂不新增」可跳过本次复制。要重新触发提示，请再复制一次链接。遇到多条链接时优先匹配第一条支持的详情链接。

<p>
  <img src="docs/clipboard-album.png" height="380" alt="从我的票夹识别到专辑链接">
  <img src="docs/clipboard-settings.png" height="380" alt="展开后在设置里切换自动识别剪贴板链接">
</p>

「设置」→「导入」→「自动识别剪贴板链接」默认开启。仅在应用位于前台且窗口获得焦点时检查剪贴板，跳过标为敏感的内容。系统可能会显示剪贴板访问提示。去重只在本地保存上次处理的复制时间，不记录剪贴板历史。关闭后仍可手动粘贴导入。参见 [Android 剪贴板访问说明](https://developer.android.com/reference/android/content/ClipboardManager)和[剪贴板内容描述](https://developer.android.com/reference/android/content/ClipDescription)。

## 从纷玩岛或猫眼小程序导入

1. 在微信打开演出详情页，截取包含演出全名、日期、场馆和价格的区域。建议避开订单号、票码和个人信息，不要截聊天里的分享卡片。
2. 在系统截图或相册的分享菜单中选择 **LiveRecord**。也可在「我的票夹」点铅笔 →「识别演出截图」，选择刚才的图片。
3. 在预览中核对结果，选择票档或填写票面金额。点「填入表单」后可修改错字，补齐城市、场次和时间，再点右上角的勾保存。

**只改票价** 时，打开已有演出的编辑页，点「售卖票价」旁的「导入票价」→「选择截图」，选择票档页或详情页截图。确认金额后点「填入票价」并保存。其他字段和实付金额保持原值。区间只表示上下限，其他票档可手填。

<p>
  <img src="docs/screenshot-import.png" height="380" alt="添加演出时选择识别演出截图">
  <img src="docs/screenshot-price.png" height="380" alt="单独导入票价时选择截图">
</p>

微信的[小程序短链](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/shortlink.html)用于在微信内打开小程序。LiveRecord 无法仅凭 `#小程序://纷玩岛/…` 或猫眼短码取得演出详情。可以用「复制短链并打开微信」找到页面，再按上面的步骤操作。

截图通过内置的 [ML Kit 中文文字识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)在设备上处理。LiveRecord 不上传截图，也不会自动将截图保存为海报。内置识别模型增加了安装包体积。小字、艺术字和多场次可能识别不全，请核对后保存。

## 导入链接

在票夹或专辑中添加、编辑记录时，点「导入链接」，粘贴详情页地址或含地址的分享文字，再点「解析」。预览时可选择是否使用图片。点「填入表单」后仍可修改，点「保存」才写入数据库。

| 入口 | 支持的页面 | 可读取的字段 |
| --- | --- | --- |
| 票夹 | 纷玩岛、猫眼演出详情页 | 演出名称、城市、场馆、日期时间、海报、页面票价，猫眼有阵容时也会读取 |
| 票夹 | 大麦、秀动演出详情页 | 演出名称、阵容、城市、场馆、日期时间、海报 |
| 专辑 | 豆瓣音乐、Apple Music 专辑页 | 专辑名称、艺术家、发行日期、曲目、封面 |

解析只替换识别出的字段，保留座位、实付金额、评分和备注。已有图片时默认不替换。页面缺少年份时，应用保留原日期和时间并显示提示。多场次请核对实际购票时间。豆瓣 App 的专辑分享链接可直接粘贴。其他不含条目编号的短链接请先在浏览器展开，再复制详情页地址。需要登录、验证或已下架的页面可能无法导入。

应用在本机提取编号，点击解析后访问对应平台和图片服务。大麦等动态页面使用 Android System WebView。Apple Music 优先使用 [Apple 的公开查询接口](https://developer.apple.com/library/archive/documentation/AudioVideo/Conceptual/iTuneSearchAPI/LookupExamples.html)，无需登录。应用不会将票夹、备注或备份上传到第三方服务器。

### 导入价格和文字

「导入票价」也支持纷玩岛和猫眼的演出网页链接。页面只有一个明确金额时可预填。通过普通链接或截图导入整场演出时，默认保留已有票价。

如果已有详情文字，可粘贴到「导入链接」在本机解析。仅导入票价时，粘贴带「票价」的金额即可。

例如每行一项粘贴下面的内容。

```text
【杭州】小岛乐队演唱会
票价：380/580/780元
2027年5月20日 19:30
杭州｜星河剧场
```

<img src="docs/ticket-price.png" height="380" alt="选择票档或手动输入票面金额">

## 播放专辑曲目

在「我的专辑」打开专辑，点歌曲名或播放按钮。安装了多个播放器时，选择要使用的应用。

- **网易云音乐和 QQ 音乐** 会通过对应平台的在线曲库按歌名、艺人匹配。LiveRecord 只向选中平台查询该曲目，找到唯一匹配后按歌曲编号请求播放。查不到、结果有歧义或网络出错时，可重试、换播放器或手动选择搜索。请先检查歌名和艺人是否与平台一致。
- 其他播放器优先使用 [Android 播放请求](https://developer.android.com/reference/android/provider/MediaStore#INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)。标为「搜索」或「复制并打开」的选项需手动继续操作。

播放器的[跳转方式](https://github.com/TIANLI0/MediaDuet/blob/main/docs/compatibility.md)及曲库接口可能变动。接收请求后的播放行为由播放器版本、登录状态与曲目授权决定。LiveRecord 不下载或保存音频。

## OPPO Find N5

按可用窗口宽度布局，低于 660 dp 时单栏导航，达到 660 dp 时左侧保留列表，右侧显示详情、统计或编辑器。编辑内容和当前选择通过 ViewModel 在窗口变化时保留。未保存草稿不会写入磁盘，强制停止应用前请先保存。

依据 [OPPO 官方参数](https://www.oppo.com/cn/smartphones/series-find-n/find-n5/specs/) 在 Android 15 模拟器上以 1140 × 2616 和 2248 × 2480、440 dpi 模拟内外屏，截图使用虚构数据。未在 Find N5 真机或 ColorOS 上测试。

<p>
  <img src="docs/stats.png" height="400" alt="内屏深色模式与演出统计">
</p>

## 备份与恢复

1. 在「设置 → 本机数据 → 导出备份」可将全部演出记录、专辑与图片导出为单个 `.sqlite` 备份文件。
2. 换机或重装后，打开「设置 → 本机数据 → 导入备份」选择本应用导出的 `.sqlite` 备份文件即可合并恢复。
3. 合并会保留现有内容，比较字段与图片并跳过重复记录。仅支持导入本应用导出的 Android 备份文件，不支持导入 iOS 数据库。备份含原始图片和个人记录，未经加密，卸载应用会删除本地数据。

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

设备测试使用独立的 checks.sqlite，覆盖增删改查、大图、导入、导出、重复项、损坏文件、地图查询参数、分享卡片长标题、截图识别、剪贴板内容过滤、播放器跳转参数、正式版与 APK 匹配及本机授权加密。发布构建生成未签名 APK。正式更新须用同一私钥经 apksigner 签名，并递增 versionCode。不要把签名文件、密码或个人数据库提交到仓库。

发布前请用签名后的 APK 断网试一次「识别演出截图」，确认压缩后的包能加载中文模型并显示预览。

可选的在线检查会查询网易云音乐和 QQ 音乐的曲目编号，并访问六个导入平台的公开样例，其中豆瓣从 App 分享链接开始，验证专辑名称、艺术家、发行日期和曲目数量。若页面下架或网络不可用，检查可能失败。可在 LibraryChecks.kt 中换用有效编号。

```sh
adb shell am instrument -w -e online true com.hurleywong.liverecord.test/com.hurleywong.liverecord.LibraryChecks
```
