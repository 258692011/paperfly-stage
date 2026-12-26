# 纸飞工作台 2.0：Agent 开发交接手册

> 2026-12-26 **Android 2.0.3（138）开发包，配置仍为 45**。GitHub 公开更新沿用同一 Latest，后续只维护 2.x，1.x 用户需从发布页单独安装并激活。未发布正式版。未激活时从软件更新返回管理首页不再重复显示进入工作台的提示。激活说明统一使用本机或设备，Android 10 帮助入口提示 USB 或 Shizuku。
>
> 独立审阅通过。Android 16 手机模拟器验证了从 2.0.2 覆盖安装、启动标语、更新页返回和 USB 激活后自动进入。分批检查横竖屏、普通和全屏、侧栏加号与换主。GitHub 在线查新遇到限流，版本递增仅做离线复验。一次模拟器进程异常退出，改用软件渲染后完成回归。开孔区域状态栏曾裁切，旋转后恢复，最终包复测正常。首次进入短暂露白、系统全屏教学及快捷链接切全屏时时钟短暂重影仍可见。真机、无线配对和线上升级未验证。

> 2026-12-26 **Android 标语统一为「安卓多任务的终极形态」**。启动页、管理首页和应用描述共用 `home_tagline`，保留原应用名和启动时序。首页空间不足时收起标语，必要时将连接状态移到名称下方。采纳 Astra 审阅建议，在矮窗口等待 Root 自动激活时给取消按钮留出空间，并修正浅色模式按钮对比度。配置仍为 45。
>
> Android 16 隔离模拟器回看了启动、横竖屏首页、深浅色、换主、侧栏加号、普通与全屏和回首页。320 dp 两倍字号首页标题修正后完整显示。模拟 Root 等待时，182 dp 高窗口下两倍字号的取消按钮由 17 dp 恢复至 57.5 dp，浅色和深色均收到触摸。另观察到同一窄屏大字号下激活页顶部说明截断、系统首次全屏教学遮挡选择器、快捷指令切全屏时短暂时钟重影。未验证实体机、真实 Root 授权与读屏播报。

> 2026-12-26 **撤回微信空节点气泡截图与离线文字识别**。移除识别模型、原生库及专用长按路径，保留可读控件与原生拖放、暂存预览、怀旧服顶栏和接口 58 的窗口保护检查。通用 Debug APK 本次构建约 14.6 MB，配置仍为 45。
>
> Android 16 隔离模拟器录屏核对，长按虚构的空节点气泡未触发工作台接管或识别，普通文字可拖至暂存架，计数变为 1。测试应用将弹出菜单锚定在全屏视图，工作台内高度为零，单独启动也仅露出部分菜单。未用真实微信验证。

> 2026-12-26 **全景屏替换和手机三窗、同步点击、分屏落位与双击交换、字母筛选、微信气泡、怀旧服顶栏投递、默认四宫格**。配置仍为 45。重新激活服务后可用接口 58 和 59。旧服务保留原有滑动路径。微信空节点消息采用内置中文识别组件，增加包体。四宫格先保留历史顺序并补齐至多四张，空格位置仅在本次会话保留。已选择的双窗、三窗布局优先。
>
> Android 16 隔离模拟器分批回看横竖屏、普通与全屏。字母拖动、空格添加、四窗、侧栏加号、主次交换、拖至两窗间、双向同步点击、模拟外屏手机键盘和本窗键盘显示时暂停同步均已核对。首次点输入框仍可能同步。修复双击换位一帧露出壁纸、放大替换后无法恢复排布、边缘插入与预览不符。使用虚构消息验证气泡识别、顶栏接收及暂存，未使用真实微信。稀疏格位末尾插入和固定保护做了单测。
>
> 并发软件渲染下系统界面曾无响应，等待后恢复。旋转、全屏和重排偶见短暂留边或裁剪，冷启动替换时可见壁纸及图标。手机三窗在硬件加速复测中未见持续变形。测试接收页旋转后丢失未保存文字。带有新版胶囊位置字段的实验版 40 配置在合入前后均拒绝读取并保留原件，版本 39 样本正常。真实设备、实体外屏、厂商键盘、受保护页面和旧服务实机兼容待验证。
> 2026-12-26 **主菜单、胶囊、侧栏、平铺与外屏鼠标整合，配置版本仍为 45**。连排分屏将替换和添加放在首排，移除「切回台前」。PC 多窗口从「排列窗口」进入平铺、层叠和重载。自动胶囊切换模式后保持同侧顶部展开，可临时展开已关闭的 Dock。侧栏保留预览比例，超出后滚动。拖入主区按四向落点预览分屏。进入多任务平铺按历史顺序及可用卡片补齐至多四窗。触控板页收到的本机鼠标输入映射至外屏，遮屏后用触摸恢复。
>
> Android 16 平板模拟器分批验证横竖屏、普通和全屏、侧栏加号、换主、分屏落位、平铺补齐和临时 Dock。整合时回看连排切台前、换主和切 PC 的录屏，确认 PC 菜单能打开排列与重载选项。胶囊收起后点原位置会操作底层应用。切 PC 时设置和时钟短暂出现白底。实体鼠标、外接屏和真机性能待复验。

> 2026-12-26 **台前调度主窗双角拉杆**。普通主窗靠应用栏一角调栏宽，另一角调显示比例。单应用达到 100% 后继续下拉，出现提示再松手可切回原屏。配置版本仍为 45。Android 16 平板模拟器录屏验证了横竖屏缩放、左栏调宽、外拉切回原屏、侧栏加号、换主和工作台全屏隐藏拉杆。通过 URI 进入工作台全屏时，合入前后均见短暂重影，合入版还观察到时钟加号短暂变扁，稳定后正常。真机待测。

> 2026-12-26 **PC 多窗口比例与置顶，配置版本 45 不变**。轻点标题栏三点或图钉可切换五档内容比例、锁定、还原或置顶一个窗口。锁定后贴边时先拖标题栏离开贴边再缩放。最小化取消该窗置顶，所有 PC 窗口继续活跃。已移除 PC 全局及单窗活跃开关，保留台前调度偏好。
>
> Android 16 平板模拟器验证横竖屏菜单、时钟切换 9:16、锁定、置顶后打开设置、最小化仍为 Resumed 及任务栏恢复。时钟转竖比例时短暂显示白底启动画面。进入 PC 前从平铺切至台前调度时曾看到时钟数字短暂重叠。未在实体设备或外接屏复验。

> 2026-12-26 **台前调度过渡与跨窗拖放修复，配置版本 45 不变**。本机台前调度进入和退出全屏、横竖屏互换时，可见的普通主窗复用限尺寸异步预览，保护内容不采集。旧画面在对应区域等比显示，避开恢复的 Dock。位图超时后保留画布比例，等待匹配帧。回管理页先交还任务，首页禁用系统启动预览。交还失败时，保留的窗口清理未完成的尺寸请求和输入拦截，含预览尚未发出的情况。跨窗浮卡在无目标、动画结束、布局稳定时只更新位置和角度，吸附、高亮、内容变化及松手时恢复完整绘制。
>
> Android 16 平板模拟器分批回看了进出全屏、旋转、主次交换、侧栏末尾加号、回首页、拖入暂存架、跨窗命中和反向取消。回首页未再见持续整屏白闪，时钟区仍会短暂变暗。全屏旧图仍会停留约一秒，首次系统教学可能遮挡画面。交还失败只做模型回归。四组单台模拟器交替采样中，首次拖放帧耗时中位数和 P90 均下降，仍有个别慢帧。实体机与高刷新率待验证。模拟扩展屏切回本机时，系统因屏幕配置变化重建了未保留内存状态的验证应用页面，原任务仍在。

