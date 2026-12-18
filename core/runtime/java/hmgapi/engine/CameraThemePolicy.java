package hmgapi.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Built-in safety policy for HMG-API's camera UI theming layer ("camera_theme" in mod.json).
 *
 * Mods never load code or hooks inside com.hkmc.system.app.rearcamera (Protected.process).
 * Instead, a mod may declare a passive "camera_theme" asset folder (and optional switch/paint
 * settings) that HMG-API's own runtime applies strictly to allowlisted UI drawables while
 * keeping EarlyCam, camera video, PgsService/guide lines, warnings (RCTA, door, PAS/PDW,
 * RSPA, no-signal/error screens) and factory input handling untouched.
 *
 * No mod or setting can override the safety denylist or allowlist.
 */
public final class CameraThemePolicy {
    private CameraThemePolicy() {}

    public static final int MAX_FILES = 256;
    public static final int MAX_FILE_BYTES = 2 * 1024 * 1024;
    public static final int MAX_TOTAL_BYTES = 12 * 1024 * 1024;
    public static final int MAX_DIMENSION = 2048;

    /**
     * Substrings that are unconditionally forbidden in any camera drawable name, even if a
     * future allowlist entry or prefix would otherwise overlap.
     */
    private static final String[] DENIED_SUBSTRINGS = {
        "rcta", "racta", "rcca", "door", "warn", "error", "err_", "rspa",
        "pas_", "pdw_arc", "pdw_sensor", "pdw_zone", "pdw_line", "pdw_warn",
        "pdw_front", "pdw_rear",
        "sensor", "sos", "ecall", "pgs", "guideline", "guide_line",
        "calib", "obstacle", "trailer", "blind", "bvm", "alert",
        "caution", "stop", "park_slot", "slot_", "beam", "wave"
    };

