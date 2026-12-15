# MyNotes 1.0.0 · 国服版

BanG Dream! Our Notes档案同步与导出工具。

> 包名 `com.yinji.my`，最低 Android 8.0（API 26），目标 API 36。
> 签名：内置 `debug.keystore`（android / androiddebugkey），仅用于本地开发，发布请自行换正式签名。

---

本版的 Android 显示版本为 1.0.0，内部版本码从 7 升至 8，支持从上一版覆盖安装。应用页脚和安装包文件名都采用 AndroidManifest.xml 中的版本号。

## MyNotes 界面调整

应用名称改为 MyNotes，首页标题保留「MY 档案」。顶部名片使用纯色背景。桌面和首页左上角使用同一张 MN 原图，系统主题图标使用单色 MN。包名、数据格式和导出文件名不变。

应用、桌面入口和配对通知接收器共用同一个 MN 自适应图标。构建时通过 `tools/mn-icon-ids.txt` 固定新版图标的资源编号。无线调试配对通知使用与首页相同的彩色原图 `res/drawable-nodpi/mynotes_logo.png`。状态栏和通知操作的小图标也引用这张原图，减淡光晕并加粗字形与横线，方便在系统单色着色后辨认。

首次启动时外观跟随系统。点首页右上角的月亮切到深色，点太阳切回浅色。应用会记住手动选择的外观。同步期间按钮暂时置灰，完成后恢复。

已移除「诊断」和「档案详情」按钮。点击顶部名片仍可查看档案详情。

## MY 旧版更新记录

以下条目沿用原项目的版本号。

### 1.0.5 更新（导出区新增一键复制到剪贴板）

「数据导出」中每行左侧用于保存文件，右侧的「复制」按钮会随导出项的高度对齐。
- 点存档项右侧的「复制」 → 直接把存档快照 JSON（`haneoka-game-save-v1`）复制到系统剪贴板；
- 点抽卡项右侧的「复制」 → 直接把抽卡记录 JSON（`haneoka-gacha-history-v1`）复制到系统剪贴板。
- 复制走内存生成，不弹文件选择器、不写文件，复制完成后 toast 提示大小与摘要。没有对应数据时按钮置灰。

> 图标资源：`res/drawable/ic_copy.xml`；复制逻辑：`MainActivity.copyJsonToClipboard()`。

---

### 1.0.4 更新（分发隐私：不再保存或显示邮箱与凭证）

**问题**：安装到其它设备（或覆盖安装、数据被恢复）后，邮箱登录和凭证面板会自动回填出原使用者的邮箱、玩家 ID 与凭证。

**根因**：这些账号字段被写入本地数据库 `yinji.db` 的 `meta` 表，App 启动时读取并回填到输入框。APK 本身并不含任何账号数据，泄露来自本地持久化数据。

**修复**：
- 启动时调用 `Db.clearSensitiveMeta()` 清除历史遗留的 `email / sdk_uid / player_id / credential / sdk_access_key`；
- 邮箱登录、凭证同步不再把这些字段写入本地存储；
- 移除输入框的自动回填逻辑——每次安装后所有账号字段一律为空，使用者需自行填写自己的账号；
- 状态卡的「昵称（玩家 ID）」改为读取档案数据 `account`（游戏档案 ID），不依赖登录凭证。

> 说明：档案快照、抽卡记录等游戏数据仍正常保存在本机，仅账号凭证类字段被清理。

---

### 1.0.3 更新（重要：修复配对成功后 TLS 加密连接关闭）

**问题**：APK 发放到其他设备后，配对能成功，但随后读取日志时 TLS 握手就被设备关闭（`ConnectionNotice` 显示「加密连接中断 / TLS 握手期间连接已关闭」）。在部分宽松 ROM 上碰巧能用，标准 AOSP 机型上必现。

**根因**：AOSP 的无线调试连接端口（`_adb-tls-connect._tcp`）在 TLS 握手**之前**，必须先在明文 TCP 上完成一次升级协商：
`客户端发 A_CNXN → 设备回 A_STLS → 客户端回 A_STLS → 再升级 TLS 1.3`。
旧版 `AdbTunnel.connectTls()` 直接发送 TLS ClientHello，跳过这段前导，adbd 会把 TLS 包当成 adb 包解析、校验失败并关闭连接；而且 TLS 建立后又错误地重发了一次 A_CNXN，会把刚上线的 transport 踢下线。

**修复**（`AdbTunnel.java` / `AdbTls.java`）：
1. 连接前补上明文 `CNXN → STLS → STLS` 升级协商（A_STLS = 0x534c5453）。
2. TLS 1.3 握手显式关闭 SNI（对齐 adb 客户端的 `set_use_server_name_indication(false)`）。
3. TLS 后改为**接收**设备发来的 CNXN，不再重发，避免 transport 被踢。

**验证**：在真机 `SM-X828U`（Android 16）上用修复后的握手流程实测——CNXN/STLS 协商、TLS 1.3 握手、接收设备 CNXN、执行 `shell:id` 全部成功；对照实验用旧流程复现了 `SSLHandshakeException: Remote host terminated the handshake`，确认根因无误。

### 1.0.2 更新

修正了读取失败时误报“尚未授权”的提示。加密握手中断、超时、没有数据和明确的认证拒绝分别显示。此版本未更改连接、配对或同步机制。

## 1. 功能

三种读取存档方式（界面从上到下）：

1. **从游戏日志读取**（推荐，全自动）：通过本机 Android 无线调试（ADB over TLS）读取游戏自己的
   网络日志，抓出最新的 `x-player-id` / `x-player-credential` 并同步。无需 root、无需电脑。
   - Android 11 及以上首次配对时，保持无线调试的系统配对窗口打开，在 MyNotes 通知内直接输入 6 位配对码。
