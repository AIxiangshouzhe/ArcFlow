<div align="center">

<img src="./assets/logo.svg" width="88" height="88" alt="声弧 · ArcFlow" />

<h1>声弧 · ArcFlow</h1>

<p><b>专为电气工程与电动汽车（EE &amp; EV）长时间英文课堂打造的跨平台实时同传工作台</b></p>

<p>
  <a href="https://github.com/AIxiangshouzhe/ArcFlow/releases/latest">
    <img src="https://img.shields.io/github/v/release/AIxiangshouzhe/ArcFlow?style=flat-square&color=111827&label=Release" alt="Latest Release" />
  </a>
  <a href="https://github.com/AIxiangshouzhe/ArcFlow/releases">
    <img src="https://img.shields.io/github/downloads/AIxiangshouzhe/ArcFlow/total?style=flat-square&color=2563eb&label=Downloads" alt="Downloads" />
  </a>
  <a href="https://github.com/AIxiangshouzhe/ArcFlow/actions">
    <img src="https://img.shields.io/github/actions/workflow/status/AIxiangshouzhe/ArcFlow/build-ios-ipa.yml?style=flat-square&label=iOS%20CI" alt="iOS CI" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/iOS-26.0%2B-000000?style=flat-square&logo=apple&logoColor=white" alt="iOS 26.0+" />
  <img src="https://img.shields.io/badge/Web-PWA-38BDF8?style=flat-square&logo=safari&logoColor=white" alt="Web PWA" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/AIxiangshouzhe/ArcFlow?style=flat-square&color=64748b&label=License" alt="MIT License" />
  </a>
</p>

<p>
  <a href="https://github.com/AIxiangshouzhe/ArcFlow/releases/download/v1.1.0/ArcFlow-v1.1.0-debug.apk">
    <img src="https://img.shields.io/badge/Android%20APK-v1.1.0%20下载-16A34A?style=for-the-badge&logo=android&logoColor=white" alt="下载 Android APK" />
  </a>
  <a href="https://github.com/AIxiangshouzhe/ArcFlow/releases/download/v1.1.0/ArcFlow-v1.1.0-unsigned.ipa">
    <img src="https://img.shields.io/badge/iOS%20IPA-v1.1.0%20下载-111827?style=for-the-badge&logo=apple&logoColor=white" alt="下载 iOS IPA" />
  </a>
  <a href="https://aixiangshouzhe.github.io/ArcFlow/">
    <img src="https://img.shields.io/badge/Web%20%2F%20PWA-在线直接使用-2563EB?style=for-the-badge&logo=googlechrome&logoColor=white" alt="在线打开 Web PWA" />
  </a>
</p>

<p>
  <a href="#界面预览">界面预览</a> ·
  <a href="#三端能力对比">平台对比</a> ·
  <a href="#核心特性">核心特性</a> ·
  <a href="#技术架构">技术架构</a> ·
  <a href="#安装与使用">安装指南</a> ·
  <a href="#首次配置与课堂技巧">配置与技巧</a> ·
  <a href="#开发者指南">开发者指南</a>
</p>

</div>

---

## 界面预览

> 预览图随 GitHub 深色 / 浅色外观自动切换（基于真实 `docs/` 工作台渲染，包含可折叠文件夹、行内点状术语下划线、星标笔记与右侧纯离线 KaTeX 数学公式总结）。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./assets/preview-dark.png" />
    <source media="(prefers-color-scheme: light)" srcset="./assets/preview-light.png" />
    <img src="./assets/preview-dark.png" width="100%" alt="声弧 · ArcFlow 工作台界面预览" />
  </picture>
</p>

<details>
<summary><b>展开同时对比深色 / 浅色双主题界面</b></summary>
<br />
<table align="center">
  <tr>
    <th align="center">暗室护眼模式（Dark）</th>
    <th align="center">明亮日间模式（Light）</th>
  </tr>
  <tr>
    <td><img src="./assets/preview-dark.png" alt="Dark Mode" /></td>
    <td><img src="./assets/preview-light.png" alt="Light Mode" /></td>
  </tr>
</table>
</details>

