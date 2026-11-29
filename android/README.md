# 手机端（Android）

和 Windows 版共用同一套 `web/**` 页面代码，外面套一层 WebView + 本地 loopback HTTP 服务。

```
android/
  build-apk.ps1                 # 一键出包
  app/src/main/java/.../
    MainActivity.java           # WebView 宿主 + 首次启动询问下载模型
    DownloadActivity.java       # 原生下载进度页（进度条/速度/取消）
    LocalServer.java            # 127.0.0.1:47821 静态文件 + /model/* + /__save
    ModelPack.java              # 289 个 glb 的镜像下载（4 线程 / .part / glTF 校验）
  app/src/main/assets/web/      # 由 build-apk.ps1 从 ../../web 同步，不入库
```

## 出包

需要：JDK 17、Android SDK（platform 34 + build-tools 34.0.0）、Gradle 8.7。

```powershell
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
# 产物：app\build\outputs\apk\debug\app-debug.apk
```

参数：

| 参数 | 说明 |
| --- | --- |
| `-SdkDir D:\android-sdk` | Android SDK 路径（同时写入 `local.properties`） |
| `-GradleDir D:\tools\gradle-8.7` | Gradle 解压目录 |
| `-Release` | 出 `assembleRelease`，用 `keystore.properties` 里配置的密钥签名 |

`keystore.properties`（不入库）指向 `keystore/ba-release.jks`。**这把密钥要自己备份**，
丢了就没法覆盖安装升级版本。文件不存在时只出未签名的 release 包。

## 自测

`LocalServer` 不依赖 Android，可以脱离手机验证：

```powershell
# 编译
javac -encoding UTF-8 -d out app\src\main\java\com\misuovo\baviewer\LocalServer.java `
      test\com\misuovo\baviewer\SrvTest.java
# 起服务：参数是 web 目录、模型目录、导出落盘目录
java -cp out com.misuovo.baviewer.SrvTest ..\web ..\dist\models ..\tmp-save
```

然后对 `http://127.0.0.1:47821/` 发请求即可。

## 运行时行为

- 启动即起本地服务（固定端口 47821，占用则 47822/47823），页面从 `http://127.0.0.1:47821/` 加载。
  固定端口是为了让 `localStorage`（主题、语言、上次选的学生）跨启动保留。
- 模型读 `Android/data/com.misuovo.baviewer/files/models/`，APK 里只有代码和界面（~3.2 MB）。
- 首次启动弹窗询问是否下载模型，三个选项：**全部下载** / **选角色下载** / 稍后。
  - 全部下载：`DownloadActivity` 不带 `EXTRA_FILES`，走全量。
  - 选角色下载：网页里的 `#picker` 面板（`window.__baOpenPicker()`），按 `base` 分组列出 145 个角色、
    每个角色的体积和「已下载」状态，勾选后把缺的文件名用 JSON 数组交给 `BAHost.downloadFiles(json)`，
    原生再以 `EXTRA_FILES` 启动 `DownloadActivity`，`ModelPack.pick()` 解析成清单子集，
    `ModelPack.download(ctx, dir, scope, …)` 只下这批。
  - `BAHost.missingFiles()` 返回缺的文件名 JSON 数组，页面据此把列表条目置灰、标「未下载」；
    点这种条目会直接打开选择面板并勾上对应角色。
  - 页面初始化完会调 `BAHost.pageReady()`，接住「启动弹窗里点了选角色下载」那次请求
    （那时 JS 可能还没跑起来，原生先记 `pendingPicker`）。
