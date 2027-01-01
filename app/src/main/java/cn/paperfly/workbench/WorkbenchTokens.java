package cn.paperfly.workbench;

/** Shared menu palette. All strokes and highlights below are physical pixels. */
final class WorkbenchTokens {
    static final int SCRIM = 0x6b06080c;
    static final int MENU_TOP = 0xf711141b, MENU_BOTTOM = 0xfc0b0d12;
    static final int PANEL_TOP = 0xfa11141b, PANEL_BOTTOM = 0xfc0b0d13;
    static final int POPOVER_TOP = 0xf712151d, POPOVER_BOTTOM = 0xfc0c0e14;
    static final int RIM = 0x3dffffff, HIGHLIGHT = 0x57ffffff;
    static final int KEY_TOP = 0x2affffff, KEY_BOTTOM = 0x18ffffff, KEY_RIM = 0x38ffffff;
    static final int OPTION_TOP = 0x38ffffff, OPTION_BOTTOM = 0x24ffffff, OPTION_RIM = 0x6bffffff;
    static final int REST_TOP = 0x11ffffff, REST_BOTTOM = 0x09ffffff, REST_RIM = 0x17ffffff;
    static final int TRACK = 0xff0b0d13, TRACK_RIM = 0x1affffff;
    static final int INK = 0xfff5f7fa, SECONDARY = 0xffb8c2d1;
    static final int ACCENT = 0xffffffff, ACCENT_BOTTOM = 0xffe3e9f2, ON_ACCENT = 0xff10141c;
    static final int SUCCESS = 0xff5ce0a0, SUCCESS_BG = 0x245ce0a0;
    static final int INFO = 0xff8fd3fa, INFO_BG = 0x227bc9f0;
    static final int DANGER = 0xffff8a80, DANGER_BG = 0x22ff6e64;
    static final int CAPSULE = 999, PANEL_RADIUS = 24, MIN_SP = 12, TITLE_SP = 18;
    static final int SLIDE_MS = 220;

    private WorkbenchTokens() {}
}
