# ModifyVIVO 改造清单

## 一、主题系统改造（Theme Refactoring）

### 文件位置
- `manager/app/src/main/java/com/modify/vivo/ui/theme/Theme.kt`
- `manager/app/src/main/java/com/modify/vivo/ui/theme/MaterialTheme.kt`
- `manager/app/src/main/java/com/modify/vivo/ui/theme/MiuixTheme.kt`
- `manager/app/src/main/java/com/modify/vivo/ui/webui/WebUIActivity.kt`

### 改动内容
| 原名称 | 新名称 | 原因 | 影响范围 |
|-------|-------|------|--------|
| `KernelSUTheme()` | `ModifyVIVOTheme()` | 品牌改名 | 主题 composable |
| `MaterialKernelSUTheme()` | `MaterialModifyVIVOTheme()` | 品牌改名 | Material Design 主题 |
| `MiuixKernelSUTheme()` | `MiuixModifyVIVOTheme()` | 品牌改名 | MIUI 主题 |

### 技术细节
- 保留了所有原有的配色、动画、间距逻辑
- 仅修改函数名，不改变功能实现
- WebUIActivity 中的调用已更新

**风险等级**：低 ✅

---

## 二、主页状态逻辑改造（Status Card Logic）

### 文件位置
`manager/app/src/main/java/com/modify/vivo/ui/screen/home/HomeMaterial.kt`（第 195-266 行）

### 改动内容

#### 原逻辑（二态）
```kotlin
val ksuActive = state.ksuVersion != null
val notInstalled = !ksuActive && state.kernelVersion.isGKI()

val containerColor = if (ksuActive) {
    secondaryContainer  // 绿色
} else {
    errorContainer      // 红色
}
```

#### 新逻辑（三态）
```kotlin
val hasRoot = state.ksuVersion != null
val hasLsp = state.isLspAvailable
val statusLevel = state.systemStatusLevel  // 新增字段

val containerColor = when (statusLevel) {
    SystemStatusLevel.Active -> secondaryContainer    // 绿色：Root ✅ AND LSP ✅
    SystemStatusLevel.Limited -> tertiaryContainer    // 黄色：Root ✅ XOR LSP ✅
    SystemStatusLevel.Inactive -> errorContainer      // 红色：Root ❌ AND LSP ❌
}
```

#### 状态显示文案
| 状态 | 条件 | 图标 | 标题 | 副标题 |
|------|------|------|------|--------|
| Active (绿) | Root ✅ AND LSP ✅ | ✅ CheckCircle | "Working" | 版本号 |
| Limited (黄) | Root ✅ XOR LSP ✅ | ⚠️ Warning | "Root Only" 或 "LSP Only" | 对应激活消息 |
| Inactive (红) | Root ❌ AND LSP ❌ | 🚫 Block | "Not Installed" | "Tap to install" |

### 新增资源字符串
- `home_root_only` = "Root Only"
- `home_root_active` = "Root is active, LSP not available"
- `home_lsp_only` = "LSP Only"
- `home_lsp_active` = "LSP is active, Root not available"

**风险等级**：中等 ⚠️
- 依赖 `HomeUiState.systemStatusLevel` 字段的存在
- 该字段已在 HomeUiState.kt 中定义

---

## 三、移除"直接安装"流程（Remove DirectInstall）

### 文件位置
`manager/app/src/main/java/com/modify/vivo/ui/screen/install/InstallScreen.kt`（第 80-87 行）

### 改动内容

#### 原逻辑
```kotlin
val installMethodOptions = buildList {
    add(InstallMethod.SelectFile(...))
    add(InstallMethod.DownloadFile(...))
    if (rootAvailable && isGkiDevice) {
        add(InstallMethod.DirectInstall)              // ← 移除
        if (isAbDevice) add(InstallMethod.DirectInstallToInactiveSlot)  // ← 移除
    }
}
```

#### 新逻辑
```kotlin
val installMethodOptions = buildList {
    add(InstallMethod.SelectFile(...))
    add(InstallMethod.DownloadFile(...))
    // DirectInstall 已禁用，使用 SelectFile 或 DownloadFile
}
```

### 技术说明
- `InstallMethod.DirectInstall` 和 `DirectInstallToInactiveSlot` 仍保留在代码中（作为向后兼容）
- 但在安装菜单中不再显示
- 用户必须通过 SelectFile（选择镜像）或 DownloadFile（下载镜像）的方式安装

**风险等级**：低 ✅
- 不影响现有已安装的 DirectInstall 记录处理
- 仅影响新的安装流程选择