- 导出：页面把 blob `POST /__save?name=…`，服务端写进系统「下载」目录的 `BA-Motion-Swap/`（Android 10+ 走 MediaStore，无需权限）。
  保存成功后调用 `BAHost.showSaved(path)`，然后按「导出后」设置决定行为（存在 `SharedPreferences` 的 `ba-prefs/export_action`）：
  - `ask`（默认）弹窗：打开文件夹 / 打开文件 / 关闭
  - `folder` / `file` 直接打开
  - `none` 只弹一行 toast

  页面侧栏底部有「导出后：…」按钮（`BAHost.openExportSettings()` + `BAHost.exportAction()`），
  切换后回前台自动刷新文字。

  打开文件夹/文件都是**枚举具体 activity 再组选择器**（`queryIntentActivities` +
  `setClassName` + `EXTRA_INITIAL_INTENTS`），所以列表里是真实应用名，MT 管理器这类
  第三方文件管理器也能选。目录 URI 试三种 MIME：`vnd.android.document/directory`、
  `resource/folder`、`inode/directory`，最后用 `ACTION_VIEW_DOWNLOADS` 兜底。
  Manifest 里声明了 `<queries>`（`VIEW` + `*/*`、`VIEW_DOWNLOADS`、`bin.mt.plus` 等），
  否则 Android 11+ 的包可见性会让 `queryIntentActivities` 返回空。
- 手机端不写 Cache Storage、不缓存模型，与 Windows 版一致。

## 已经实测过的（2026-11-29）

`LocalServer` 抽成了不依赖 Android 的纯 Java 类，在 JVM 上用真实 `web/**` 和真实 289 个模型跑过：

| 项目 | 结果 |
| --- | --- |
| 289 个模型逐个 HEAD | 全部 200，`Content-Length` 与磁盘文件逐字节一致 |
| 带空格/括号/全角星号的文件名 | `Airi (Band).glb`、`Shiroko＊Terror.glb` 均正常 |
| 目录穿越 `/../`、`/model/../../` | 全部 404 |
| 单连接连续 20 次请求 | 正常（keep-alive 没串包） |
| 17 MB 模型完整下载 | 17,263,456 字节，一致 |
| `POST /__save` | 写入成功、字节一致，非法文件名会被净化 |

页面本身用无头 Edge（Chromium 158）以 412×900 手机视口跑过：

| 项目 | 结果 |
| --- | --- |
| 列表 / 模型 / 动画 | 283 个条目，加载 Eri 得到 37 个动作，Cherino 44 个 |
| WebGL 渲染 | 有画面，连续两帧像素有变化（动画在跑） |
| 底部控制条 | 396×297，完整落在 412×900 视口内，可滚动 |
| 导出对话框 | 378×488，居中不溢出 |
| 注入 `BAHost` 后（模拟 Android） | `storage`/`clear-all`/`save-row`/`delete-model` 全部隐藏；「全部下载（还差 N 个）」「选角色下载」出现且能调到原生 |
| 宿主模式下的缓存 | Cache Storage 条目 0（不重复存模型） |
| 导出落盘 | `POST /__save` → 200 → 弹出「已保存到 Download/BA-Motion-Swap/Eri - Cafe_Idle.png」，文件是 879×1920 的合法 PNG |
| 缺模型置灰 | 4 个缺失文件 → 列表 4 个条目带 `.missing`、右侧显示「未下载」 |
| 点缺模型 | 点 `Airi (Band)` → 直接打开选择面板并勾上「爱理」 |
| 选择面板分组 | 145 个角色（= `models.json` 里 145 个 `base`），全选合计 1639 MB，与清单总量一致 |
| 只下缺的 | 勾「爱理」后开始下载 → 只传 `["Airi (Band).glb"]`（`Airi.glb` 已存在，自动跳过） |
| 中英双语 | 面板标题 / 按钮 / 已下载 / 角色名都跟随 `ba-viewer-lang`（cn1/cn2 用译名，en 用原名） |
| JS 报错 / 未捕获异常 | 0 |

## 已知限制

- 需要系统 WebView 支持 import maps（Chromium 89+，2021 年以后的机器基本都满足）。
- 无键盘，快捷键不可用；播放 / 逐帧 / 导出都在界面按钮上。
- 导出画质上限建议 1080–1440，4K 和 WebM 录制在低端机上容易 OOM。
- 不支持 iOS（需要 Mac + 开发者签名，且素材版权不适合上架）。