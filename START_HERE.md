# ⚡ GitHub Actions 编译 - 一步步操作指南

## 📋 准备工作清单

```
✅ 仓库已初始化
✅ 工作流文件已生成 (.github/workflows/build.yml)
✅ Keystore 已编码 (KEYSTORE_BASE64.txt)
✅ 文档已准备完毕

现在开始部署...
```

---

## 🚀 操作步骤（按顺序执行）

### 第一步：创建 GitHub 仓库

**打开网页**：https://github.com/new

**填写信息**：
```
Repository name:          ModifyVIVO
Description:              Modified KernelSU with Root+LSP dual detection
Visibility:               Public  (或 Private)
Initialize with:          ❌ 不勾选（我们已有代码）
```

**点击**：Create repository

**复制仓库 URL**（在 Code 按钮下方），格式如：
```
https://github.com/YOUR_USERNAME/ModifyVIVO.git
```

---

### 第二步：推送代码到 GitHub

**执行以下命令**：

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO

# 添加远程仓库（替换下面的 URL）
git remote add origin https://github.com/YOUR_USERNAME/ModifyVIVO.git

# 确保分支名为 main
git branch -M main

# 推送代码
git push -u origin main
```

**验证**：
- 打开 https://github.com/YOUR_USERNAME/ModifyVIVO
- 应该看到所有文件已上传（包括 `.github/workflows/build.yml`）

---

### 第三步：配置 4 个 GitHub Secrets

**打开 Secrets 配置页面**：

```
https://github.com/YOUR_USERNAME/ModifyVIVO/settings/secrets/actions/new
```

或者手动导航：
```
仓库 → Settings → Secrets and variables → Actions → New repository secret
```

#### 添加 Secret 1️⃣: KEYSTORE_BASE64

```
Name: KEYSTORE_BASE64

Value: 复制以下全部内容
```

```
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
```

点击 **Add secret**

---

#### 添加 Secret 2️⃣: KEYSTORE_PASSWORD

```
Name: KEYSTORE_PASSWORD
Value: modifyvivo2024!
```

点击 **Add secret**

---

#### 添加 Secret 3️⃣: KEY_ALIAS

```
Name: KEY_ALIAS
Value: modifyvivo
```

点击 **Add secret**

---

#### 添加 Secret 4️⃣: KEY_PASSWORD

```
Name: KEY_PASSWORD
Value: modifyvivo2024!
```

点击 **Add secret**

---

### 第四步：验证 Secrets 已配置

**打开**：https://github.com/YOUR_USERNAME/ModifyVIVO/settings/secrets/actions

**应该看到 4 个 Secrets**：
- ✅ KEYSTORE_BASE64
- ✅ KEYSTORE_PASSWORD
- ✅ KEY_ALIAS
- ✅ KEY_PASSWORD

---

### 第五步：触发编译

**有 3 种方式，选其中一种**：

#### 方式 A：自动触发（修改任何文件后 push）

```bash
cd /data/user/0/com.androidharness.app/files/github-projects/ModifyVIVO
echo "# Build started" >> README.md
git add README.md
git commit -m "Trigger build"
git push origin main
```

#### 方式 B：手动触发（使用 GitHub CLI）

```bash
gh workflow run build.yml -r main
```

#### 方式 C：网页手动触发

打开：https://github.com/YOUR_USERNAME/ModifyVIVO/actions

选择 **Build ModifyVIVO APK** → **Run workflow** → **Run workflow**

---

### 第六步：监控编译进度

**打开 Actions 页面**：

https://github.com/YOUR_USERNAME/ModifyVIVO/actions

**看实时进度**：
```
🟡 Queued           (排队中)
   ↓
🔵 In Progress      (正在编译，约 20-40 分钟)
   ↓
✅ Completed        (成功！)
   或
❌ Failed           (失败，查看日志)
```

**查看详细日志**：
```bash
gh run watch
```

或点击工作流运行查看每个步骤的输出。

---

### 第七步：下载 APK

**编译成功后**（✅ Completed），有 2 种下载方式：

#### 方式 A：从 Release 下载（最简单）

打开：https://github.com/YOUR_USERNAME/ModifyVIVO/releases

点击最新的 Release，下载 `app-release.apk`

---

#### 方式 B：从 Artifacts 下载

```bash
gh run download -n ModifyVIVO-release

ls -lh ModifyVIVO-release/
```

输出：
```
app-release.apk          (已签名，可直接安装) ✅
app-release-unsigned.apk (备用)
```

---

### 第八步：安装到设备

**下载后**，安装到 Android 设备：

```bash
adb install -r app-release.apk
```

**预期结果**：
```
Success
```

**验证功能**：
- ✅ 打开 ModifyVIVO 应用
- ✅ 检查主页三态显示（绿/黄/红）
- ✅ 检查底部导航顺序
- ✅ 检查应用名称和文案

---

## 📊 编译时间表

```
推送代码       → 立即完成 (2 分钟)
Secrets 配置   → 立即完成 (5 分钟)
GitHub 编译    → 20-40 分钟
下载 APK       → 1-2 分钟
安装到设备     → 2-3 分钟
─────────────────────────
总耗时         ≈ 30-50 分钟
```

---

## 🆘 常见问题快速修复

| 问题 | 解决 |
|------|------|
| 看不到工作流 | 检查 `.github/workflows/build.yml` 是否推送成功 |
| 编译失败 | 查看日志中的 ERROR 关键字，通常是 Secrets 未设置 |
| APK 未签名 | 检查 KEYSTORE_BASE64 是否完整（不能有换行） |
| 下载按钮看不到 | 等待编译完成后刷新页面 |
| 仓库 push 失败 | 检查 git remote URL 是否正确，运行 `git remote -v` |

---

## ✅ 完成检查清单

- [ ] GitHub 仓库已创建
- [ ] 代码已推送到 GitHub
- [ ] 4 个 Secrets 已配置
- [ ] 工作流已触发
- [ ] 编译进度可见（Actions 页面）
- [ ] APK 已下载
- [ ] APK 已安装到设备
- [ ] 功能验证完成

---

## 🎉 恭喜！

所有步骤完成后，您将获得可用的 **ModifyVIVO APK**！

**下一步建议**：
1. 在设备上充分测试所有功能
2. 确认主页三态显示正常
3. 确认底部导航顺序无误
4. 查阅 QUESTIONS.md 中的待确认项

---

**有任何问题？查看详细指南：**
- `GITHUB_ACTIONS_GUIDE.md` - 完整参考
- `GITHUB_QUICK_START.md` - 快速参考
- `COMPILE_GUIDE.md` - 其他编译方案

**开始部署吧！** 🚀
