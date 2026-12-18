package hmgapi.engine;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;

/** Host tests for CameraThemePolicy, CameraPaint and HookPlan camera_theme rules. */
public final class CameraThemePolicyTest {
    private static int fail;

    private static void check(String name, boolean ok, Object got) {
        if (ok) System.out.println("ok    " + name);
        else {
            System.out.println("FAIL  " + name + ": " + got);
            fail++;
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. Hard safety denylist vs allowlist
        String[] denied = {
            "cam_ico_racta_left_01", "cam_ico_rcta_right", "cam_ico_rcca_left", "cam_ico_door_01",
            "cam_ico_error", "cam_warn_signal", "img_rspa_4mode_find_out_01_n",
            "pas_front_red", "pdw_arc_red", "pdw_sensor_01", "cam_pdw_front_l_02", "cam_pdw_warning",
            "co_btn_home_sos", "pgs_guideline_01", "cam_calib_grid", "cam_obstacle_warn",
            "cam_pdw_car_warn", "cam_pdw_car_door"
        };
        for (String name : denied) {
            check("denied safety drawable: " + name,
                    CameraThemePolicy.isSafetyDenied(name)
                            && !CameraThemePolicy.isAllowedDrawable(name)
                            && !CameraThemePolicy.isPaintableCar(name)
                            && CameraThemePolicy.allowedEntryForFile(name + ".png") == null,
                    name);
        }
        // RSPA-shared popup chrome is also excluded from ALLOWED_DRAWABLES
        for (String shared : new String[] { "co_bg_popup", "co_btn_bg_bottom_nor", "co_btn_bg_bottom_push", "co_btn_bg_bottom_sel", "co_btn_bg_bottom_disable" }) {
            check("RSPA-shared drawable excluded: " + shared,
                    !CameraThemePolicy.isAllowedDrawable(shared)
                            && CameraThemePolicy.allowedEntryForFile(shared + ".9.png") == null,
                    shared);
        }

        // 2. Allowlisted UI drawables (left rail, arrows, controls, popups, settings, sliders)
        String[] allowed = {
            "cam_bg_basic", "cam_bg_view_button", "cam_btn_view_sel",
            "cam_ico_rear_01_n", "cam_ico_rear_01_s", "cam_ico_front_02_n",
            "cam_ico_3d_view_n", "cam_ico_set_s", "cam_ico_home_n",
            "cam_ico_off_nor", "cam_ico_on_nor",
            "cam_btn_back_n", "cam_btn_zoom_in_nor", "cam_etc_bar_5_bg",
            "co_btn_check_on_nor", "co_btn_radio_off_push",
            "co_bg", "co_bg_title_bar", "co_bg_popup_title",
            "co_btn_bg_list_sel",
            "cam_btn_vol_box_nor", "cam_btn_vol_bubble_01", "cam_ic_pointer",
            "set_btn_plus_nor", "co_tab_left_sel"
        };
        for (String name : allowed) {
            check("allowed UI drawable: " + name,
                    !CameraThemePolicy.isSafetyDenied(name)
                            && CameraThemePolicy.isAllowedDrawable(name)
                            && name.equals(CameraThemePolicy.allowedEntryForFile(name + ".png")),
                    name);
        }
        check(".9.png filename parsing", "co_bg_title_bar".equals(CameraThemePolicy.allowedEntryForFile("co_bg_title_bar.9.png")), null);
        check(".webp filename parsing", "cam_btn_view_sel".equals(CameraThemePolicy.allowedEntryForFile("cam_btn_view_sel.webp")), null);
        check("rejects .xml filename", CameraThemePolicy.allowedEntryForFile("cam_ico_setting_selector.xml") == null, null);
        check("rejects traversal filename", CameraThemePolicy.allowedEntryForFile("../co_bg.png") == null, null);

        // 3. Paintable car renders vs non-car / denied
        check("paintable cam_pdw_car", CameraThemePolicy.isPaintableCar("cam_pdw_car"), null);
        check("paintable cam_pdw_car_suv", CameraThemePolicy.isPaintableCar("cam_pdw_car_suv"), null);
        check("paintable cam_img_cameraview_01", CameraThemePolicy.isPaintableCar("cam_img_cameraview_01"), null);
        check("non-car not paintable", !CameraThemePolicy.isPaintableCar("co_bg"), null);

        // 4. Paint colour parser
        check("paint black", CameraThemePolicy.parsePaintColor("black") == 0xFF15181E, null);
        check("paint red", CameraThemePolicy.parsePaintColor("RED") == 0xFF8E1418, null);
        check("paint custom hex", CameraThemePolicy.parsePaintColor("#112233") == 0xFF112233, null);
        check("paint stock is 0", CameraThemePolicy.parsePaintColor("stock") == 0, null);
        check("paint invalid is 0", CameraThemePolicy.parsePaintColor("notacolor") == 0, null);

        // 5. Manifest validation & HookPlan single-owner conflict
        Map<String, Object> goodMod = modWithTheme("camera-theme", "ccnc_change_rearcam", "/data/ccnc/rearcam/paint", "stock");
        check("valid camera_theme spec", CameraThemePolicy.validate(goodMod) == null, CameraThemePolicy.validate(goodMod));
        CameraThemePolicy.Spec spec = CameraThemePolicy.parse("ccnc-creta", goodMod);
        check("parsed spec fields", spec != null && "camera-theme".equals(spec.dir)
                && "ccnc_change_rearcam".equals(spec.switchSetting)
                && "/data/ccnc/rearcam/paint".equals(spec.paintFile), spec);

        Map<String, Object> badDir = modWithTheme("../escape", null, null, null);
        check("rejects traversal dir", CameraThemePolicy.validate(badDir) != null, CameraThemePolicy.validate(badDir));
        Map<String, Object> badPaintFile = modWithTheme("camera-theme", null, "/system/etc/passwd", null);
        check("rejects non-/data paint_file", CameraThemePolicy.validate(badPaintFile) != null, CameraThemePolicy.validate(badPaintFile));

        Map<String, Map<String, Object>> mods = new LinkedHashMap<String, Map<String, Object>>();
        mods.put("alpha-theme", modWithTheme("theme", null, null, null));
        mods.put("beta-theme", modWithTheme("theme", null, null, null));
        HookPlan plan = HookPlan.of(mods, null);
        check("first camera_theme wins", "alpha-theme".equals(plan.cameraThemeOwner) && !plan.refused.containsKey("alpha-theme"), plan.cameraThemeOwner);
        check("second camera_theme refused as conflict",
                plan.refused.containsKey("beta-theme") && plan.refused.get("beta-theme").contains("both provide camera_theme"),
                plan.refused.get("beta-theme"));
        check("plan report mentions camera theme", plan.report().toString().contains("camera   alpha-theme"), plan.report());

        // 6. 9-patch chunk extraction & PNG dimension check
        byte[] synthetic9p = syntheticNinePatchPng(32, 24, 4, 6, 8, 10);
        int[] dims = CameraThemePolicy.imageDimensions(synthetic9p);
        check("PNG header dimensions", dims != null && dims[0] == 32 && dims[1] == 24, dims);
        byte[] chunk = CameraThemePolicy.extractNinePatchChunk(synthetic9p);
        int[] pad = CameraThemePolicy.extractNinePatchPadding(chunk);
        check("9-patch padding parsed", pad != null && pad[0] == 4 && pad[1] == 6 && pad[2] == 8 && pad[3] == 10, pad);

        // 7. CameraPaint: white car repainted, saturated tail lamps preserved, dark car untouched
        int w = 64, h = 64;
        int[] whiteCar = new int[w * h];
        for (int y = 12; y < 52; y++) {
            for (int x = 18; x < 46; x++) {
                whiteCar[y * w + x] = 0xFFE6E8EC; // white car paint
            }
        }
        // dark windshield & red tail lamps inside car box
        for (int y = 20; y < 28; y++) for (int x = 22; x < 42; x++) whiteCar[y * w + x] = 0xFF1A1E24;
        for (int x = 20; x < 24; x++) whiteCar[50 * w + x] = 0xFFFF2020;
        boolean painted = CameraPaint.repaintInPlace(whiteCar, w, h, 0xFF1D3866); // blue
        int hood = whiteCar[15 * w + 32];
        int lamp = whiteCar[50 * w + 21];
        int glass = whiteCar[24 * w + 32];
        check("white car repainted to blue", painted && ((hood & 0xFF) > ((hood >>> 16) & 0xFF)), Integer.toHexString(hood));
        check("red tail lamp untouched", lamp == 0xFFFF2020, Integer.toHexString(lamp));
        check("dark glass untouched", glass == 0xFF1A1E24, Integer.toHexString(glass));

        int[] darkCar = new int[w * h];
        for (int y = 12; y < 52; y++) for (int x = 18; x < 46; x++) darkCar[y * w + x] = 0xFF3A3E44;
        check("dark car left stock", !CameraPaint.repaintInPlace(darkCar, w, h, 0xFF8E1418), null);

        if (fail > 0) System.exit(1);
    }

    private static Map<String, Object> modWithTheme(String dir, String sw, String paintFile, String paint) {
        Map<String, Object> ct = new LinkedHashMap<String, Object>();
        if (dir != null) ct.put("dir", dir);
        if (sw != null) ct.put("switch_setting", sw);
        if (paintFile != null) ct.put("paint_file", paintFile);
        if (paint != null) ct.put("paint", paint);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", "t");
        m.put("version", "1.0.0");
        m.put("camera_theme", ct);
        return m;
    }

    private static byte[] syntheticNinePatchPng(int w, int h, int padL, int padT, int padR, int padB) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a });
        ByteBuffer ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN);
        ihdr.putInt(w).putInt(h).put((byte) 8).put((byte) 6).put((byte) 0).put((byte) 0).put((byte) 0);
        writeChunk(out, "IHDR", ihdr.array());
        ByteBuffer nptc = ByteBuffer.allocate(32 + 4 * (2 + 2 + 9)).order(ByteOrder.BIG_ENDIAN);
        nptc.put((byte) 1).put((byte) 2).put((byte) 2).put((byte) 9);
        nptc.putInt(0).putInt(0);
        nptc.putInt(padL).putInt(padR).putInt(padT).putInt(padB);
        nptc.putInt(0);
        nptc.putInt(8).putInt(w - 8).putInt(6).putInt(h - 6);
        for (int i = 0; i < 9; i++) nptc.putInt(1);
        writeChunk(out, "npTc", nptc.array());
        writeChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) throws Exception {
        ByteBuffer len = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.length);
        out.write(len.array());
        out.write(type.getBytes("US-ASCII"));
        out.write(data);
        out.write(new byte[4]); // dummy CRC (not checked by parser)
    }
}
