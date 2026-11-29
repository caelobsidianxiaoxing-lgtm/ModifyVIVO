# GitHub Actions 编译 - 快速开始

## ⚡ 3 步快速部署

### 1️⃣ 在网页创建 GitHub 仓库

访问：**https://github.com/new**

```
Repository name: ModifyVIVO
Description: Modified KernelSU with Root+LSP dual detection
Visibility: Public  (或 Private)
```

点击 **Create repository**

---

### 2️⃣ 获得仓库 URL 并推送代码

```bash
# 显示仓库信息
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO
git remote -v

# 添加远程仓库（替换 YOUR_USERNAME）
git remote add origin https://github.com/YOUR_USERNAME/ModifyVIVO.git

# 推送代码到 GitHub
git branch -M main
git push -u origin main
```

**验证**：打开 https://github.com/YOUR_USERNAME/ModifyVIVO 应该看到代码已上传

---

### 3️⃣ 配置 Secrets（4 个）

#### 一键跳转：
https://github.com/YOUR_USERNAME/ModifyVIVO/settings/secrets/actions/new

#### 手动操作：
仓库 → Settings → Secrets and variables → Actions → New repository secret

#### 添加这 4 个 Secrets：

**Secret 1: KEYSTORE_BASE64**

获取编码：
```bash
base64 /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO/modifyvivo.keystore
```

复制所有输出，粘贴到此 Secret

---

**Secret 2: KEYSTORE_PASSWORD**
```
modifyvivo2024!
```

**Secret 3: KEY_ALIAS**
```
modifyvivo
```

**Secret 4: KEY_PASSWORD**
```
modifyvivo2024!
```

---

### ✅ 完成！现在可以编译了

#### 方式 A：自动触发（修改任何文件）

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO
echo "# Build $(date)" >> README.md
git add README.md
git commit -m "Trigger build"
git push origin main
```

#### 方式 B：手动触发

```bash
gh workflow run build.yml -r main
```

#### 方式 C：网页触发

仓库 → Actions → Build ModifyVIVO APK → Run workflow

---

## 📊 编译进度监控

### 实时查看日志

```bash
gh run list --workflow=build.yml

# 查看最新运行
gh run view --top 1

# 实时监控
gh run watch
```

### 网页查看

https://github.com/YOUR_USERNAME/ModifyVIVO/actions

---

## 📥 获取编译结果

编译完成后（约 20-40 分钟）：

### 方式 1：Download from Artifacts

```bash
gh run download -n ModifyVIVO-release
ls -lh ModifyVIVO-release/
```

### 方式 2：Download from Release

https://github.com/YOUR_USERNAME/ModifyVIVO/releases

点击最新的 Release，下载 `app-release.apk`

### 方式 3：网页下载

Actions → 最新运行 → Artifacts → ModifyVIVO-release

---

## 🎯 预期输出

编译成功后应该看到：

```
✅ Completed
```

**输出文件**：
- `app-release.apk` （已签名，可直接安装）
- `app-release-unsigned.apk` （备用）

---

## 📱 安装到设备

```bash
# 下载后
gh run download -n ModifyVIVO-release

# 安装
adb install -r ModifyVIVO-release/app-release.apk

# 或如果已在 PC
adb install -r ~/Downloads/app-release.apk
```

---

## ⚠️ 常见问题快速修复

| 问题 | 解决 |
|------|------|
| 创建仓库失败 | 在网页 https://github.com/new 创建 |
| Secrets 未读取 | 检查 4 个 Secret 是否都已添加 |
| 编译失败 | 查看 Actions 日志，搜索关键词 ERROR |
| APK 未签名 | 确认 KEYSTORE_BASE64 已正确粘贴 |
| 看不到工作流 | 检查 `.github/workflows/build.yml` 是否推送成功 |

---

## 🔄 编译流程图

```
1. 推送代码或手动触发
   ↓
2. GitHub Actions 启动
   ↓
3. 配置环境（Java, Android SDK）
   ↓
4. 编译源码
   ↓
5. 签名 APK
   ↓
6. 创建 Release（如果成功）
   ↓
7. 下载 APK 或从 Release 获取
```

**总耗时**: 20-40 分钟

---

## 📋 检查清单

- [ ] 在 https://github.com/new 创建仓库 "ModifyVIVO"
- [ ] 推送本地代码: `git push -u origin main`
- [ ] 添加 4 个 Secrets（Settings → Secrets）
- [ ] 触发编译（push 或手动触发）
- [ ] 监控 Actions 进度
- [ ] 下载 APK
- [ ] 安装到设备: `adb install -r app-release.apk`

---

## 🚀 现在就开始

**快速命令**（复制粘贴）：

```bash
# 1. 推送代码（假设已有远程仓库）
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO
git remote add origin https://github.com/YOUR_USERNAME/ModifyVIVO.git 2>/dev/null || true
git branch -M main
git push -u origin main

# 2. 获取 Keystore Base64（粘贴到 GitHub Secrets）
echo "复制以下内容到 KEYSTORE_BASE64 Secret:"
base64 modifyvivo.keystore

# 3. 在网页添加 4 个 Secrets
# https://github.com/YOUR_USERNAME/ModifyVIVO/settings/secrets/actions/new

# 4. 手动触发编译
gh workflow run build.yml -r main

# 5. 查看进度
gh run watch
```

---

**需要帮助？查看完整指南：GITHUB_ACTIONS_GUIDE.md**

**所有步骤完成后，您将获得可用的 ModifyVIVO APK！** 🎉
