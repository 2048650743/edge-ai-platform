import { createApp } from "vue";
import { createPinia } from 'pinia';
import App from "./App.vue";
import router from "./router";
import "./style.css";

const app = createApp(App);

// 全局异常兜底：避免任一组件运行时异常导致整页白屏
app.config.errorHandler = (err, _instance, info) => {
  console.error('[Global Error]', info, err);
  const el = document.getElementById('app');
  if (el && !el.hasChildNodes()) {
    el.innerHTML =
      '<div style="padding:48px;font-family:system-ui;text-align:center;color:#333">' +
      '<h2>页面出现异常</h2><p>请刷新重试，或联系管理员。</p>' +
      '<button onclick="location.reload()" style="margin-top:16px;padding:8px 20px;cursor:pointer">刷新页面</button>' +
      '</div>';
  }
};

window.addEventListener('unhandledrejection', (event) => {
  console.error('[Unhandled Promise Rejection]', event.reason);
});

app.use(createPinia());
app.use(router);
app.mount("#app");