> 2026-12-26 **跨窗图文拖放与暂存反馈整合完成，配置版本 45 不变**。保留单指默认和可选双指，暂存架与预览提示跟随当前指法。一次长按只截取同一帧。原图保存失败时撤销缩略图及图片操作，仍可改选文字，取新图需要重新长按。原图已保存但没有缩略图时显示图片摘要。
>
> Android 16 平板模拟器分批验证图片与文字投放、双指预览和暂存、从预览及暂存架拖出取消、原生文件收取和退出清理。预览与暂存图片内容相同。已在临时缓存满时验证旧图片不可再投递、文字可单独暂存。无缩略图的成功路径仅做单测。模拟器首轮拖动帧耗时中位数上升，后续拖动下降，不能推断真机流畅度。退出偶见短暂白屏。真实分享应用、实体设备和高刷新率待验证。

> 2026-12-26 **PC 桌面应用快捷方式、画面重载、窄屏与大字号布局、怀旧服顶部视频已整合，配置仍为 45**。桌面快捷方式按用户和应用标识，独立于 Dock 与已保存组合。手势页补充拖动原件的权限条件。重载在「排列窗口」中，只处理就绪可见窗口。更新后重新激活服务可使用接口 57 直接更新画面连接，只有确认旧服务时才回退。顶部视频可从主窗或侧窗置顶、框选和调高，切换组合成功后才清理本次置顶。独立审阅后修正了唤醒置顶视频误换主卡、非主卡通用指针输入以及服务能力未知时的回退。
>
> Android 16 模拟器分批回看了桌面图标增删与重启、任务栏固定项顺序、横竖屏和模拟外屏缩放、画面重载后立即滑动、视频置顶与下方独立操作。紧凑布局验证了 250dp 的三个系统入口与 280dp 两枚完整任务图标。2 倍字号下确认时间、主菜单底部按钮不再裁字。加载应用列表时排序会变化，改变系统字号后未固定窗口可能重排，桌面添加标签有省略。动态修改模拟器密度时旧版曾拉伸或裁切，重进恢复。旋转和置顶偶见旧帧，恢复最小化窗口偶见短暂黑底。末次菜单修正包未重复全套窄屏和密度回归。实体外屏、厂商设备、商业播放器、通知唤醒、滚轮、外屏缩放手势与能力探测失败仍待专项验证。

> 2026-12-26 **配置统一到版本 45，接入双指拖放、PC 后台活跃和系统面板**。默认单指，在「手势与快捷键」可改双指。原生文件拖出还需要来源应用支持及工作台悬浮窗权限。PC 开始菜单可切换全局活跃，轻点窗口顶栏横条可在当前会话内覆盖。可见窗口保持活跃。任务栏网络与电池、时间与铃铛分别请求系统快捷设置和通知栏，更新后需重新激活服务。版本 45 同时保存手势和桌面图标，此次只接入桌面图标的数据层。两种开发版 44 按字段互斥识别，歧义配置和未来版本拒绝覆盖。
>
> Android 16 模拟器已核对 43 和两种 44 的升级与进程重启、异常保护和重试、草稿与已保存分屏组合隔离、缺失应用保留。单指图片、双指图片与原文件暂存以及拖出取消通过。未授权悬浮窗时原生文件可能只得到文件名。PC 全局和单窗覆盖、最小化恢复、切换组合、系统面板往返与焦点恢复均已核对。首次图标加载后顺序可能变化，进入设置时偶见底层应用，返回时偶见壁纸和白色过渡。真机、厂商面板、实际耗电与第三方拖放兼容性仍需验证。

> 2026-12-26 **全景屏「左二右一」分隔条修复已合入 `dev-2.0`（`07f82e6`，schema 43 不变）**。聚焦右窗时保留左列横条，轻点管理上下两窗，下拉放大上窗、上拉放大下窗，短拖回弹。两条按窗口位置跟随收拢，窗口交叉时暂时隐藏。采纳 Astra 独立审阅的两项建议，按左列中心和间隔判断对齐，补测混合画布比例、三种槽位顺序和拖动临界值。Android 16 平板模拟器录屏核对了横竖屏、普通和全屏、点击及拖动收拢、交换、侧栏加号与换主。切全屏时菜单换位，切排布或回台前时短暂压窄或裁切，旋转和换主时短暂露出壁纸。特殊比例仅由几何测试覆盖，未验证实体设备帧率。

> 2026-12-26 **PC 窗口与悬浮胶囊已整合，配置版本仍为 43**。PC 窗口可部分越界，长按或右键任务栏图标可关闭、固定或取消固定，缩放遮罩统一雾白。悬浮胶囊支持原位更换按钮、编辑七种模式的切换顺序和选择停靠位置。Android 16 平板模拟器已验证横竖屏、普通与全屏、侧栏加号、主次交换、拖出拉回、缩放、固定关闭及重开、自由贴边和白条展开。修复重开时一帧通用图标，覆盖升级后配置不变。采纳独立审阅意见，补测外屏恢复任务栏时避让原本完整可见的窗口并保留手动越界。此项仅做模型验证。另观察到切换模式或换主时短暂露出壁纸、全屏过渡压扁、旋转后侧栏裁切、关闭窗口时一帧暗底和退出时短暂白屏。实体设备与有线外接屏待验证。

> 2026-12-26 **贴边小白条呼出修复已合入 `dev-2.0`（schema 43 不变）**。轻点、内拉和推回时白条保持原位，快捷胶囊从白条内侧滑出，收回后不再残留按钮按压高亮。保留长按换位、手势阈值和系统手势排除范围。Astra 独立审阅通过。Android 16 平板模拟器已回看左右贴边、横竖屏、普通与工作台全屏录屏，未再见遮挡闪烁。高负载下竖屏轻点曾跳帧，随后两次展开恢复正常。换主时时钟下方短暂露出壁纸，横转竖后侧栏设置预览左侧有裁切。实体机、OPPO 智能侧边栏与高刷新率待验证。

> 2026-12-26 **外屏分辨率与键盘位置已合入 `dev-2.0`（工作台 schema 43 不变）**。首次连接跟随系统。控制台按实际输出、已验证、可试切和未生效分组，只有系统回报切换成功后才能保留，15 秒未确认会请求恢复原输出。点击外屏输入框默认调起本机当前输入法，也可选「外屏应用内」。更新后重新激活服务。采纳 Astra 审阅建议，修正取消切换后的状态、已保存档位失效时的重试设置，补测短点击和拖动。Android 16 模拟双屏和 Gboard 已验证 60 Hz 下 720p、1080p、1440p、4K 切换与回退、输入位置切换及跨应用输入。切换时偶见一帧重影，4K 下测试应用字号偏小。实体有线外屏、高刷新率、豆包输入法和真机触控延迟待验证。

