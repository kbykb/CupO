<div align="center">

<img src="docs/assets/logo.svg" width="56" height="56" alt="CupO" />

# CupO

为 Android TV 重构的极简影院端

</div>

<p align="center">
  <img src="docs/assets/01_hero_cover.png" alt="CupO 首页影院视图" width="100%" />
</p>

## 设计理念与核心特性

CupO 基于 `FongMi/TV` 播放内核重新打磨了电视端交互与视觉体系，删繁就简，让大屏浏览、检索与观影回归纯粹的影院体验。

- **网飞风单壳交互与折叠导航**：单 Activity 架构配合左侧可折叠导览条，首页、分类、搜索、影库、直播与设置一站直达，遥控器方向键焦点流转连贯自然。
- **剧照舞台与三向云雾羽化**：右上角 16:9 剧照舞台结合左、下、顶三向云雾渐变过渡，将视觉重心聚焦于剧照与左下角片名元数据，告别割裂的色块拼接。
- **免 Key 豆瓣刮削与可选 TMDB 增强**：内置片名清洗引擎与本地元数据缓存，开箱即可免配置拉取豆瓣高清横版剧照、评分与简介；在设置中填入个人 TMDB Token 后，可进一步获取 1080P 剧照与透明艺术标题 ClearLogo。
- **无小窗全屏沉浸详情页**：摒弃传统详情页左上角预览小窗，以全屏电影感剧照承载评分、简介、快速换源与选集列表，点选后直接进入全屏播放。
- **单壳多源实时聚合搜片**：支持多站源并行检索与按来源即时筛选，内置电视端轻量虚拟键盘与热搜联想，搜片、比源与起播一气呵成。
- **老旧 32 位设备低内存优化与秒开体验**：基于 Stale-While-Revalidate 本地快照缓存实现冷启动约 0.1 秒秒开首页，并针对低内存 32 位 Android TV 深度调优解码管线与图片内存占用。

## 界面预览

![分类剧场与海报墙](docs/assets/02_browse_theater.png)
<sub>分类剧场 — 顶部频道与筛选标签联动，焦点移动实时刷新右上角剧照舞台。</sub>

![全屏沉浸详情页](docs/assets/03_detail_cinema.png)
<sub>详情页 — 去小窗全屏沉浸布局，集中呈现评分、简介、线路换源与分集列表。</sub>

![单壳聚合搜片与折叠导览](docs/assets/04_search_and_rail.png)
<sub>聚合搜片与导览条 — 遥控器虚拟键盘多源实时聚搜，左侧导览条可随时展开切换。</sub>

## 选型说明：CupO 还是 CupO-X？

| 版本 | 适用设备与场景 | 源生态支持 |
| --- | --- | --- |
| **CupO（本仓库）** | 老旧 32 位 / 2GB 小内存 Android TV 与电视盒子 | 完整兼容传统 Android 专属 `.jar`（`.dex`）加密爬虫源及低内存原生 Media3 优化 |
| **[CupO-X](https://github.com/kbykb/CupO-X)** | macOS、Windows、iPhone / iPad、Android 手机与高配 64 位 Android TV | 4K 网盘目录站（夸克 / UC 多线程加速）、苹果 CMS JSON/XML、豆瓣热播发现、M3U 直播 |

## 安装说明

前往 [GitHub Releases](https://github.com/kbykb/CupO/releases) 页面下载对应架构的 APK 安装包：

| 安装包 | 适用架构 | 适用设备 |
| --- | --- | --- |
| `CupO-v2.0.8-arm64_v8a-release.apk` | 64 位（`arm64-v8a`） | 主流 64 位 Android TV、智能电视与盒子（推荐优先选择） |
| `CupO-v2.0.8-armeabi_v7a-release.apk` | 32 位（`armeabi-v7a`） | 32 位系统电视及较早期老旧电视 / 盒子机型 |

- **独立共存**：应用使用独立包名 `com.cupo.tv`，可与 `FongMi/TV` 及其他同类电视端应用并存安装，互不覆盖。
- **空壳说明**：CupO 仅为本地播放器与界面壳，不内置、不提供任何影视或直播源；首次安装后请在「设置 → 站源配置」自行填写兼容的接口地址。

## 从源码构建

### 环境要求

- JDK 21（Gradle Daemon Toolchain 已配置为 JDK 21）
- Android SDK（`compileSdk 37` / `minSdk 24`）
- Python 3.10（用于 `chaquo` 模块的 Chaquopy 构建）

### 编译命令

```bash
# 构建 64 位电视端 Release APK
./gradlew :app:assembleLeanbackArm64_v8aRelease

# 构建 32 位电视端 Release APK
./gradlew :app:assembleLeanbackArmeabi_v7aRelease
```

编译产物默认输出至 `app/build/outputs/apk/` 并同步归档至 `Release/apk/`。

### 签名配置（可选）

未配置正式签名时，Release 构建会自动回退为本地 Debug 签名，克隆仓库后即可直接编通。如需使用自定义证书签名，在项目根目录 `local.properties` 中追加以下字段（或设置同名环境变量 `CUPO_STORE_FILE`、`CUPO_KEY_ALIAS`、`CUPO_STORE_PASSWORD`、`CUPO_KEY_PASSWORD`）：

```properties
storeFile=/path/to/your-release.jks
keyAlias=your-alias
storePassword=your-store-password
# 若密钥密码与密钥库密码不同，可额外指定：
# keyPassword=your-key-password
```

底层站源配置、爬虫协议、直播格式与本地 HTTP 接口规范沿用上游约定，详见 [CONFIG.md](docs/CONFIG.md)、[SPIDER.md](docs/SPIDER.md)、[LIVE.md](docs/LIVE.md) 与 [LOCAL.md](docs/LOCAL.md)。

## 致谢与协议

CupO 的播放内核、多引擎爬虫架构与接口兼容能力构建于上游开源项目 [FongMi/TV](https://github.com/FongMi/TV) 之上，谨向上游作者及 Media3 / ExoPlayer、CatVod、QuickJS、Chaquopy 等开源社区贡献者致谢。感谢 [LINUX DO](https://linux.do) 社区的交流与支持。

本项目遵循 [GNU General Public License v3.0](LICENSE.md) 开源协议发布。

## Star History

<a href="https://www.star-history.com/#kbykb/CupO&Date">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=kbykb/CupO&type=Date&theme=dark" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=kbykb/CupO&type=Date" />
   <img alt="Star History Chart" src="https://api.star-history.com/svg?repos=kbykb/CupO&type=Date" />
 </picture>
</a>
