package com.duckeslayer.config.ui;

/** The key codes and modifier bits the settings screen looks at (GLFW's numbers, without needing GLFW loaded). */
public final class Keys {

    private Keys() {}

    public static final int ESCAPE = 256, ENTER = 257, TAB = 258, BACKSPACE = 259, DELETE = 261;
    public static final int RIGHT = 262, LEFT = 263, DOWN = 264, UP = 265, PAGE_UP = 266, PAGE_DOWN = 267, HOME = 268, END = 269;
    public static final int KP_ENTER = 335;
    public static final int A = 65, C = 67, F = 70, V = 86, X = 88, Z = 90;
    public static final int LEFT_SHIFT = 340, LEFT_CONTROL = 341, LEFT_ALT = 342, LEFT_SUPER = 343;
    public static final int RIGHT_SHIFT = 344, RIGHT_CONTROL = 345, RIGHT_ALT = 346, RIGHT_SUPER = 347;

    public static final int MOD_SHIFT = 1, MOD_CONTROL = 2, MOD_ALT = 4, MOD_SUPER = 8;

    public static boolean ctrl(int mods) { return (mods & (MOD_CONTROL | MOD_SUPER)) != 0; }

    public static boolean shift(int mods) { return (mods & MOD_SHIFT) != 0; }

    /** True for keys that are only modifiers: pressing one alone is never a binding. */
    public static boolean isModifier(int key) { return key >= LEFT_SHIFT && key <= RIGHT_SUPER; }

    /**
     * A readable name for a bound key or mouse button. Letters, digits and the common
     * named keys are spelled out; anything else falls back to "Key 123".
     */
    public static String name(boolean mouse, int code) {
        if (mouse) {
            return switch (code) {
                case 0 -> "Left Click";
                case 1 -> "Right Click";
                case 2 -> "Middle Click";
                default -> "Mouse " + (code + 1);
            };
        }
        if (code <= 0) return "None";
        if (code >= 65 && code <= 90) return String.valueOf((char) code);
        if (code >= 48 && code <= 57) return String.valueOf((char) code);
        if (code >= 290 && code <= 314) return "F" + (code - 289);
        if (code >= 320 && code <= 329) return "Numpad " + (code - 320);
        return switch (code) {
            case 32 -> "Space";
            case 39 -> "'";
            case 44 -> ",";
            case 45 -> "-";
            case 46 -> ".";
            case 47 -> "/";
            case 59 -> ";";
            case 61 -> "=";
            case 91 -> "[";
            case 92 -> "\\";
            case 93 -> "]";
            case 96 -> "`";
            case ESCAPE -> "Escape";
            case ENTER -> "Enter";
            case TAB -> "Tab";
            case BACKSPACE -> "Backspace";
            case 260 -> "Insert";
            case DELETE -> "Delete";
            case RIGHT -> "Right";
            case LEFT -> "Left";
            case DOWN -> "Down";
            case UP -> "Up";
            case PAGE_UP -> "Page Up";
            case PAGE_DOWN -> "Page Down";
            case HOME -> "Home";
            case END -> "End";
            case 280 -> "Caps Lock";
            case 281 -> "Scroll Lock";
            case 282 -> "Num Lock";
            case 283 -> "Print Screen";
            case 284 -> "Pause";
            case 330 -> "Numpad .";
            case 331 -> "Numpad /";
            case 332 -> "Numpad *";
            case 333 -> "Numpad -";
            case 334 -> "Numpad +";
            case KP_ENTER -> "Numpad Enter";
            case LEFT_SHIFT -> "Left Shift";
            case LEFT_CONTROL -> "Left Ctrl";
            case LEFT_ALT -> "Left Alt";
            case RIGHT_SHIFT -> "Right Shift";
            case RIGHT_CONTROL -> "Right Ctrl";
            case RIGHT_ALT -> "Right Alt";
            default -> "Key " + code;
        };
    }
}
