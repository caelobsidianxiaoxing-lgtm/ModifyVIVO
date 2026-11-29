FROM ubuntu:24.04

# 安装基础工具
RUN apt-get update && apt-get install -y \
    openjdk-21-jdk-headless \
    wget \
    unzip \
    git \
    curl \
    libncurses5 \
    && rm -rf /var/lib/apt/lists/*

# 设置环境
ENV JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
ENV ANDROID_SDK_ROOT=/opt/android-sdk
ENV PATH=$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$ANDROID_SDK_ROOT/platform-tools:$PATH

# 创建 SDK 目录和许可证
RUN mkdir -p $ANDROID_SDK_ROOT/licenses

# 下载 cmdline-tools
RUN cd /opt && \
    wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip && \
    unzip -q commandlinetools-linux-11076708_latest.zip && \
    mkdir -p $ANDROID_SDK_ROOT/cmdline-tools/latest && \
    mv cmdline-tools/* $ANDROID_SDK_ROOT/cmdline-tools/latest/ && \
    rmdir cmdline-tools && \
    rm commandlinetools-linux-11076708_latest.zip

# 接受许可证
RUN echo "24333f8a63b6825ea9c5514f83c2829b004d1fee" > $ANDROID_SDK_ROOT/licenses/android-sdk-license && \
    echo "84831b9409646a918e30573bab4c9c91346d8abd" > $ANDROID_SDK_ROOT/licenses/android-sdk-preview-license && \
    echo "d975f751176a0ee86545fc23f7953daf1d92ac42" > $ANDROID_SDK_ROOT/licenses/android-sdk-license-c81a61d9

# 安装 SDK 组件（使用 yes 自动同意）
RUN yes | sdkmanager --sdk_root=$ANDROID_SDK_ROOT \
    "platforms;android-36" \
    "build-tools;36.0.0" \
    "platform-tools" \
    "ndk;29.0.14206865" \
    2>&1 | grep -v "^$" || true

WORKDIR /workspace

ENTRYPOINT ["/bin/bash"]
