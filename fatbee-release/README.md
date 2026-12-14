# 安卓发版步骤

这个文件夹放两样东西：

- `android-version.json`：App 的“新版本提醒”读的版本文件。**仓库里这一份就是要放到官网上的那一份。**
- `check-online.sh`：上线后核对官网上的安装包、`.sha256` 校验文件和版本文件对不对。
- `mock-server.py`：只给测试用的假官网 / 假面板（模拟器里真点“今日促销/公告”和一键升级），不上线。

## 新版本提醒是怎么工作的

- App（1.2.1 起）打开时、回到前台时，会去读 `https://官网/downloads/android-version.json`（几小时内只读一次）。
  “我的 → 检查更新”可以手动读一次。
- 文件里的 `versionCode` 比手机上装的大，就弹“发现新版本 x.y.z”，带更新说明。
  - **1.3.0 起**：按钮是“立即升级”和“稍后”。立即升级 = App 里下载 `apk` 这一项的安装包（显示进度，可以取消），
    用旁边的 `安装包名.apk.sha256` 核对，再看包名、版本、签名跟手机上的对得上，然后调起系统安装界面，会员自己点“安装”
    （第一次还要允许本 App“安装未知应用”）。只认 https、官网域名（fatbeecloud.com 或它的子域名）上的 .apk。
    哪一步不成功都说明原因，并用浏览器打开 `url`（官网下载页）。
  - 1.2.1：按钮是“去下载”和“稍后”，“去下载”用系统浏览器打开文件里的 `url`（只认 https，写错了就用官网固定的下载地址）。
- 同一个版本一天最多自动弹一次；“我的”页会一直显示一行“有新版本”。
- 没网、官网打不开、文件写坏了：一律当作没有新版本，不提示、不报错，不影响连接。
- 不做强制更新。`force` 字段先留着，App 读出来不使用，**保持 `false`**。
- 1.2.0 和更早的版本不认识这个文件。它们靠面板后台“客户端下载设置”里的安卓版本号提醒（登录后同步时读），
  所以面板那边的版本号每次也要改（见下面第 8 步）。1.2.1 起两边都看，哪边说有新版本都算。

文件格式：

```json
{
  "versionCode": 8,
  "versionName": "1.3.0",
  "url": "https://官网/download/android",
  "apk": "https://官网/downloads/FatBeeProxy-1.3.0.apk",
  "notes_zh": "中文更新说明，可以用 \n 换行，最多 600 字",
  "notes_en": "English notes",
  "force": false
}
```

`apk` 是 1.3.0 加的（一键升级从这里下载）。1.2.1 不认识这一项，照样能读这个文件。

## 每发一版要做的事

1. 改版本号：`V2rayNG/app/build.gradle.kts` 里的 `versionCode`（加 1）和 `versionName`。
2. **同一个提交里**改 `fatbee-release/android-version.json`：`versionCode`、`versionName` 跟上面一样，
   `apk` 改成这一版安装包的地址，重写中文和英文的更新说明（写给会员看的，说人话）。
   忘了改的话自动测试 `FatbeeUpdateTest.releaseFileMatchesThisBuild` 过不了，包打不出来。
3. 开 PR，等 `fatbee-build.yml`（测试编译 + 全部自动测试）通过，合并到 `main`。
4. 在 `main` 上跑 `fatbee-release.yml` 打正式签名包。签名钥匙和密码只放在 GitHub Secrets 里，不进仓库。
5. 下载正式包，核对签名证书指纹跟以前的版本一样，算出大小和 SHA-256。
6. 实测：覆盖安装在上一版上（登录状态要保留）、拉订阅、连接、断开，加上这一版改动到的功能。
7. 上线官网，**顺序不能反**：
   1. 把安装包 `FatBeeProxy-x.y.z.apk` 和它的校验文件 `FatBeeProxy-x.y.z.apk.sha256` 放进官网的下载目录
      （旧版本的安装包保留，不要删）。校验文件用 `shasum -a 256 FatBeeProxy-x.y.z.apk > FatBeeProxy-x.y.z.apk.sha256` 生成。
      **没有 `.sha256` 的话，1.3.0 起的 App 不会一键升级**，只会说明原因并打开官网下载页。
   2. 备份后改官网下载页的设置，让 `/download/android` 指向新包。
   3. **最后**把 `android-version.json` 放进同一个下载目录（覆盖旧的）。
      先放文件的话，会员会被提醒去下载，下到的却还是旧包。
8. 面板后台“客户端下载设置”里的安卓版本号改成新版本（下载地址不用动）。
   这一项同时管会员中心“APP 下载”页显示的版本号，和 1.2.0 及更早版本 App 里的更新提示。
9. 核对：`sh fatbee-release/check-online.sh 本机的安装包路径`。

## 回退

把官网下载页指回上一版的安装包，再把下载目录里的 `android-version.json` 换回上一版的内容
（从这个仓库的历史里取：`git show 上一版的提交:fatbee-release/android-version.json`）。
两样要一起换回去：只换安装包不换文件，已经装了上一版的会员会一直被提醒去下载一个下不到的版本。
