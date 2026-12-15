# MN · MyNotes 1.0.0 国服版

BanG Dream! Our Notes 档案同步与导出工具。本项目简称 **MN**（MyNotes）。

> 包名 `com.yinji.my`，最低 Android 8.0（API 26），目标 API 36。
> 签名：内置 `debug.keystore`（android / androiddebugkey），仅用于本地开发，发布请自行换正式签名。

---

## 公告

MyNotes 为个人用于导出 Bang Dream! Our Notes 用户数据文件进行二次分析的项目。

本项目是一个本地运行的只读导出工具，目的是让使用者将自己账号下已经存在于设备本地的游戏数据，导出为结构化文件（JSON 等格式），以便进行个人层面的统计、归档或二次分析。

项目不提供任何以下功能：修改游戏数据、生成虚假记录、绕过游戏正常流程、干扰其他玩家、向任何远端服务器上传或共享使用者的账号数据。

本工具只用于读取使用者本人设备上、属于使用者本人账号的已存数据，输出到使用者自己指定的本地路径。

本项目与任何运营方，官方无关联，未获其授权或认可。

使用者需要了解本项目不能保证运营方不会对任何读取游戏本地文件的行为采取进一步解释或措施。使用本工具的风险由使用者自行判断和承担。

使用者需遵循仅用于个人学习、技术研究或对自己账号数据的归档分析，不得用于商业目的。不得将本工具用于任何影响游戏公平性的场景。使用者应自行确认其使用行为符合所在地法律法规以及游戏的服务条款。

本项目的作者与贡献者不对因使用本工具而产生的任何直接或间接后果承担责任，包括但不限于账号处罚、数据丢失、设备损坏或法律争议。本项目按“现状”提供，不作任何明示或默示的担保。该项目将由AI开发程序与运营。

使用本工具即表示你已阅读、理解并同意上述全部内容。如果你不接受上述任何一条，请勿使用。

---

本版的 Android 显示版本为 1.0.0，内部版本码从 7 升至 8，支持从上一版覆盖安装。应用页脚和安装包文件名都采用 AndroidManifest.xml 中的版本号。

## MN 界面调整

应用名称改为 MyNotes，首页标题保留「MY 档案」。顶部名片使用纯色背景。桌面和首页左上角使用同一张 MN 原图，系统主题图标使用单色 MN。包名、数据格式和导出文件名不变。

应用、桌面入口和配对通知接收器共用同一个 MN 自适应图标。构建时通过 `tools/mn-icon-ids.txt` 固定新版图标的资源编号。无线调试配对通知使用与首页相同的彩色原图 `res/drawable-nodpi/mynotes_logo.png`。状态栏和通知操作的小图标也引用这张原图，减淡光晕并加粗字形与横线，方便在系统单色着色后辨认。

首次启动时外观跟随系统。点首页右上角的月亮切到深色，点太阳切回浅色。应用会记住手动选择的外观。同步期间按钮暂时置灰，完成后恢复。

已移除「诊断」和「档案详情」按钮。点击顶部名片仍可查看档案详情。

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
