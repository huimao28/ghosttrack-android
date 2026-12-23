# GhostTrack for Android

基于 Material You（Material 3 动态取色）设计的安卓版 GhostTrack。
灵感与功能来自 [HunxByts/GhostTrack](https://github.com/HunxByts/GhostTrack)，
为非官方移植，全部代码重写（Kotlin + Jetpack Compose）。

## 功能

底部导航四个入口，对应原版四个菜单：

| 功能 | 说明 | 数据源 |
|---|---|---|
| IP 追踪 | 查询任意 IP 或域名的归属地、运营商、ASN、时区 | [ipwho.is](https://ipwho.is)（免费，无需 key） |
| IP 质量检测 | 机房 / 代理 / 移动网络标记、原生 IP 与纯净度估算 | [ip-api.com](https://ip-api.com)（免费，无需 key；仅对该域名放行 HTTP） |
| 本机 IP | 一键查看当前出口 IP 并解析归属 | [ipify](https://www.ipify.org) + ipwho.is |
| 号码解析 | 号码有效性、类型、运营商、归属地、各种格式 | Google libphonenumber（纯离线） |
| 用户名搜索 | 在 462 个安全站点并发搜索（支持精选常用、分类预览、结果筛选、重试未知、海报与 CSV/JSON 导出） | 各站点公开个人主页（基于 Sherlock 规则） |

用户名搜索的判定策略结合了实测规则与 Sherlock 公开规则（已排除 NSFW 站点，很多站点对不存在的用户名不返回 404，
而是返回 200 或跳转到登录页），详见 [docs/CHECK_STRATEGIES.md](docs/CHECK_STRATEGIES.md)。
结果分四种：存在 / 不存在 / 未知（超时或被站点反爬拦截时显示"未知"，支持重试或点进链接手动确认）/ 已跳过（用户名格式不适用于该站点）。

## 构建

GitHub Actions 自动跑单元测试并打出 debug APK（见 `.github/workflows/android.yml`，
Artifacts 里下载 `app-debug`）。

本地构建需要 Android SDK：

```bash
./gradlew :app:assembleDebug
```

## 技术栈

- Kotlin + Jetpack Compose（Material 3，Android 12+ 动态取色，支持浅色 / 深色 / 跟随系统）
- OkHttp（网络）、kotlinx.serialization（JSON）、libphonenumber（号码解析）
- 单 `:app` 模块；ViewModel 使用 `viewModelScope`，无额外架构依赖

## 注意事项

- ipwho.is 免费额度为每 IP 每月 1 万次请求，超限会返回错误。
- 用户名搜索直接请求各站点页面，部分站点有反爬，结果仅供参考。
- 本工具用于 OSINT 学习与合法的信息收集，请勿用于骚扰、盗号等非法用途。

## 隐私政策

GhostTrack（以下简称"本应用"）尊重并保护用户隐私。

**数据收集**

- 本应用本身不收集、不存储、不分享任何个人数据；不含账号系统、统计分析与广告。
- 以下功能需要联网，相关请求由第三方服务处理：
  - IP 追踪：你输入的 IP 地址（或域名经本机 DNS 解析得到的 IP）会发送给 ipwho.is 以查询归属信息；
  - 本机 IP：通过 ipify 获取出口 IP（ipify 会看到你的 IP，这是该功能的技术原理）；
  - IP 质量检测：查询的 IP 地址会发送给 ip-api.com（仅对该域名放行明文 HTTP，其余请求均强制 HTTPS）；
  - 用户名搜索：输入的用户名会作为网址或探测请求的一部分，向所选公开站点（全量最多 462 个安全站点）发起请求；
  - "在地图中打开"与相关链接：跳转到外部应用或浏览器处理。
- 号码解析、结果海报生成与 CSV/JSON 报告导出均为纯本地功能，不上传数据。
- 本应用仅在本地保存外观主题与语言偏好设置，不上传。

**第三方服务**

上述第三方服务（ipwho.is、ipify、ip-api.com 及所查询的公开网站）的隐私政策请参阅其各自官网。

**联系方式**

- 通过 GitHub 仓库提交 Issue：<https://github.com/huimao28/ghosttrack-android>

---

## Privacy Policy

GhostTrack ("the app") respects and protects your privacy.

**Data collection**

- The app itself does not collect, store, or share any personal data. No accounts, analytics, or ads.
- The following features require internet access; requests are handled by third-party services:
  - IP Tracker: the IP address you enter (or the IP resolved locally via DNS from a domain) is sent to ipwho.is for geolocation lookup;
  - My IP: your public IP is obtained via ipify (ipify sees your IP — that is how the feature works);
  - IP Quality: the queried IP address is sent to ip-api.com (cleartext HTTP is permitted solely for `ip-api.com`; all other traffic enforces HTTPS);
  - Username Search: the username you enter is sent as part of profile/probe requests to the selected public websites (up to 462 safe sites);
  - "Open in Maps" and external links: handled by external apps or the browser.
- Phone Lookup, result poster generation, and CSV/JSON report exports run completely locally without uploading data.
- The app only stores your theme and language preferences locally; nothing is uploaded.

**Third-party services**

Please refer to the respective privacy policies of ipwho.is, ipify, ip-api.com, and the queried public websites.

**Contact**

- Open an issue at <https://github.com/huimao28/ghosttrack-android>