> 2026-12-26 **怀旧服与模式顺序已合入 `dev-2.0`（schema 43 不变）**。原「一步工作台」更名为「怀旧服」，模式列表末三项为「PC 多窗口」「无限屏」「怀旧服」。保留 `ONE_STEP` 标识、默认模式和自定义切换顺序。Astra 独立审阅通过。Android 16 平板模拟器已核对横竖屏、普通与全屏的模式列表、怀旧服顶栏、PC 多窗口入口、侧栏加号和主次交换。过渡中曾短暂露出底层应用、壁纸或加载图标，切回台前调度及开启全屏时主窗短暂压扁、出现黑边。怀旧服竖屏时钟预览左侧裁切。未修改渲染逻辑，实体设备、外接屏和读屏播报待验证。

> 2026-12-26 **无限屏与窗口拼装已合入 `dev-2.0`（schema 43 不变）**。本机和外屏统一称「无限屏」（`SPATIAL_CANVAS`）。拼装、调整和还原只在无限屏内可用。切换至其他模式显示完整窗口，返回时按原场景和方向恢复相对选区。修正了静止画面更新、手柄位置与转屏后的菜单状态。采纳 Astra 独立审阅建议，放大横窗拼成竖条时重新适配视野，保留手动漫游位置。Android 16 平板模拟器已核对横竖屏、全屏、主次交换、加号、模式切换、冷启动、触控映射及受保护画面。编辑器关闭时偶见一帧完整画面，切换模式和退出时短暂显示壁纸、应用图标或白屏。画布比例变化会影响相对选区的实际宽高比。实体设备、外接屏及读屏播报待验证。

> 2026-12-26 **外屏整合至 `dev-2.0`（工作台 schema 43 不变）**。保留 P0 单指定位、双指惯性、三指拖动、外屏重连与黑边校准。合入按实际模式表选择分辨率与刷新率、应用画质、外屏截图和手机系统键盘。确认时核验实际信号，15 秒超时请求恢复，省电档不覆盖显示器偏好。服务接口编号 50、51、52 分别用于触控板手势、手机输入法和带外屏刷新率的开窗。独立审阅发现旧服务不支持超过 3200 像素的画布。已复现并修正，利用现有会话的状态回包统一画质面板与画布上限，旧服务 3200、新服务最高 3840。新旧服务分别验证了清晰档、全屏和新开窗口。Android 16 模拟外屏已验证覆盖升级、1080p 与 4K 切换和回退、画质、遮屏拦截截图、横竖屏搜索、普通与全屏换卡。首次横屏搜索偶发键盘未弹出，已补一次有条件重试并复测。切换时短暂出现应用图标，测试编辑器在清晰档下字号变小，系统设置字号稳定。真实线材、4K 高刷及厂商键盘仍须实机复验。

> 2026-12-26 **合入 `fix/external-display-picker` 至 `dev-2.0`（schema 43 不变）**。扩展大屏下，任务栏加号、手机「添加应用」和 Ctrl+Alt+N 都在外屏打开应用列表，手机保留触控板和键盘。排序菜单与列表共用外屏，返回逐层收起，拔屏时关闭。Astra 独立审阅后修复了排序展开时手机发送的搜索词被丢弃的问题。Android 16 模拟器加模拟外屏已核对添加、切窗、搜索、返回、断屏、100% 和 125% 缩放，以及本机横竖屏、普通与全屏的加号和主次交换。外屏首次打开仍有加载等待，切屏、旋转期间观察到设置窗口短暂变形和时钟侧栏预览裁切。未验证实体外接屏及真机帧率。

> 2026-12-25 **合入 `fix/workspace-mode-names` 至 `dev-2.0`（schema 43 不变）**。模式选择、快捷切换、手势说明、外接屏和无障碍文案统一使用「连排分屏」（`WORKBENCH_WINDOWS`）和「全景屏」（`OPEN_CANVAS`）。模式标识、布局和已有配置保持不变。已同步回归脚本并补充全称与简称一致性测试，Gemini 交叉审阅通过。Android 16 平板模拟器已核对横竖屏、普通与工作台全屏下的模式列表及两种模式切换。未实测实体外屏和读屏播报。另观察到横转竖后侧栏时钟预览左侧裁切，切入连排分屏时时钟短暂拉长，留待单独排查。

> 2026-12-25 **合入 `feat/stage-temp-enlarge` 至 `dev-2.0`（schema 42 → 43）**：为原工作台（台前调度 `WorkspaceMode.STAGE`）新增虚拟屏内「临时放大主窗」与一键「回到原布局」方案（纯会话态 `StagePresentation.stageEnlarged`，不改写持久化的应用栏样式与 Dock 偏好，清晰区别于移出至物理屏的「回到原屏 / 切回原屏」）——放大时同步临时收起侧栏/顶栏/底栏应用栏与底部 Dock（并释放对应底栏安全区避让），让当前主窗留在自有 VirtualDisplay 内铺满整个工作台且侧栏应用保持既有画布零重建，悬浮控制枢纽露出银白「回到原布局」胶囊供一键连同应用栏与 Dock 原位复原，同时保留放大前应用栏滚动偏移、`Ctrl+Alt+D` 优先退出临时放大不误改 Dock 偏好；入口覆盖悬浮胶囊/侧栏顶栏可配快捷按钮 `FloatingHubConfig.Action.ENLARGE`（schema 43，旧版 v33–v42 严格拒绝）与主菜单当前窗口快捷栏「放大主窗 / 还原布局」（四键自适应图标上置排布），并打通多任务平铺/澎湃/全景/空间画布快捷放大还原；实机录屏捕获手机竖屏左侧栏还原时 `fitCanvas` 短暂下沉露白带问题并已通过 `relayoutAfterStageEnlargeChange` 同步补齐填充修正。已完成 `codex / gpt-6.3-astra` 交叉审阅修复全部 3 项意见，并在 Android 16 (API 36) 手机模拟器录屏逐帧核验顶栏主菜单路径、左侧栏胶囊路径（含 20 FPS 复验还原无白带）、与「切回原屏」互斥及配置零改写（平板横屏、分屏卡片放大及真机 OEM 键盘/镜像表现待后续补测）。

> 2026-12-25 **合入 `feat/capsule-position` 至 `dev-2.0`（schema 41 → 42）**：支持控制胶囊自由自定义停靠位置（持久化 `FloatingHubConfig.placement` / schema 42，提供自动空档 `AUTO`、四角停靠 `TOP_LEFT` / `BOTTOM_LEFT` / `TOP_RIGHT` / `BOTTOM_RIGHT` 与自由贴边 `FREE_EDGE` 六档，旧版 v33–v41 双向严格拒绝新字段）——台前调度垂直侧栏同侧左下/右下自动嵌入侧栏底部空档并释放顶部空间（主卡零 resize），主应用异侧角落及无空档模式切为悬浮胶囊形态（复用贴边细条/半透明胶囊），顶/底水平侧栏默认保留 `TOP_HANDLE`、显式定位时自动切为避让水平栏的悬浮胶囊；新增轻量零热路径分配的 `CapsuleDropOverlay`，打通 `StageControls` 与四角态 `WorkbenchFloatingHub` 双向长按拖动吸附换角与多指安全取消；底部角落与 Dock 在平板宽屏对称并排避让，手机竖屏或窄屏自动抬至 Dock 上方、隐藏 Dock 或进入工作台全屏后贴回底角；同步升级 `FloatingHubEditor` 四角可视化停靠选择器与 `StageSettingsSpec` 摘要。已完成两轮 `codex / gpt-6.3-astra` 交叉审阅修复全部 P0/P1/P2 问题，并在 Android 16 (API 36) 平板模拟器录屏逐帧核验编辑器切换、左下嵌入与 Dock 并排、右下/右上贴边细条与半透明胶囊、5 条双向长按拖动路径（含纯白底高对比度覆层复验）及普通/工作台全屏切回（手机竖屏抬高避让、顶/底水平栏显式定位及多指取消待后续补测）。

