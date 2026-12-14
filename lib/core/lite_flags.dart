/// 气泡水Pro 精简版功能开关（1.072 咪咕包）。
///
/// 全部为编译期常量：设为 false 的入口会被 Dart 编译器内联消除，
/// 不引入任何运行时判断开销，也不改动底层引擎/播放链路。
///
/// 本次按需求下线（只保留原声播放 + Free/驾驶两种模式）：
/// - 音频输出 / 大师调音 / 苹果耳机调音 / 蝰蛇音效 / 其它音效（只留原声）
/// - 无缝切歌
/// - 星文音源 / 内置 AppleMusic / 听dy
/// - 推荐模式 / 纯净模式
///
/// 需要恢复某项时，把对应常量改回 true 重新打包即可。
class Lite {
  static const bool audioOutput = false;
  static const bool masterTuning = false;
  static const bool appleTuning = false;
  static const bool venom = false;
  /// 品牌调音面板：1.072 恢复，但仅保留「原声直出 / 苹果调音 / JBL 调音」三项。
  static const bool soundEffectSheet = true;

  /// 品牌调音面板允许展示的 kSfxTunings 索引（0=原声 1=苹果 3=JBL）。
  static const List<int> sfxBrandIndexes = [0, 1, 3];
  static const bool gapless = false;
  static const bool xingwen = false;
  static const bool appleMusic = false;
  static const bool douyin = false;
  static const bool recommendMode = false;
  static const bool immersiveMode = false;

  /// 发现页 / 我的页使用浅薄荷绿背景（浅底 + 深色字）。
  static const bool mintPages = true;

  /// 免卡密激活：精简版直接放行，启动不进激活页、不做在线卡密门禁。
  /// 编译期常量，置 true 后 LicenseScreen 分支与校验链路被内联消除。
  static const bool noLicense = true;
}