    /** Exact resource entry names (type "drawable") eligible for passive UI replacement. */
    public static final Set<String> ALLOWED_DRAWABLES;
    static {
        Set<String> s = new HashSet<String>(Arrays.asList(
            // Left rail, view plates, selection glow, arrows and tab controls
            "cam_bg_basic",
            "cam_bg_view_button",
            "cam_btn_view_sel",
            "cam_ico_off_nor", "cam_ico_off_dis",
            "cam_ico_on_nor", "cam_ico_on_dis",
            "cam_ico_home_n", "cam_ico_home_d",
            "cam_ico_set_n", "cam_ico_set_s", "cam_ico_set_d",
            "cam_ico_3d_view_n", "cam_ico_3d_view_s", "cam_ico_3d_view_d",
            "cam_ico_rear_01_n", "cam_ico_rear_01_s", "cam_ico_rear_01_d",
            "cam_ico_rear_02_n", "cam_ico_rear_02_s", "cam_ico_rear_02_d",
            "cam_ico_rear_03_n", "cam_ico_rear_03_s", "cam_ico_rear_03_d",
            "cam_ico_rear_ass_n", "cam_ico_rear_ass_s", "cam_ico_rear_ass_d",
            "cam_ico_rear_ass_top_n", "cam_ico_rear_ass_top_s", "cam_ico_rear_ass_top_d",
            "cam_ico_front_01_n", "cam_ico_front_01_s", "cam_ico_front_01_d",
            "cam_ico_front_02_n", "cam_ico_front_02_s", "cam_ico_front_02_d",
            "cam_ico_front_03_n", "cam_ico_front_03_s", "cam_ico_front_03_d",
            "cam_ico_front_l_03_n", "cam_ico_front_l_03_s", "cam_ico_front_l_03_d",
            "cam_ico_front_r_03_n", "cam_ico_front_r_03_s", "cam_ico_front_r_03_d",
            "co_tab_left_nor", "co_tab_left_push", "co_tab_left_sel",

            // Back, bottom pill, +/- and zoom buttons
            "cam_btn_back_n", "cam_btn_back_p", "cam_btn_back_d",
            "cam_btn_back_drvm_n", "cam_btn_back_drvm_p",
            "cam_btn_bg_bottom_nor", "cam_btn_bg_bottom_push", "cam_btn_bg_bottom_sel", "cam_btn_bg_bottom_dis",
            "cam_btn_plus_nor", "cam_btn_plus_push", "cam_btn_plus_dis",
            "cam_btn_minus_nor", "cam_btn_minus_push", "cam_btn_minus_dis",
            "cam_btn_plus_ic_nor", "cam_btn_plus_ic_push", "cam_btn_plus_ic_dis",
            "cam_btn_minus_ic_nor", "cam_btn_minus_ic_push", "cam_btn_minus_ic_dis",
            "cam_btn_zoom_in_nor", "cam_btn_zoom_in_push", "cam_btn_zoom_in_focus", "cam_btn_zoom_in_dis",
            "cam_btn_zoom_out_nor", "cam_btn_zoom_out_push", "cam_btn_zoom_out_focus", "cam_btn_zoom_out_dis",

            // Brightness / contrast tracks and bars
            "cam_etc_bar_5_bg", "cam_etc_bar_5_bg_new",
            "cam_etc_bar_5_bar_plus", "cam_etc_bar_5_bar_minus", "cam_etc_bar_5_bar_01",
            "cam_etc_bar_plus", "cam_etc_bar_minus",
            "cam_etc_popup_bar_5_bg", "cam_etc_popup_bar_5_bar_01",

            // Checkboxes and radio buttons
            "co_btn_check_on_nor", "co_btn_check_on_push", "co_btn_check_on_focus",
            "co_btn_check_on_disable", "co_btn_check_on_focus_disable",
            "co_btn_check_off_nor", "co_btn_check_off_push", "co_btn_check_off_focus",
            "co_btn_check_off_disable", "co_btn_check_off_focus_disable",
            "co_btn_radio_on_nor", "co_btn_radio_on_push",
            "co_btn_radio_off_nor", "co_btn_radio_off_push",

            // Camera settings screens, lists and sliders (RSPA-shared co_bg_popup / co_btn_bg_bottom_* excluded)
            "co_bg", "co_bg_title_bar",
            "co_bg_list_line", "co_bg_list_tabline",
            "co_btn_bg_list_sel", "co_btn_bg_list_push", "co_btn_bg_list_focus",
            "co_bg_popup_title",
            "cam_btn_vol_box_nor", "cam_btn_vol_bubble_01", "cam_ic_pointer",
            "set_btn_plus_nor", "set_btn_plus_push", "set_btn_plus_dis",
            "set_btn_minus_nor", "set_btn_minus_push", "set_btn_minus_dis"
        ));
        ALLOWED_DRAWABLES = Collections.unmodifiableSet(s);
    }

    /** Named body paint presets matching ccNC Setup, plus #RRGGBB hex support for any mod. */
    private static final Map<String, Integer> PAINTS;
    static {
        Map<String, Integer> m = new HashMap<String, Integer>();
        m.put("black", 0xFF15181E);
        m.put("grey", 0xFF4A4F56);
        m.put("gray", 0xFF4A4F56);
        m.put("silver", 0xFF9DA2A8);
        m.put("red", 0xFF8E1418);
        m.put("blue", 0xFF1D3866);
        m.put("teal", 0xFF1F6468);
        m.put("green", 0xFF2E4A3A);
        m.put("gold", 0xFF8A7650);
        PAINTS = Collections.unmodifiableMap(m);
    }

    /** Parsed and validated "camera_theme" block from mod.json. */
    public static final class Spec {
        public final String mod;
        /** Relative asset directory inside the mod's folder, or null if paint-only. */
        public final String dir;
        /** Optional Settings.Global key ("0" = off, absent/other = on). */
        public final String switchSetting;
        /** Optional Settings.Global key holding paint name or #RRGGBB. */
        public final String paintSetting;
        /** Optional world-readable file holding paint name (e.g. /data/ccnc/rearcam/paint). */
        public final String paintFile;
        /** Default paint preset or #RRGGBB when no live setting/file overrides it (0 = stock). */
        public final int defaultPaint;

