# 旅游分享用户端

[启动与验证](../README.md#本地启动) · [开发与构建脚本](package.json)

[入口](src/main.js) 初始化应用。帖子详情由 [共享模块](src/modules/post-detail/) 负责，修改前阅读 [入口设计](../docs/adr/0001-post-detail-module-seam.md)。部署时分别核对 [静态资源路径](vite.config.js) 和 [API 基址](src/utils/baseUrl.js)。
