import { createApp } from 'vue'
import './style.css'
import App from './App.vue'
import Antd from 'ant-design-vue';
import 'ant-design-vue/dist/reset.css';
import * as Icons from '@ant-design/icons-vue';
import router from "./router";
import axios from "axios";
import store from "./store/index.js";
import { createPinia } from 'pinia'
import { createPostDetailNavigation, postDetailNavigationKey } from './modules/post-detail/postDetailNavigation.js'
import { configureGlobalAxios } from './utils/baseUrl.js'
import request from './utils/request.js'
import { identitySession } from './modules/identity/identityClient.js'
import { startApp } from './appStartup.js'

const app = createApp(App);
const pinia = createPinia()
app.provide(postDetailNavigationKey, createPostDetailNavigation(router))
app.use(pinia).use(Antd).use(store)

// 全局使用图标
const icons = Icons;
for (const i in icons) {
    app.component(i, icons[i]);
}

configureGlobalAxios(axios)
identitySession.install(axios)
identitySession.install(request)
// 先恢复身份再安装路由并挂载，避免首个路由守卫和受保护请求看到空会话。
startApp({ app, router, session: identitySession })