        Spec(String mod, String dir, String switchSetting, String paintSetting, String paintFile, int defaultPaint) {
            this.mod = mod;
            this.dir = dir;
            this.switchSetting = switchSetting;
            this.paintSetting = paintSetting;
            this.paintFile = paintFile;
            this.defaultPaint = defaultPaint;
        }

        public Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("mod", mod);
            if (dir != null) m.put("dir", dir);
            if (switchSetting != null) m.put("switch_setting", switchSetting);
            if (paintSetting != null) m.put("paint_setting", paintSetting);
            if (paintFile != null) m.put("paint_file", paintFile);
            if (defaultPaint != 0) m.put("paint", String.format(Locale.US, "#%06x", defaultPaint & 0xFFFFFF));
            return m;
        }
    }

    /** True if the resource entry name hits the hard safety denylist. */
    public static boolean isSafetyDenied(String entryName) {
        if (entryName == null || entryName.isEmpty()) return true;
        String lower = entryName.toLowerCase(Locale.US);
        for (String bad : DENIED_SUBSTRINGS) {
            if (lower.contains(bad)) return true;
        }
        return false;
    }

    /** True if this drawable resource entry may be replaced by a passive camera theme asset. */
    public static boolean isAllowedDrawable(String entryName) {
        if (entryName == null || isSafetyDenied(entryName)) return false;
        return ALLOWED_DRAWABLES.contains(entryName);
    }

    /**
     * True if this stock drawable is a white car render eligible for dynamic body-colour
     * repainting (matches upstream ccnc-rearcam Skin.paintable). Safety-denied names are
     * always rejected first.
     */
    public static boolean isPaintableCar(String entryName) {
        if (entryName == null || isSafetyDenied(entryName)) return false;
        if (entryName.equals("cam_pdw_car") || entryName.startsWith("cam_pdw_car_")) return true;
        return entryName.startsWith("cam_img_cameraview");
    }

    /**
     * Strips a supported image extension (.9.png, .png, .webp) and returns the drawable
     * entry name if it is valid and allowlisted, else null.
     */
    public static String allowedEntryForFile(String fileName) {
        if (fileName == null || fileName.isEmpty()) return null;
        if (fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0) return null;
        String base;
        if (fileName.endsWith(".9.png")) base = fileName.substring(0, fileName.length() - 6);
        else if (fileName.endsWith(".png")) base = fileName.substring(0, fileName.length() - 4);
        else if (fileName.endsWith(".webp")) base = fileName.substring(0, fileName.length() - 5);
        else return null;
        return isAllowedDrawable(base) ? base : null;
    }

    /** Parses a paint preset name or #RRGGBB hex string; returns 0 for stock or invalid input. */
    public static int parsePaintColor(String value) {
        if (value == null) return 0;
        String s = value.trim().toLowerCase(Locale.US);
        if (s.isEmpty() || "stock".equals(s) || "none".equals(s) || "off".equals(s)) return 0;
        Integer preset = PAINTS.get(s);
        if (preset != null) return preset.intValue();
        if (s.length() == 7 && s.charAt(0) == '#') {
            try {
                return 0xFF000000 | Integer.parseInt(s.substring(1), 16);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** Validates a relative directory path inside a mod folder (no traversal, no control chars). */
    public static boolean validRelativeDir(String dir) {
        if (dir == null || dir.isEmpty() || dir.length() > 128) return false;
        if (dir.startsWith("/") || dir.endsWith("/") || dir.indexOf('\\') >= 0) return false;
        String[] parts = dir.split("/");
        for (String p : parts) {
            if (p.isEmpty() || ".".equals(p) || "..".equals(p)) return false;
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
                if (!ok) return false;
            }
        }
        return true;
    }

    /** Validates a Settings.Global key name (ASCII letters, digits, dots, underscores, hyphens). */
    public static boolean validSettingKey(String key) {
        if (key == null || key.isEmpty() || key.length() > 96) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    /** Validates an optional absolute paint file path under /data/ (no traversal). */
    public static boolean validPaintFile(String path) {
        if (path == null || !path.startsWith("/data/") || path.length() > 160) return false;
        if (path.indexOf('\\') >= 0 || path.contains("..") || path.endsWith("/")) return false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '/' || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    /**
     * Validates mod.json's "camera_theme" block. Returns an error message, or null when valid
     * (including when the mod declares no camera_theme).
     */
    @SuppressWarnings("unchecked")
    public static String validate(Map<String, Object> mod) {
        if (mod == null || !mod.containsKey("camera_theme")) return null;
        Object raw = mod.get("camera_theme");
        if (!(raw instanceof Map)) {
            return "\"camera_theme\" must be an object (e.g. {\"dir\": \"camera-theme\"})";
        }
        Map<String, Object> ct = (Map<String, Object>) raw;
        Object dir = ct.get("dir");
        if (dir != null && (!(dir instanceof String) || !validRelativeDir((String) dir))) {
            return "\"camera_theme.dir\" must be a relative folder path inside the mod";
        }
        Object sw = ct.get("switch_setting");
        if (sw != null && (!(sw instanceof String) || !validSettingKey((String) sw))) {
            return "\"camera_theme.switch_setting\" must be a valid Settings.Global key";
        }
        Object ps = ct.get("paint_setting");
        if (ps != null && (!(ps instanceof String) || !validSettingKey((String) ps))) {
            return "\"camera_theme.paint_setting\" must be a valid Settings.Global key";
        }
        Object pf = ct.get("paint_file");
        if (pf != null && (!(pf instanceof String) || !validPaintFile((String) pf))) {
            return "\"camera_theme.paint_file\" must be an absolute path under /data/";
        }
        Object paint = ct.get("paint");
        if (paint != null) {
            if (!(paint instanceof String)) return "\"camera_theme.paint\" must be a colour name or #RRGGBB";
            String s = ((String) paint).trim().toLowerCase(Locale.US);
            if (!s.isEmpty() && !"stock".equals(s) && !"none".equals(s) && !"off".equals(s) && parsePaintColor(s) == 0) {
                return "\"camera_theme.paint\" unknown colour \"" + paint + "\"";
            }
        }
        if (dir == null && ps == null && pf == null && paint == null) {
            return "\"camera_theme\" needs \"dir\" or a paint setting";
        }
        return null;
    }

    /** Parses a valid "camera_theme" declaration from mod.json, or null if absent/invalid. */
    @SuppressWarnings("unchecked")
    public static Spec parse(String modId, Map<String, Object> mod) {
        if (modId == null || mod == null || !mod.containsKey("camera_theme")) return null;
        if (validate(mod) != null) return null;
        Map<String, Object> ct = (Map<String, Object>) mod.get("camera_theme");
        String dir = ct.get("dir") instanceof String ? (String) ct.get("dir") : null;
        String sw = ct.get("switch_setting") instanceof String ? (String) ct.get("switch_setting") : null;
        String ps = ct.get("paint_setting") instanceof String ? (String) ct.get("paint_setting") : null;
        String pf = ct.get("paint_file") instanceof String ? (String) ct.get("paint_file") : null;
        int paint = ct.get("paint") instanceof String ? parsePaintColor((String) ct.get("paint")) : 0;
        return new Spec(modId, dir, sw, ps, pf, paint);
    }

    /**
     * Reads the compiled Android nine-patch chunk ("npTc") from a PNG byte array, or null if
     * the input is not a compiled 9-patch PNG.
     */
    public static byte[] extractNinePatchChunk(byte[] png) {
        if (png == null || png.length < 33) return null;
        if (png[0] != (byte) 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G'
                || png[4] != 0x0d || png[5] != 0x0a || png[6] != 0x1a || png[7] != 0x0a) {
            return null;
        }
        int pos = 8;
        while (pos + 12 <= png.length) {
            int len = readIntBE(png, pos);
            if (len < 0 || pos + 12L + len > png.length) return null;
            if (png[pos + 4] == 'n' && png[pos + 5] == 'p' && png[pos + 6] == 'T' && png[pos + 7] == 'c') {
                if (len < 32) return null;
                byte[] chunk = new byte[len];
                System.arraycopy(png, pos + 8, chunk, 0, len);
                return chunk;
            }
            if (png[pos + 4] == 'I' && png[pos + 5] == 'E' && png[pos + 6] == 'N' && png[pos + 7] == 'D') break;
            pos += 12 + len;
        }
        return null;
    }

    /**
     * Extracts {padLeft, padTop, padRight, padBottom} from an Android Res_png_9patch chunk
     * (bytes 12..27, big-endian), or null if malformed.
     */
    public static int[] extractNinePatchPadding(byte[] chunk) {
        if (chunk == null || chunk.length < 32) return null;
        int numX = chunk[1] & 0xff, numY = chunk[2] & 0xff, numC = chunk[3] & 0xff;
        if (numX == 0 || (numX & 1) != 0 || numY == 0 || (numY & 1) != 0) return null;
        int expected = 32 + 4 * (numX + numY + numC);
        if (chunk.length < expected) return null;
        ByteBuffer bb = ByteBuffer.wrap(chunk).order(ByteOrder.BIG_ENDIAN);
        int left = bb.getInt(12);
        int right = bb.getInt(16);
        int top = bb.getInt(20);
        int bottom = bb.getInt(24);
        if (left < 0 || right < 0 || top < 0 || bottom < 0) return null;
        return new int[] { left, top, right, bottom };
    }

    /** Reads {width, height} from a PNG or WebP header without decoding pixels, or null if unsupported. */
    public static int[] imageDimensions(byte[] data) {
        if (data == null || data.length < 24) return null;
        // PNG IHDR
        if (data[0] == (byte) 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                && data[12] == 'I' && data[13] == 'H' && data[14] == 'D' && data[15] == 'R') {
            int w = readIntBE(data, 16);
            int h = readIntBE(data, 20);
            return validDims(w, h) ? new int[] { w, h } : null;
        }
        // RIFF WEBP (VP8L / VP8  / VP8X)
        if (data.length >= 30 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            if (data[12] == 'V' && data[13] == 'P' && data[14] == '8' && data[15] == 'L' && data[20] == 0x2f) {
                int bits = (data[21] & 0xff) | ((data[22] & 0xff) << 8)
                        | ((data[23] & 0xff) << 16) | ((data[24] & 0xff) << 24);
                int w = (bits & 0x3fff) + 1;
                int h = ((bits >>> 14) & 0x3fff) + 1;
                return validDims(w, h) ? new int[] { w, h } : null;
            }
            if (data[12] == 'V' && data[13] == 'P' && data[14] == '8' && data[15] == ' ') {
                int w = ((data[26] & 0xff) | ((data[27] & 0xff) << 8)) & 0x3fff;
                int h = ((data[28] & 0xff) | ((data[29] & 0xff) << 8)) & 0x3fff;
                return validDims(w, h) ? new int[] { w, h } : null;
            }
            if (data[12] == 'V' && data[13] == 'P' && data[14] == '8' && data[15] == 'X') {
                int w = ((data[24] & 0xff) | ((data[25] & 0xff) << 8) | ((data[26] & 0xff) << 16)) + 1;
                int h = ((data[27] & 0xff) | ((data[28] & 0xff) << 8) | ((data[29] & 0xff) << 16)) + 1;
                return validDims(w, h) ? new int[] { w, h } : null;
            }
        }
        return null;
    }

    private static boolean validDims(int w, int h) {
        return w >= 1 && h >= 1 && w <= MAX_DIMENSION && h <= MAX_DIMENSION;
    }

    private static int readIntBE(byte[] b, int off) {
        return ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
    }
}