---

## 三端能力对比

三端数据均在本地持久化，并支持通过 **`arcflow-backup` v2 JSON**（严格排除 API Key）无缝迁移课程、文件夹、术语库与课堂记录。

| 维度 | Android 原生 | iOS 原生（Liquid Glass） | Web / PWA |
| :--- | :--- | :--- | :--- |
| **系统要求** | Android 8.0+ | **iOS 26.0+**（iPhone / iPad） | 不限系统（推荐 Safari / Chrome） |
| **后台 / 锁屏录音** | **支持**（前台服务 + `WakeLock`） | **支持**（`AVAudioEngine` 后台音频） | 不支持（需保持亮屏） |
| **离线 KaTeX 公式总结** | **支持**（内置 WebView + 字体） | **支持**（内置 `WKWebView` + 字体） | **支持**（离线静态资源） |
| **本地数据库** | Room SQLite (v3) | SQLite3 (WAL 模式) | IndexedDB (v2) |
| **获取与维护** | 下载 APK 直接安装 | 侧载 `.ipa`（免费 Apple ID 每 7 天续签） | 免电脑免签名，添加到主屏幕即用 |
| **跨端 JSON 备份** | 支持导入 / 导出 | 支持导入 / 导出 | 支持导入 / 导出 |

---

## 核心特性

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>🎙️ 教室远场稳态流式转写</h3>
      <ul>
        <li>接入 <b>Deepgram Nova-3 / Nova-2</b> WebSocket 低延迟流式识别</li>
        <li>内置 16kHz 教室远场 AGC 自动增益、KeepAlive 保活、指数退避断线重连与 <b>10 秒环形音频缓冲补传</b></li>
        <li>全平台采用纯原生轻量化方案（Android 已移除笨重的 ML Kit 模型依赖）</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>⚡ EE &amp; EV 双层专业术语保护</h3>
      <ul>
        <li>预置 <b>4 大课程 / 120+ 核心术语</b>（<code>SiC MOSFET</code>、<code>PMSM</code>、<code>FOC</code>、<code>SVPWM</code>、<code>BMS</code>、<code>EKF</code>、<code>800V architecture</code>、<code>ISO 26262</code> 等）</li>
        <li>ASR 层热词预算严格控制在 <b>350 est. tokens</b> 内（低于官方 500 上限）</li>
        <li>免 Key 直译兜底采用 <code>ARCX0X</code> 行内占位符保护，专业词自然嵌回译文</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🛡️ 主备 LLM 无感容灾 + 课后精译</h3>
      <ul>
        <li>支持任意 OpenAI 兼容接口，内置 <b>DeepSeek / 通义千问 / 智谱 GLM Flash / 硅基流动 / Gemini / Groq / OpenAI</b> 预设</li>
        <li>可配置<b>主力 + 备用双路 LLM</b>，超时（12s）或报错时自动无感切换</li>
        <li>课上降级句自动标记 <code>待精译</code>，课后一键带上下文批量精译润色</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>📚 v1.1.0 极简工作台与纯离线复盘</h3>
      <ul>
        <li>侧边抽屉 / 可折叠双栏布局、浮动控制坞、时间轴双语流与深浅主题切换</li>
        <li><b>课程文件夹归档</b>（安全删除保留记录）、课内全文搜索、行内点状术语点击查词与后台 AI 自动命名</li>
        <li>独立 AI 总结面板<b>纯离线渲染 LaTeX 公式</b>，一键导出 <code>.md</code> / <code>.srt</code> / <code>.txt</code></li>
      </ul>
    </td>
  </tr>
</table>

---

## 技术架构

```mermaid
flowchart LR
    A["麦克风采集\n16kHz + AGC\n10s 环形缓冲"] --> B["Deepgram Nova-3\n流式识别\n(≤350 tokens 热词)"]
    B --> C["最长优先\nEE/EV 术语匹配"]
    C --> D{"翻译路由"}
    D -->|"主力 LLM"| E["DeepSeek / 通义千问\n带 4 句滑动上下文"]
    E -.->|"超时 / 报错"| F["备用 LLM 容灾\n自动无感切换"]
    D -->|"免 Key 兜底"| G["ARCX0X 行内占位保护\n自然保留专业术语"]
    E --> H["本地持久化\nRoom / SQLite WAL / IndexedDB"]
    F --> H
    G --> H
    H --> I["纯离线 KaTeX 总结\n跨端 JSON 备份\n导出 .md / .srt / .txt"]
```