2. **邮箱登录**：用游戏绑定的邮箱+密码登录 → 换玩家凭证 → 同步（密码不落盘）。
3. **已有凭证**：直接填玩家 ID + 凭证同步。

同步后的能力：

- **导出存档快照**：`MYrecord-日期.json`，schema 为 `haneoka-game-save-v1`（与 `1.json` 同构）。
- **导出抽卡记录**：`MYgacha-日期.json`，schema 为 `haneoka-gacha-history-v1`
  （与 `haneoka-gacha-global-hmt.json` 同构），按 `resourceType/resourceId` 映射卡面/角色。
- 导出同时写入用户选择的位置，并在 `Android/data/com.yinji.my/files/export/` 留一份副本。
- 状态卡显示「昵称（玩家 ID）」；含乐曲/任务完成次数、抽卡记录等完整字段。

---

## 2. 目录结构

```
MyNotes/
├── AndroidManifest.xml        应用清单（版本 1.0.0，内部版本码 8）
├── build.sh                   一键构建脚本（自包含，见第 3 节）
├── debug.keystore             调试签名
├── src/com/yinji/my/          国服全部 Java 源码
│   ├── MainActivity.java      界面 + 三种同步方式 + 导出
│   ├── Api.java / Pb.java / PbOut.java   国服 gRPC 协议与解析
│   ├── GsLogin.java           邮箱 SDK 登录
│   ├── Db.java / Box.java / Gacha.java / Catalog.java   存储与数据模型
│   ├── SaveExport.java        导出为 haneoka JSON
│   ├── Adb*.java / Pair*.java 无线调试配对与日志读取、通知内输入
│   └── Net.java
├── src/io/github/muntashirakon/...   adb 配对用的 SPAKE2 / Ed25519 / X25519 依赖源码
├── libs/                      运行依赖 jar（okhttp / okio / kotlin / conscrypt）
├── jniLibs/                   conscrypt native so（4 种 ABI）
├── assets/catalog.json        卡池/角色映射目录
├── sdk/                       精简构建工具链（离线可用，见第 3 节）
├── tools/build_catalog.py     重新生成 catalog.json 的脚本
├── res/drawable-nodpi/mynotes_logo.png    桌面和应用内共用的 MN 图标
└── MyNotes1.0.0.apk          已构建好的可安装 APK
```

**已彻底移除**（相对旧版）：`JpApi / JpDb / JpGrpc / JpLogin / JpProbe / JpRoute` 六个日服类、
日服 UI 卡片、引继码登录、日服日志目录、VPN 出口探测、`yinji_jp.db`、
所有 `bushiroad` / `bang-dream-on.jp` 端点与文案。编译产物中已验证无任何日服残留。

---

## 3. 构建 / 二次修改

源码包**自带精简 SDK**（`sdk/`，约 47 MB），离线即可构建，不依赖原本的 `tools/sdk` 路径。
只需本机有 **JDK 17+** 和 **Python 3**：

```bash
cd MyNotes
bash build.sh          # Windows Git Bash
```

产物：`MyNotes1.0.0.apk`。脚本会自动：
1. aapt2 链接资源 → 2. javac 编译（`-source/-target 8`）→ 3. d8 转 dex →
4. 打入 dex + 4 种 ABI 的 so → 5. zipalign + apksigner 签名。

常见二次修改点：

| 想改什么 | 改哪里 |
|---|---|
| 界面文案 / 布局 / 按钮顺序 | `src/com/yinji/my/MainActivity.java` 的 `onCreate()` |
| 导出 JSON 字段与 schema | `src/com/yinji/my/SaveExport.java` |
| 卡池/角色映射 | `assets/catalog.json`（用 `tools/build_catalog.py` 重新生成） |
| 登录 / 网络协议 | `GsLogin.java` / `Api.java` / `Pb.java` |
| 应用名 / 版本 / 权限 | `AndroidManifest.xml` |
| 签名 | 替换 `debug.keystore` 并改 `build.sh` 末尾的签名参数 |

JDK 探测顺序：脚本优先找 JDK 17（自动跳过环境里的 Java 8），找不到会用 `$JAVA_HOME`。
若自动探测失败，手动 `export JAVA_HOME=/path/to/jdk-17` 再运行。

---

## 4. 安装与使用

1. 把 `MyNotes1.0.0.apk` 传到手机安装（首次需允许「安装未知来源」）。
2. 在 MyNotes 点「配对无线调试」，按需允许通知。请确认「无线调试配对」通知类别已开启。
3. 在系统设置的「无线调试」中选择「使用配对码配对设备」。
   - 保持系统配对窗口打开。下拉通知栏，展开 MyNotes 通知，点「输入配对码」按钮。
   - 输入当前的 6 位数字并按发送。不要关闭系统配对窗口或切回 MyNotes。
   - 配对成功后，点成功通知返回并同步。若配对窗口已关闭，重新获取新码。
4. 同步成功后，点「导出存档快照 JSON」或「导出抽卡记录」，用系统文件选择器保存到想要的位置。

> 需要电脑的场景：本版三种同步方式均**不需要电脑**。仅当你想把电脑 ADB 密钥导入手机
> （免配对授权）或导出后用数据线取文件时才会用到电脑，属可选。

---

## 5. 说明

- 导出格式严格对齐 haneoka：存档 `haneoka-game-save-v1`，抽卡 `haneoka-gacha-history-v1`。
- 时间统一 UTC；`prizeId/poolId/productId` 为字符串，数值/布尔保持原生类型。
- 本版仅国服。日服相关功能已整体剥离，如后续要恢复，请从备份的旧版源码单独移植。
