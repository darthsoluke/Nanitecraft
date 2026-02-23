# NaniteCraft 技术架构文档

## 概述

NaniteCraft 是一个 Fabric 1.21.11 Minecraft mod，实现了类似 UE5 Nanite 的体素 DDA 光线投射渲染器，替代 MC 原版地形渲染。

**核心限制**: MC 使用 OpenGL 3.3 (GLSL 150)，无 compute shader、无 SSBO、无 mesh shader。UBO 上限 64KB，每个 cluster buffer 最多 1024 个 section。

## 渲染管线

```
CPU 每帧:
  遍历已加载 chunk section → 上传方块ID到 2D 数据纹理 (4096×1024)
  视锥剔除 → 可见 cluster 列表
  投影 cluster 到屏幕 → 分配到 32×32 tile 网格 (每 tile 8 个 cluster)

GPU Pass 1 — Terrain (全屏三角形):
  每像素: invViewProj 重建世界空间光线
  → 查找 tile 对应的 cluster (最多 8 个)
  → DDA 步进穿过 16×16×16 方块网格
  → 找到第一个实心方块
  → 写入 Visibility Buffer (palette + faceUV + faceId)
  → 写入 gl_FragDepth (clip-space 透视深度)

GPU Pass 2 — Resolve (全屏三角形):
  读取 Vis Buffer → 查找 materialParams[paletteIdx] → 采样 Atlas → 输出颜色
  传递 vis target 深度到主 render target
```

## 关键文件

| 文件 | 职责 |
|------|------|
| `render/NaniteGpuResources.java` | GPU 资源管理：UBO、方块数据纹理、tile 分配、材质 palette |
| `render/NaniteRenderHook.java` | 渲染入口：构建 viewProj、创建 render pass、绑定资源 |
| `render/NanitePipelines.java` | 管线定义：TERRAIN / RESOLVE / RESOLVE_REAL |
| `render/NaniteRenderer.java` | 初始化入口 |
| `render/NaniteRenderTargets.java` | Vis buffer render target 管理 |
| `shaders/core/nanite_terrain.fsh` | DDA 光线投射 + vis buffer 编码 |
| `shaders/core/nanite_resolve_real.fsh` | Atlas 纹理采样 + 面着色 |
| `shaders/core/nanite_resolve.fsh` | 调试可视化 (F6 切换) |

## 踩坑记录

### 1. NativeImage ABGR 格式
`NativeImage.setPixel(x, y, color)` 的 color 是 **ABGR** 格式 (不是 RGBA)：
- Bits 24-31: A, Bits 16-23: B, Bits 8-15: G, Bits 0-7: R
- 在 little-endian x86 上通过 GL_RGBA 上传后，内存字节序为 R,G,B,A
- GLSL 中 `.r` = bits 0-7, `.g` = bits 8-15, `.b` = bits 16-23

**解决方案**: 写入所有 RGB 通道 `0xFF000000 | (v << 16) | (v << 8) | v`，shader 读 `.b`。

### 2. DDA tMax 必须是绝对 t 值
```glsl
// 错误: tMax 是相对于 pos 的偏移，但 tCur 是绝对值
vec3 tMax = ((boundary - pos) / rd);

// 正确: 加上 tStart 使 tMax 成为绝对 t 值
vec3 tMax = tStart + ((boundary - pos) / rd);
```
否则 `outT` 在第一个 cell 之后全部错误，导致 hitPos 和 faceUV 计算错误。

### 3. MC 相机相对渲染
MC 1.21+ 的 viewMatrix 只包含旋转（无平移）。viewProj 期望**相机相对坐标**：
- Tile 投影: `cx = clusterCenter.x - camX` (先减去相机位置)
- Shader 深度: `viewProj * vec4(rd * bestT, 1.0)` (rd*bestT 已经是相机相对的)

### 4. 深度缓冲
- 线性深度 `bestT / maxDist` **不兼容** MC 的透视深度缓冲
- 必须使用 clip-space 深度: `(clipPos.z / clipPos.w) * 0.5 + 0.5`
- Resolve pass 必须用 `LEQUAL_DEPTH_TEST` (不是 NO_DEPTH_TEST)，否则会覆盖更近的 vanilla 元素

### 5. Section 缓存
- Palette 必须**持久化** (不能每帧重置)，否则缓存的 section 引用的 palette index 失效
- 新 section 的纹理行号不能与缓存 section 冲突 → 用 `reservedRows` HashSet
- `nextFreeRow` 必须检查 `< MAX_CLUSTERS` 防止越界

### 6. 非实心方块
`state.isSolidRender()` 过滤非实心方块 (藤蔓、花、火把等)。DDA 只能渲染完整立方体，非实心方块会显示为丑陋的灰色立方体。

### 7. Tile 容量
每个 tile 存储 8 个 cluster index (2 个 ivec4)。远处 section 投影到少量 tile，容易溢出。增加到 8 后显著改善，但极远距离仍可能丢失。

## Vis Buffer 编码

```
R = float(paletteIndex) / 255.0     → 256 种方块类型
G = faceUV.x                         → 面内 U 坐标
B = faceUV.y                         → 面内 V 坐标
A = (float(faceId) + 0.5) / 6.0     → 6 个面方向 (0-5)
```

面 ID 约定: 0=+X, 1=-X, 2=+Y(顶), 3=-Y(底), 4=+Z, 5=-Z

## UBO 布局 (std140)

**NaniteView** (viewBuffer):
| 偏移 | 类型 | 内容 |
|------|------|------|
| 0 | vec4 | cameraPos (世界空间) |
| 16 | vec4 | lodParams (x=maxDist) |
| 32 | mat4 | invViewProj |
| 96 | mat4 | viewProj |

**NaniteClusters** (clusterBuffer):
| 偏移 | 类型 | 内容 |
|------|------|------|
| 0 | vec4[1024] | clusterCenterRadius (xyz=中心, w=半径) |
| 16384 | vec4[1024] | clusterParams (xyz=origin, w=纹理行号) |

**NaniteTiles** (tileBuffer):
| 偏移 | 类型 | 内容 |
|------|------|------|
| 0 | ivec4[2048] | 每 tile 2 个 ivec4 = 8 个 cluster index |

## 构建与测试

```bash
cd G:/MCmoddev
JAVA_HOME="C:/Program Files/Java/jdk-24" ./gradlew build
```

- F6: 切换调试/真实渲染模式
- F7: 打开配置界面
- F8: 切换 Nanite/原版地形
- 配置文件: `config/nanitecraft.properties`

## 当前限制

1. **最大 1024 个 section** (UBO 64KB 限制)
2. **每 tile 最多 8 个 cluster** — 极远距离可能丢失 section
3. **无 LOD** — 所有 section 以全分辨率 16³ 渲染
4. **无透明/半透明** — 玻璃、水、树叶(fancy)不渲染
5. **单面纹理** — 使用 `particleIcon()` 获取纹理，多面方块(如草方块)只显示一种纹理
6. **渲染距离上限 8 chunks** — `NaniteRenderHook` 中硬编码 `Math.min(renderDistance, 8)`