> 2026-12-25 **合入 `feat/open-canvas-panoramic-pose` 至 `dev-2.0`（schema 不变）**：重构全景虚拟屏（`OPEN_CANVAS`）默认姿态与空槽交互——手机与平板进入全景虚拟屏默认直接摆出 2D「上二下一」三格全景骨架（`panoramicTrio = true`，不再默认三等分或 5:5 分屏），支持稀疏 3 槽位管理；不足 3 个应用（0/1/2 窗）时以纯宿主轻量玻璃 `+` 卡片补齐空位（0 窗为主位大卡 + 右/底双露边，1 窗右侧与底部同时保留 2 个 `+` 露边，点空槽 `+` 或从隐藏后的 Dock 拖放直接放入对应格位，1→2→3 添窗与切焦点均保持已有窗口零 resize、零新增 VirtualDisplay/Surface）；紧凑手机（`isCompactPhone`：竖屏宽 < 600dp 或横屏高 < 500dp）保证 42dp 侧露边与 44–50dp 上下露边并按 1:1 原生像素画布渲染，禁用三等分/双半宽窄条并支持分隔缝 1:1 整体平移切窗，平板折叠到手机尺寸时自动同步会话与渲染姿态，平板继续保留「全景排布」菜单可手动切回三列/品字 2+1/左二右一与双窗分屏；全景总览打通 1~2 窗空槽与空槽直接填窗。已完成两轮 `codex / gpt-6.3-astra` 交叉审阅修复全部 P1/P2 问题，并在 Android 16 (API 36) 手机模拟器录屏逐帧核验 0→1→2→3 窗添入零 resize、首帧 `+` 裁剪与露边视觉一致性、分隔缝平移无压扁、三窗互切与总览空槽关闭/恢复（横屏手机、平板手动切排布、折叠切换与四指物理捏合待后续补测）。

> 2026-12-25 **合入 `feat/hyper-vertical-ribbon` 至 `dev-2.0`（schema 40 → 41）**：为澎湃多分屏（`WORKBENCH_WINDOWS`）新增横屏「上下连排（Vertical Ribbon）」模式（手机与平板横屏均可在「整理连排」菜单切换「左右连排 / 上下连排」并持久化 `MenuPreferences.hyperLandscapeVertical` / schema 41，默认 `false`，竖屏自动保持原左右连排）——单窗/双窗及多窗均铺满全宽、默认 84% 主窗高并上下露出相邻窗口边缘，点上下露头秒切、上下滑动自动吸附居中，支持 `50% / 68% / 84% / 92%` 高度档位与 4 窗 360dp 手机横屏零溢出均分、水平分隔条实时跟随窗口边界拖动调高、顶部三点按抓取位置单调映射实现 84%/92% 主窗屏内向上换位、Dock 垂直插槽、跨窗拖传上下边缘滚屏及悬浮胶囊快切/折叠全景适配；经 `codex / gpt-6.3-astra` 交叉审阅采纳全部 5 项意见，并在 Android 16 (API 36) 平板模拟器完成多段录屏拟真验证与切窗分隔条实时跟随/三点间距二次复验（实体手机 360dp 窄横屏与实机手游场景待后续补充核验）。

> 2026-12-25 **合入 `fix/notification-wake-and-flicker` 至 `dev-2.0`**：修复侧栏应用（默认暂停省电与原位唤醒）收到通知后无法切到主应用及跳转闪烁问题——复用既有 `LiveTaskOrientationWatcher`（O(1) `trackedTaskIds` 过滤与 35ms 合并，零轮询/零新增系统监听）与纯 Java 策略 `ExternalTaskActivationPolicy`（含系统查询前 `canProceed` 预过滤、物理屏可见否决与分身 `userId`/任务令牌校验），通过 `RecentTaskAccess.moveHiddenTaskToEmptyOwnedDisplay` 与单向锁序（`WorkbenchService -> handoffLock -> LiveWindowEngine`）及 `handoffEpoch` 原子接回被系统以隐藏态拉到物理屏的任务，经 `IStageSession.onExternalWindowActivated` 直通 `StageActivity` 唤醒并升为主应用；同步加固「在工作台打开」通知链路（`FLAG_ACTIVITY_NO_USER_ACTION`、600ms 单次 `onUserLeaveHint` 保护、`onPause` 保留/`onStop` 取消、`Opening` + `selectionAttempt` 选窗代次隔离、`PrefetchStore` 并行预取与取消释放，以及 `railPreviewGate`/`wakeGate` 期间防止冗余 `SET_ACTIVE` 提前清空侧栏过渡帧）；完成两轮 `codex / gpt-6.3-astra` 交叉审阅并全部采纳修正，在 Android 16 (API 36) 手机与平板模拟器录屏核验直接点原通知、前/后台点「在工作台打开」、立刻按 Home 交还及「切回原屏」不误抢回（真机微信/多 ROM 分身待实机补充核验）。

> 2026-12-25 **合入 `feat/hub-rail-active-action` 至 `dev-2.0`（schema 38 → 39 → 40）**：承接 `feat/hub-mode-switch-options`（`a7f608f` / schema 39，切模式保持胶囊展开与可选弹出模式菜单），在悬浮控制胶囊与侧栏顶栏「快捷按钮」（`FloatingHubConfig.Action`）中新增「侧栏活跃」（`RAIL_ACTIVE` / `WorkbenchIcon.Kind.LIVE` / schema 40），保持默认三键与 1~4 项约束，支持配置页勾选与实时预览、点击切换侧栏活跃且悬浮胶囊保持展开不收起，并同步展示开启银白高亮、关闭常驻与跨模式/Android 10 弱化不可编辑三态（缓存短路无热路径开销）；旧版 schema 33–39 严格拒绝新枚举值；已经 `codex / gpt-6.3-astra` 交叉审阅采纳 P2 提示精简建议并在 Android 16 (API 36) 平板模拟器完成录屏拟真验证。

