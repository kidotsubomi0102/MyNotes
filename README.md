# MyNotes 离线版

一款非官方的《BanG Dream! Our Notes》个人档案查看工具。导入已有的 JSON 文件，即可在 Android 手机上查看档案统计、保存副本或复制内容。应用不申请网络权限，无需账号、无线调试或后台服务。

**[下载 Android 安装包](https://github.com/kidotsubomi0102/MyNotes/releases/download/v1.0.0/MyNotes-Offline-1.0.0.apk)** · [完整源码](https://github.com/kidotsubomi0102/MyNotes/releases/download/v1.0.0/MyNotes-Offline-1.0.0-source.zip) · [版本与校验值](https://github.com/kidotsubomi0102/MyNotes/releases/tag/v1.0.0)

适用于 Android 8.0 及以上。离线版使用独立包名 `com.yinji.mynotes.offline`，不会覆盖其他版本或自动读取其中的档案。

## 使用

1. 打开「导入 JSON 文件」，在系统文件选择器中选取自己的存档快照或抽卡记录。
2. 确认导入后，点击顶部名片查看成员卡、留影和谱面成绩等统计。右上角的月亮和太阳用于切换深浅色模式。
3. 在「数据导出」中，点击左侧的导出项保存文件，或点击右侧的复制按钮复制文本。大文件可能超出系统剪贴板限制，建议直接导出。

| 文件类型 | JSON 的 `schema` 字段 | 显示内容 |
| --- | --- | --- |
| 存档快照 | `haneoka-game-save-v1` | 玩家 ID 和各类档案条目数 |
| 抽卡记录 | `haneoka-gacha-history-v1` | 记录批次数 |

每个文件最多 12 MiB，使用 UTF-8 编码。两类档案分别保存，应用不会校验它们是否属于同一账号。每类只保留最近一次确认导入的副本。导出保留原文件内容及扩展字段。

## 隐私

「清除本地副本」仅移除应用内部保存的文件。原文件、已导出的副本和剪贴板内容由用户管理。档案可能包含玩家 ID，分享前请检查内容。若使用云盘作为系统文件选择器的来源或目标，云盘可以自行联网同步。

## 从源码构建

准备 JDK 17、Python 3.9 及以上、Android SDK Platform 36 和 Build Tools 36.0.0。设置 `JAVA_HOME` 和 `ANDROID_HOME`，在项目根目录运行

```sh
python build.py
```

输出为 `build/MyNotes-Offline-1.0.0.apk`。本地构建默认在 `build` 下生成开发签名，不能覆盖使用其他签名安装的版本。请妥善保管自己的签名文件。

仓库根目录可直接查看两份 Java 源码。`res.zip` 只包含 Android XML 和 PNG 资源。发布页的完整源码包已按 `src/` 和 `res/` 目录展开，构建脚本支持两种布局。
