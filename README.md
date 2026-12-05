# FluidCloudRedirect (流体云重定向)

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

将 OPPO/一加「流体云」(智慧决策服务 `com.oplus.metis`)识别出的网页链接重定向到你选择的浏览器。

LSPosed 模块,基于 **libxposed 新 API**(`io.github.libxposed:api:102.0.0`,minApi/targetApi=101)。
已在智慧决策服务 17.31.438 与 17.32.453 上验证。

## 工作原理

复制链接后,流体云会把识别出的网页卡片硬编码到 OPPO 浏览器打开。本模块在卡片执行层做改写,多层 hook 互为备份:

| 级别 | 目标 | 作用 |
|---|---|---|
| 主 | `TextIntent.invoke(Context)` | 执行层咽喉,卡片点击打开必经 |
| 逐 bean | `SchemeData/WebData/BaiduCloudData.parseIntent(Context)` | 包名硬编码产生点改写 |
| 出口 | `ActionData.parse(Context)` | 所有卡片 bean 的总出口;覆盖目标应用未安装、走"去安装"面板而不经过执行层的卡片 |
| 监控 | `ZoomOpenHandler.startByZoom`(仅记录) | 未来出现绕过 TextIntent 直开路径时预警 |

仅挂钩 `com.oplus.metis` 的 `:text_intent` 子进程,其余进程零干预。

## 重定向规则(应用内可开关)

1. `heytapbrowser://webpage?url=<真实URL>` 协议卡片 → 提取并打开真实网址(默认开);
2. 文字搜索卡片 `textType == 29`(默认开);
3. 目标被硬编码为 `com.heytap.browser` 的 http(s) 网页卡片(默认开);
4. 夸克分享卡片(`pan.quark.cn` 链接)→ 按"夸克链接打开方式"打开(默认开,需先选择目标应用);
5. 任意浏览器网页卡片(实验性,默认关)。

规则 1–3、5 使用"目标浏览器",规则 4 使用单独选择的夸克应用,两者互不影响。

## 夸克链接打开方式

复制夸克分享链接后,流体云卡片会被指定到夸克网盘。应用内可单独选择用哪个应用打开:

- **不指定**(默认):不干预,跟随系统;
- **夸克**(`com.quark.browser`);
- **夸克网盘**(`com.quark.clouddrive`)。

所选项未安装时不干预。

## 安装与使用

1. 安装 APK(见 [Releases](../../releases)),LSPosed 管理器中启用模块;
2. 作用域确认包含「智慧决策服务」(scope.list 已默认声明;也可在应用内点「一键申请作用域」);
3. 重启手机或 `adb shell am force-stop com.oplus.metis`;
4. 应用内选择目标浏览器;选择通过 LSPosed 远程偏好下发,一般无需重启智慧决策服务,如未生效请强制停止后重试;
5. 需要时在"夸克链接打开方式"里单独选择;
6. 「禁用重定向」= 保持系统默认行为。

要求:Android 10+(minSdk 29)、支持 libxposed 新 API 的 LSPosed。

日志:LSPosed 管理器 → 日志,过滤 `FluidRedirect`;应用内可开「详细日志」,输出每张卡片的识别结果。

## 构建

```bat
gradlew assembleDebug      :: 产物 app\build\outputs\apk\debug\app-debug.apk
gradlew assembleRelease    :: R8 混淆 + release 签名
gradlew testDebugUnitTest  :: 策略层单元测试
```

- 构建后自动执行 `verifyXposedMetadata` 任务,断言 APK 内存在 `META-INF/xposed/` 三件套;
- release 签名读取根目录 `keystore.properties`(不入库)。自建签名:生成自己的 keystore 后按以下格式写 `keystore.properties` 即可,并同步修改 `app/build.gradle.kts` 的引用(工程已内置读取逻辑):

  ```properties
  storeFile=<keystore 文件路径>
  storePassword=<密码>
  keyAlias=<别名>
  keyPassword=<密码>
  ```

## 工程结构

```
app/src/main/java/com/mo/fkLTY
├─ hook/      MainHook(入口)· RedirectHooker(主)· ParseIntentHooker(逐 bean)· ActionDataHooker(出口)
│             MonitorHooker(监控)· ReflectedTextIntent(反射封装)· HookLog
├─ engine/    Policy(规则判定,纯 JVM,含单测)· RedirectEngine(改写执行)
│             BrowserAvailability · QuarkTargets(夸克目标)· RedirectPrefs(远程偏好键)
├─ service/   PrefsBridge(XposedService 封装:作用域查询/一键申请/远程偏好写入)
└─ ui/        Compose M3 主屏(状态卡 · 规则开关 · 浏览器列表 · 夸克链接打开方式 · 诊断 · 关于)
app/src/main/resources/META-INF/xposed/   java_init.list · module.prop · scope.list
```

## 已知注意事项

- 卡片上的图标和文案由智慧决策服务渲染,本模块只改变点击后的打开目标;
- 卡片的目标应用由服务端下发,可能随服务端配置变化;规则未命中时模块不干预,跟随系统;
- hook 进程内远程偏好**只读**(libxposed API 语义),写入只能发生在设置 App 端;
- `META-INF/xposed` 三件套由 `verifyXposedMetadata` 任务把关,改打包方式时请保留该校验;
- 智慧决策服务未来若把「打开动作」下沉到检测层,监控位日志会首先暴露,届时主 hook 迁移即可。

## 开源协议

本项目基于 [GPL-3.0](LICENSE) 协议开源。

Copyright (c) 2026 wangliaoqiongchen

任何对本项目代码的复制、修改与再分发,均须遵循 GPL-3.0:衍生作品必须同样以 GPL-3.0 开源并保留版权声明。
