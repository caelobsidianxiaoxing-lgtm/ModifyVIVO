# GitHub Actions 编译部署指南

## 📋 准备工作

### 1. GitHub 账户检查

```bash
gh auth status
```

**如果显示已认证**，继续下一步。  
**如果显示未认证**，执行：
```bash
gh auth login
# 按提示选择：
# - GitHub.com
# - HTTPS
# - Paste an authentication token
# 使用您的 Personal Access Token (需要 repo, workflow 权限)
```

---

## 🚀 步骤 A：创建 GitHub 仓库

### 方式 1：创建新仓库（推荐）

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO

# 创建新的 GitHub 仓库
gh repo create ModifyVIVO \
  --source=. \
  --remote=origin \
  --push \
  --public

# 或者选择 --private 保持私密
```

### 方式 2：使用现有仓库

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO

# 添加远程仓库（替换为你的用户名和仓库名）
git remote add origin https://github.com/YOUR_USERNAME/ModifyVIVO.git

# 更改分支名为 main（如果需要）
git branch -M main

# 推送代码
git push -u origin main
```

---

## 🔐 步骤 B：配置 GitHub Secrets

这些 Secrets 被 GitHub Actions 工作流用来签名 APK。

### 1. 编码 Keystore 文件

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO

# 将 keystore 文件编码为 Base64
base64 modifyvivo.keystore > keystore-base64.txt

# 显示编码后的内容（用于复制）
cat keystore-base64.txt | head -c 100
echo "..."
```

### 2. 在 GitHub 中配置 Secrets

**访问路径**：
```
GitHub 仓库页面 → Settings → Secrets and variables → Actions → New repository secret
```

**需要添加的 Secrets**：

#### Secret 1: KEYSTORE_BASE64
```
Name: KEYSTORE_BASE64
Value: （粘贴上一步输出的 Base64 编码内容）
```

#### Secret 2: KEYSTORE_PASSWORD
```
Name: KEYSTORE_PASSWORD
Value: modifyvivo2024!
```

#### Secret 3: KEY_ALIAS
```
Name: KEY_ALIAS
Value: modifyvivo
```

#### Secret 4: KEY_PASSWORD
```
Name: KEY_PASSWORD
Value: modifyvivo2024!
```

**验证**：
在 Settings → Secrets 中应该看到 4 个 Secrets 已配置。

---

## ⚡ 步骤 C：触发编译工作流

### 方式 1：通过 git push（自动触发）

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO

# 修改一个文件（触发 push）
echo "# ModifyVIVO Build $(date)" >> README.md

# 提交并推送
git add README.md
git commit -m "Trigger GitHub Actions build"
git push origin main
```

### 方式 2：通过 GitHub CLI 手动触发

```bash
# 显示可用的工作流
gh workflow list

# 运行工作流（使用工作流文件名或 ID）
gh workflow run build.yml -r main

# 查看运行状态
gh run list
```

### 方式 3：在网页中手动触发

```
GitHub 仓库 → Actions → Build ModifyVIVO APK → Run workflow
```

---

## 📊 步骤 D：监控编译进度

### 方式 1：GitHub CLI 查看

```bash
# 查看最新的工作流运行
gh run list --workflow=build.yml

# 查看详细信息
gh run view <RUN_ID>

# 实时查看日志
gh run watch <RUN_ID>

# 查看完整日志
gh run view <RUN_ID> --log
```

### 方式 2：网页查看

```
GitHub 仓库 → Actions → Build ModifyVIVO APK → 点击最新的运行
```

**等待状态变化**：
```
🟡 Queued (排队)
  ↓
🔵 In Progress (进行中)
  ↓
✅ Completed Successfully (成功)
   或
❌ Failed (失败)
```

---

## 📥 步骤 E：下载编译结果

### 方式 1：GitHub CLI 下载

```bash
# 查看 artifacts
gh run view <RUN_ID> --json artifacts

# 下载 artifacts
gh run download <RUN_ID> -n ModifyVIVO-release
```

### 方式 2：网页下载

```
GitHub 仓库 → Actions → 最新的运行 → Artifacts → 点击 ModifyVIVO-release 下载
```

### 方式 3：从 Release 下载（如果成功）

```
GitHub 仓库 → Releases → 最新版本 → 下载 app-release.apk
```

---

## 🔍 工作流文件位置

```
.github/workflows/build.yml
```

**工作流说明**：
- 触发条件：push 到 main 或 master 分支
- 编译环境：Ubuntu Latest
- 编译工具：Java 21, Android SDK
- 输出：app-release.apk（签名版）
- 自动创建 Release（成功时）

---

## ⚠️ 常见问题

### Q1：编译失败，日志显示 Keystore 错误

**原因**：KEYSTORE_BASE64 未正确设置  
**解决**：
```bash
# 重新编码 keystore
base64 modifyvivo.keystore | wc -c

# 更新 GitHub Secret
# 确保没有换行符
```

### Q2：编译超时

**原因**：首次编译下载依赖较慢  
**解决**：
- GitHub Actions 有 6 小时超时限制
- 通常 20-40 分钟完成
- 后续编译会更快（缓存）

### Q3：APK 未签名

**原因**：Secrets 配置不完整  
**解决**：
```bash
# 检查 4 个 Secrets 都已配置
gh secret list
```

### Q4：看不到 build.yml

**原因**：工作流文件未被正确推送  
**解决**：
```bash
# 检查文件是否存在
git ls-files | grep workflows

# 重新推送
git add .github/
git commit -m "Add workflow"
git push origin main
```

---

## ✅ 完整流程总结

```
1. 创建/连接 GitHub 仓库
   ↓
2. 配置 4 个 GitHub Secrets
   ↓
3. 推送代码或手动触发工作流
   ↓
4. 监控编译进度（约 20-40 分钟）
   ↓
5. 下载 APK 或从 Release 获取
   ↓
6. 安装到设备进行测试
   adb install -r app-release.apk
```

---

## 🎯 预期结果

**编译成功**（✅ Completed）：
- ✅ 生成 `app-release.apk`（已签名）
- ✅ 创建 GitHub Release
- ✅ APK 可直接安装

**编译失败**（❌ Failed）：
- 查看详细日志
- 参考上述"常见问题"
- 检查 Secrets 配置

---

## 🚀 快速命令参考

```bash
# 1. 创建 GitHub 仓库
gh repo create ModifyVIVO --source=. --push --public

# 2. 编码 keystore
base64 modifyvivo.keystore

# 3. 配置 Secrets（需在网页中手动操作）
# GitHub → Settings → Secrets → 添加 4 个 Secret

# 4. 查看工作流
gh workflow list

# 5. 手动触发编译
gh workflow run build.yml -r main

# 6. 查看编译状态
gh run list

# 7. 下载结果
gh run download <RUN_ID> -n ModifyVIVO-release
```

---

## 📞 获取帮助

如遇到问题，提供以下信息：

```bash
# 检查 git 状态
git status
git remote -v

# 检查工作流
gh workflow list

# 检查 Secrets（不显示值）
gh secret list

# 查看工作流运行
gh run list --workflow=build.yml

# 查看错误日志
gh run view <RUN_ID> --log
```

---

**现在你可以开始了！** 🚀

下一步：
1. ☑️ 创建 GitHub 仓库
2. ☑️ 配置 Secrets  
3. ☑️ 推送代码或手动触发
4. ☑️ 等待 20-40 分钟
5. ☑️ 下载 APK

需要帮助？按照上述指南逐步操作！
