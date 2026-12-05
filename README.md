# 学习通小工具

一个**只读**的 Android 小工具：把超星学习通里自己的作业、考试、章节测验聚合起来，
做成桌面便签，快截止时提醒你；老师放在章节里的 PPT 也能存成 PDF。

> ⚠️ **免责声明**
> - 非官方项目，与超星/学习通无任何关联。
> - **只读**：不交作业、不签到、不刷课、不答题，请求均为查询语义。
> - 仅限下载**你自己课程**的资料，请勿传播他人课件。
> - 使用非官方接口，平台改版即可能失效；账号风险请自行评估。
> - 代码仅供学习交流，请勿用于商业用途。

## 功能

| | |
|---|---|
| 待交聚合 | 作业 / 考试 / 章节测验，按截止时间分组 |
| 桌面便签 | 4 行小组件，紧急度配色，点条目直接打开 |
| 截止提醒 | 24 小时 / 12 小时两级推送，夜间静音 |
| 课程勾选 | 只扫你在上的课，降低请求量 |
| 课程配色 | 每门课固定颜色 + 顶部筛选 |
| 课程文档 | 章节 PPT 转 PDF，支持整章批量，存进系统「下载」 |

## 构建

不需要 Gradle / Android Studio，只要 **JDK 17** + **Android build-tools 34** + **platform android-34**。

```bash
# XXT_TOOLS 指向含有 build-tools/ 与 platform/ 的目录
export XXT_TOOLS=/path/to/android/tools      # Linux / macOS
# $env:XXT_TOOLS = "D:\android\tools"          # Windows PowerShell

node build.mjs        # → out/学习通小工具.apk
```

首次构建会自动生成 `xxt.keystore` —— **不要提交它**。

## 目录

```
app/src/com/ddl/app/
  Xxt.java          抓取与解析（正则全部集中在这里）
  Http.java         只读 GET/POST/下载，手工跟 302
  ScanEngine.java   单线程扫描 + 去重 + 冷却
  Store.java        SharedPreferences
  MainActivity.java WebView + JS 桥
  LoginActivity     WebView 登录
  DetailActivity    打开某一页
  DocActivity       章节文档 → PDF
  Ddl.java          截止提醒
  Docs.java         「我的文档」
  NoteWidget.java   桌面便签
  ScanJobService    30 分钟定时任务
```

## 踩过的坑

1. **UA 必须是桌面版**。手机 UA 下 `i.chaoxing.com/base` 会回手机页面，`fid` 取不到，课程列表全空。
2. **「0 条」不等于「都交了」**。没登录、被踢回登录页、fid 错都会解析出 0 条，必须显式判断登录态。
3. **作业截止时间只在详情页**，列表接口里没有。
4. **9010 反爬**：一次全量扫描上百个请求必被限。缩小范围、请求间留间隔、被拦立刻停并冷却。
5. **文档接口已改版**：`/ananas/status?objectid=` → `/ananas/status/<objectid>?flag=normal`，
   且**必须由页面内 XHR 发起**（同源带 Referer），Java 直连返回 403。
6. `evaluateJavascript` **只能在主线程**调用。
7. 下载成功判定看 **`%PDF` 魔数**，不能看"响应不是 text/*"——验证码图片会骗过宽判断。

## License

MIT
