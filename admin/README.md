# 旅游分享管理端

[启动与验证](../README.md#本地启动) · [开发端口与构建脚本](package.json)

[入口](src/main.js) 初始化管理应用。部署时将 [静态资源路径](vite.config.js) 与 [反向代理路由](../deploy/nginx/lyw-locations.conf.inc) 对照，后端请求使用 [管理端 API 基址](src/utils/baseUrl.js)。
