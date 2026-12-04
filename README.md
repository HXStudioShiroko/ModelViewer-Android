# 3D 模型查看器 Android 版

Android 迁移版，Java + OpenGL ES 3.0 + Assimp（NDK 原生，自带源码编译）。

## 功能

- 权限：Android 11+ 申请「所有文件访问」（MANAGE_EXTERNAL_STORAGE），低版本 READ_EXTERNAL_STORAGE
- 内部存储浏览：从 `/storage/emulated/0` 逐级进入，自选模型
- 模型格式：**FBX / OBJ / STL / GLB**（Assimp 原生，`aiProcess_PreTransformVertices` 烘焙节点与蒙皮）
- 自定义贴图：点「选择贴图」，浏览内部存储里的 PNG/JPG/WebP/BMP，按模型 UV 贴上；「清除贴图」恢复灰模
- 部件选择：点「选择部件」，列出 Assimp 解析出的所有 MESH 名称（如 body / halo / hair_06 / face…），可只看某一块或「全部」
- 三角面选择：点「点选三角面」后轻点模型，CPU 射线拾取最近三角面，状态栏显示三角面编号，红色高亮该面
- 按钮操作：打开模型、复位、放大、缩小、X±、Y±、Z±、俯视、平视；单指拖拽环视
- 地面网格（y=0，红 X / 蓝 Z）

## 构建

```bat
set JAVA_HOME=C:\Program Files\Amazon Corretto\jdk11.0.32_10
set ANDROID_HOME=E:\AB\sdk29
"C:\Users\DELL\.gradle\wrapper\dists\gradle-6.1.1-all\53vb7p6f73opc0ilag8t1jefe\gradle-6.1.1\bin\gradle.bat" -p E:\AB\3DseyAndroid assembleDebug
```

- Gradle 6.1.1 + AGP 4.0.0，compileSdk 29 / buildTools 29.0.2，minSdk 21 / targetSdk 29
- Assimp 由 NDK r21b + CMake 源码编译（x86_64 / arm64-v8a），产物在 `app/src/main/jniLibs`
- 重新编译原生库：
  - `E:\android-ndk-r21b\ndk-build.cmd -C app/src/main/jni_assimp APP_ABI=x86_64 ASSIMP_LIB_DIR=E:/AB/tools/assimp-build-x86_64/bin`
  - arm64 把 ABI 与目录换成 `arm64-v8a` / `assimp-build-arm64`

APK：`E:\AB\3DseyAndroid\ModelViewerAndroid.apk`（约 5.9 MB，含两个 ABI）
