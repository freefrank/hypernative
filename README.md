# HyperNative

LSPosed / Xposed 模块，让国行 HyperOS 恢复 Android 原生行为：

- **原生文件选择器**：`ACTION_OPEN_DOCUMENT` 不再被系统改道到小米文件管理，直接使用 Android DocumentsUI。
  小米文件管理本身可以正常安装和使用。
- **第三方 passkey / 密码管理器**（可替代 [HyperPasskey](https://github.com/howard20181)）：
  - 设置的“密码和账号”中列出全部提供方（Bitwarden、Firefox、Google…），可设为首选并打开其设置；
  - 阻止手机管家把默认自动填充 / passkey 提供方重置为小米密码管理；
  - 凭据选择框使用 Google Play 服务的界面；
  - 跨设备（扫码 / hybrid）passkey 使用 Google 服务，而不是小米密码管理；
  - 扫一扫不再拦截 FIDO 二维码。
- **“密码和账号”入口**：HyperOS 设置里保留了 AOSP 的“密码、通行密钥和账号”页面，但没有任何入口。
  长按 HyperNative 图标可直接进入“密码和账号”；模块界面里也可以把它作为独立快捷方式添加到桌面。
  （HyperOS 桌面不能正确处理一个应用的多个启动入口，所以这里用快捷方式，而不是第二个桌面图标。）

每一项都可以在模块界面里单独开关。

## 兼容性

在以下环境测试：HyperOS OS4.0.16.0.XBMCNXM（Android 17，平板）、Vector（LSPosed 分支）v2.2 + NeoZygisk、KernelSU。

## 安装

已上架 LSPosed 模块仓库（Vector / LSPosed 管理器的“仓库”页可直接搜索安装）：[modules.lsposed.org/module/pro.dotslash.hypernative](https://modules.lsposed.org/module/pro.dotslash.hypernative)（[GitHub](https://github.com/Xposed-Modules-Repo/pro.dotslash.hypernative)）。也可以从本仓库的 [Releases](https://github.com/freefrank/hypernative/releases) 下载 APK。

1. 安装 APK，在 LSPosed 中启用，作用域勾选：**系统框架**、**设置**、**手机管家**、**扫一扫**、**设置存储**（SettingsProvider）。
2. **重启手机**（文件选择器、凭据选择界面、跨设备 passkey 在 system_server 中生效）。
3. 如果之前装了 HyperPasskey，请停用它，避免重复 hook。

Vector CLI（root）：

```sh
C=/data/adb/lspd/cli
$C scope set pro.dotslash.hypernative system/0 com.android.settings/0 com.miui.securitycenter/0 com.xiaomi.scanner/0 com.android.providers.settings/0
$C modules enable pro.dotslash.hypernative
```

模块界面会显示当前的首选 passkey 提供方。这个值（`credential_service_primary`）是隐藏的系统设置项，
Android 12 起普通应用无权读取；模块在 SettingsProvider 中只对 HyperNative 自己放行这几个键（重启后生效）。
也可以在 KernelSU / Magisk 中给 HyperNative 授予 root 作为备用。

日志：`adb logcat -s HyperNative`

## 实现

| 进程 | Hook | 作用 |
| --- | --- | --- |
| system_server | `ActivityTaskManagerServiceImpl.mayReferToFileExplore`（miui-services） | 原样返回 Intent，不改道到 `hyper.intent.action.OPEN_DOCUMENT` |
| system_server | `IntentFactory.getOemOverrideComponentName` | 返回 GMS `CredentialChooserActivity` |
| system_server | `RequestSession` 构造函数 | `mHybridService` 设为 GMS `RemoteService` |
| 设置 | `DefaultCombinedPreferenceController.getCombinedProviderInfos`、`DefaultCombinedPicker.setDefaultKey`、`CredentialManagerPreferenceController$N.onLeftSideClicked` | 调用期间把 `miui.os.Build.IS_INTERNATIONAL_BUILD` 临时设为 true（Unsafe 写静态字段） |
| 手机管家 | `Settings.Secure.putString` / `putStringForUser` | 丢弃对 `autofill_service`、`credential_service`、`credential_service_primary` 的写入 |
| 扫一扫 | `MiFiDoBean.getAppPackageName` | 返回空字符串 |
| 设置存储（system_server） | `SettingsProvider.call`（`GET_secure`） | 仅对 HyperNative 读取 `credential_service*` / `autofill_service` 时以 system 身份执行（模块界面直接调用 `GET_secure`，绕过 `Settings.Secure` 客户端的隐藏键检查） |

配置通过 LSPosed 的 `xposedsharedprefs`（`XSharedPreferences`）共享给被 hook 的进程。

## 构建

与 [qsbenter](https://github.com/freefrank/qsbenter) 相同：无 Gradle，`javac` + D8 + pyaxml，可在 Termux / proot 中本机构建。

```sh
./build.sh        # 输出 out/hypernative.apk
```

依赖路径可用环境变量覆盖（`JAVA_BIN`、`ANDROID_JAR`、`XPOSED_JAR`、`R8_JAR`、`PYTHON`、`AAPT`、`ZIPALIGN`、`APKSIGNER_JAR`、`KEYSTORE`、`KS_PASS`），见 `build.sh` 顶部。

资源：`aapt` 只用来生成 `resources.arsc`。所有 XML（Manifest、自适应图标）由 `mkxml.py`（pyaxml）编译，
它会把 `@type/name` 解析成 `resources.arsc` 里的资源 ID 并写成真正的引用。

图标是 `tools/make_icons.py`（Pillow）生成的自适应图标图层，输出到 `res/drawable-nodpi/`。

## CI / Release

`.github/workflows/build.yml`：push / PR 构建并上传 artifact；推送 `v*` tag 时创建 Release。
签名密钥来自仓库 Secrets `KEYSTORE_BASE64` 与 `KEYSTORE_PASSWORD`（别名 `key`）。
