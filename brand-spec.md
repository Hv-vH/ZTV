# Velune 视觉资产

<p align="center"><img width="124" src="docs/images/velune.png" alt="Velune 冰蓝折面 V 标志"></p>

**Velune** 是电视桌面与应用里的统一名称。字标大小写固定。频道名称放在节目与播出信息中，应用标志保持独立。旧名称「新蓝 TV」只用于升级说明和历史记录。仓库名、包名和字体内部名称沿用已有标识。

## 标志与图像

| 文件 | 用法 |
| --- | --- |
| [velune.webp](app/src/main/res/drawable-nodpi/velune.webp) | 512 × 512 透明折面 V。左侧冰蓝，右侧银白。保持透明留白与原始比例。 |
| [tv_wordmark.xml](app/src/main/res/drawable/tv_wordmark.xml) | 156 × 64 矢量字标。由项目内字体轮廓生成，启动器不依赖外部字体。 |
| [ic_launcher.xml](app/src/main/res/drawable/ic_launcher.xml) | 深色圆角底与居中的 V，方形安装入口。 |
| [tv_banner.xml](app/src/main/res/drawable/tv_banner.xml) | 320 × 180 的电视桌面横幅，组合 V 与 Velune 字标。 |
| [river_dawn.webp](app/src/main/res/drawable-nodpi/river_dawn.webp) | 浙江组封面。薄雾、远山与晨光，左侧保留标题空间。 |
| [city_dusk.webp](app/src/main/res/drawable-nodpi/city_dusk.webp) | 央视组封面。暮色、山线与城市轮廓，主体偏右。 |

两幅风景均为 1672 × 941 像素。标志和风景由图像生成工具为本项目制作，作为本地 WebP 随应用提供。图像是示意场景，不代表节目实际内容。界面中的日历、刷新、回看、播放和选中图标以原生绘图指令绘制。公开文档使用开发期间的原生界面截图，选用没有第三方视频帧的时刻。

## 色彩与排版

| 用途 | 色值 | 使用方式 |
| --- | --- | --- |
| 画布 | `#080B11` | 频道与节目单底色 |
| 面板 | `#344050` → `#111926` → `#1C2836` | 带透明度的深色表面，边缘有冷白反光 |
| 正文 | `#F7FAFF` | 主要标题与频道名 |
| 选择焦点 | `#FFFFFF` → `#DDEDFC` → `#EDFAFF` | 浅色渐变，按移动方向调整高光 |
| 焦点文字 | `#10151E` | 当前选中内容 |
| 次要信息 | `#A8B2C3` | 时间、说明、非活动选项 |
| 状态强调 | `#85D9FF` | 直播、进度与当前分组 |

频道标题与正文用 500、400 两种字重。时间、频道号与分辨率使用 IBM Plex Sans。频道标题优先以大字号单行呈现，长标题折到两行时适当缩小。浅色焦点只反转自身覆盖区域内的文字。直播状态用信号图形和文字表达，避免把正在播放误认为当前选中。

## 字体与再生成

- [思源黑体简体中文](https://github.com/adobe-fonts/source-han-sans) 2.005 的可变字体经实例化和裁剪后随包提供。内部家族名为 ZTV Han，覆盖 GB2312、ASCII 与常用标点。超出范围由 Android 字体回退处理。详见[修改说明](app/src/main/assets/fonts/MODIFICATIONS.txt)与[授权文本](app/src/main/assets/fonts/source-han-license.txt)。
- [IBM Plex Sans](https://github.com/IBM/plex) Regular 随包原样提供，见[授权文本](app/src/main/assets/fonts/plex-license.txt)。
- 仅重新生成字体或字标时需要 Python 的 `fonttools`。常规编译直接使用已提交的资源。

```sh
python3 tools/prepare-tv-fonts.py "$SOURCE_HAN_CN_TTF" app/src/main/assets/fonts
python3 tools/prepare-tv-wordmark.py
```

[电视界面规范](docs/UI_DESIGN.md) · [0.4 系列历史评审稿](design/v0/README.md)
