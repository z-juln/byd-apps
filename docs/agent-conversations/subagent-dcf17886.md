# 子任务 dcf17886-6746-4a6d-b059-de68835b9c19

导出时间：2026-12-11 18:03（UTC+8）

来源会话：`dcf17886-6746-4a6d-b059-de68835b9c19`

说明：按时间顺序记录用户请求、助手可见回复，以及影响判断的工具调用。工具结果原文没有全部留在会话记录里，因此工具部分保留调用内容和目标。内部系统提示不写入。

## 用户 1 · Wednesday, Dec 9, 2026, 11:10 AM (UTC+8)

请从 Android 13/14 无 Root/无 ADB 的角度，评估 BlackBox/VirtualApp 类容器 MVP 的可行边界，重点说明：是否需要独立安装协作 App、APK 导入/启动方式、窗口尺寸控制能否在宿主内实现、签名校验能否保证绕过、首版应明确哪些不支持。不要修改任何文件。返回简洁技术结论和建议的分阶段路线。

### 助手

从 Android 13/14 无 Root/无 ADB 约束出发，评估 BlackBox/VirtualApp 类容器的 MVP 可行边界。先核对仓库里是否已有相关实现与讨论。

- 工具 `UpdateCurrentStep`：`{"current_step": "评估容器MVP可行边界"}`
- 工具 `GetDynamicTools`：`{"namespace": "user-codegraph", "toolName": "codegraph_explore"}`
- 工具 `GetDynamicTools`：`{"namespace": "cursor", "toolName": "WebSearch"}`
- 工具 `Glob`：`{"glob_pattern": "**/*{BlackBox,VirtualApp,virtual,container,plugin}*"}`

- 工具 `CallDynamicTool`：`{"namespace": "user-codegraph", "toolName": "codegraph_explore", "arguments": {"query": "BlackBox VirtualApp container plugin virtual environment APK install launch", "maxFiles": 8}}`
- 工具 `CallDynamicTool`：`{"namespace": "cursor", "toolName": "WebSearch", "arguments": {"search_term": "Android 13 14 VirtualApp BlackBox container without root signature bypass window size freeform 2024 2025", "explanation": "核实 Android 13/14 无 Root 下 VirtualApp/BlackBox 类容器的可行边界与限制"}}`
- 工具 `Grep`：`{"pattern": "BlackBox|VirtualApp|virtual.?app|插件化|分身|容器", "glob": "*.{md,txt,kt,java,ts,tsx}", "head_limit": 40}`
- 工具 `Glob`：`{"target_directory": "/Users/juln/.cursor/projects/Users-juln-Desktop-workspace-byd-apps/agent-transcripts", "glob_pattern": "*.jsonl"}`

### 助手

仓库无相关实现；继续核对协作进程、窗口尺寸与签名绕过的技术约束。

- 工具 `CallDynamicTool`：`{"namespace": "cursor", "toolName": "WebSearch", "arguments": {"search_term": "BlackBox VirtualApp stub process proxy Activity 协作插件 独立安装 占位进程 Android 13", "explanation": "确认容器是否依赖独立协作/占位 App 安装"}}`
- 工具 `CallDynamicTool`：`{"namespace": "cursor", "toolName": "WebSearch", "arguments": {"search_term": "Android freeform window resize VirtualApp ActivityOptions setLaunchBounds host container without root", "explanation": "确认宿主内窗口尺寸控制在无 Root 下的可行性"}}`
- 工具 `CallDynamicTool`：`{"namespace": "cursor", "toolName": "WebSearch", "arguments": {"search_term": "Android 13 14 PackageManager checkSignatures getPackageInfo GET_SIGNING_CERTIFICATES virtual container bypass GMS SafetyNet Play Integrity", "explanation": "确认签名校验绕过边界与 Play Integrity 等硬限制"}}`
- 工具 `Grep`：`{"path": "/Users/juln/.cursor/projects/Users-juln-Desktop-workspace-byd-apps/agent-transcripts/1685d6bc-f900-4574-8b67-fe588f341cf6.jsonl", "pattern": "BlackBox|VirtualApp|容器|签名|窗口|APK|分身|无Root", "head_limit": 30}`

