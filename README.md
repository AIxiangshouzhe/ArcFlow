# 声弧 · ArcFlow

专为**电气工程与电动汽车（EE & EV）**长时间英文课堂设计的跨平台实时英译中同传软件（覆盖 **Android / Web PWA / 原生 iOS**）。

## 核心特性
- **Deepgram 流式语音识别（Nova-3 / Nova-2）**：基于 WebSocket 低延迟流式转写，内置 16kHz 教室远场 AGC 自动增益、KeepAlive 保活、断线指数退避重连与 10 秒音频环形缓冲补传。
- **双层 EE & EV 专业术语保护**：
  - 预置 **4 大课程 / 120+ 电气工程与电动汽车核心术语**（`SiC MOSFET`、`PMSM`、`FOC`、`SVPWM`、`BMS`、`SOC`、`SOH`、`EKF`、`thermal runaway`、`800V architecture`、`CAN FD`、`AUTOSAR`、`ISO 26262`、`Bode plot` 等）。
  - **ASR 层热词预算**：Nova-3 模式自动使用纯 `keyterm` 参数（无 `:boost` 后缀），严格控制在 350 est. tokens 安全线内（低于官方 500 tokens 上限）。
  - **翻译层上下文增强**：支持任意 OpenAI 兼容接口（DeepSeek / 通义千问 / Gemini / OpenAI / 自定义），按命中术语强制规范译法并携带前 4 句滑动上下文。
- **主备 LLM 容灾 + 行内术语保护（无 ML Kit 更轻快）**：
  - 支持任意 OpenAI 兼容接口（内置 `DeepSeek`、`通义千问`、`智谱 GLM Flash`、`硅基流动`、`Gemini`、`Groq`、`OpenAI` 预设），可同时配置**主力 LLM + 备用 LLM**，超时（12s）或报错时自动无感切换。
  - **免 Key 兜底升级为行内术语占位保护**：通过 `ARCX0X` 占位符保护把 `SiC MOSFET`、`PMSM` 等专业词自然嵌回译文句子，不再拼接丑陋的句尾注释。
  - **课后一键批量精译**：降级或失败句自动标记 `待精译`，下课后在历史详情页点击 **「一键精译」** 即可用 AI 带上下文批量润色。
- **Android 端彻底瘦身**：已移除笨重的 Google ML Kit 模型依赖，无需连 Google 服务下载模型，安装包大幅减小。
- **长时课堂稳态**：前台麦克风服务（Foreground Service）+ 部分 `WakeLock` 防熄屏中断；每句话实时写入 Room SQLite / IndexedDB / SQLite WAL 本地数据库，绝不丢失整堂课记录。
- **v1.1.0 极简工作台与复盘升级（三端齐备）**：
  - **极简工作台**：侧边抽屉 / 可折叠双栏布局与浮动控制坞，时间轴双语阅读流，支持深浅主题切换。
  - **课程文件夹归档**：创建、重命名、折叠及安全删除文件夹（删除文件夹保留课堂记录）。
  - **独立 AI 总结面板 + 纯离线 KaTeX**：内置 KaTeX 与数学字体，纯离线渲染 LaTeX 行内/块级公式，支持编辑重渲染与一键复制 LaTeX。
  - **课内检索与行内术语查词**：支持单节课全文搜索与英文原文点状下划线术语点击释义。
  - **后台 AI 自动命名与跨端备份**：下课后后台自动生成简洁课堂标题；支持三端互通的 `arcflow-backup` v2 JSON 本地备份与恢复（严格排除 API Key）。
- **课后复盘与导出**：全文检索、重点星标/课堂笔记、一键生成课后 AI 总结与词汇表、导出分享 `.md` / `.srt` / `.txt`。
- **暗室护眼模式**：默认低亮度 Classroom Cinema Dark 深色主题，字号可调，上课常亮。

## iPhone / iPad / 网页版（PWA · 免 Mac 免签名）
1. 使用 iPhone Safari 打开：https://aixiangshouzhe.github.io/ArcFlow/
2. 点击底部 **「分享」→「添加到主屏幕」**，即可像原生 App 一样全屏运行 **声弧**。
3. 首次打开进入 **「设置」** 填入你的 Deepgram API Key（可选填 DeepSeek / 通义千问 Key；留空自动走免 Key 行内术语保护直译）。
4. **提示**：受 iOS 浏览器限制，网页版不支持锁屏/切后台录音，上课时请保持亮屏放在桌上（默认暗室深色模式更省电，已集成 `WakeLock` 防自动熄屏）。

## 原生 iOS 客户端（SwiftUI · iOS 26 Liquid Glass）
- 源码位于 `ios/ArcFlow.xcodeproj`，**零第三方依赖**，完整支持后台持续录音、Deepgram Nova-3/Nova-2 流式识别、双 LLM 容灾、课程文件夹、纯离线 KaTeX 公式总结、SQLite3 WAL 本地存储以及跨端 `arcflow-backup` v2 JSON 备份互通。
- 在装有 Xcode 的 macOS 上可运行以下脚本，免签名团队一键打包 `ArcFlow-unsigned.ipa` 供侧载安装：
  ```bash
  bash ios/build_unsigned_ipa.sh
  ```

## 安装方法（Android）
1. 可直接从本仓库的 [Releases 页面](https://github.com/AIxiangshouzhe/ArcFlow/releases) 下载预编译的 `ArcFlow-v1.1.0-debug.apk`；或自行编译后获取：
   `app/build/outputs/apk/debug/ArcFlow-v1.1.0-debug.apk`
2. 拷贝到 Android 手机（Android 8.0+）点击安装（如提示“未知来源应用”，允许安装即可）。

## 首次配置指南
1. **必填 · Deepgram API Key**：
   - 打开 App → 底部 **「设置」** → 填入你的 Deepgram API Key → 点击 **「测试 Deepgram 连接」**。
   - 模型建议保持 **`nova-3`**，以获得最佳远场英文准确率与 `keyterm` 术语识别能力。
2. **推荐 · LLM 专业翻译 Key（可选）**：
   - 选择预设（推荐 **DeepSeek** 或 **通义千问**），填入对应 API Key → 点击 **「测试 EE/EV 专业句翻译」**。
   - 成本参考：一节 90 分钟英文课约几千到上万词，仅文本翻译成本通常极低（几分钱量级）。
3. **可选 · 备用 LLM 容灾**：
   - 在「设置」第 2 项开启 **「启用备用 LLM 容灾线路」**（例如主力 DeepSeek，备用免费额度的 `智谱 GLM Flash` 或 `硅基流动`），主力抖动时自动切换。
4. **课后一键精译**：
   - 若课上出现网络抖动导致个别句子显示 `待精译`，下课后在「历史 → 课堂详情」点击 **「一键精译」** 即可批量升级为专业 AI 译文。

## 课堂使用技巧
- **课前导入 PPT 术语**：在 **「术语库」** 切换到对应课程，点击 **「课件 AI 提取」**，粘贴当节课英文 PPT 文本即可一键提取并加入热词表。
- **防杀后台白名单**：在国产安卓系统（小米/华为/OPPO/vivo 等）中，建议在系统设置里将「声弧 · ArcFlow」的**电池优化设为“无限制”**并允许后台弹出/常驻通知，保证 1–2 小时不断流。
- **后排收音**：确保「设置」中开启了 **「教室远场自动增益（AGC）」**，手机麦克风朝向讲台方向放置。

## 本地编译与测试
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

## 开源协议
本项目基于 [MIT License](LICENSE) 开源。