> 2026-12-25 **合入 `feat/universal-content-drag` 至 `dev-2.0`（schema 37 → 38）**：新增全应用二段长按抓屏拖放与丰富跨窗目标行为——普通短按/400–500ms 长按保持留给原应用，继续按满设定阈值（默认 `900ms`，可在「快捷与手势」切换开关及 `0.7s / 0.9s / 1.2s` 三档，持久化 `DeepPressDragConfig` / schema 38）后震动弹出高亮抓取框，支持直接拖走即时跨窗投递或原地松手展开内容选择框（切换整段文字/链接/地址/电话/片段/关联图片区域、拖出预览卡、直发窗口/复制/暂存/系统分享）；自动避让按住说话/视频画布/游戏叠层与顶部小图标；服务端按需单次无障碍探测（带 `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES` 且探测完即断）、三态 `FLAG_SECURE` 隐私门禁（API 34+ `WindowInfosListener` / API 29–33 fail-closed `dumpsys`）与严格包名校验，并将目标行为解析（打开网址、`geo:` 地图、应用内搜索、`ACTION_PROCESS_TEXT` 及图标加载）移至后台异步执行；后续增量加固（`b4e06a5`）将静默预探测提前至 280ms（在应用 400–500ms 弹窗遮挡前抓取原内容并移交在途内存预截帧，正式接管前复核窗口画布版本与非隐私态）、屏蔽底部工作表遮罩/弹窗按钮噪声、扩展自定义/混淆图片叶节点与真实祖先链卡片容器识别、并补齐零命中 45ms 重试与不可见根节点穿透；均已完成 `codex / gpt-6.3-astra` 交叉审阅修正与全量自动检查（真机微信/微博/B 站最终手感待后续实机继续验证）。

> 2026-12-25 **合入 `fix/menu-visual-polish` 与 `feat/capsule-quick-mode-switch` 至 `dev-2.0`（schema 36 → 37）**：① `feat/capsule-quick-mode-switch` 将悬浮胶囊及侧栏顶栏胶囊「切换模式」改为点一下直接按自定义模式循环切换（默认台前调度 ↔ 多任务平铺，持久化 `floatingHub.quickSwitchModes` / schema 37），已经 `codex / gpt-6.3-astra` 交叉审阅并在 Android 16 平板模拟器录屏核验；② `fix/menu-visual-polish` 精修主弹出菜单（`StageMenu` / `WorkbenchUi` / `WorkbenchDialog` / `StageMenuPresentation`）视觉质感与排版密度——恢复 Monochrome Silver 统一磨砂玻璃底板（`0xe9→0xf2` + 26dp 圆角、去掉蓝色混搭与冗余方框/分区标题）、主控区回归一体式分段标签卡片与独立玻璃胶囊、等高双列快捷大卡、去重多成员「切回原屏」、手机竖屏与平板横屏一屏无滚动完整呈现，同时保留 ≥ 12sp 可读性底线、完整应用图标与标题、原地切换、自由拼装及 600dp 短横屏三按钮自适应堆叠与无障碍展开/收起提示；已经 `codex / gpt-6.3-astra` 交叉审阅修正全部 3 项意见并在 API 36 模拟器完成多视口核验。

> 2026-12-25 **3 个 2.0 当日已完成分支统一合入 `dev-2.0`（schema 35 → 36）**：依次合入 `fix/menu-hub-pull`（贴边控制胶囊跟手拉出/自由拖动就近贴边、避让 OPPO 智能侧边栏）、`feat/default-workspace-mode`（可配置默认工作台模式与模式选择页星标直选，保留 schema 35 悬浮胶囊默认三键迁移并顺延 `defaultWorkspaceMode` 至 schema 36）以及 `feat/menu-readability-and-flow`（主菜单与二级设置页可读性全面重构、底线 ≥ 12sp、深曜石高对比底板与分段暗槽、头尾固定防短屏丢失、应用栏默认展开且手机短横屏自动双栏、工作台全屏/Dock/外接屏原地切换与全量返回面包屑栈；已经 `codex / gpt-6.3-astra` 交叉审阅修正全部 6 项意见并完成实机微调）。

> 2026-12-24 **8 个 2.0 已完成分支（含 `45c0cae` 旗舰侧栏拉出物理与顶/底栏裸三点把手）统一合入 `dev-2.0`（schema 31 → 34）并完成交叉审阅修正**：依次合入 `fix/v2-android10-shizuku`（Android 10 ADB Shizuku 13+）、`feat/v2-gesture-foreground-primary`（全局手势带入前台应用为主卡）、`feat/v2-url-scheme`（`paperfly://` 外部快捷调用与复制面板）、`feat/v2-notification-routing`（通知栏跳转到已有虚拟屏窗口，schema 32）、`fix/issue62-wechat-miniprogram`（紧凑手机前台微信小程序保持竖屏 #62）、`feat/v2-onestep-craft-ui`（一步工作台三套锤子官方主题实时校准）、`refactor/v2-exposed-controls`（外露按钮与悬浮胶囊枢纽、旗舰跟手拉出物理动画、顶/底横向栏 `TOP_HANDLE` 裸三点把手、分隔条菜单与二级空间分组设置，顺延 schema 33）以及 `feat/app-picker-redesign`（添加应用页紧凑组合、多选批量加入与原地自定义，顺延 schema 34）；同步保留远端 `origin/dev-2.0` 的 `MITNC-1.0` 许可证更新。经两轮 `codex / gpt-6.3-astra` 交叉审阅后，已补齐 v31–v34 双向字段严格校验、澎湃原位替换/快速导航/键盘输入扩展入口、替换态隐藏「已加入」按钮、胶囊收起/预览态防误触、推回态防 IME 显隐重置变换及 `StageChromePolicy.classifySidebarMove` 策略覆盖。已被 `ef21b8a` + `feat/v2-hyper-menu-scrub` 替代的旧底部条分支 `feat/v2-hyper-scroll-preview` 与已整合的旧 `feat/external-display-mode` 未合入。

> 2026-12-24 **2.0 公开开发基线 `dev-2.0` 已就绪（`2.0.2 / 137 / schema 31`）**。应用包名 `cn.paperfly.workbench.v2`，集成多任务工作台模式（台前调度、澎湃多分屏、全景虚拟屏、一步模式、PC 多窗口、外接显示扩展等），并已完整同步 1.x 至 V1.4.19 的稳定性、直通镜像、输入法兼容、应用栏 3D/自定义尺寸、控制中心直调、桌面/全局角落手势、全屏切窗防闪空与跨平台 USB 激活修复。敏感/本机配置已全部抽离到 `.local/` 与 `.env.deploy.local`（`.gitignore` 忽略），仓库内置公开卫生检查（`scripts/public_hygiene.py`，由 `scripts/check-architecture.py` 自动触发）。合入 `dev-2.0` 通过检查后自动快进推送至 GitHub `origin/dev-2.0`（不打包发布），便于多设备直接接力。历史 1.x/2.0 实机验证记录已归档至开发者本机，不进入公开仓库。

供没有参与此前对话的 Agent 接手开发、排查回归和交付使用。版本与设备状态以本轮实际读取为准，开始新任务时必须重新核实。

## 1. 接手顺序与事实来源

1. 先读根目录 [AGENTS.md](../AGENTS.md)，再读本文、[architecture.md](architecture.md) 与 `docs/rules/` 下相关专题规则。
2. 查看 `git status --short --branch`、[app/build.gradle](../app/build.gradle)、相关源码与测试，确认当前工作基于最新的 `dev-2.0`。
3. 把用户要求定位到具体模块；实现、实机验证、安装和发布分别按当轮任务范围执行。纯文档任务不需要操作设备或更新中心。
4. 需要操作设备时，先核对本机 `.local/devices.md`（若存在）及 `adb devices -l` 确认设备身份并保存**本轮新快照**，再修改或安装。

本文是入口和操作说明；`AGENTS.md` 维护项目约束，`architecture.md` 维护设计，源码描述实际实现。用户的新指示优先；发现文档与实现不符时应核实并同步更新，不能机械沿用旧记录。