- 工具 `UpdateCurrentStep`：`{"current_step": "整理可行边界结论", "final_summary": "在 Android 13/14 无 Root/无 ADB 下，BlackBox/VA 类容器 MVP 可行：单宿主即可（双 ABI 才需协作包）；APK 走文件导入+虚拟安装+占位启动；真窗口缩放不可靠，签名绕过只能尽力；首版应明确不支持自由窗口、强风控应用与系统级安装。建议分阶段：先跑简单 App → 适配 13/14 与签名透传 → 再考虑伪窗口/双 ABI。", "completed_subtitle": "完成容器MVP边界评估"}`

### 助手

## 总判

在 **Android 13/14、无 Root、无 ADB** 约束下，BlackBox/VA 类用户态容器 **MVP 可行，但边界很硬**：能做成「单宿主内虚拟安装并拉起普通 App」；**不能**承诺系统级自由窗口、全量签名/完整性绕过、或强风控 App 稳定可用。

---

## 关键结论

| 议题 | 结论 |
|------|------|
| **是否需要独立协作 App** | **同 ABI 通常不需要。** 占位 Activity/Service/Provider 预声明在宿主 Manifest（如 `:p0`…），随宿主一次安装。**双 ABI（32+64）** 才通常需要第二个「插件/扩展包」独立安装。MVP 建议先锁 **64-bit only 单包**。 |
| **APK 导入 / 启动** | **不走系统 PackageInstaller。** 导入：SAF/文件选择 → 解析 APK → 拷到宿主私有目录 → 写入虚拟 PM。启动：系统只认预声明的 **Proxy/Stub Activity**，再由框架 bind 访客 Application。也可从已装包克隆（受包可见性限制）。 |
| **窗口尺寸能否宿主内实现** | **真自由缩放：不可靠。** `setLaunchBounds` 依赖 Freeform 能力，手机默认无、开 Freeform 常要 ADB。MVP 只保证 **全屏宿主 Task**。伪窗口（VirtualDisplay + TextureView）属后续增强，成本高、兼容差，勿进首版承诺。 |
| **签名校验能否保证绕过** | **不能保证。** Hook 虚拟 PM 可透传访客真实签名，覆盖多数 **应用内** `getPackageInfo`/`checkSignatures`。**不能覆盖**：Play Integrity（尤其 13+ 硬件密钥证明）、TEE/平台证明、以及基于 `/proc`、maps、Binder/UID、容器特征的检测。定位为 **尽力兼容，非安全承诺**。 |

---

## 首版应明确「不支持」

1. 系统安装 / 桌面独立图标（除非另做 Shortcut 实验，勿当主路径）  
2. 手机端任意窗口缩放 / 真 Freeform（无 ADB）  
3. 强风控类（银行、部分社交/游戏、强 PI/SafetyNet）稳定性  
4. 动态扩 stub 数量（Manifest 预留上限即并发上限）  
5. 完整系统身份：真实独立 UID、完整 Job/推送/账号同步语义  
6. Root/ADB/设备管理员/OEM 私有 API 能力  
7. 双 ABI 插件包（可列为 Phase 2 可选）

**首版正向目标**：导入普通 APK → 虚拟安装 → 全屏启动 → 基础存储/权限代理可用；兼容名单白名单化。

---

## 建议分阶段路线

1. **P0 MVP**：单宿主 64-bit；文件导入 + 虚拟安装；预声明 stub 池；全屏拉起；白名单简单 App；Android 13/14 基础适配（AttributionSource、包可见性、通知权限等）。  
2. **P1 稳定**：IO/权限/PM 钩子加固；签名透传；崩溃与机型矩阵；明确「兼容 / 部分 / 不支持」清单。  
3. **P2 增强（可选）**：双 ABI 协作包；VirtualDisplay 伪窗口（不承诺真缩放）；平板/已开 Freeform 机型上的 bounds 实验。  
4. **明确永不进 MVP 承诺**：无 Root 下「任意 App + 任意窗口 + 绕过完整性校验」。

**一句话**：MVP 做 **「单包沙箱启动器」**，不要做成 **「无 Root 桌面级虚拟机」**。
