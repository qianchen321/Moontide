<h1 align="center">
  <img src="docs/readme/moontide-icon.svg" alt="月汐图标" width="52" height="52" align="middle"> MoonTide · 月汐
</h1>
<p align="center">
  <sub>退潮时走过沙洲，涨潮时划船回来。</sub>
</p>
<hr>
<p align="center">
  月汐是一款 Fabric 模组，让 Minecraft 主世界的海水每天两涨两退。月相决定潮差，地形决定潮水能漫到哪里。你可以在潮水里游泳、划船。
</p>
<p align="center">
  <b>客户端和服务端均需安装</b> · <b>游戏内支持简体中文和英语</b>
</p>
<p align="center">
  [<a href="#first-run">安装月汐 · 0.1.1</a>] ·
  [<a href="https://github.com/qianchen321/Moontide/archive/refs/heads/main.zip">下载源码 ZIP</a>] ·
  [<a href="https://github.com/qianchen321/Moontide/issues/new">反馈问题</a>]
  <br><br>
  [<a href="README.md">English</a>] [<ins>简体中文</ins>]
</p>
<p align="center">
  <a href="gradle.properties"><img src="https://img.shields.io/badge/Minecraft-1.21-529341?style=flat" alt="Minecraft Java 版 1.21"></a>
  <a href="https://fabricmc.net/use/installer/"><img src="https://img.shields.io/badge/Loader-Fabric-4378b5?style=flat" alt="Fabric Loader"></a>
  <a href="src/main/resources/fabric.mod.json"><img src="https://img.shields.io/badge/Java-21%2B-e47635?style=flat" alt="Java 21 及以上"></a>
</p>
<br><br>