### Git 分支与同步约定

- `businiaoyo/paperfly-stage` 为统一 GitHub 远端（`origin`）：1.x 稳定线沿用 `main` / `dev`；2.0 开发集成线使用 `dev-2.0`。
- 具体开发任务在独立分支和独立 Worktree 中进行（从 `dev-2.0` 切出），验收并通过自动检查与跨模型审阅后再合入 `dev-2.0`。
- 合入 `dev-2.0` 成功后，由 Agent 自动执行快进推送 `git push origin dev-2.0`（不打包、不打 tag、不创建 Release，禁止 `--force`），便于多设备接力开发。
- 提交和推送前必须通过 `python3 scripts/check-architecture.py`（自动包含 `scripts/public_hygiene.py` 防泄露检查），确保不将构建产物、设备序列号、内网 IP、本机路径、设备现场或发布凭据纳入 Git。

## 2. 产品含义与已经确定的交互

这是单 APK 的 Android 工作台。主卡片和可滚动侧栏通过各应用独立的 VirtualDisplay 和 TextureView 承载真实应用画面。无线和 USB 激活使用本机 shell 辅助服务。Android 14+ 主用户可选用已有 Root 管理器的授权直接启动 UID 0 辅助服务；Shizuku 13+ 主用户也可通过 UserService 连接实时窗口服务。

| 用户用语 / 操作 | 已确定的含义与行为 |
| --- | --- |
| 应用组合 | 保存一次工作台使用的应用名单和顺序，供下次一键打开；新建时只选择和保存，不启动应用、不改当前工作台。 |
| 分屏卡片 | 同一张卡片内摆放多个真实应用；每对相邻成员可独立拖动调节，画面在拖动中即时跟随。保留组内布局、焦点和稳定 ID。不要把“保存组合”实现成自动合并分屏。 |
| 布局方式 | 单成员始终 `effectiveFreeform=false`，普通平铺且无布局入口；多成员只提供分屏/自由两种模式。四向半屏移除，网格/层叠仅在自由模式；原始 freeform、placements、比例/方向和 saved 保留。自由移动/缩放只动目标，取消/结束连续重定向。 |
| 启动 App / 从桌面重新进入 | 已激活、配置载入成功后直接进入工作台。未激活时进入管理与激活首页；读取失败保留原文件并显示错误。 |
| 左上角返回 / 菜单退出 | 返回管理首页并停留；不会转发为当前应用的 Back，也不会因状态刷新自动跳回工作台。 |
| 系统返回手势 | 返回当前应用；有工作台弹窗时先关闭弹窗。不要把它和左上角按钮重新绑定到同一动作。 |
| 添加应用 | 点一个立即关闭选择面板，再加入并直接成为主应用启动（原主卡片交换退到侧栏）；已加入的应用则切换到它。**组合编辑继续多选**。 |
| 首次进入与最近应用 | 空草稿默认打开空白工作台，并显示手动应用选择器。首页「帮助与设置」开启「自动添加后台应用」后，空草稿从正常入口进入时可导入最近最多 5 个应用。非空草稿按原名单、顺序和分屏恢复，首页仍支持手动「从最近应用开始」。 |
| 主次交换 | 整张卡片共同切换，用现有画布做 View 变换；不能因此 resize 或重新启动任务。 |
| 侧栏横滑与拖入分屏 | 向主区域方向直接拖动，越过侧栏进入主区域后松手即合并，不等长按；横纵跟手、逐渐回正，松手/取消连续。未进入投放区时仍按原距离阈值移出整张侧卡片，移出后其他窗口持续显示。 |
| 分屏成员关闭 | 轻点相邻分隔条，在应用图标/名称旁点“关闭”；拖动仍调比例。Dock 长按/右键也可操作单个窗口。应用内容上不放常驻叉号。其余成员按比例补满，最后一个关闭后接续侧栏；关闭是交还后台。 |
| 整个工作台全屏 | 收起顶部操作入口、系统栏和 Dock，只保留侧栏以及左下角菜单；平铺主卡在侧栏以外铺满顶、底和侧边，不套用主窗比例、宽高比或等比居中。主卡按满屏几何适配画布，退出恢复普通画布及 Dock 显示/自动隐藏偏好。 |

视觉方向已经过多次用户纠正：主内容尽量占满可用空间；不要恢复厚重深色标题栏、侧卡片整行名称或多余留白。侧卡片图标放在左下角，按四个可见预览安排侧栏。倾斜是共享透视中心的 Y 轴投影，竖边保持竖直；不要退回逐卡片平面旋转。样式和触控始终服从同一几何规则。

## 3. 修改入口速查

主源码目录为 `app/src/main/java/cn/paperfly/workbench/`，测试目录为 `app/src/test/java/cn/paperfly/workbench/`；Binder 接口位于 `app/src/main/aidl/cn/paperfly/workbench/IWorkbenchService.aidl`。下面的类名用于直接搜索，不要求先读完整个 Activity。

