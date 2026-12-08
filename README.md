# HK3GTL 1.3.25

面向 Minecraft 1.20.1、Forge 和 GregTech Leisure 增强版 3.9 系列的工业与剧情扩展。

本版更新见 [1.3.25 更新日志](CHANGELOG-1.3.25.md)，历次变更见 [1.0.0 至 1.3.24 更新日志](CHANGELOG-1.0.0-1.3.24.md)。安装包和已公开版本见 [GitHub Releases](https://github.com/Herrscher-of-Voids/HK3-GTL/releases)。

## 从源码构建

此版本的源码包含生产 Java 代码、Gradle 配置及发布用游戏资源。结构蓝图以受校验的压缩源码提供，构建时自动恢复；发布资源在构建中生成和压缩。

安装 JDK 21、JDK 17 和 Python 3.9 或更高版本，按 [libs/README.md](libs/README.md) 准备本地模组依赖。随后执行：

```powershell
python -m pip install numpy nbtlib Pillow
.\gradlew.bat -Phk3XzGeometry=true remapJar
```

正式 JAR 生成在 `build/libs/`。