---

## 安装与使用

### Android 客户端（Android 8.0+）

1. 下载最新预编译安装包：**[`ArcFlow-v1.1.0-debug.apk`](https://github.com/AIxiangshouzhe/ArcFlow/releases/download/v1.1.0/ArcFlow-v1.1.0-debug.apk)**（或在 [Releases 页面](https://github.com/AIxiangshouzhe/ArcFlow/releases/latest) 查看校验值）。
2. 拷贝到手机点击安装；若系统提示“未知来源应用”，允许安装即可。

> [!TIP]
> **防杀后台白名单**：国产安卓系统（小米 / 华为 / OPPO / vivo 等）建议在系统设置中将「声弧 · ArcFlow」的**电池优化设为“无限制”**并允许常驻通知，保障 1–2 小时英文课不断流。

---

### iPhone / iPad（苹果设备）

苹果设备提供两种使用方式，可按系统版本与使用习惯选择：

| 方式 | 适用系统 | 后台 / 锁屏录音 | 是否需要电脑 / 续签 |
| :--- | :--- | :--- | :--- |
| **方案 A：原生 iOS App（推荐）** | **iOS 26.0+** | **支持**（切笔记 / 锁屏不断流） | 需侧载安装（免费 Apple ID 每 7 天续签） |
| **方案 B：Safari 网页版 PWA** | **不限版本** | 不支持（需保持亮屏） | **免电脑、免签名、永不过期** |

<details open>
<summary><b>方案 A：原生 iOS App（SwiftUI · Liquid Glass，支持后台录音）</b></summary>

1. **下载安装包**：前往 [Releases 页面](https://github.com/AIxiangshouzhe/ArcFlow/releases/latest) 下载 **`ArcFlow-v1.1.0-unsigned.ipa`**（[直链下载](https://github.com/AIxiangshouzhe/ArcFlow/releases/download/v1.1.0/ArcFlow-v1.1.0-unsigned.ipa)）。
2. **签名侧载安装（任选一种工具）**：
   - **Sideloadly（Windows / macOS，上手最快）**：安装 [Sideloadly](https://sideloadly.io/) → 数据线连接 iPhone → 拖入 `ArcFlow-v1.1.0-unsigned.ipa` → 填入 Apple ID 点击 **Start** 自动签名安装。
   - **SideStore / AltStore（推荐长期使用）**：配置好 [SideStore](https://sidestore.io/)（支持手机端 Wi-Fi 自动续签）或 [AltStore](https://altstore.io/) → 在「My Apps」点击 `+` 导入 `.ipa` 安装。
   - **爱思助手 / 巨魔（TrollStore）等**：同样支持直接导入未签名 `.ipa` 进行签名或免签安装。
3. **首次打开前信任证书与开发者模式**：
   - **信任证书**：前往 **「设置 → 通用 → VPN 与设备管理」**，点开你的 Apple ID 开发者描述文件并点击 **「信任」**。
   - **开启开发者模式（若系统提示）**：前往 **「设置 → 隐私与安全性 → 开发者模式」** 打开开关并按提示重启。
4. **配置与续签说明**：
   - 打开「声弧」，进入 **「设置」** 填入 Deepgram API Key（可选填 DeepSeek / 通义千问 Key）并允许麦克风权限即可开始同传，支持锁屏或切换至课件 / 笔记 App 后台录音。
   - 个人免费 Apple ID 签名有效期为 **7 天**，到期前在 SideStore 内一键续签或用 Sideloadly 重新覆盖安装即可（**本地课堂记录、文件夹与术语库不会丢失**）。

</details>

<details>
<summary><b>方案 B：Safari 网页版（PWA · 免电脑免签名）</b></summary>

1. 使用 iPhone / iPad **Safari** 打开：https://aixiangshouzhe.github.io/ArcFlow/
2. 点击底部 **「分享」→「添加到主屏幕」**，即可像原生 App 一样全屏运行 **声弧**。
3. 首次打开进入 **「设置」** 填入 Deepgram API Key（可选填 DeepSeek / 通义千问 Key；留空自动走免 Key 行内术语保护直译）。

> [!NOTE]
> 受 iOS 浏览器限制，网页版不支持锁屏或切后台录音，上课时请保持亮屏放在桌上（默认暗室深色模式更省电，已集成 `WakeLock` 防自动熄屏）。

</details>

---

## 首次配置与课堂技巧

<details>
<summary><b>🔑 首次配置 API Key 与成本参考</b></summary>

1. **必填 · Deepgram API Key**：打开 App → **「设置」** → 填入 Key → 点击 **「测试 Deepgram 连接」**。模型建议保持 **`nova-3`**，以获得最佳远场英文识别率与 `keyterm` 术语增强效果。
2. **推荐 · LLM 专业翻译 Key（可选）**：选择预设（推荐 **DeepSeek** 或 **通义千问**）并填入 Key → 点击 **「测试 EE/EV 专业句翻译」**。一节 90 分钟英文课约几千到上万词，仅文本翻译成本通常仅几分钱量级。
3. **可选 · 备用 LLM 容灾**：开启 **「启用备用 LLM 容灾线路」**（例如主力 DeepSeek + 备用免费额度的 `智谱 GLM Flash` 或 `硅基流动`），主力抖动时自动无感切换。
4. **课后一键精译**：课上若因网络波动出现 `待精译` 标记，下课后在课堂详情页点击 **「精译」** 即可批量升级为专业 AI 译文。

</details>

<details>
<summary><b>🎓 课堂实战技巧</b></summary>

- **课前导入 PPT 术语**：在 **「术语库」** 切换到对应课程，点击 **「课件 AI 提取」**，粘贴当节课英文 PPT 文本即可一键提取并加入热词表。
- **后排收音优化**：确认「设置」中已开启 **「教室远场自动增益（AGC）」**，手机麦克风朝向讲台方向放置。
- **快捷键（Web / 桌面端）**：`⌘/Ctrl + B` 折叠侧栏 · `⌘/Ctrl + ,` 打开设置 · `⌘/Ctrl + F` 课内检索 · `⌘/Ctrl + K` 实时标重点 · `⌘/Ctrl + .` 暂停 / 继续同传。
- **数据安全迁移**：在 **「设置 → 通用」** 一键导出 / 导入 `arcflow-backup` v2 JSON（默认不包含任何 API Key，可安心跨设备同步）。

</details>

---

## 开发者指南

<details>
<summary><b>📁 目录结构与本地构建命令</b></summary>

```text
ArcFlow/
├── app/                         # 原生 Android 客户端（Kotlin + Jetpack Compose + Room v3）
├── ios/                         # 原生 iOS 客户端（SwiftUI + iOS 26 Liquid Glass + SQLite3 WAL）
│   └── build_unsigned_ipa.sh    # macOS 免签名团队一键打包 Release .ipa 脚本
├── docs/                        # Web / PWA 前端（GitHub Pages 部署，含离线 KaTeX）
├── assets/                      # README 品牌图标与双主题预览截图
└── .github/workflows/           # macos-26 自动编译未签名 iOS IPA 工作流
```

**Android 编译与单元测试（Windows / macOS / Linux）**：
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

**iOS 免签名 IPA 打包（macOS + Xcode 26）**：
```bash
bash ios/build_unsigned_ipa.sh
```

</details>

---

## 致谢与开源协议

- 感谢 [@SkyImplied](https://github.com/SkyImplied) 贡献极简工作台、课程文件夹、纯离线 KaTeX 总结、跨端备份及原生 iOS 26 客户端（PR #1、PR #2、PR #3）。
- 本项目基于 [MIT License](LICENSE) 开源。如果这个项目对你的课堂有帮助，欢迎点亮右上角的 **Star** ⭐。