| 要修改的内容 | 首先查看 | 边界 |
| --- | --- | --- |
| 启动、返回首页、快捷方式入口 | `MainActivity`、`EntryRoute`、`WorkspaceShortcuts`、Manifest | 自动进入每次启动只消费一次；显式回首页和保存组合快捷方式优先。 |
| 管理首页外观 | `HomeScreen`、`HomeAppAssets`、`HomeWorkspacePreview`、`res/values/home.xml` | 图标异步读取；首页布局示意不是实时窗口。 |
| 添加与选择应用 | `AppPanel`、`PickerBackdrop`、`ApplicationSetEditor` | 单选添加与多选编辑是两种模式；关闭不重建有效 Surface。 |
| 保存组合、缺失应用、迁移 | `model/`、`data/WorkspacePersistence`、`WorkspaceRepository`、`WorkspaceCodec` | 配置唯一读写入口在 data；模型不依赖 Android。 |
| 卡片交换、组内焦点、合并拆分 | `CardSession`、`WorkspaceDraft`、`SplitCardPanel` | 当前真实多应用路径使用 CardSession；StageSlots 保留旧算法测试。 |
| 相邻分屏比例与实时拖动 | `SplitWeights`、`PaneLayout`、`SplitDivider`、`StageActivity.splitPreview` | 份额按窗口 ID 保存；MOVE 只更新临时几何，松手提交并异步调整画布，不盖加载层。 |
| 单成员呈现与多成员布局方式 | `WorkspaceCard.effectiveFreeform`、`StageMenu`、`WindowArrangementPanel`、`StageActivity.dragWindow` | 单成员普通平铺且无布局入口；多成员仅分屏/自由，网格/层叠只在自由模式。不得清空原始布局或 saved；自由手势只动目标并连续收尾。 |
| 侧卡直接拖入分屏 | `RailGesture`、`StageActivity.handleRailTouch/beginRailDrag`、`StageMotion` | 向主区直接接管；跟手偏移与布局运动连续交接，合入 liveReflow，异步回调不清零；复用原 Surface/display。 |
| 分屏单窗口关闭 | `SplitDivider`、`SplitWindowMenu`、`StageActivity.splitWindowActions/remove`、`CardSession.remove` | 分隔条轻点传递边界与锚点，菜单只列相邻成员；关闭绑定目标窗口，复用后台交还，常态不覆盖内容。 |
| Dock 样式、固定/最近项、自动隐藏 | `StageDock`、`DockModel`、`DockCatalog`、`DockAutoHide`、`DockPreferencesPanel` | StageDock 自测内容宽度、复用图标 View；添加按钮不随图标滚动。总览已按用户要求整体移除。 |
| 侧栏、主窗、比例、倾斜、点击区 | `StageLayout`、`PaneLayout`、`StageCardPose`、`StageMotion`、`RailAppBadge` | dp/比例定义几何；动画连续转向；多应用卡片保持平面。 |
| 工作台全屏、恢复原布局 | `StagePresentation`、`StageLayout`、`StageMenu`、`StageActivity.canvasLayout` | 唯一 immersive 模式；保留侧栏和菜单，主卡按满屏几何适配画布，侧卡不变；不重启任务或替换有效 TextureView/Surface。 |
| 应用画布和厂商兼容 | `CanvasSize`、`CanvasCommitQueue`、`WindowCanvasPolicy`、`StageActivity.resizeCanvas/resizeSurface` | 同卡片共用像素比例，扩大不抬密度；收到对应新帧才提交几何。 |
| 稳定缓冲区与系统绘制同步 | `LiveCanvasArea`、`LiveCanvasSync`、`LiveWindowEngine` | 只操作自有显示器根区域；BLAST 等新画面，固定缓冲区；IME 在物理屏显示，输入仍送焦点应用。 |
| 打开、接续、加载节奏 | `RecentEntry`、`RecentTaskAccess`、`TaskRestore`、`WindowLoadQueue`、`StageLoadingView` | 任务和首帧状态分开；串行启动，退出/移除时撤销待办。 |
| 实时窗口、输入、服务权限 | `LiveWindowEngine`、`WorkbenchService`、`IWorkbenchService.aidl`、`BridgeAccess` | owner UID、会话 token、显示器归属检查必须保留；反射只在适配层。 |
| 退出或移除时闪出应用 | `LiveTaskHandoff`、`TaskHandoff`、`LiveWindowEngine.close/remove` | 临时隐藏 → 交还物理屏后台 → 恢复可见 → 释放空显示器。 |
| 返回手势与焦点 | `StageBackGesture`、`EdgeBackGesture`、`GestureWindowCallback`、`backLiveWindow` | 等服务返回结果后按当前界面重新确认焦点。 |
| 菜单与弹窗 | `WorkbenchDialog`、`HostModalSurface`、`WorkbenchUi`、`WorkbenchIcon`、`StageMenu` | Stage 非文本菜单使用宿主内面板；命名框保留输入法所需的独立 Dialog。 |
| 背景与系统栏 | `InsetBackdropHost`、`WorkspaceBackground`、`WallpaperBackdrop`、`WorkspaceStylePanel` | 背景覆盖系统栏，内容避让安全区；不把主题逻辑放进 shell 服务。 |
| 内存与功耗采样 | `MemorySampler`、`PssParser`、`PowerMonitorPolicy` | 低频异步；PSS 包含应用本身，不是工作台额外开销。 |
| 本机激活 | `activation/`、`ActivationHost`、`Activation`、`StandaloneServer`、`ShizukuWorkbenchService`、`BridgeState` | 无线使用本机回环和私有不备份密钥。Root 执行固定 APK 启动脚本，Shizuku 只绑定 UserService。桥接层按来源互斥发布，主动切换等待旧 Binder 死亡。 |
| 软件更新 | `SoftwareUpdateActivity`、`update/`、`scripts/publish-update.mjs` | App UID 检查/下载/校验；系统安装器安装；管理凭据只在开发机。 |

`StageActivity` 仍较大，负责 View、生命周期和交互编排。新功能应沿已有类的职责扩展，或抽出窄接口的独立类；不要继续把配置存储、网络更新、菜单外观和厂商接口都堆进去。

## 4. 渲染、显示与任务交还

1. **绑定**：每个实时窗口绑定自有 VirtualDisplay 与宿主 TextureView；Android 13+ 静止平铺主卡支持经 `IWindowManager.mirrorDisplay` 在零缓冲 `SurfaceView` 中直通合成，动画/拖拽/弹窗无缝回退 `TextureView`。
2. **开窗与接续**：通过 `WindowLoadQueue` 串行加载，接续任务先核验用户、包名与根任务身份；`RailLazyLoadPolicy` 在非活跃侧栏下按需懒加载。
3. **显示**：等待打开结果与首帧；复用任务缓冲 180 ms，冷启动缓冲 900 ms，占位层一次淡出 200 ms。首帧不代表广告或网络加载已经结束。
4. **交还**：关闭/换会话只处理自己拥有的显示器与对应用户任务；释放前将任务交还后台，不能拉起桌面或把旧宿主强行置顶。

持久化、显示器操作与 PSS 采样分别排队；动画/输入路径不能同步读写磁盘。迟到回调必须检查会话、生命周期或代次，不能恢复已经退出的窗口。宿主保持可聚焦并带 `FLAG_ALT_FOCUSABLE_IM`，不要恢复 `FLAG_NOT_FOCUSABLE`，否则可能出现物理屏失焦和 ANR。

## 5. 典型问题：从哪里查，哪些旧方案不要重用

| 症状 | 首查与已知结论 |
| --- | --- |
| 左滑移除后主窗闪一下 | 不仅查任务前置，还要查布局复算是否无条件给所有窗口盖“正在调整窗口”；应只调整画布真正变化的成员。 |
| 全屏切换后应用重载、播放状态丢失 | 普通与全屏画布基准须与实际 scene 对齐；仅主卡按满屏几何适配，侧卡画布、显示器与有效 Surface 保持不变。 |
| Home 后又闪出工作台中的应用 | 直接释放有任务的显示器会把应用交还到前台；需要 `TaskHandoff` 两阶段隐藏及后台排序，不要用强拉宿主掩盖。 |
| 打开菜单整屏闪烁 | 独立 Dialog 会触发部分机型壁纸/模糊合成变化；使用已有 `HostModalSurface`，弹层期间静止主卡可保留直通镜像。 |
| 弹窗关闭后静态侧窗黑屏 | 先查 Surface 是否失效、绑定和窗口尺寸，不要每次关闭就重建所有 TextureView。 |
| 重新进入应用总像冷启动 | 区分 task/process 复用、Activity 重建和应用自行刷新；不能只凭看到开屏就断言进程重启。 |
| 荣耀微信缩小后空白或退出 | 厂商平行视界残留原屏坐标；`WindowCanvasPolicy` 为该应用保留原生画布再做 View 缩放，不对所有应用一概放大。 |
| 已配对仍报证书不认识或自动激活超时 | 核对实际无线连接端口与 NSD 公告（TXT 型号/API、认证 GUID）；配对与重连问题不能直接清密钥重配。 |
| 倾斜像旋转照片、图标偏移 | 以实际投影四角比对，保留共享透视中心和矩阵映射；不要退回独立平面转角。 |
| 状态栏与背景割裂 | 背景覆盖整屏、内部 scene 单独避让 Insets；不要只给内容区加背景遮罩。 |

读历史设计文档（如 [roadmap.md](roadmap.md)）时注意时效，当前边界以 [architecture.md](architecture.md) 和源码为准。

