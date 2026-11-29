# ModifyVIVO APK 编译指南 - 替代方案

## 编译环境分析

**当前遇到的问题**：
```
C++ build system [cmake] failed
cmake: 1: Syntax error: ")" unexpected
```

**原因**：
- KernelSU 包含复杂的 C++ 本地代码编译
- CMake 构建系统配置包含特殊字符
- 在当前移动开发环境中存在兼容性问题

---

## 方案 A：使用 PC/Linux 环境编译（推荐）

### 1. 准备工作

在台式电脑或服务器上执行：

```bash
# 克隆或复制改造后的项目
cp -r /storage/emulated/0/ModifyVIVO ~/ModifyVIVO
cd ~/ModifyVIVO/ksu-source/manager

# 确保有 Java 和 Android SDK
java -version        # 需要 Java 17+
echo $ANDROID_HOME  # 需要指向 Android SDK 目录
```

### 2. 完整编译步骤

```bash
# 清理之前的构建
./gradlew clean

# 编译 Release APK（包含签名）
./gradlew assembleRelease

# 或仅编译 Debug 版本（快速测试）
./gradlew assembleDebug
```

### 3. 获取编译成果

```bash
# Release APK 位置
app/build/outputs/apk/release/app-release.apk

# 或复制到 Android 设备
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## 方案 B：使用 GitHub Actions 自动编译

### 1. 创建工作流文件

在项目根目录创建 `.github/workflows/build.yml`：

```yaml
name: Build ModifyVIVO APK

on:
  push:
    branches:
      - main
  pull_request:
    branches:
      - main

jobs:
  build:
    runs-on: ubuntu-latest

    steps:
      - name: Checkout code
        uses: actions/checkout@v3

      - name: Set up JDK 21
        uses: actions/setup-java@v3
        with:
          java-version: '21'
          distribution: 'temurin'

      - name: Setup Android SDK
        uses: android-actions/setup-android@v2

      - name: Build Release APK
        working-directory: ksu-source/manager
        run: |
          chmod +x ./gradlew
          ./gradlew assembleRelease

      - name: Upload APK to artifacts
        uses: actions/upload-artifact@v3
        with:
          name: ModifyVIVO-release
          path: ksu-source/manager/app/build/outputs/apk/release/app-release.apk

      - name: Create Release
        if: github.event_name == 'push' && github.ref == 'refs/heads/main'
        uses: actions/create-release@v1
        env:
          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
        with:
          tag_name: v${{ github.run_number }}
          release_name: ModifyVIVO Release ${{ github.run_number }}
          files: ksu-source/manager/app/build/outputs/apk/release/app-release.apk
```

### 2. 推送到 GitHub

```bash
cd ~/ModifyVIVO
git add .
git commit -m "Add GitHub Actions build workflow"
git push origin main
```

然后访问 GitHub Actions 标签页查看编译进度。

---

## 方案 C：Docker 编译环境

### 1. 创建 Dockerfile

```dockerfile
FROM ubuntu:22.04

# 安装依赖
RUN apt-get update && apt-get install -y \
    openjdk-21-jdk-headless \
    android-sdk \
    android-sdk-build-tools \
    android-sdk-platform-tools \
    git \
    wget

# 设置 Android SDK
ENV ANDROID_HOME=/opt/android-sdk
ENV PATH=$PATH:$ANDROID_HOME/tools:$ANDROID_HOME/platform-tools

# 接受许可证
RUN mkdir -p $ANDROID_HOME/licenses && \
    echo -e "\n24333f8a63b6825ea9c5514f83c2829b004d1fee" > $ANDROID_HOME/licenses/android-sdk-license && \
    echo -e "\n84831b9409646a918e30573bab4c9c91346d8abd" > $ANDROID_HOME/licenses/android-sdk-preview-license

WORKDIR /build

CMD ["bash"]
```

### 2. 使用 Docker 编译

```bash
# 构建 Docker 镜像
docker build -t modifyvivo-builder .

# 运行编译
docker run -v ~/ModifyVIVO:/build modifyvivo-builder \
  bash -c "cd ksu-source/manager && ./gradlew assembleRelease"
