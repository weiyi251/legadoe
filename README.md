# 阅读 e（legadoe）

基于 [Legado（阅读）](https://github.com/LegadoTeam/legado) 的英语学习改版：把中文小说正文里的词换成英文，点一下就能看词义、例句和词形，合上卡片中文立刻回来。包名 `com.legado.app.study`，可以和原版阅读同时安装。

## 功能

### 情景阅读（正文英文化）

- 正文里的中文词按词频替换成英文，红色 + 下划线标出，句子其余部分保持中文，读起来还是熟悉的故事
- 点英文词在顶部弹出词卡：音标、词性释义、例句、词形变化
- 点词的同时该词就地变回中文，关掉卡片立刻恢复英文
- 生词本与「已掌握」分开记录；标记为已掌握的短语频归零，不再出现在正文里
- 生词本里的词优先出现
- 同一段内同一个词不重复替换，高频词优先
- 英文词与其原汉字的占位在排版阶段取两者中更宽的那个，点词显示中文时不挤压相邻文字
- 英文单词内部不参与两端对齐，字母间距均匀

### 立体书架

- 一排侧立的实体书，书脊面 / 封面 / 书页顶共用同一套顶点，斜前方能看出厚度
- 按作者分段，作者轨道跟随滑动并高亮当前段，可直接点选跳转
- 同一作者内未读完的在前、已完结的在后
- 书脊书名按字数自动缩放，长书名不会被截断
- 书架下方显示当前书的作者、来源、状态、标签、最新章节、进度和简介
- 「视图」里与列表 / 网格互斥：选中立体书架时，网格列数、书名位置、排序等不适用项自动收起

### 其他

- 简介自动清洗：书源里混进来的动画播出、盲盒发售、加群求票、网址等整句丢弃
- 阅读界面可隐藏状态栏但保留空白带
- 英文相关设置放在阅读界面的底部抽屉里

## 构建

环境要求：

- JDK 21
- Android SDK Platform 36 / Build-Tools 36
- Gradle 8.14 以上（仓库自带 wrapper）

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleAppRelease
```

产物：`app/build/outputs/apk/app/release/legadoe-0.2.1.apk`（`legadoe-<版本号>.apk`）

### 签名

签名配置不进仓库。要出可安装的 release 包，把下面几项写进 `~/.gradle/gradle.properties`（或项目根目录的 `gradle.properties`，该文件已被忽略）：

```properties
RELEASE_STORE_FILE=/absolute/path/to/your.jks
RELEASE_STORE_PASSWORD=******
RELEASE_KEY_ALIAS=******
RELEASE_KEY_PASSWORD=******
```

没有配置签名时 `assembleAppRelease` 产出的是未签名包，需要自行 `apksigner` 签名后才能安装。

### 单元测试

```bash
./gradlew :app:testAppReleaseUnitTest
```

## CI

`.github/workflows` 沿用上游的一套流水线，其中大部分是为上游的发布流程准备的：

| 工作流 | 用途 | 需要配置 |
| --- | --- | --- |
| `test.yml` | 单元测试 + 构建 APK | 可选 Secrets：`RELEASE_KEY_STORE`（base64）、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_PASSWORD`、`RELEASE_KEY_ALIAS` |
| `TestRelease.yml` | 手动触发测试版（`workflow_dispatch`；Web 资产更新后自动调度） | `RELEASE_KEY_STORE` 等签名 Secrets，以及 Lanzou 相关 Secrets |
| `release.yml`、`BetaRelease.yml` | 正式版 / Beta 发布 | 同上，另需 Play 服务账号 |
| `web.yml` | 构建 Web 模块并推资源 | 仅在 `weiyi251/legadoe` 仓库执行 |
| 其余 | cronet、pdf、源码浏览器测试等 | 无 |

不想要发布流水线，直接删掉对应文件即可；`test.yml` 中签名步骤在缺少 Secrets 时会自动跳过，产出未签名 APK。

## 与上游的关系

本项目是 Legado 的衍生版本，采用与上游相同的 GPL-3.0 协议。上游仓库：

```bash
git remote add upstream https://github.com/LegadoTeam/legado.git
git fetch upstream
```

同步上游改动时注意：本仓库修改了包名、应用名、主题色与书架实现，`app/build.gradle`、`gradle.properties`、书架相关文件冲突较多。

## 许可证

[GPL-3.0](LICENSE)。衍生作品同样遵循 GPL-3.0，分发时请保留原始版权声明与许可文本。
