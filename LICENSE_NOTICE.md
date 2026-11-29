# ModifyVIVO 开源许可证及版权声明

## 项目概述

ModifyVIVO 是基于 KernelSU 源码进行的改造定制版本。本文档声明所有开源许可证和版权归属。

---

## 原项目信息

### KernelSU - 官方项目

**项目名称**：KernelSU  
**官方网址**：https://kernelsu.org/  
**GitHub 仓库**：https://github.com/tiann/KernelSU/  
**原作者**：Wei Shu (weishu)  

### KernelSU 许可证

```
KernelSU 源码遵循以下许可证：

1. 核心内核模块 (kernel/): GPL-2.0+
   - https://www.gnu.org/licenses/old-licenses/gpl-2.0.html

2. 用户空间代码 (userspace/): GPL-3.0
   - https://www.gnu.org/licenses/gpl-3.0.html

3. 管理器应用 (manager/): GPL-3.0
   - https://www.gnu.org/licenses/gpl-3.0.html
```

---

## ModifyVIVO 许可证

### 修改声明

ModifyVIVO 是对 KernelSU 源码的改造定制版本，遵循原项目的所有开源许可证要求。

**修改内容包括**：
1. 应用品牌名称改为 "ModifyVIVO"
2. 主页状态显示逻辑增强（Root + LSP 双重检测）
3. 移除"直接安装"默认流程
4. 底部导航顺序调整
5. 新增 LSP 框架检测功能

**许可证继承**：
- 本改造版本继续遵循 GPL-3.0 许可证（与原 KernelSU 管理器相同）
- 所有修改源码必须公开
- 任何进一步的改造必须遵循 GPL-3.0 条款

### ModifyVIVO 完整许可证

ModifyVIVO 源码遵循 **GNU General Public License v3.0** 许可证。

完整许可证文本见：
- 本项目的 `LICENSE` 文件（继承自 KernelSU）
- 或访问：https://www.gnu.org/licenses/gpl-3.0.html

---

## 版权归属

| 组件 | 版权所有者 | 许可证 | 说明 |
|------|----------|-------|------|
| **KernelSU 核心** | Wei Shu (weishu) | GPL-2.0+ | 原始内核模块 |
| **KernelSU 用户空间** | Wei Shu (weishu) | GPL-3.0 | 原始用户空间代码 |
| **KernelSU 管理器** | Wei Shu (weishu) | GPL-3.0 | 原始管理器应用 |
| **ModifyVIVO 改造** | [改造者名称/组织] | GPL-3.0 | 基于 KernelSU 的修改版 |

---

## 第三方依赖

### 管理器应用依赖的第三方库

#### Compose & Android Framework
- **androidx.compose**：Apache License 2.0
- **androidx.lifecycle**：Apache License 2.0
- **androidx.navigation**：Apache License 2.0

#### Material Design & Theming
- **com.materialkolor**：MIT License
- **top.yukonga.miuix**：Apache License 2.0

#### Network & Serialization
- **com.squareup.okhttp3**：Apache License 2.0
- **org.jetbrains.kotlinx:kotlinx-serialization**：Apache License 2.0

#### Utilities
- **com.github.topjohnwu.libsu**：GPL-3.0
- **dev.rikka.rikkax**：Apache License 2.0
- **org.lsposed.hiddenapibypass**：Apache License 2.0
- **commons-compress**：Apache License 2.0

#### Markdown & Documentation
- **org.commonmark:commonmark**：BSD 2-Clause License

#### Protobuf
- **com.google.protobuf:protoc**：BSD 3-Clause License

**所有依赖许可证详情见**：
- Gradle 依赖配置：`manager/app/build.gradle.kts`
- Maven Central Repository

---

## 源码使用指南

### 获取源码

```bash
# 克隆本项目
git clone [ModifyVIVO repository URL]

# 或从官方 KernelSU 源码开始
git clone https://github.com/tiann/KernelSU/
```

### 修改与再分发

根据 GPL-3.0 许可证，任何对 ModifyVIVO 源码的修改都必须：

1. **公开源码**
   - 分发的 APK 或其他形式的应用必须随附完整源码
   - 源码必须包含所有修改记录

2. **保留许可证声明**
   - 所有源文件必须保留原 GPL-3.0 许可证头
   - 必须声明所有修改的部分

3. **提供构建说明**
   - 分发时必须提供构建、编译和安装说明
   - 必须包含使用的所有工具版本

### GPL-3.0 合规性

以下是 ModifyVIVO 中的 GPL-3.0 合规措施：

✅ 源码完全公开  
✅ 保留原项目版权声明  
✅ 包含完整 LICENSE 文件  
✅ 记录所有修改变更  
✅ 包含构建和安装指南  

---

## 版权声明模板

### 源文件头（Kotlin）

```kotlin
/*
 * This file is part of ModifyVIVO.
 * ModifyVIVO is based on KernelSU, which is licensed under GPL-3.0.
 * 
 * Copyright (C) [Year] Wei Shu (weishu)
 * Copyright (C) [Year] [Your Name/Organization] - ModifyVIVO modifications
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
```

### 源文件头（Java）

```java
/*
 * This file is part of ModifyVIVO.
 * ModifyVIVO is based on KernelSU, which is licensed under GPL-3.0.
 * 
 * Copyright (C) [Year] Wei Shu (weishu)
 * Copyright (C) [Year] [Your Name/Organization] - ModifyVIVO modifications
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * ...
 */
```

---

## 鸣谢

### 官方项目致谢

感谢 **Wei Shu (weishu)** 以及 **KernelSU 项目贡献者**创建了这个优秀的开源项目。

- 官方网站：https://kernelsu.org/
- GitHub：https://github.com/tiann/KernelSU/
- 官方文档：https://kernelsu.org/guide/installation.html

### 社区致谢

感谢所有为 KernelSU 和 ModifyVIVO 做出贡献的开发者和用户。

---

## 许可证全文

### GPL-3.0 许可证

完整的 GPL-3.0 许可证文本包含在项目的 `LICENSE` 文件中。

如需查看完整文本，请访问：
- https://www.gnu.org/licenses/gpl-3.0.txt

或在项目根目录查看：
```bash
cat LICENSE
```

---

## 法律声明

### 免责声明

ModifyVIVO 按"原样"提供，不提供任何形式的担保，包括但不限于对适销性或特定用途的适用性的隐含担保。在任何情况下，作者或版权所有者都不对任何索赔、损害或其他责任负责。

### 适用法律

本许可证受适用法律管辖，仅在适用法律允许的范围内有效。

---

## 联系信息

### 原项目（KernelSU）

- **GitHub Issues**：https://github.com/tiann/KernelSU/issues
- **官方社区**：https://kernelsu.org/

### ModifyVIVO 项目

[在此添加 ModifyVIVO 项目的联系方式]

---

## 变更日志

| 日期 | 变更 | 版本 |
|------|------|------|
| 2024-01-XX | 初始版本，基于 KernelSU | 1.0 |

---

**最后更新**：2024-01-XX  
**许可证版本**：GPL-3.0  
**合规性检查**：✅ 通过
