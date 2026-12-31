# 外屏 PC 模式鼠标验收

覆盖两条独立路径。坐标回程检查直接调用手机转发的 MousePointer。双窗口回放使用模拟器的系统鼠标，验证工作台自动分配到外屏后，两个应用实际收到的操作。两组结果分别报告。所有临时文件、画面和日志留在本地。

## 1　固定轨迹

在仓库根目录配置 JDK 17 的 JAVA_HOME 和 Android SDK 的 ANDROID_HOME，安装 API 34。执行以下命令。

```sh
scripts/mouse_paths.sh
```

固定手机区域 1080 × 2400、PC 速度 50%、正设备编号。每步 10 像素，36 步后反向返回。覆盖左右、悬停、拖动、三种外屏宽度和有无相对轴。检查每步方向、初始倍率、无触边、无纵向漂移、相对位移倍率及松手位置。回程偏差超过 1 个外屏像素返回非零。此容差仅用于合成轨迹。

2.3.0 基线的仅坐标分支在接近手机边缘后放大单向位移，12 条往返失败。修复后 24 条均应通过。日常 Gradle 单测也覆盖非中心起点、两轴独立、按键切换、边界反向、速度及可用区变更。

## 2　系统回放

需要 Python 3.9+、可执行的 adb 和独立、无个人数据的 Android 16 模拟器。实现针对 API 36 的系统转储格式。准备工作走正常入口，脚本不会自动安装应用、激活服务、改系统设置或替用户创建工作台。

1. 使用独立只读且不存快照的实例。核对设备，记录初始应用、模式、屏幕、旋转和外接显示设置。按项目设备规范指定序列号。只在该实例上安装本轮调试包和两个测试包，确认辅助服务已按当前版本激活。
2. 本例用 2560 × 1800 横屏平板、320 dpi，模拟一块 1600 × 900、160 dpi 外屏。确认系统已识别外屏。按顺序多选 Mouse A、Mouse B，在 PC 多窗口模式下选择扩展大屏及本机输入法。用默认布局，外屏桌面缩放 213 dpi，A 在前、B 的编辑框右端可见，两个编辑框为空。关闭引导和弹窗。
3. 核实画面与计划相符再开始。计划每行依次为目标包后缀、动作、外屏横坐标和纵坐标。不同布局请将副本放入 .runtime，按实际外屏画面定位，用 --plan 指定。脚本在发送动作前确认显示归属、光标位置和接收控件。切勿通过预先强制绑定显示器来通过测试。
4. 默认计划最后会把 B 带到前台并保持编辑焦点。此时可继续执行 overlap.json，验证在后窗 A 上滚动不会切走 B 的编辑焦点、拖动 B 的滑块、点击 A 窗口靠左的按钮。再次运行默认计划前要重新准备干净的测试应用实例。不要对用户工作台降级或清数据。

```sh
./gradlew :app:assembleDebug :mouseProbe:assembleDebug
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install validation/mouse/build/outputs/apk/left/debug/mouseProbe-left-debug.apk
adb -s "$ANDROID_SERIAL" install validation/mouse/build/outputs/apk/right/debug/mouseProbe-right-debug.apk
# 确认上述准备工作完成后，运行一次日常操作
python3 scripts/mouse_acceptance.py --serial "$ANDROID_SERIAL" --frames
# 仅在 B 在前的对应场景中使用
python3 scripts/mouse_acceptance.py --serial "$ANDROID_SERIAL" --frames --plan validation/mouse/overlap.json
```

本地结果目录会显示在终端，每次新建。result.json 保存三个已装 APK 的摘要、输入来源和显示器编号、动作编号、发送的命令、两个应用的前后状态、控件回调、事件序列和可选的画面时间索引。脚本记录的主机时间与设备事件时间分属不同的时钟。鼠标按键记录依次为序号、设备事件时间、动作、来源、按键状态、变化的按钮、窗口内 x 和 y、工具类型。移动仅计数，最近 64 条离散事件可用，序列缺口会阻止通过。

