# ModifyVIVO 构建与签名指南

## 环境要求

### 系统要求
- **操作系统**：Linux、macOS 或 Windows (WSL)
- **Java**：OpenJDK 17 或更高版本
- **NDK**：r25c 或兼容版本（已在 build.gradle.kts 中配置）

### 安装依赖
```bash
# Ubuntu/Debian
sudo apt-get install openjdk-17-jdk-headless

# macOS
brew install openjdk@17

# 验证 Java 版本
java -version
```

---

## 构建步骤

### 1. 准备签名配置

签名配置文件已生成：
```
ModifyVIVO/sign.properties          # 签名密钥配置
ModifyVIVO/modifyvivo.keystore      # 签名 keystore 文件
```

**无需手动创建或修改**，构建系统会自动读取。

### 2. 进入项目目录

```bash
cd ModifyVIVO/ksu-source/manager
```

### 3. 清理之前的构建

```bash
./gradlew clean
```

### 4. 编译 APK

#### 方式 A：使用 Gradle wrapper（推荐）

```bash
# Release 版本（带签名）
./gradlew assembleRelease

# Debug 版本（快速构建，仅用于测试）
./gradlew assembleDebug
```

#### 方式 B：使用 Gradle 命令

```bash
# 需确保 gradle 命令可用
gradle assembleRelease
```

### 5. 输出位置

编译成功后，APK 文件位置：

```
manager/app/build/outputs/apk/release/app-release.apk        # Release 签名版
manager/app/build/outputs/apk/debug/app-debug.apk            # Debug 版本
```

---

## 构建配置说明

### build.gradle.kts 中的签名配置

```kotlin
apksign {
    storeFileProperty = "KEYSTORE_FILE"
    storePasswordProperty = "KEYSTORE_PASSWORD"
    keyAliasProperty = "KEY_ALIAS"
    keyPasswordProperty = "KEY_PASSWORD"
}
```

这个配置自动从 `sign.properties` 读取签名信息。

### 自定义签名（可选）

如果需要使用不同的 keystore，编辑 `sign.properties`：

```properties
KEYSTORE_FILE=/path/to/your/keystore.jks
KEYSTORE_PASSWORD=your-keystore-password
KEY_ALIAS=your-key-alias
KEY_PASSWORD=your-key-password
```

---

## 验证构建结果

### 1. 检查 APK 签名

```bash
# 使用 jarsigner 验证
jarsigner -verify -verbose app-release.apk

# 或使用 apksigner（Android SDK 工具）
apksigner verify --print-certs app-release.apk
```

### 2. 检查应用信息

```bash
# 使用 aapt 查看 APK 信息
aapt dump badging app-release.apk | grep package

# 输出示例：
# package: name='com.modify.vivo' versionCode='10000' versionName='11.0.0_release'
```

### 3. 安装测试

```bash
# 安装到连接的设备或模拟器
adb install -r app-release.apk

# 卸载
adb uninstall com.modify.vivo
```

---

## 构建故障排查

### 问题 1：找不到 JAVA_HOME

**症状**：`JAVA_HOME is not set` 或类似错误

**解决**：
```bash
# 设置 JAVA_HOME
export JAVA_HOME=/path/to/openjdk-17

# 验证
java -version
```

### 问题 2：NDK 版本不匹配

**症状**：`Failed to compile: NDK version mismatch`

**解决**：
编辑 `ksu-source/build.gradle.kts`，查找 `androidCompileNdkVersion` 并更新为系统中可用的 NDK 版本。

### 问题 3：签名错误

**症状**：`signing error` 或 `certificate not valid`

**解决**：
```bash
# 验证 keystore 文件
keytool -list -v -keystore modifyvivo.keystore

# 检查 sign.properties 中的密码是否正确
cat sign.properties
```

### 问题 4：内存不足

**症状**：`OutOfMemoryError: Java heap space`

**解决**：
```bash
# 增加 Gradle 内存
export GRADLE_OPTS="-Xmx4g"
./gradlew assembleRelease
```

---

## 高级选项

### 变体构建

项目支持多个构建变体：

```bash
# 列出所有可用变体
./gradlew tasks | grep assemble

# 构建特定变体
./gradlew assembleReleaseUnicode    # 如果存在
./gradlew assembleDebugUnicode
```

### 增量构建

首次完整构建后，后续改动可增量编译：

```bash
./gradlew assembleRelease
```

Gradle 会自动检测改动的文件并只重新编译必要的模块。

### 并行构建

加快编译速度：

```bash
./gradlew assembleRelease --parallel
```

---

## 签名详细信息

### Keystore 文件说明

| 项 | 值 |
|----|-----|
| 文件名 | `modifyvivo.keystore` |
| 密钥别名 | `modifyvivo` |
| Keystore 密码 | `modifyvivo2024!` |
| 密钥密码 | `modifyvivo2024!` |
| 有效期 | 20 年 |

### 查看密钥详情

```bash
keytool -list -v -keystore modifyvivo.keystore -alias modifyvivo
```

### 导出证书指纹

```bash
# SHA1 指纹（用于配置文件）
keytool -list -v -keystore modifyvivo.keystore -alias modifyvivo | grep SHA1

# SHA256 指纹（Android 11+ 推荐）
keytool -list -v -keystore modifyvivo.keystore -alias modifyvivo | grep SHA256
```

---

## 分发与安装

### 生成分发 APK

Release APK 已自动签名，可直接分发：

```bash
# 复制到分发目录
cp manager/app/build/outputs/apk/release/app-release.apk ModifyVIVO-v1.0-release.apk
```

### 用户安装

```bash
adb install ModifyVIVO-v1.0-release.apk
```

或通过其他方式（如应用商店、GitHub Release）分发。

---

## 持续集成 (CI/CD)

### GitHub Actions 示例

```yaml
name: Build ModifyVIVO

on: [push, pull_request]

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v2
      
      - name: Set up JDK 17
        uses: actions/setup-java@v2
        with:
          java-version: '17'
      
      - name: Build Release APK
        working-directory: ksu-source/manager
        run: ./gradlew assembleRelease
      
      - name: Upload APK
        uses: actions/upload-artifact@v2
        with:
          name: ModifyVIVO-release
          path: ksu-source/manager/app/build/outputs/apk/release/
```

---

## 常用命令速查表

| 任务 | 命令 |
|------|------|
| 完整清理 | `./gradlew clean` |
| 构建 Release | `./gradlew assembleRelease` |
| 构建 Debug | `./gradlew assembleDebug` |
| 运行测试 | `./gradlew test` |
| 生成文档 | `./gradlew dokka` |
| 检查依赖 | `./gradlew dependencies` |
| 升级插件 | `./gradlew wrapper --gradle-version=X.X` |

---

## 相关文件位置

- **项目配置**：`manager/app/build.gradle.kts`
- **签名配置**：`sign.properties`
- **Keystore 文件**：`modifyvivo.keystore`
- **输出 APK**：`manager/app/build/outputs/apk/`
- **构建日志**：`manager/build/`

---

## 更多帮助

- Gradle 官方文档：https://gradle.org/
- Android 构建指南：https://developer.android.com/build
- 署名相关：https://developer.android.com/studio/publish/app-signing

**构建完成后，请在设备上验证应用功能正常运行。**
