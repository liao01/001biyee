import axios from "axios";
import { BASE_URL } from "./baseUrl.js";

// 创建 axios 实例
const request = axios.create({
    baseURL: BASE_URL,
    timeout: 5000
});

export default request;
