# PureLive Native

原生 Android 直播播放器，替代 Flutter 版 pure_live 的播放层。

- Media3 ExoPlayer 主内核：FLV/HLS/DASH，低延迟缓冲，OkHttp 网络层
- libmpv 兜底内核（规划中）：冷门格式
- 原生 SurfaceView，无 Flutter Texture 层，遮挡/悬浮窗/后台不黑屏
- 站点解析与弹幕从 pure_live 移植（规划中）