```

---

## 方案 D：预编译二进制部署

### 1. 获取预编译的 APK

如果您无法在本地编译，可以：

**选项 A**：使用官方 KernelSU 的 APK 作为基础，然后通过工具重签名改造

**选项 B**：等待他人在合适的环境中编译并发布

### 2. APK 重签名步骤

```bash
# 使用提供的 keystore 重签名
jarsigner -verbose -sigalg SHA1withRSA -digestalg SHA1 \
  -keystore modifyvivo.keystore \
  -keypass modifyvivo2024! \
  -storepass modifyvivo2024! \
  app-release.apk modifyvivo

# 验证签名
jarsigner -verify -verbose app-release.apk
```

---

## 推荐的编译流程总结

```
最简单 ───────────────────────────────────────────► 最灵活
  │                                                      │
  ▼                                                      ▼
PC/Linux           GitHub Actions          Docker          本地移动设备
  │                     │                    │                   │
  ├─ 安装 Java         ├─ 自动化             ├─ 容器隔离      ├─ 受限环境
  ├─ 安装 SDK          ├─ 云端编译           ├─ 可重现        ├─ 编译困难
  └─ 本地编译          └─ CI/CD 集成         └─ 易于分享      └─ 不推荐
  
推荐指数: ⭐⭐⭐⭐⭐  ⭐⭐⭐⭐  ⭐⭐⭐  ⭐
```

---

## 常见问题排查

### Q1：没有 Android SDK

**解决**：
```bash
# 下载 Android SDK
wget https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip

# 解压并设置
unzip commandlinetools-linux-*.zip
export ANDROID_HOME=$PWD/android-sdk
export PATH=$PATH:$ANDROID_HOME/tools/bin

# 安装必要组件
sdkmanager "platforms;android-37" "build-tools;37.0.0" "ndk;29.0.14206865"
```

### Q2：NDK 版本不兼容

**解决**：
编辑 `build.gradle.kts`，查找 `androidCompileNdkVersion`，改为可用版本：
```gradle
// 原
ndkVersion = "r25c"

// 改为
ndkVersion = "r29"  // 或其他已安装的版本
```

### Q3：内存不足

**解决**：
```bash
export GRADLE_OPTS="-Xmx4g -XX:MaxPermSize=1024m"
./gradlew assembleRelease
```

### Q4：Gradle Daemon 超时

**解决**：
```bash
./gradlew --stop
./gradlew assembleRelease
```

---

## 最快获得 APK 的方式

### 步骤 1：准备源码
```bash
# 源码已在 /storage/emulated/0/ModifyVIVO/ 中
# 复制到 PC 或 Linux 服务器
```

### 步骤 2：编译
```bash
cd ksu-source/manager
./gradlew assembleRelease
```

### 步骤 3：获得 APK
```bash
app/build/outputs/apk/release/app-release.apk
```

**预计时间**：
- 首次编译：15-30 分钟
- 后续编译：5-10 分钟

---

## 技术支持

如编译仍出现问题，请提供：

```
1. 操作系统版本
2. Java 版本 (java -version)
3. 完整错误信息
4. gradle wrapper 版本 (./gradlew --version)
5. 是否有 C++ 编译经验
```

---

## 总结

| 方式 | 优点 | 缺点 | 推荐度 |
|------|------|------|-------|
| PC/Linux | 最稳定，易排查 | 需要另外的电脑 | ⭐⭐⭐⭐⭐ |
| GitHub Actions | 云端自动化 | 需要 GitHub 账户 | ⭐⭐⭐⭐ |
| Docker | 环境隔离，易重现 | 需要 Docker | ⭐⭐⭐ |
| 移动设备 | 本地完成 | 兼容性问题多 | ⭐ |

**强烈建议**：使用 PC 或 Linux 环境编译，这是最稳定和通用的方法。

---

**下一步**：
1. 在合适的环境中执行编译
2. 获得 `app-release.apk` 文件
3. 通过 `adb install -r app-release.apk` 安装到设备
4. 验证功能正常运行

有任何问题，查阅 BUILD.md 中的详细指南。
