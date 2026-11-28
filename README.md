# 蔚蓝档案 动作互换（离线中文版）

把 [kotonbu/ba-motion-swap](https://github.com/kotonbu/ba-motion-swap) 这个 Web 版模型查看器，打包成一个**纯离线、单文件**的 Windows 桌面程序：

- 独立窗口（WebView2），没有浏览器地址栏
- 全部资源内置在 exe 里，`web/**` 以嵌入资源方式打进单文件
- 模型放在 exe 同目录的 `models\`，由本地 loopback HTTP 服务提供，**不联网**
- 三套语言：`简体中文1`（SchaleDB 译名，只有名）/ `简体中文2`（biligame 维基译名，带姓）/ `English`
- 导出 PNG / APNG / GIF / WebP / WebM
- 可选的自定义导出目录

![截图](docs/screenshot.png)

## 使用

1. 下载 Release 里的 `BA-Motion-Swap-CN.exe`（下载后可以随便改名），放到任意文件夹（例如 `D:\BA`）
2. 在同一个文件夹里准备模型，两种方式任选：

   **方式 A：脚本下载（推荐）**

   ```bash
   python download-models.py
   ```

   读取 `web/models.json`，把 289 个 `.glb`（约 1.6 GB）下载到 `./models`，走 ghfast.top / gh-proxy 镜像。
   支持断点续传：已下好的跳过，半截文件先写 `*.part`、校验 `glTF` 头通过才改名。
   失败了就重跑，已完成的不会重新下。

   **方式 B：整合包（网盘，可选）**

   `BA-Models-CN.7z.001` ~ `.004` 四个分卷，合计 1.64 GB。
   全部下到同一个文件夹 → 右键 `.001` 用 7-Zip / WinRAR 解压 → 得到 `models\` → 放到 exe 旁边。
   SHA256 见 [`pack/checksums.txt`](pack/checksums.txt)。

   > 下载地址：<待补充>
   >
   > 也可以直接用自己的 `models` 文件夹，只要文件名和 `models.json` 对得上。

3. 双击 exe。

启动参数：

```
蔚蓝档案动作互换.exe --lang=cn1            启动语言（cn1 | cn2 | en）
蔚蓝档案动作互换.exe --export-dir="D:\导出"  自定义导出目录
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

## 自己编译

需要 .NET 8 SDK。

```powershell
.\build.ps1
```

脚本会把 `web/` 同步进工程再 `dotnet publish -c Release -o dist`。
`web/**` 会被当成 `EmbeddedResource` 打进单文件 exe，所以发布后只有 exe + `models` 两个东西。

## 已知限制

- GIF + 透明背景一定闪烁：GIF 每帧只有 1 位透明度，又要 `dispose:2` 清屏。要透明就换 WebM（真 alpha）或用不透明背景。
- 模型名（`models.json` 里的键）不能改：路由、`data-name`、hash 深链都依赖英文原名。中文只做显示层替换。
- 动画名来自 GLB 内部（如 `Cafe_Idle`），不翻译。

## 版权

- 模型、立绘、角色缩略图等素材版权归 **Nexon Games / Yostar** 所有，本项目**不包含**模型文件，仅提供下载脚本。
- 仅供学习与本地个人使用，请勿公开分发素材。
- 前端来自 [kotonbu/ba-motion-swap](https://github.com/kotonbu/ba-motion-swap)，遵循其原始许可。

### 程序图标

程序图标取自一张**同人二创作品**（角色：凯伊 / Kei）。

- 角色形象 © Nexon Games / Yostar
- 图片版权归原画师所有，此处仅作个人项目的图标使用，非商业用途
- 若作者不希望被使用，请开 issue 或联系仓库所有者，会立即替换
