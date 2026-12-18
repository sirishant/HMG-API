package hmgapi.artwork;

/** A closed set of verified child/selector pairs. Never infer a view from gear or position. */
public final class ButtonIcon {
    private ButtonIcon() {}
    public static final int WIDTH=69, HEIGHT=87;
    private static final String APK="c1784768eb29d4fb7022feecc19fa454850f52059e7c054cae0f653a00636a65";
    private static final String OWNER="com.hkmc.system.app.rearcamera.services.AvmMode";

    public static boolean nested(int parent) { return parent==0x7f050097 || parent==0x7f05009a; }

    public static String resolve(String digest, String owner, int layout, int parent, int child,
                          int selector, int parentWidth, int parentHeight, int width, int height, int mode) {
        if (!APK.equals(digest) || !OWNER.equals(owner) || layout!=0x7f03000a
                || parentWidth!=123 || parentHeight!=129 || width!=WIDTH || height!=HEIGHT
                || child!=parent+1 || (mode!=2 && mode!=3)) return null;
        switch(parent) {
            case 0x7f050095: return selector==0x7f020202 ? "avm_home" : null;
            case 0x7f05009d: return selector==0x7f020091 ? "avm_3d_view" : null;
            case 0x7f05009f: return selector==0x7f02012b ? "avm_setting" : null;
            case 0x7f05009a: case 0x7f0500aa: case 0x7f0500ac:
                if (selector==0x7f020111 && parent!=0x7f0500ac) return nested(parent) ? "avm_rear_ass" : "menu_rear_ass";
                if (selector==0x7f020115 && parent!=0x7f0500aa) return nested(parent) ? "avm_rear_ass_top" : "menu_rear_ass_top";
                return null;
            case 0x7f050097: case 0x7f0500a3: case 0x7f0500a5: case 0x7f0500a7:
                // The first submenu is ordered 02,01,03. The main control can display any of them.
                boolean main=parent==0x7f050097;
                switch(selector) {
                    case 0x7f020105: return main ? "avm_rear_01" : parent==0x7f0500a5 ? "menu_rear_01" : null;
                    case 0x7f020109: return main ? "avm_rear_02" : parent==0x7f0500a3 ? "menu_rear_02" : null;
                    case 0x7f02010d: return main ? "avm_rear_03" : parent==0x7f0500a7 ? "menu_rear_03" : null;
                    case 0x7f0200c7: return main ? "avm_front_01" : parent==0x7f0500a5 ? "menu_front_01" : null;
                    case 0x7f0200cb: return main ? "avm_front_02" : parent==0x7f0500a3 ? "menu_front_02" : null;
                    case 0x7f0200cf: return main ? "avm_front_03" : parent==0x7f0500a7 ? "menu_front_03" : null;
                }
        }
        return null;
    }
}
