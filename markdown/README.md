# GitHub 正文的原生 Compose 渲染

`markdown:core` 通过 `GithubHtmlParser.parse(html, options)` 将 GitHub 返回的 HTML 清洗成不可变文档。`markdown:compose` 提供 `NativeHtmlDocument`、`NativeHtmlViewport` 和供宿主懒列表使用的 `NativeHtmlBlockItem`。网络请求、图片解码和业务回调由 `feature:markdown` 接入。

Yumehub 从 GitHub 读取 README、Issue 和评论的 HTML。原始 Markdown 预览仍调用 GitHub 的 GFM 接口。已有 HTML 可以在本地解析和排版，正文和 SVG 绘制不使用 WebView 或 JavaScript。

## 支持范围

- Compose 处理标题、链接、引用、任务列表、代码块、表格、图片、折叠内容和锚点。代码块可复制和切换换行。`parseMathExpression` 和 `parseMermaidDiagram` 处理受限的 TeX 数学表达式、分层流程图及基础时序图，使用 Compose 原生排版与绘制，解析失败时保留源码。不是完整的 LaTeX 或 Mermaid 实现。
- `nativeHtmlHeadings` 根据实际切片生成目录，`NativeHtmlViewport` 可注入列表状态和阅读工具。应用侧提供手动开启的联网分屏预览、长按全屏看图和 PNG 导出、阅读位置记录及按会话隔离的离线副本。
- `sanitizeSvgDocument` 清洗内联和远程 SVG。静态图和复杂底图由 resvg 绘制。简单变换、矩形网格和水平打字效果由 Compose 图层或 Canvas 播放。
- CSS 关键帧和 SMIL 支持部分数值、颜色、位移、缩放、描边、透明度和多边形动画。可拆分的图形复用底图并按显示帧时钟绘制。其余可插值的图形在后台生成帧，复杂文件的帧率取决于设备。未支持的效果尽量保留可读的静态画面。
- SVG 文字使用系统字体。嵌入的网页字体、复杂 `foreignObject` 布局、脚本、任意路径变形和完整浏览器 CSS 级联均未实现。

## 回归验证

运行 `:markdown:core:test`、`:markdown:compose:testDebugUnitTest`、`:feature:markdown:testDebugUnitTest`。在 Android 设备上运行 `NativeMarkdownSvgRenderingTest` 和 `NativeMarkdownBlocksTest`，检查动画进度、暂停续播、静态文字、代码换行与表格滚动。性能检查时分别采集滚动与持续播放的 `dumpsys gfxinfo`，避免将截图耗时混进播放采样。
