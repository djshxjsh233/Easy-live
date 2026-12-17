# Easy-live

原生 Android 直播播放器。

- Media3 ExoPlayer 主内核：FLV/HLS/DASH，低延迟缓冲，OkHttp 网络层
- libmpv 兜底内核（规划中）：冷门格式
- 原生 SurfaceView，无 Flutter Texture 层，遮挡/悬浮窗/后台不黑屏
- 站点解析与弹幕从 pure_live 移植（规划中）

## 更新记录

### v0.9.55 (build 64)

- **抖音画质动态档位**：画质按钮按本次 `stream_url` 的 `candidate_resolution` 候选集合解析，退役/占位档位不再生成按钮；标签优先取 `resolution_name`，其次拉流数组 `quality_name`；保留线路收集与 URL 去重。
- **快手弹幕字段对齐**：弹幕作者名优先读取 `author.userName`，回退 `author.name`，与 pure_live 移动端 feed 字段一致。
- 说明：哔哩哔哩与虎牙的清晰度切换需要选档后重新请求取流（qn / bitRate），当前播放器仅切换已解析的线路 URL，未带重新请求钩子；本轮未渲染共享同一线路的占位清晰度按钮。