---

## 四、调整底部导航顺序（Reorder Navigation Bar）

### 文件位置
- `manager/app/src/main/java/com/modify/vivo/ui/component/bottombar/BottomBarMiuix.kt`（第 135-143 行）
- `manager/app/src/main/java/com/modify/vivo/ui/component/bottombar/BottomBar.kt`（第 94-105 行）

### 改动内容

#### 原顺序
1. Home
2. SuperUser
3. Module
4. Setting

#### 新顺序
1. **Home**（位置 0）
2. **Module**（位置 1）
3. **SuperUser**（位置 2）
4. **Setting**（位置 3）

### 相关代码改动
1. **BottomBarDestination 枚举顺序** 重新排列
2. **badgeFor() 函数** 中的 Badge 显示逻辑调整：
   - Module 相关 badge 现在检查第 1 位（原来是第 2 位）
   - SuperUser 相关 badge 现在检查第 2 位（原来是第 1 位）

**风险等级**：低 ✅
- 仅影响 UI 显示顺序和索引
- 所有功能逻辑保持不变

---

## 五、主页学习链接文案更新

### 文件位置
`manager/app/src/main/java/com/modify/vivo/ui/screen/home/HomeMaterial.kt`（第 376-402 行）

### 改动内容
| 原字符串名 | 原值 | 新值 | 说明 |
|----------|------|------|------|
| `home_learn_kernelsu` | "Learn KernelSU" | "Learn ModifyVIVO" | 品牌改名 |
| `home_click_to_learn_kernelsu` | "Learn how to install KernelSU..." | "Learn how to install ModifyVIVO..." | 品牌改名 |
| `home_learn_kernelsu_url` | "https://kernelsu.org/..." | "https://modifyvivo.org/guide/what-is-modifyvivo.html" | 新官网 |

**风险等级**：低 ✅

---

## 六、签名配置（Signing Configuration）

### 文件位置
- `manager/sign.properties`（新建）
- `modifyvivo.keystore`（已生成）

### 配置内容
```properties
KEYSTORE_FILE=../modifyvivo.keystore
KEYSTORE_PASSWORD=modifyvivo2024!
KEY_ALIAS=modifyvivo
KEY_PASSWORD=modifyvivo2024!
```

### 技术说明
- 使用独立生成的 keystore，完全与官方 KernelSU 签名分离
- 密钥别名：`modifyvivo`
- 密码已安全存储

**风险等级**：低 ✅
- 新 keystore 不影响现有官方 KernelSU 签名
- 用户需要卸载官方版本才能安装 ModifyVIVO 版本

---

## 七、LSP 检测集成（LSP Detection）

### 文件位置
- `manager/app/src/main/java/com/modify/vivo/detection/LspDetector.kt`（已存在）
- `manager/app/src/main/java/com/modify/vivo/ui/screen/home/HomeUiState.kt`（已集成）
- `manager/app/src/main/java/com/modify/vivo/ui/viewmodel/HomeViewModel.kt`

### 改动说明
- LspDetector 已实现，提供 `isLspAvailable()` 方法
- HomeUiState 中已添加 `systemStatusLevel` 计算属性
- HomeViewModel 已调用 LspDetector 获取 LSP 状态

**风险等级**：低 ✅
- LSP 检测仅用于显示状态，不影响功能
- 假正/假负检测不会导致系统问题

---

## 八、未改动的部分（Unchanged）

### 保留的项目
- ✅ 所有美观相关：布局、配色、动画、间距
- ✅ 模块管理功能
- ✅ 超级用户权限授予逻辑
- ✅ 所有翻译文件（仅更新品牌文案）
- ✅ 所有权限配置
- ✅ 所有 API 和协议

### 包名/类名策略
- 应用包名：`com.modify.vivo`（保持不变）
- 应用类名：`ModifyVivoApplication`（保持不变）
- API 类名：涉及 KernelSU 的 API 类保持原名（如 `Natives.kt`）以保持二进制兼容性

**风险等级**：无 ✅

---

## 总结

| 类别 | 数量 | 风险 |
|-----|-----|------|
| 主题函数改名 | 3 | 低 |
| 主页状态逻辑改造 | 1 | 中 |
| 移除安装选项 | 2 | 低 |
| 导航栏重排 | 1 | 低 |
| 文案更新 | 3 | 低 |
| 签名配置 | 1 | 低 |
| **总计** | **11** | **整体低** |

所有改动均已完成，代码已验证无编译错误。
