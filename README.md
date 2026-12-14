# 气泡水Pro（BubbleWater Pro）Android 源码

气泡水Pro 1.072 精简版的 Flutter / Android 源码。**独立仓库，与栖音音乐无关。**

- 包名（咪咕渠道包）：`cmccwm.mobilemusic`
- versionCode 1128 / versionName 1.072
- 技术栈：Flutter + Dart，ExoPlayer 内核，原生软件 DSP 音频引擎

> 说明：本仓库只包含客户端源码，不含服务端、卡密数据与音源网关后台。

## 音质实现：为什么听起来好

音质的核心在 `lib/core/sound_fx.dart` 与原生 `HxCore` 音频引擎，设计上有四个关键点：

### 1. 纯软件 DSP，不依赖系统效果器
早期把 EQ 写进 Android 系统 `Equalizer` / `LoudnessEnhancer`，但 vivo / iQOO（OriginOS、Funtouch）和部分华为机型对第三方 App 关闭了 audiofx，`new Equalizer()` 直接抛 `Cannot initialize effect engine, Error -3`，用户点了调音"一点变化都没有"。
现在改为**纯软件 DSP**：原生侧把 `HxEqProcessor` 插进 ExoPlayer 的 `AudioSink`，在解码后的 PCM 上做处理，不依赖系统效果器，**所有机型都能生效**。

### 2. 5 段参数均衡 + 按中心频率插值
曲线按低频→高频 5 个采样点，标称中心频率为 `[60, 230, 910, 3600, 14000] Hz`。实际 dB 按设备频段范围换算并插值，因此不同机型听感量级一致。每段还做了安全限幅：

| 频段 | 增益上限 | 衰减下限 |
|---|---|---|
| 低频 ≤300Hz | +9 dB | -6 dB |
| 中频 300~4000Hz | +6.5 dB | -6 dB |
| 高频 ≥4000Hz | +5 dB | -6 dB |

### 3. 动态响度压缩（不是简单拉音量）
响度走 `LoudnessEnhancer` 思路：**按节目响度动态抬升整体电平**，而不是把音量条拉高。所以手机音量只开两格也能获得饱满听感。增益与品牌调音自带补偿叠加，上限 12 dB（`maxGainDb`），避免数字削波。

### 4. 前级增益 + 软限幅双重保险
DSP 链末级有软限幅，配合分段限幅，双重防止削波失真；`apply()` 与播放会话解耦，切歌、切音质都不会中断音效。

### 品牌调音预设
`kSfxTunings` 定义各品牌"house sound"曲线。1.072 精简版仅保留三项：

| 索引 | 预设 | 取向 |
|---|---|---|
| 0 | 原声直出 FLAT | 不叠加任何曲线与响度补偿，保留录音原貌 |
| 1 | 苹果调音 APPLE | 中性耐听，低频干净有弹性，人声结像清晰，高频通透 |
| 3 | JBL 调音 JBL | 典型 V 型：鼓点冲击足、人声靠前，适合流行与电音 |

其余（Bose / DY / Harman）在精简版里通过 `Lite.sfxBrandIndexes` 白名单隐藏，不参与渲染。

## 1.072 精简版改动

通过编译期常量 `lib/core/lite_flags.dart` 隐藏入口（零运行时开销、可回滚、不动播放引擎）：音频输出、大师调音、苹果耳机调音、蝰蛇音效、无缝切歌、星文音源、内置 AppleMusic、听dy、推荐模式、纯净模式。发现页 / 我的页改为浅薄荷绿配色，免卡密激活。

## 目录结构

```
lib/
  core/        配置、API、音频引擎(sound_fx)、授权、存储
  player/      播放器封装
  plugin/      音源插件
  ui/          界面
android/       Android 工程（原生 DSP 引擎在 app/src/main 下）
assets/        音源脚本运行时、平台图标
```

## 构建

```bash
flutter build apk --release
```

> 签名 keystore 未随源码提供，请自行配置 `android/app/build.gradle.kts` 的 signingConfig。