## 6. 构建和自动检查

现有配置：JDK 17、Gradle Wrapper 8.5、Android Gradle Plugin 8.2.2、compile/target SDK 34、min SDK 29。窗口与配置使用 Java；`:wireless-adb` 指向 `third_party/libadb-android-bc`，许可证需保留。不要为做小改动顺手升级工具链或改签名。

在项目根目录执行（确保本机已配置 JDK 17 的 `JAVA_HOME` 与 Android SDK 的 `ANDROID_HOME`）：

```sh
python3 scripts/check-architecture.py
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

修改无线协议或该依赖模块时，另跑 `./gradlew :wireless-adb:testDebugUnitTest`；修改脚本时另跑 `python3 -m unittest discover -s scripts -p 'test_*.py'`。不能用单元测试代替跨应用焦点、首帧或厂商窗口行为的实机检查。

| 产物 | 位置 |
| --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` |
| App 单元测试 XML | `app/build/test-results/testDebugUnitTest/` |
| Lint 报告 | `app/build/reports/lint-results-debug.xml` / `.html` |
| 架构健康图 | `.runtime/architecture-health.html` |
| 本轮日志、截图和设备快照 | `.runtime/<任务名-日期>/` |
| 交付 APK 与可分享的验证摘要 | `dist/` |

`.local/`、`.runtime/`、`dist/`、构建产物、密钥和本地环境配置均在 `.gitignore` 中，不应假定另一台机器已经拥有这些文件。截图与转储可能含用户数据，文档只记录脱敏后的结论，不将原始现场上传到公开仓库或更新中心。

## 7. 实机操作与现场保全

设备适配坑点与规范见 [docs/rules/devices.md](rules/devices.md)；本机设备序列号清单维护在 `.local/devices.md`（不进 Git）。所有 ADB 命令必须显式指定 `-s "$device_serial"`，不要依赖“只有一台设备”。更新 APK 前先退出工作台到管理首页完成任务交还，再走安装流程。

下面是**已安装可调试包**的只读快照模板（先确认设备身份；2.0 包名为 `cn.paperfly.workbench.v2`）：

```sh
device_serial="<DEVICE_SERIAL>"
pkg="cn.paperfly.workbench.v2"
adb -s "$device_serial" get-state
adb -s "$device_serial" shell getprop ro.product.model
mkdir -p .runtime
evidence_dir="$(mktemp -d "$PWD/.runtime/agent-$(date +%Y%m%d-%H%M%S)-XXXXXX")"
adb -s "$device_serial" shell run-as "$pkg" cat files/workspaces.json > "$evidence_dir/workspaces-before.json"
adb -s "$device_serial" shell run-as "$pkg" cat shared_prefs/workspace.xml > "$evidence_dir/prefs-before.xml"
adb -s "$device_serial" shell dumpsys activity activities > "$evidence_dir/activities-before.txt"
adb -s "$device_serial" shell dumpsys window > "$evidence_dir/window-before.txt"
adb -s "$device_serial" shell dumpsys package "$pkg" > "$evidence_dir/package-before.txt"
adb -s "$device_serial" shell settings get system user_rotation > "$evidence_dir/user-rotation-before.txt"
adb -s "$device_serial" shell settings get system accelerometer_rotation > "$evidence_dir/auto-rotation-before.txt"
screenshot_device="/sdcard/$(basename "$evidence_dir").png"
adb -s "$device_serial" shell screencap -p "$screenshot_device"
adb -s "$device_serial" pull "$screenshot_device" "$evidence_dir/before.png"
adb -s "$device_serial" shell rm -f "$screenshot_device"
```

同时核对画面中的当前主窗、应用顺序、普通/全屏模式。每次点击用新读取的 UI/截图定位；对物理屏输入可显式使用 `input -d 0`，不能复用历史坐标盲点。若 `exec-out screencap` 异常则改用 `shell screencap -p` 后 pull；`logcat` 不可读时如实记录并改用任务/窗口转储和 `/data/local/tmp/paperfly-workbench-server.log`。

优先用 App 内“已配对，直接激活”恢复服务；USB 激活仅作备用。不要清除 App 数据、卸载重装、杀第三方进程或删除配对密钥来绕过问题；不得操作账号或接受第三方首次协议。临时测试应用优先在 App 内加入/移除并保留原卡片稳定 ID；结束后恢复旋转设置并清理本轮临时文件。

## 8. 按改动选择实机回归

| 改动范围 | 至少验证 |
| --- | --- |
| UI、布局、菜单、背景 | 横/竖屏 × 普通/整个工作台全屏；侧栏末尾加号；弹窗打开/关闭/旋转；主次交换，真实画面继续刷新。 |
| 卡片移除与释放 | 添加一个临时侧应用再移出；其他显示器、任务、画布保持；无全窗口加载遮罩；Home 后桌面保持前台。 |
| 入口与后台接续 | 未激活入口；激活后直进；左上角返回后停留；Home 后点击桌面图标直进；区分同会话交换与退出重入。 |
| 返回和输入 | 当前成员返回完成；弹窗先关闭；应用根页退出后只恢复原显示器；物理屏仍有正确焦点。不要操作账号数据。 |
| 配置与存储 | 退出重入、仅本 App 进程重启、旧版本迁移；稳定 ID/顺序/分屏保留；已保存组合隔离；损坏/未来版本保护和失败重试。 |
| 激活 | 已配对重新激活；实际端口与发现一致；连接结束后 Binder 独立存活。 |
| 软件更新 | 旧版查到新清单 → 下载校验 → 系统安装 → 新版本/签名/哈希核对 → 无线激活 → 配置不变；新版再检查无重复升级。 |

## 9. 软件更新与发布

- **公开渠道**：通过 GitHub Releases 发布，详情见 [github-update.md](github-update.md)。
- **私有/内网更新中心**：纸飞工作台 2.0 使用 `open-workbench-v2 / stable`，构建参数 `-PworkbenchUpdateOrigin=<UPDATE_CENTER_URL>`，详情与发布命令见 [software-update-publishing.md](software-update-publishing.md)。

管理凭据与内网地址仅保存在本机 `.env.deploy.local`（`.gitignore` 忽略），禁止读取后打印令牌或提交到仓库。跨电脑覆盖安装时需使用同一签名密钥，不能换机生成另一把 debug key 直接覆盖旧安装。

## 10. 已知边界与持续推进项

已知边界包括部分系统邮件/受保护视频画面、厂商特殊画布及系统分屏容器任务不能保证接续；应用广告、自行刷新、必要方向配置变化和低内存回收仍可触发重载。不要承诺“所有应用永不重载”或以单台设备结果推导全部机型兼容。

## 11. 每轮交付应留下什么

交付与验证说明须保持**公开脱敏**（不含真实设备序列号、内网 IP、本机路径或原始截图），至少包含：

- 日期、代码/安装版本、脱敏设备型号与系统。
- 复现条件、原因、最终改动及涉及的模块边界。
- 自动检查结果、拟真测试结果、实机通过项与失败/未测项，区分已实现、模型测试覆盖和实机验证。
- 原主窗、应用顺序、卡片 ID、保存组合、旋转和临时文件的恢复结果。

行为变化同步更新 `architecture.md`、`README.md` 和本文；新的长期约束写入 `AGENTS.md`。