**快速导航**　[月相与潮线](#tides) · [安装与初次观潮](#first-run) · [海边没涨潮](#waters) · [命令](#commands) · [沿岸建造与卸载](#building) · [构建与测试](#build-and-test) · [更新日志](CHANGELOG.md)

<br>

<a id="tides"></a>

## 涨潮时，海水能淹到岸上多远？

自动模式下，**满月和新月时潮水涨得最高，上弦月和下弦月时涨得最低**。

在与海面齐平、只有一面靠海的平坦沙滩上，从退潮后的水边往岸上数：

| 月相 | 海水最远能淹到 | 最高水位 |
| --- | ---: | ---: |
| 满月、新月（大潮） | 第 15 格 | 16 档 |
| 上弦月、下弦月（小潮） | 第 7 格 | 8 档 |
| 其他月相 | 第 11 格 | 12 档 |

**「档」表示水位高低，「格」表示海水淹到岸上多远。** 海水每往岸上流 1 格，就浅 1 档。比如大潮涨到 16 档时，第 15 格还有一层浅水，第 16 格就是干的。

每天第 **0、12,000 刻**为低潮，第 **6,000、18,000 刻**达到当天的高潮。月相在低潮时切换。重新进入世界会接着原来的周期走，睡觉或用 `/time` 跳过时间后，目标潮位立即重算，眼前的水面会逐档跟上。

<a id="first-run"></a>

## 安装与初次观潮

**在已有世界中安装或升级前，请先备份存档。** 潮水能冲掉沿岸的作物、甘蔗、火把和红石粉。物品按原版规则掉落，退潮不会把它们放回原处。

1. 为 **Minecraft Java 版 1.21** 配置 Java 21 和 [Fabric Loader](https://fabricmc.net/use/installer/) 0.15.11 或更高版本。下载适用于 1.21 的 [Fabric API](https://modrinth.com/mod/fabric-api/versions?g=1.21)，最低版本为 `0.100.3+1.21`。
2. [从源码构建月汐](#build-and-test)，把 `moontide-0.1.1.jar` 和 Fabric API 的 JAR 放进实例的 `mods` 目录。联机时，服务器和每位玩家都要安装。源码 ZIP 和 `-sources.jar` 都不能直接加载。
3. 进入主世界，找一片开阔的海滩。新世界默认自动涨落，无须输入命令。

**潮汐表：** 1 颗海洋之心 + 1 本普通书，无序合成，右键翻阅。

**潮池：** 潮水到达坑口后，原版水会顺着地形流进去。封闭的浅坑退潮后能留下水源。挖开池底，水会往下流；拆掉侧墙，水会往外流。用桶取水后，附近的水也会按原版规则补回来。

**断崖：** 遇到向下连续 4 格的落差，潮水不会从空中漫到对岸。水沿崖壁按原版规则落下，在实地落点可留下一格原版水源。在平地上，水从落点向四周最多流 7 格。

**想马上比较两条潮线？** 在允许使用命令的测试世界里，先输入 `/moontide level 8`，等水面稳定后记住潮线。再输入 `/moontide high`，看看水能否漫过刚才数到的第 8 格。最后用 `/moontide auto` 恢复自然涨落。

<a id="waters"></a>

## 在海边却没看到涨潮？

| 先看哪里 | 怎么判断 |
| --- | --- |
| **目标潮位** | 潮汐表显示 `0/16` 时正处于低潮或正在退潮。目标已经升高时，水面仍需时间逐档跟上。 |
| **水面高度和遮挡** | 潮源必须是主世界原海平面高度的露天静水。海洋、河流和湖泊都可以，生物群系不限。高山湖、地下水、屋顶下的水和含水方块不算。 |
| **连通面积** | 新世界默认只让连通面积**超过 100,000 格**的水面涨潮。每列只计一次，只算东、西、南、北相连的水面。斜角相接的池塘分开计算。 |
| **已加载区块** | 开启面积限制时，管理员可用 `/moontide stats` 查看「上次调查最大连通水面」。即使全是海，也至少需要 391 个完整区块。刚到海边时可稍等片刻，视距较小时可能始终达不到门槛。 |

面积调查只统计已加载并参与调度的区块，不会为了凑够面积而加载或生成地形。**手动设为高潮也不会绕过面积限制。** 关闭限制后，海平面高度的孤立小池塘和农田灌溉水源也可能涨潮。

<a id="commands"></a>

## 命令

所有 `/moontide` 命令均需**权限等级 2**。

| 命令 | 作用 |
| --- | --- |
| `/moontide` 或 `/moontide status` | 查看模式和目标潮位。 |
| `/moontide forecast` | 查看潮汐预报。 |
| `/moontide auto` | 恢复按当前时间和月相涨落。 |
| `/moontide high` | 逐步涨至第 16 档并保持，即使当天是小潮。 |
| `/moontide low` | 排空潮水和模组留下的积水，包括崖底落点的水源。原有水源和玩家新放的水源不动。要像自然退潮一样保留积水，请用 `/moontide level 0`。 |
| `/moontide level <0-16>` | 固定目标潮位。例如 `/moontide level 8` 会保持在第 8 档，不受月相限制。 |
| `/moontide largeOnly true` | 仅让超过 100,000 格的连通水面涨潮。 |
| `/moontide largeOnly false` | 取消面积限制，保留海平面高度和露天静水要求。 |
| `/moontide stats` | 查看本轮潮位、尚待同步的区块和调度耗时。开启面积限制时，还会显示上次调查的最大连通水面。 |

潮汐模式和面积开关分别随世界保存。要恢复新世界的默认设置，依次运行 `/moontide auto` 和 `/moontide largeOnly true`。

<a id="building"></a>

## 沿岸建造与卸载

- **保护农田。** 抬高耕地，或用连续的实体堤坝封住进水路径。潮水碰到甘蔗底节时会冲掉它，上面的甘蔗随原版方块更新脱落。
- **配置数据包。** 用 `#moontide:protected` 保护方块。其他模组的方块默认不参与冲刷，带有标准作物或花卉标签的除外。`#moontide:washable` 可让额外的方块参与判定。保护标签优先，带方块实体的方块、可含水方块和不可破坏方块仍受保护。
- **卸载前先退潮。** 潮水会随区块保存。保持模组启用，运行 `/moontide low`，重访受影响的岸段。等当地潮水退尽后保存世界，再移除模组。只看到目标变成 `0/16` 还不够。

只有涨退的潮面使用独立流体 `moontide:tidal_water`，带有 `#minecraft:water` 标签。坑里的水、沟渠流水和瀑布都用原版水。第三方渲染器和船只模组的兼容性尚未验证。

<details>
<summary><b>服务器如何同步潮水？</b></summary>

每轮更新时，所有可见区块向同一档潮位靠拢。玩家移动时，系统沿前进方向每隔 8 格检查路线及两侧，按移动速度向前查看 64～192 格。航线上的已加载区块会优先更新，船边的水面不会单独加速上涨。若中途转为退潮，无须等整轮涨完。退潮时，相邻水位较高的格子先回落。

区块首次发给玩家前，系统会尽量把水面调到本轮潮位。额度不足时照常发送，之后逐步跟进。所有玩家共用每刻的写入额度。

| 写入阶段 | 基础额度 | 有余量时的上限 |
| --- | ---: | ---: |
| 已可见区块 | 192 | 4,096 |
| 首次发送前预置 | 768 | 2,048 |

服务器平均每刻耗时低于 40 毫秒且仍有时间余量时，系统可增加额度。可见区额外写入还要求本刻预置写入少于 256 次。约 2 毫秒的软阈值用于决定是否追加工作。`/moontide stats` 的微秒数只计世界刻末调度，发包前预置、光照、网络和客户端渲染另计。

系统还会在每名玩家周围 32 × 32 个区块内从中心向外补查，每人每次两行，每刻最多四人。补查窗口不限制视距或调查总面积。区块卸载后释放水面和路径缓存。潮水方块只存水深，路径距离不写入存档。为便于清理，模组另存入水口和潮水形成的水源位置。

</details>

<a id="build-and-test"></a>

## 构建与测试

解压[源码 ZIP](https://github.com/qianchen321/Moontide/archive/refs/heads/main.zip)，在包含 `gradlew` 的项目根目录中，用 **JDK 21** 和仓库自带的 Gradle Wrapper 构建。

```sh
./gradlew build
```

安装包位于 `build/libs/moontide-0.1.1.jar`。Windows 下将 `./gradlew` 换成 `.\gradlew.bat`。

| 命令 | 用途 |
| --- | --- |
| `./gradlew runClient` | 启动开发客户端，观察潮线和行船效果。 |
| `./gradlew runTideTest` | 在独立的服务端测试世界运行 [GameTest](src/gametest/java/dev/moontide)，覆盖月相、面积门槛、跨区块涨退潮、作物冲刷和原版船只。 |

设置环境变量 `MOONTIDE_LARGE_TEST=true` 后再运行 `runTideTest`，可将[单档更新测试](src/gametest/java/dev/moontide/LoadTest.java)从 64 × 64 格扩大到 320 × 320 格。这项测试临时保持 400 个区块加载，并关闭面积限制。它只检查水面更新，不测客户端帧率。测试代码不随模组分发。

[反馈问题](https://github.com/qianchen321/Moontide/issues/new)时，请附上游戏与模组版本、单人或联机环境、复现步骤。有权限时请附上 `/moontide status` 和 `/moontide stats` 的输出。

## 许可声明

**保留所有权利（All Rights Reserved）。** 月汐的源码公开可查，但未采用开源许可证。详见 [LICENSE](LICENSE)。
