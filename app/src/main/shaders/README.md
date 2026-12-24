# AGSL 着色器目录（预留）

本目录预留给后续的 RuntimeShader 源文件（`*.agsl`），用于折叠开合的渐变、透视压缩与模糊。

约定：

- 参数名统一取自 `com.mycompany.iduo.ShaderTokens`，避免各处手写 uniform 名字。
- 开合进度 `progress` 由显示层（FoldingFeature）驱动，铰链中心线 `hingeCenterX` 为窗口内归一化坐标。
- 本轮只落地参数与命名，不引入 shader 文件，也不引入任何第三方渲染依赖。
- Kotlin 侧通过 `android.graphics.RuntimeShader` 渲染，Rust 侧只负责滤波与参数计算，不碰 Surface 与纹理。
