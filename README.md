# 蔚蓝档案 动作互换（离线中文版）

把 [kotonbu/ba-motion-swap](https://github.com/kotonbu/ba-motion-swap) 这个 Web 版模型查看器，打包成**纯离线**的桌面 / 手机程序：

**Windows**（单文件 exe）

- 独立窗口（WebView2），没有浏览器地址栏
- 全部资源内置在 exe 里，`web/**` 以嵌入资源方式打进单文件
- 模型放在 exe 同目录的 `models\`，由本地 loopback HTTP 服务提供，**不联网**
- 模型可以**全部下载**，也可以**只下载你要看的角色**（一个角色通常几 MB）

**Android**（APK）

- 同一个 WebView 页面 + 内置本地服务，`web/**` 打进 `assets`
- 程序本体只有 3.2 MB，模型首次运行时用内置下载器拉取，之后完全离线

两边共同：

- 三套语言：`简体中文1`（SchaleDB 译名，只有名）/ `简体中文2`（biligame 维基译名，带姓）/ `English`
- 导出 PNG / APNG / GIF / WebP / WebM

> 两个平台是**独立的版本线**：Windows 目前 1.2.0，Android 目前 1.1.0，各自单独发版，版本号不互相对齐。

![截图](docs/screenshot.png)

## 使用（Windows）

1. 下载 Release 里的 `BA-Motion-Swap-CN.exe`（下载后可以随便改名），放到任意文件夹（例如 `D:\BA`）
2. **双击运行**。第一次打开如果没找到模型，会弹窗让你选：

   ```
   还缺 289 个模型文件
   共需 289 个模型，约 1639 MB。

   可以全部下载，也可以只挑你要看的角色 —— 一个角色通常只有几 MB。
   下载完就能完全离线使用，之后不再需要网络。
   ```

   - **全部下载** — 一次下完 289 个模型（约 1639 MB）。
   - **选角色下载** — 弹出角色列表，勾你要看的角色（145 个角色，可全选 / 全不选 / 筛选）。
     只勾「爱理」就是 11 MB，只勾「沙耶」就是 2 MB，几秒下完。
   - **稍后** — 先看界面，随时点侧栏的「选角色下载」补。

   下载时有进度条（当前文件 / 速度 / 已下大小），可随时取消；
   已下好的下次不会重下，半截文件会先写 `*.part`、校验 `glTF` 头通过才改名。
   下载完成后页面自动刷新，学生列表直接可用。

   侧栏会一直显示「全部下载（还差 N 个）」和「选角色下载」；没下载的角色在列表里显示「未下载」，
   点它就会直接打开角色面板并帮你勾上，不用自己找。想按角色补随时可以。

   不想用内置下载，也可以自己准备 `models\` 文件夹：

   - **脚本**：`python download-models.py`（同样走镜像，带断点续传）
   - 或者直接用你自己的 `models`，只要文件名和 `models.json` 对得上

3. 模型齐了直接双击 exe 就能离线用。

启动参数：

```
蔚蓝档案动作互换.exe --lang=cn1             启动语言（cn1 | cn2 | en）
蔚蓝档案动作互换.exe --export-dir="D:\导出"   自定义导出目录
蔚蓝档案动作互换.exe --download-models      跳过询问，直接开始补全模型
```

语言也可以在侧栏「选择要显示的学生。」那一行右边的下拉框里切换，会记住。

### 快捷键

| 键 | 作用 |
| --- | --- |
| `Space` | 播放 / 暂停 |
| `←` `→` | 上一帧 / 下一帧（按住 `Shift` 一次 10 帧） |
| `L` | 循环开 / 关 |
| `F` | 面部特写 |
| `R` | 重置视角 |
| `X` | 互换模型与动作来源 |
| `S` | 显示 / 隐藏学生列表 |
| `H` | 显示 / 隐藏控制面板 |
| `E` | 导出 |
| `N` | 随机学生（按当前页签） |
| `/` | 搜索学生 |

## 使用（Android）

1. 下载 Release 里的 `BA-Motion-Swap-CN-1.1.0.apk`，传到手机（微信 / QQ / 数据线 / 网盘都行）。
2. 点开安装。系统提示「禁止安装未知来源应用」时去允许一次。
3. 首次启动会问「还差 289 个模型，约 1639 MB」，可以选：

   - **全部下载** — 一次下完 289 个模型（约 1639 MB），之后完全离线。
   - **选角色下载** — 只挑你要看的角色。只勾「爱理」就是 11 MB，几秒下完。
     列表里每个角色都标了体积，145 个角色任选，已下好的会自动跳过。

   请连 Wi-Fi，进度页显示进度 / 速度 / 已用时间，可随时取消，下次从断点继续。
4. 之后想补角色，侧栏底部有「选角色下载」。列表里没下载的条目会置灰并标「未下载」，
   直接点它就会打开选择面板并勾上那个角色。

手机端的差别：

- 没有键盘，快捷键都用不了，功能都在按钮上。
- 导出后默认弹窗问「打开文件夹 / 打开文件 / 关闭」。侧栏底部「导出后：…」可以改成
  每次询问 / 自动打开文件夹 / 自动打开文件 / 不跳转。打开时会列出所有能处理的应用
  （系统文件管理、MT 管理器、相册等）让你选。
- 导出文件落在系统「下载」目录的 `BA-Motion-Swap/`；Android 10+ 走 MediaStore，不需要存储权限。
- 模型存在 `Android/data/com.misuovo.baviewer/files/models/`，卸载 App 会一起删掉。
- 白屏的话先更新系统的「Android System WebView」（需要 Chromium 89+，2021 年后的机器基本都满足）。

架构说明和自测方法见 [`android/README.md`](android/README.md)。

## 自己编译

需要 .NET 8 SDK。

```powershell
.\build.ps1
```

脚本会把 `web/` 同步进工程再 `dotnet publish -c Release -o dist`。
`web/**` 会被当成 `EmbeddedResource` 打进单文件 exe，所以发布后只有 exe + `models` 两个东西。

### Android

需要 JDK 17、Android SDK（platform 34 + build-tools 34.0.0）、Gradle 8.7。

```powershell
cd android
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1 -Release
# 产物：app\build\outputs\apk\release\app-release.apk
```

脚本会把 `web/` 同步进 `app/src/main/assets/web/`（跳过开发用的 `_ico/`），
写 `local.properties`，再调 Gradle。签名走 `android/keystore.properties`（含密码，不入库）。

## 已知限制

- GIF + 透明背景一定闪烁：GIF 每帧只有 1 位透明度，又要 `dispose:2` 清屏。要透明就换 WebM（真 alpha）或用不透明背景。
- 模型名（`models.json` 里的键）不能改：路由、`data-name`、hash 深链都依赖英文原名。中文只做显示层替换。
- 动画名来自 GLB 内部（如 `Cafe_Idle`），不翻译。
- Android 端需要 `WebView` 支持 import map / `?.` / `:has()`，也就是 Chromium 89+（2021 年后）。老机器请先更新「Android System WebView」。
- Android 端「打开文件夹」定位到子目录依赖各家文件管理器对 `resource/folder` / `inode/directory` 的支持，
  不支持时会退回系统「下载」总列表，或者只提示路径。

## 版权

- 模型、立绘、角色缩略图等素材版权归 **Nexon Games / Yostar** 所有，本项目**不包含**模型文件，仅提供下载脚本。
- 仅供学习与本地个人使用，请勿公开分发素材。
- 前端来自 [kotonbu/ba-motion-swap](https://github.com/kotonbu/ba-motion-swap)，遵循其原始许可。

### 程序图标

程序图标取自一张**同人二创作品**（角色：凯伊 / Kei）。

- 角色形象 © Nexon Games / Yostar
- 图片版权归原画师所有，此处仅作个人项目的图标使用，非商业用途
- 若作者不希望被使用，请开 issue 或联系仓库所有者，会立即替换
