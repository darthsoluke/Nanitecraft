# NaniteCraft

Fabric 1.21.11 mod，在 Minecraft 中实现类似 UE5 Nanite 的体素 DDA 光线投射渲染器，替代原版地形渲染。

## 特性

- 全屏 DDA 光线投射穿过 16³ 方块网格，替代传统 mesh 渲染
- Visibility Buffer 架构：Pass 1 光线投射写入 vis buffer，Pass 2 解析纹理着色
- 基于 tile 的 cluster 分配（32×32 tile 网格，每 tile 8 个 cluster）
- 透视深度缓冲，与原版渲染正确混合
- Section 缓存，避免每帧重复上传
- 兼容 OpenGL 3.3 / GLSL 150（无 compute shader）

## 快捷键

| 按键 | 功能 |
|------|------|
| F6 | 切换调试/真实渲染模式 |
| F7 | 打开配置界面 |
| F8 | 切换 Nanite/原版地形 |

## 构建

```bash
JAVA_HOME="C:/Program Files/Java/jdk-24" ./gradlew build
```

## 当前限制

- 最大 1024 个 section（UBO 64KB 限制）
- 每 tile 最多 8 个 cluster
- 无 LOD、无透明/半透明、单面纹理
- 渲染距离上限 8 chunks

详细技术文档见 [NANITE_ARCHITECTURE.md](NANITE_ARCHITECTURE.md)。