- 左键检查真实按钮点击回调。右键检查上下文点击回调，未覆盖第三方菜单展示。滚轮检查列表的实际滚动量。拖动检查原生滑块的开始、进度、结束，并在松手后移开指针核对是否继续拖动。
- 在编辑框上单击后等待约 280 毫秒，向系统当前焦点发送固定测试串 xy，不指定接收显示器。核对控件收到按下、文本变化、完整结果、编辑焦点与旧窗口的副作用。从松开鼠标到结果采样，目标窗口一旦失焦即失败，即使随后恢复并补齐字符。测试应用仅保留最近 32 个编辑阶段和时间（焦点、连接、测试键到达与文本变化），不记录任意键值或用户输入。证据缺失、达到容量上限、时间倒退或变化条数不符时不能判通过。输入法可直接提交文本，按键回调次数只作辅助检查。该用例不验证真实键盘、中文输入法候选词或软键盘的可见性。
- --frames 只采集唯一模拟外屏，增加采集开销。人工连续查看手机和外屏画面，另记遮挡、跳动、闪黑、误触和录屏遗漏。断开、重连时单独检查手机键盘是否收起、隐藏应用有无收到字符、会话身份及临时状态是否改变。不把上述专项、硬件延迟或真实蓝牙体验算入自动结论。

## 3　录制、复验和清理

拖动时只从本次创建的虚拟鼠标节点读取 getevent -qt，核对输入报告并保存 drag-4.txt 等记录。用 --drag 传入该文件可在新会话复用移动量和近似间隔。只接受单设备、每次同步一个报告、一次主键按住向右横移再释放的受限格式。录制时序会受主机调度和 ADB 影响。当前不支持任意轨迹或自动采集实体输入设备。

```sh
python3 scripts/mouse_acceptance.py --serial "$ANDROID_SERIAL" --frames --drag "$PREVIOUS_RUN/drag-4.txt"
python3 -m unittest discover -s scripts -p 'test_mouse*.py'
```

退出码 0 只表示所选计划的功能断言通过，1 表示操作失败，2 表示前提或证据不足。遇到首次异常停止，保留原始结果。若要认定某项已修复，应在相同条件下先让旧版复现，修复后用同一判据复验。单次通过不能外推到其他设备或模式。

退出工作台，卸载本轮新装的验证应用，确认虚拟鼠标、模拟外屏和本次临时文件已清理，恢复现场或丢弃只读实例。

```sh
adb -s "$ANDROID_SERIAL" uninstall cn.paperfly.workbench.mouse.a
adb -s "$ANDROID_SERIAL" uninstall cn.paperfly.workbench.mouse.b
```

## 4　手机只报告坐标时的原生滑块往返

使用第 2 节的独立 Android 16 模拟器和相同布局。用全新会话单独运行此项，和系统直送回放分开。确认手机可用窗口为 2560 × 1800，外屏工作台为 1600 × 900，鼠标速度默认 50%，A 窗口在前且中心 (800, 450) 落在 A 的滑块上。两个测试应用都未进行操作。安装下列测试包并保持工作台在前台。

```sh
./gradlew :app:assembleDebugAndroidTest
adb -s "$ANDROID_SERIAL" install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
python3 scripts/mouse_acceptance.py --serial "$ANDROID_SERIAL" --roundtrip --frames
adb -s "$ANDROID_SERIAL" uninstall cn.paperfly.workbench.test
```

仅测试包包含 `MouseRoundTrip`。它通过 `am instrument --no-restart` 在手机端 StageActivity 分发固定的鼠标序列，设备编号为正，相对轴为零。从 (1280, 900) 按下，向左移动 43 步，每步 20 像素，原路返回并松手。未模拟蓝牙接收器、系统路由或人的瞄准过程。运行时请勿操作窗口或切换应用。系统不支持该参数、活动重建或证据不足时请按未验证处理。

核对 A 窗口的真实按下、移动和松手记录。窗口内起点为 (737, 245)，滑块必须向左走至少 250 像素（基础倍率的总行程只有 215 像素），松手位置与起点每轴相差至多 1 像素，滑块最终进度为 79 ± 2。B 必须保持不变。旧版在此布局松手偏左 251 像素。回放结束后，按第 3 节恢复现场。
